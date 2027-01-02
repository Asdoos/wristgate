/*
 * Wristgate – filtered phone notifications on Garmin watches
 * Copyright (C) 2026 Wristgate contributors
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU Affero General Public License as published by the Free Software Foundation, either version 3
 * of the License, or (at your option) any later version. It is distributed WITHOUT ANY WARRANTY.
 * See the LICENSE file for details.
 *
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package io.github.asdoos.wristgate.notify

import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationManager
import android.app.RemoteInput
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import io.github.asdoos.wristgate.Hub
import io.github.asdoos.wristgate.data.Outcome
import io.github.asdoos.wristgate.gncs.Gncs
import io.github.asdoos.wristgate.gncs.WatchNotification
import io.github.asdoos.wristgate.rules.Decision
import io.github.asdoos.wristgate.rules.DuplicateFilter
import io.github.asdoos.wristgate.rules.PauseTracker
import io.github.asdoos.wristgate.rules.RuleConfig
import io.github.asdoos.wristgate.rules.Rules
import io.github.asdoos.wristgate.rules.chatName
import io.github.asdoos.wristgate.rules.isChat
import java.text.SimpleDateFormat
import java.time.LocalDateTime
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/** A notification channel of another app, for the per-app settings. */
data class ChannelInfo(val id: String, val name: String, val group: String?, val blockedOnPhone: Boolean)

/** Reads all phone notifications and forwards the ones the rules let through. */
class NotificationListener : NotificationListenerService() {

    /** Android notification key → watch id of what is currently on the watch. */
    internal val ids = ConcurrentHashMap<String, Int>()
    private val lastContent = ConcurrentHashMap<String, Int>()
    private val calls = ConcurrentHashMap<Int, CallInfo>()

    /** Watch id → the notification it came from, for its reply and button actions. */
    private val sources = ConcurrentHashMap<Int, ParsedNotification>()
    /** Notification key → number of the latest post whose decision is still open. */
    private val deciding = ConcurrentHashMap<String, Long>()
    private val decisions = AtomicLong()

    /** Call notifications that had a call type before: without one they are ending, not unknown. */
    private val typedCalls = ConcurrentHashMap.newKeySet<String>()
    internal val duplicates = DuplicateFilter()

    /** Replaceable because unit tests have no Android to read from. */
    internal var repeatsOnPhone: (List<String>) -> List<Pair<ParsedNotification, WatchNotification>> = ::readRepeats
    internal var onPosted: (ParsedNotification) -> Unit = ::handlePosted
    private val pauses = PauseTracker()
    private val timer = Handler(Looper.getMainLooper())
    private val nextId = AtomicInteger(((System.currentTimeMillis() / 1000) % 100_000).toInt() * 1000)

    override fun onListenerConnected() {
        Hub.listener = this
        Hub.startService(this)
        // show in the status right away whether Android's assistant delivers results
        try {
            val ranking = currentRanking
            activeNotifications?.forEach { sbn ->
                val r = Ranking().takeIf { ranking.getRanking(sbn.key, it) } ?: return@forEach
                Hub.noteAi(NotificationParser.ai(sbn.notification.channelId, r))
            }
        } catch (e: Exception) {
            Log.d(TAG, "Existing notifications not readable: $e")
        }
        // a call may have started or ended while Android had us disconnected
        syncCalls()
    }

    override fun onListenerDisconnected() {
        if (Hub.listener === this) Hub.listener = null
        val me = ComponentName(this, NotificationListener::class.java)
        if (getSystemService(NotificationManager::class.java).isNotificationListenerAccessGranted(me)) {
            Hub.log.link("Android disconnected the notification access, asking for it again")
            try {
                requestRebind(me)
            } catch (e: RuntimeException) {
                Hub.log.link("Notification access cannot be requested again: ${e.javaClass.simpleName}")
            }
        }
    }

    /** The watch started a new session. Called on the link thread. */
    fun onWatchSession() {
        timer.post { syncCalls() }
    }

