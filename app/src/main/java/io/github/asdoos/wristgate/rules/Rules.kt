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
package io.github.asdoos.wristgate.rules

import android.app.Notification
import io.github.asdoos.wristgate.notify.ParsedNotification
import java.time.DayOfWeek
import java.time.LocalDateTime

enum class ChatMode { ALL, ONLY, EXCEPT }

/** Per-app settings. */
data class AppRule(
    val enabled: Boolean,
    /** Notification channel ids that are not forwarded. */
    val mutedChannels: Set<String> = emptySet(),
    /** Forward even while the phone is in use. */
    val sendWhenUnlocked: Boolean = false,
    /** Forward during quiet hours. */
    val bypassQuiet: Boolean = false,
    /** Forward while a workout is running on the watch. */
    val bypassWorkout: Boolean = false,
    /** Minimum minutes between two alerts (per chat for chats, else per app); 0 = off. */
    val pauseMinutes: Int = 0,
    val chatMode: ChatMode = ChatMode.ALL,
    /** Chat or sender names for [chatMode] ONLY / EXCEPT. */
    val chats: Set<String> = emptySet(),
) {
    fun chatSelected(name: String): Boolean = chats.any { it.equals(name, ignoreCase = true) }
}

/** Chat or sender a notification belongs to: the conversation title, else the title. */
fun chatName(p: ParsedNotification): String = cleanTitle(p.conversationTitle ?: p.title)

/** Whether pauses apply per chat (messengers) instead of per app. */
fun isChat(p: ParsedNotification): Boolean =
    p.lines.isNotEmpty() || p.conversationTitle != null || p.category == Notification.CATEGORY_MESSAGE

private val COUNT_SUFFIX = Regex("""\s*\(\d+\s+[^()]*\)\s*$""")

/** Drops counters some messengers append, e.g. "Family (3 messages)". */
fun cleanTitle(title: String): String = title.replace(COUNT_SUFFIX, "").trim()

/** A quiet-hours window. [days] is a bit mask, bit 0 = Monday … bit 6 = Sunday. */
data class Schedule(
    val id: String,
    val name: String,
    val enabled: Boolean,
    val days: Int,
    val startMin: Int,
    val endMin: Int,
    val allowCalls: Boolean,
) {
    fun isOn(day: DayOfWeek): Boolean = days and (1 shl (day.value - 1)) != 0

    /** Windows may cross midnight (22:00–07:00 started on Friday is active on Saturday 03:00). */
    fun isActive(t: LocalDateTime): Boolean {
        if (!enabled || days == 0) return false
        val m = t.hour * 60 + t.minute
        val today = t.dayOfWeek
        return when {
            startMin == endMin -> isOn(today)
            startMin < endMin -> isOn(today) && m >= startMin && m < endMin
            else -> (isOn(today) && m >= startMin) || (isOn(today.minus(1)) && m < endMin)
        }
    }

    companion object {
        const val ALL_DAYS = 0x7F
        const val WORKDAYS = 0x1F
    }
}

/** Everything the rules need, independent of Android storage. */
data class RuleConfig(
    val forwardCalls: Boolean = true,
    val onlyWhenLocked: Boolean = true,
    val dedupe: Boolean = true,
    val dedupeWindowMs: Long = 5 * 60_000L,
    val appNameInTitle: Boolean = true,
    val schedules: List<Schedule> = emptyList(),
    val appRule: (String) -> AppRule = { AppRule(enabled = false) },
    /** System classifications (Android's AI) that never go to the watch, e.g. "promotions". */
    val blockedSystemCategories: Set<String> = emptySet(),
    /** While the watch is muted: until when, e.g. "15:35" (null = not muted). */
    val mutedUntil: String? = null,
    /** During a workout only apps with [AppRule.bypassWorkout] get through. */
    val workoutFilter: Boolean = false,
    /** Calls still ring during a workout (only matters with [workoutFilter]). */
    val workoutAllowsCalls: Boolean = true,
) {
    fun activeSchedule(now: LocalDateTime): Schedule? = schedules.firstOrNull { it.isActive(now) }
}

sealed interface Decision {
    /** Not interesting at all (ongoing, group summary, empty); not logged. */
    data object Ignore : Decision

    /** Deliberately not sent; logged with [reason]. */
    data class Drop(val reason: String) : Decision