    /**
     * Brings the watch in line with the calls that ring right now: sends those it does not have
     * (anymore) and takes off the ones that ended unnoticed. Works on the notifications that exist
     * at this moment, so a call that is already over never rings afterwards.
     */
    private fun syncCalls() {
        if (Hub.listener !== this) return
        val ringing = try {
            val ranking = currentRanking
            activeNotifications.orEmpty()
                .filter { it.packageName != packageName && it.notification.category == Notification.CATEGORY_CALL }
                .map { sbn -> NotificationParser.parse(this, sbn, Ranking().takeIf { ranking.getRanking(sbn.key, it) }) }
                .filter { it.call?.isIncoming == true }
        } catch (e: Exception) {
            Hub.log.link("Calls in progress not readable: ${e.javaClass.simpleName}")
            return
        }
        for ((key, id) in Hub.calls.endAllExcept(ringing.map { it.key }.toSet())) {
            ids.remove(key)
            lastContent.remove(key)
            calls.remove(id)
            sources.remove(id)
            Hub.remove(id)
        }
        ringing.filter { Hub.calls.needsSending(it.key, Hub.watchSession) }.forEach(::handlePosted)
    }

    override fun onDestroy() {
        if (Hub.listener === this) Hub.listener = null
        super.onDestroy()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) = onNotificationPosted(sbn, currentRanking)

    override fun onNotificationPosted(sbn: StatusBarNotification, rankingMap: RankingMap?) {
        val ranking = rankingMap?.let { map -> Ranking().takeIf { map.getRanking(sbn.key, it) } }
        if (sbn.packageName == packageName) {
            if (sbn.notification.channelId == SelfTest.CHANNEL) sendSelfTest(sbn, ranking)
            return
        }
        try {
            handlePosted(NotificationParser.parse(this, sbn, ranking).also { Hub.noteAi(it.ai) })
        } catch (e: Exception) {
            Hub.log.link("Could not read a notification from ${sbn.packageName}: $e")
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        deciding.remove(sbn.key)
        lastContent.remove(sbn.key)
        val repeats = duplicates.forget(sbn.key)
        if (pauses.cancelForNotification(sbn.key) > 0) {
            val label = NotificationParser.appLabel(this, sbn.packageName)
            Hub.log.add(sbn.packageName, label, "", Outcome.DROPPED, "summary dropped: read on phone")
        }
        typedCalls.remove(sbn.key)
        Hub.calls.forgetReason(sbn.key)
        val callId = Hub.calls.ended(sbn.key)
        val id = ids.remove(sbn.key) ?: callId ?: return
        if (calls.remove(id) != null) Log.d(TAG, "Call notification removed: ${sbn.packageName}")
        sources.remove(id)
        release(id, repeats)
    }

    /**
     * The notification behind watch id [id] is gone, but [repeats] of it were skipped as duplicates.
     * The newest one still on the phone takes its place, silently, as the watch shows this content
     * already. Without one, the id is taken off the watch.
     */
    private fun release(id: Int, repeats: DuplicateFilter.Repeats) {
        val left = if (repeats.keys.isEmpty()) emptyList() else repeatsOnPhone(repeats.keys)
        if (left.isEmpty()) {
            Hub.remove(id)
            return
        }
        val (p, n) = left.first()
        val others = left.drop(1).map { it.first.key }
        // its own earlier content may still be on the watch and have skipped repeats as well
        val older = duplicates.forget(p.key)
        duplicates.takeOver(p.key, repeats.content, others, System.currentTimeMillis())
        val old = ids.put(p.key, id)
        sources[id] = p
        Log.d(TAG, "Skipped duplicate takes over watch #$id (${p.pkg})")
        Hub.images.remove(id) // the picture of the removed one
        Hub.replace(withImage(p, n.copy(id = id)).first) { timer.post { notOnWatch(p.key, id, others) } }
        if (old != null && old != id) {
            sources.remove(old)
            release(old, older)
        }
    }

    /**
     * The watch no longer had [id] (e.g. after a reconnect), so [key] took over nothing. What was
     * skipped because of it in the meantime is handled as new; [others] were skipped before.
     */
    internal fun notOnWatch(key: String, id: Int, others: List<String>) {
        if (!ids.remove(key, id)) return
        sources.remove(id)
        val late = duplicates.forget(key).keys - others.toSet()
        if (late.isEmpty()) return
        repeatsOnPhone(late).reversed().forEach { (p, _) ->
            lastContent.remove(p.key)
            onPosted(p)
        }
    }

    /** Those of the skipped [keys] that are still on the phone and may take over, and how the watch shows them. */
    private fun readRepeats(keys: List<String>): List<Pair<ParsedNotification, WatchNotification>> = try {
        val s = Hub.settings
        val cfg = s.ruleConfig()
        val ranking = currentRanking
        val active = getActiveNotifications(keys.toTypedArray()).orEmpty().associateBy { it.key }
        keys.mapNotNull(active::get)
            .map { sbn -> NotificationParser.parse(this, sbn, Ranking().takeIf { ranking.getRanking(sbn.key, it) }) }
            // changed since it was skipped: the rules decide (or have decided) about that content
            .filter { Forwarder.contentHash(it) == lastContent[it.key] }
            // e.g. Android has classified it since, or its app was switched off
            .filter { Rules.mayTakeOver(it, cfg, LocalDateTime.now()) }
            .map { it to Forwarder.toWatch(it, 0, cfg.appNameInTitle, defaultSms, s.aiSummaries, s.aiSmartReplies, watchTexts) }
    } catch (e: Exception) {
        Hub.log.link("Skipped duplicates not readable: ${e.javaClass.simpleName}")
        emptyList()
    }

    /** The self-test notification skips all rules so it can be tried any time. */
    private fun sendSelfTest(sbn: StatusBarNotification, ranking: Ranking?) {
        val p = NotificationParser.parse(this, sbn, ranking).also { Hub.noteAi(it.ai) }
        val hash = Forwarder.contentHash(p)
        if (lastContent.put(p.key, hash) == hash) return
        val s = Hub.settings
        deliver(p, Forwarder.toWatch(p, nextId.incrementAndGet(), false, null, s.aiSummaries, s.aiSmartReplies, watchTexts), ids[p.key], "self test")
    }

    /**
     * Android's assistant adds summaries and smart replies after a notification was posted, and
     * may classify it later: update what is on the watch (MODIFY, no new alert) or take it off.
     */
    override fun onNotificationRankingUpdate(rankingMap: RankingMap) {
        val s = Hub.settings
        for ((id, p) in sources.entries.toList()) {
            if (ids[p.key] != id) continue
            val r = Ranking().takeIf { rankingMap.getRanking(p.key, it) } ?: continue
            val ai = NotificationParser.ai(p.channelId, r)
            if (ai == p.ai) continue
            Hub.noteAi(ai)
            val updated = p.copy(ai = ai)
            sources[id] = updated
            if (ai.category != null && ai.category != p.ai.category && ai.category in s.aiBlockedCategories) {
                ids.remove(p.key)
                sources.remove(id)
                Hub.remove(id)
                Hub.log.add(p.pkg, p.appLabel, p.title, Outcome.DROPPED, "later: Android classifies it as ${ai.category}")
                continue
            }
            val summaryChanged = s.aiSummaries && ai.summary != null && ai.summary != p.ai.summary
            val repliesChanged = s.aiSmartReplies && ai.smartReplies != p.ai.smartReplies && updated.reply != null
            if (!summaryChanged && !repliesChanged) continue
            val n = Forwarder.toWatch(updated, id, s.appNameInTitle, defaultSms, s.aiSummaries, s.aiSmartReplies, watchTexts)
                .copy(hasImage = Hub.images.get(id) != null)
            Hub.post(this, n)
            val what = listOfNotNull(
                "summary".takeIf { summaryChanged },
                "${Forwarder.smartReplyTexts(updated, true).size} reply suggestions".takeIf { repliesChanged },
            ).joinToString(" and ")
            Hub.log.add(p.pkg, p.appLabel, n.fullTitle, Outcome.SENT, "$what added later")
        }
    }

    /** Button labels and summaries on the watch, in the phone's current language. */
    private val watchTexts: WatchTexts
        get() = WatchTexts.of(this)

    /** The phone's default SMS app counts as SMS for the watch's icon (as in Garmin Connect). */
    private val defaultSms: String?
        get() = try {
            android.provider.Telephony.Sms.getDefaultSmsPackage(this)
        } catch (e: RuntimeException) {
            null
        }

    /** Screen on and not on the lock screen. */
    private fun phoneInUse(): Boolean =
        getSystemService(PowerManager::class.java).isInteractive &&
            !getSystemService(KeyguardManager::class.java).isKeyguardLocked

    /**
     * Decides with the rules. Only if a running workout would change the outcome, the watch is
     * asked first (about a fifth of a second); [then] runs on the main thread either way. If the
     * watch cannot tell, the notification is treated as outside a workout.
     */
    private fun decide(p: ParsedNotification, cfg: RuleConfig, then: (Decision) -> Unit) {
        val inUse = phoneInUse()
        val now = LocalDateTime.now()
        val idle = Rules.decide(p, cfg, inUse, now, inWorkout = false)
        val busy = Rules.decide(p, cfg, inUse, now, inWorkout = true)
        if (idle == busy) {
            then(idle)
            return
        }
        Hub.workout { w ->
            Log.d(TAG, "Workout on the watch: $w (${p.pkg})")
            timer.post { then(if (w?.active == true) busy else idle) }
        }
    }

    private fun handlePosted(p: ParsedNotification) {
        val cfg = Hub.settings.ruleConfig()
        // a notification may be updated or removed while the watch is being asked: only the latest counts
        val token = decisions.incrementAndGet()
        deciding[p.key] = token
        decide(p, cfg) { decision ->
            if (deciding[p.key] != token) return@decide
            deciding.remove(p.key)
            act(p, cfg, decision)
        }
    }

    private fun act(p: ParsedNotification, cfg: RuleConfig, decision: Decision) {
        if (p.call != null) typedCalls += p.key
        if (p.category == Notification.CATEGORY_CALL) {
            Log.d(
                TAG,
                "Call notification from ${p.pkg}: type ${p.call?.type}, ongoing=${p.isOngoing}, " +
                    "answer=${p.call?.answer != null}, decline=${p.call?.decline != null} → ${decision::class.simpleName}",
            )
        }
        if (p.call == null && decision != Decision.Ignore && decision != Decision.RemoveCall) {
            Hub.settings.noteApp(p.pkg, p.appLabel)
            val chat = chatName(p)
            if (chat.isNotBlank() && chat != p.appLabel) Hub.settings.noteChat(p.pkg, chat)
        }
        when (decision) {
            Decision.Ignore -> Unit
            is Decision.Drop -> if (p.call == null || Hub.calls.isNewReason(p.key, decision.reason)) {
                Hub.log.add(p.pkg, p.appLabel, p.title, Outcome.DROPPED, decision.reason)
            }
            Decision.RemoveCall -> {
                noteUnrecognized(p)
                lastContent.remove(p.key)
                val callId = Hub.calls.ended(p.key)
                (ids.remove(p.key) ?: callId)?.let {
                    calls.remove(it)
                    sources.remove(it)
                    Hub.remove(it)
                    // the next call may use the same notification
                    Hub.calls.forgetReason(p.key)
                }
            }
            Decision.Send -> send(p, cfg)
        }
    }

    /** Calls that might be ringing but do not say so: they stay away, but not silently. */
    private fun noteUnrecognized(p: ParsedNotification) {
        val reason = when {
            p.call?.type == Notification.CallStyle.CALL_TYPE_SCREENING -> CALL_SCREENED
            p.call == null && p.key !in typedCalls -> CALL_UNTYPED
            else -> return
        }
        if (Hub.calls.isNewReason(p.key, reason)) Hub.log.add(p.pkg, p.appLabel, p.title, Outcome.DROPPED, reason)
    }

    private fun send(p: ParsedNotification, cfg: RuleConfig) {
        val hash = Forwarder.contentHash(p)
        // re-posted without visible change; a call still has to reach a new watch session
        if (lastContent.put(p.key, hash) == hash &&
            (p.call == null || !Hub.calls.needsSending(p.key, Hub.watchSession))
        ) {
            val id = ids[p.key]
            if (id != null && p.call != null) calls[id] = p.call // its buttons may be new
            return
        }

        // Changed content (e.g. a new chat message) becomes a new watch notification, so the
        // watch alerts again. A ringing call keeps its id.
        val old = ids[p.key] ?: Hub.calls.id(p.key)
        val id = if (old != null && p.call != null) old else nextId.incrementAndGet()
        val n = Forwarder.toWatch(p, id, cfg.appNameInTitle, defaultSms, Hub.settings.aiSummaries, Hub.settings.aiSmartReplies, watchTexts)
        if (p.call == null && cfg.dedupe &&
            duplicates.isDuplicate(p.key, n.app, n.fullTitle, n.message, System.currentTimeMillis(), cfg.dedupeWindowMs)
        ) {
            Hub.log.add(p.pkg, p.appLabel, p.title, Outcome.DROPPED, "duplicate")
            return
        }
        if (p.call == null) {
            val key = pauseKey(p)
            val now = System.currentTimeMillis()
            val held = pauses.offer(key, p, now, cfg.appRule(p.pkg).pauseMinutes * 60_000L)
            if (held is PauseTracker.Result.Held) {
                val at = TIME.format(Date(held.dueAt))
                Hub.log.add(p.pkg, p.appLabel, n.fullTitle, Outcome.HELD, "pause: held (${held.count}), summary at $at")
                if (held.isNew) timer.postDelayed({ flushPause(key) }, maxOf(0L, held.dueAt - now))
                return
            }
        }
        deliver(p, n, old, "sent to watch")
    }

    /** [content]: what counts for duplicates, if [plain] is a summary of several notifications. */
    private fun deliver(p: ParsedNotification, plain: WatchNotification, old: Int?, plainReason: String, content: WatchNotification = plain) {
        duplicates.sent(p.key, content.app, content.fullTitle, content.message)
        val (n, picture) = withImage(p, plain)
        val reason = if (picture != null) "$plainReason, with $picture" else plainReason
        if (old != null && old != n.id) {
            calls.remove(old)
            sources.remove(old)
            Hub.remove(old)
        }
        ids[p.key] = n.id
        sources[n.id] = p
        if (sources.size > MAX_SOURCES) sources.keys.sorted().take(sources.size - MAX_SOURCES).forEach { sources.remove(it) }
        if (p.call != null) {
            deliverCall(p, p.call, n)
            return
        }
        Hub.post(this, n)
        Hub.log.add(p.pkg, p.appLabel, n.fullTitle, Outcome.SENT, reason)
    }

    private fun deliverCall(p: ParsedNotification, call: CallInfo, n: WatchNotification) {
        val session = Hub.watchSession
        val again = Hub.calls.id(p.key) != null && Hub.calls.needsSending(p.key, session)
        calls[n.id] = call
        Hub.calls.handedOver(p.key, n.id, session)
        Hub.post(this, n)
        val (outcome, reason) = when {
            session == 0 -> Outcome.HELD to CALL_WAITING
            again -> Outcome.SENT to CALL_PASSED_LATE
            else -> Outcome.SENT to CALL_PASSED
        }
        if (Hub.calls.isNewReason(p.key, reason)) Hub.log.add(p.pkg, p.appLabel, call.caller, outcome, reason)
    }

    /**
     * Loads the picture now (URI grants may not last) and keeps it for the watch's MediaRequest.
     * Returns the notification and what kind of picture it carries ("picture" / "contact picture").
     */
    private fun withImage(p: ParsedNotification, n: WatchNotification): Pair<WatchNotification, String?> {
        val s = Hub.settings
        val (ref, isContact) = Forwarder.chooseImage(p.image, p.contactImage, isChat(p), s.sendPhotos, s.sendContactPictures)
            ?: return n to null
        return try {
            val bitmap = Images.load(this, ref) ?: return n to null
            Hub.images.put(n.id, bitmap)
            n.copy(hasImage = true) to if (isContact) "contact picture" else "picture"
        } catch (e: Exception) {
            Log.d(TAG, "Picture from ${p.pkg} not readable: $e")
            n to null
        }
    }

    /** Pause over: send one summary of what was held, if the rules still allow it now. */
    private fun flushPause(key: String) {
        val hold = pauses.flush(key, System.currentTimeMillis()) ?: return
        val p = hold.latest
        val cfg = Hub.settings.ruleConfig()
        decide(p, cfg) { decision ->
            if (decision != Decision.Send) {
                val why = (decision as? Decision.Drop)?.reason ?: "no longer current"
                Hub.log.add(p.pkg, p.appLabel, p.title, Outcome.DROPPED, "summary dropped: $why")
                return@decide
            }
            val n = Forwarder.summary(
                p, nextId.incrementAndGet(), hold.count, cfg.appNameInTitle, defaultSms,
                Hub.settings.aiSummaries, Hub.settings.aiSmartReplies, watchTexts,
            )
            val single = Forwarder.toWatch(p, n.id, cfg.appNameInTitle, defaultSms, Hub.settings.aiSummaries, Hub.settings.aiSmartReplies, watchTexts)
            deliver(p, n, ids[p.key], "summary after pause (+${hold.count})", single)
        }
    }

    private fun pauseKey(p: ParsedNotification): String =
        if (isChat(p)) p.pkg + "|" + chatName(p).lowercase() else p.pkg

    /** Channels of another app (needs the companion device association). Null if not allowed. */
    fun channels(pkg: String): List<ChannelInfo>? = try {
        val user = Process.myUserHandle()
        val groups = getNotificationChannelGroups(pkg, user).associate { it.id to it.name.toString() }
        getNotificationChannels(pkg, user)
            .map { ChannelInfo(it.id, it.name.toString(), it.group?.let(groups::get), it.importance == 0) }
            .sortedWith(compareBy({ it.group ?: "" }, { it.name.lowercase() }))
    } catch (e: Exception) {
        Log.d(TAG, "Channels of $pkg not readable: $e")
        null
    }

    /** A button was pressed on the watch. Called on the link thread. */
    fun onWatchAction(n: WatchNotification, action: Int, text: String?) {
        val label = sources[n.id]?.appLabel ?: NotificationParser.appLabel(this, n.app)
        val what = Gncs.actionName(action)
        try {
            when (action) {
                Gncs.ACTION_DISMISS -> {
                    cancelNotification(n.key)
                    Hub.log.add(n.app, label, n.fullTitle, Outcome.ACTION, "dismissed on watch")
                }
                Gncs.ACTION_ACCEPT_INCOMING_CALL -> {
                    val pi = calls[n.id]?.answer
                    pi?.send()
                    Hub.log.add(n.app, label, n.fullTitle, Outcome.ACTION, if (pi != null) what else "$what not possible")
                }
                Gncs.ACTION_REJECT_INCOMING_CALL, Gncs.ACTION_REPLY_INCOMING_CALL -> {
                    val pi = calls[n.id]?.decline
                    pi?.send()
                    Hub.log.add(n.app, label, n.fullTitle, Outcome.ACTION, if (pi != null) "call declined" else "$what not possible")
                }
                Gncs.ACTION_REPLY_MESSAGES -> {
                    val reply = sources[n.id]?.reply
                    val result = when {
                        reply == null -> "reply not possible (notification gone)"
                        text.isNullOrBlank() -> "reply without text from watch"
                        sendReply(reply, text) -> "reply sent: \"$text\""
                        else -> "reply not possible"
                    }
                    Hub.log.add(n.app, label, n.fullTitle, Outcome.ACTION, result)
                }
                in Gncs.ACTION_CUSTOM_1..Gncs.ACTION_CUSTOM_5 -> {
                    val src = sources[n.id]
                    val custom = src?.customActions?.take(NotificationParser.MAX_CUSTOM_ACTIONS).orEmpty()
                    val index = action - Gncs.ACTION_CUSTOM_1
                    val result = if (index < custom.size) {
                        val pi = custom[index].intent
                        pi?.send()
                        if (pi != null) "button \"${custom[index].title}\" pressed" else "$what not possible"
                    } else {
                        // a smart reply: its text is the button label
                        val text = n.actions.firstOrNull { it.code == action }?.label
                        val reply = src?.reply
                        when {
                            src == null -> "$what not possible (notification gone)"
                            text == null || reply == null -> "$what not possible"
                            sendReply(reply, text) -> "suggested reply sent: \"$text\""
                            else -> "reply not possible"
                        }
                    }
                    Hub.log.add(n.app, label, n.fullTitle, Outcome.ACTION, result)
                }
                else -> Hub.log.add(n.app, label, n.fullTitle, Outcome.ACTION, "$what (not supported)")
            }
        } catch (e: Exception) {
            Hub.log.add(n.app, label, n.fullTitle, Outcome.ACTION, "$what failed: ${e.javaClass.simpleName}")
        }
    }

    /** Fills the reply text into the app's RemoteInput and fires its reply intent. */
    private fun sendReply(a: ActionInfo, text: String): Boolean {
        val pi = a.intent ?: return false
        val inputs = a.remoteInputs.filter { it.allowFreeFormInput }
        if (inputs.isEmpty()) return false
        val results = Bundle()
        inputs.forEach { results.putCharSequence(it.resultKey, text) }
        val fill = Intent()
        RemoteInput.addResultsToIntent(inputs.toTypedArray(), fill, results)
        RemoteInput.setResultsSource(fill, RemoteInput.SOURCE_FREE_FORM_INPUT)
        pi.send(this, 0, fill)
        return true
    }

    companion object {
        // history reasons for calls, explained in data/Explain.kt
        const val CALL_PASSED = "call passed to watch"
        const val CALL_PASSED_LATE = "call passed to watch after reconnecting"
        const val CALL_WAITING = "call waits for the watch"
        const val CALL_SCREENED = "call is being screened"
        const val CALL_UNTYPED = "call without type"

        private const val MAX_SOURCES = 200
        private const val TAG = "Wristgate"
        private val TIME = SimpleDateFormat("HH:mm", Locale.GERMANY)
    }
}