    /** A call notification that is no longer ringing: take it off the watch. */
    data object RemoveCall : Decision

    data object Send : Decision
}

object Rules {

    fun mutedReason(until: String) = "watch muted until $until"

    const val WORKOUT = "workout running"
    const val WORKOUT_CALLS = "workout running, calls are off"

    /**
     * Order: ignore → app → channel → classification → chat → muted → phone in use → quiet hours → workout. Duplicates are checked after
     * formatting (see [DuplicateFilter]), because they compare what the watch would show.
     *
     * [inWorkout]: the watch records an activity. Asking the watch takes a moment, so callers
     * decide with false and true first and only ask when the two differ.
     */
    fun decide(p: ParsedNotification, cfg: RuleConfig, phoneInUse: Boolean, now: LocalDateTime, inWorkout: Boolean = false): Decision {
        val workout = inWorkout && cfg.workoutFilter
        val call = p.call
        if (call != null) {
            if (!call.isIncoming) return Decision.RemoveCall
            if (!cfg.forwardCalls) return Decision.Drop("calls are off")
            cfg.mutedUntil?.let { return Decision.Drop(mutedReason(it)) }
            cfg.activeSchedule(now)?.let { if (!it.allowCalls) return Decision.Drop("quiet time \"${it.name}\"") }
            if (workout && !cfg.workoutAllowsCalls) return Decision.Drop(WORKOUT_CALLS)
            return Decision.Send
        }
        // A call notification without call style: the call is ending (seen after rejecting on the watch)
        if (p.category == Notification.CATEGORY_CALL) return Decision.RemoveCall
        if (p.isOngoing || p.isGroupSummary) return Decision.Ignore
        if (p.title.isBlank() && p.text.isBlank() && p.lines.isEmpty()) return Decision.Ignore

        val rule = cfg.appRule(p.pkg)
        if (!rule.enabled) return Decision.Drop("app is off")
        if (p.channelId != null && p.channelId in rule.mutedChannels) {
            return Decision.Drop("channel is off (${p.channelId})")
        }
        p.ai.category?.let {
            if (it in cfg.blockedSystemCategories) return Decision.Drop("Android classifies it as $it")
        }
        val chat = chatName(p)
        when (rule.chatMode) {
            ChatMode.ALL -> Unit
            ChatMode.ONLY -> if (!rule.chatSelected(chat)) return Decision.Drop("\"$chat\" is not selected")
            ChatMode.EXCEPT -> if (rule.chatSelected(chat)) return Decision.Drop("\"$chat\" is excluded")
        }
        cfg.mutedUntil?.let { return Decision.Drop(mutedReason(it)) }
        if (cfg.onlyWhenLocked && phoneInUse && !rule.sendWhenUnlocked) {
            return Decision.Drop("phone in use")
        }
        if (!rule.bypassQuiet) {
            cfg.activeSchedule(now)?.let { return Decision.Drop("quiet time \"${it.name}\"") }
        }
        if (workout && !rule.bypassWorkout) return Decision.Drop(WORKOUT)
        return Decision.Send
    }

    /**
     * Whether a skipped repeat may silently take the place of what it repeats: app, channel,
     * classification and chat must allow it now. What only avoids alerts (muted, phone in use,
     * quiet hours, workout) does not matter, as its content is on the watch already.
     */
    fun mayTakeOver(p: ParsedNotification, cfg: RuleConfig, now: LocalDateTime): Boolean {
        val silent = cfg.copy(onlyWhenLocked = false, schedules = emptyList(), mutedUntil = null, workoutFilter = false)
        return decide(p, silent, phoneInUse = false, now) == Decision.Send
    }
}

/**
 * Minimum pause between two alerts per key (chat or app). Notifications arriving during the pause
 * are held; when the pause ends the caller sends one summary. Thread-safe.
 */
class PauseTracker {

    class Hold(val key: String, val dueAt: Long, var count: Int, var latest: ParsedNotification)

    sealed interface Result {
        data object SendNow : Result

        /** Held as the [count]th notification of this pause; [isNew] → schedule a flush at [dueAt]. */
        data class Held(val dueAt: Long, val count: Int, val isNew: Boolean) : Result
    }

    private val lastSent = HashMap<String, Long>()
    private val holds = HashMap<String, Hold>()

    @Synchronized
    fun offer(key: String, p: ParsedNotification, now: Long, pauseMs: Long): Result {
        if (pauseMs <= 0) return Result.SendNow
        holds[key]?.let {
            if (now >= it.dueAt) {
                // the flush timer got lost (process restarted): send this one, it carries the newest content
                holds.remove(key)
                lastSent[key] = now
                return Result.SendNow
            }
            it.count++
            it.latest = p
            return Result.Held(it.dueAt, it.count, isNew = false)
        }
        val last = lastSent[key]
        if (last == null || now - last >= pauseMs) {
            lastSent[key] = now
            return Result.SendNow
        }
        val hold = Hold(key, last + pauseMs, 1, p)
        holds[key] = hold
        return Result.Held(hold.dueAt, 1, isNew = true)
    }

    /** Ends the pause for [key]; returns what was held (if anything). The next pause starts now. */
    @Synchronized
    fun flush(key: String, now: Long): Hold? {
        val hold = holds.remove(key) ?: return null
        lastSent[key] = now
        return hold
    }

    /** The Android notification was removed (e.g. read on the phone): forget held summaries. */
    @Synchronized
    fun cancelForNotification(notificationKey: String): Int {
        val gone = holds.values.filter { it.latest.key == notificationKey }
        gone.forEach { holds.remove(it.key) }
        return gone.sumOf { it.count }
    }
}

/**
 * Remembers what was sent recently and reports repeats within the window. Once the phone removed
 * the notification it is off the watch as well, so [forget] lets the same content through again:
 * Google Calendar, for example, replaces an event's first reminder with an identical second one.
 * It also remembers the repeats it reported, so one of them can take the place of the removed
 * notification on the watch. Thread-safe.
 */
class DuplicateFilter {
    private class Seen(val notificationKey: String, val at: Long)
    private class Skipped(val shownKey: String, val content: List<String>)

    /** Skipped notifications, newest first, that repeat [content] (app, title, message). */
    class Repeats(val content: List<String>, val keys: List<String>)

    private val seen = HashMap<List<String>, Seen>()

    /** Notification → what the watch shows of it. It may have posted other, held or skipped content since. */
    private val shown = HashMap<String, List<String>>()

    /** Skipped repeats, oldest first. Outlives the window. */
    private val skipped = LinkedHashMap<String, Skipped>()

    @Synchronized
    fun isDuplicate(notificationKey: String, app: String, title: String, message: String, now: Long, windowMs: Long): Boolean {
        seen.values.removeIf { now - it.at > windowMs }
        val content = listOf(app, title, message)
        val prev = seen[content]
        // a repeat stays tied to the notification that is on the watch
        seen[content] = Seen(prev?.notificationKey ?: notificationKey, now)
        skipped.remove(notificationKey)
        if (prev != null && prev.notificationKey != notificationKey) {
            skipped[notificationKey] = Skipped(prev.notificationKey, content)
        }
        return prev != null
    }

    /** The notification goes to the watch with this content, so it is no skipped repeat (any more). */
    @Synchronized
    fun sent(notificationKey: String, app: String, title: String, message: String) {
        shown[notificationKey] = listOf(app, title, message)
        skipped.remove(notificationKey)
    }

    /**
     * The Android notification was removed: its content is no longer a duplicate. Returns the
     * skipped repeats of what the watch shows of it, and forgets everything tied to it.
     */
    @Synchronized
    fun forget(notificationKey: String): Repeats {
        seen.values.removeIf { it.notificationKey == notificationKey }
        skipped.remove(notificationKey)
        val content = shown.remove(notificationKey).orEmpty()
        val tied = skipped.filterValues { it.shownKey == notificationKey }
        skipped.keys.removeAll(tied.keys)
        return Repeats(content, tied.filterValues { it.content == content }.keys.reversed())
    }

    /** [notificationKey] now stands for [content] on the watch; [others] (newest first) repeat it. */
    @Synchronized
    fun takeOver(notificationKey: String, content: List<String>, others: List<String>, now: Long) {
        // after the window the same content may have been sent again: that newer entry stays
        seen.putIfAbsent(content, Seen(notificationKey, now))
        shown[notificationKey] = content
        others.reversed().forEach { skipped[it] = Skipped(notificationKey, content) }
    }
}
