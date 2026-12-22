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

import android.app.Notification
import io.github.asdoos.wristgate.gncs.Gncs
import io.github.asdoos.wristgate.gncs.WatchAction
import io.github.asdoos.wristgate.gncs.WatchNotification
import io.github.asdoos.wristgate.rules.cleanTitle
import io.github.asdoos.wristgate.rules.isChat

/** Words that end up on the watch, in the phone's language. [ENGLISH] is used by the unit tests. */
class WatchTexts(val dismiss: String, val reply: String, val more: (count: Int, chat: Boolean) -> String) {
    companion object {
        val ENGLISH = WatchTexts("Dismiss", "Reply") { n, chat ->
            "+$n more " + when {
                chat && n == 1 -> "message"
                chat -> "messages"
                n == 1 -> "notification"
                else -> "notifications"
            }
        }

        fun of(ctx: android.content.Context) = WatchTexts(
            ctx.getString(io.github.asdoos.wristgate.R.string.watch_dismiss),
            ctx.getString(io.github.asdoos.wristgate.R.string.watch_reply),
        ) { n, chat ->
            ctx.resources.getQuantityString(
                if (chat) io.github.asdoos.wristgate.R.plurals.watch_more_messages else io.github.asdoos.wristgate.R.plurals.watch_more_notifications,
                n, n,
            )
        }
    }
}

/** Maps a parsed Android notification to what the watch shows. Pure Kotlin, unit-tested. */
object Forwarder {

    private const val MAX_CHAT_LINES = 5

    /** Changes whenever something the watch shows changes. */
    fun contentHash(p: ParsedNotification): Int =
        listOf(p.title, p.text, p.conversationTitle, p.lines, p.call?.type, p.image != null).hashCode()

    fun toWatch(
        p: ParsedNotification,
        id: Int,
        appNameInTitle: Boolean = false,
        defaultSmsPackage: String? = null,
        useSummary: Boolean = false,
        smartReplies: Boolean = false,
        texts: WatchTexts = WatchTexts.ENGLISH,
    ): WatchNotification {
        val call = p.call
        if (call != null && call.isIncoming) {
            return WatchNotification(
                id = id,
                key = p.key,
                app = Gncs.APP_INCOMING_CALL, // what Garmin Connect sends for calls
                title = call.caller,
                subtitle = "",
                message = call.caller,
                whenMs = p.postTime,
                category = Gncs.CAT_INCOMING_CALL,
                // labels are not shown for call actions; the watch draws its own call screen
                actions = listOf(
                    WatchAction(Gncs.ACTION_REPLY_INCOMING_CALL, " ", Gncs.ICON_BOTTOM),
                    WatchAction(Gncs.ACTION_REJECT_INCOMING_CALL, " ", Gncs.ICON_LEFT),
                    WatchAction(Gncs.ACTION_ACCEPT_INCOMING_CALL, " ", Gncs.ICON_RIGHT),
                ),
            )
        }
        val base = cleanTitle(p.conversationTitle ?: p.title).ifBlank { p.appLabel }
        val category = category(p, defaultSmsPackage)
        val nameFirst = appNameInTitle && needsAppName(p.appLabel, base)
        return WatchNotification(
            id = id,
            key = p.key,
            app = if (category == Gncs.CAT_MISSED_CALL) Gncs.APP_MISSED_CALL else p.pkg,
            // The title area is small (two lines on a Forerunner 245), so with the app name in it
            // the real title goes into the subtitle, which gets its own lines below
            title = if (nameFirst) p.appLabel else base,
            subtitle = if (nameFirst) base else "",
            message = p.ai.summary?.takeIf { useSummary }
                ?: if (p.lines.isNotEmpty()) chatText(p, base) else p.text,
            whenMs = p.postTime,
            category = category,
            actions = actions(p, smartReplies, texts),
            conversationId = p.shortcutId.orEmpty(),
        )
    }

    /**
     * Reply (if the app offers one), the app's own buttons as CUSTOM_1…, then Android's smart
     * replies in the remaining CUSTOM slots (only with a reply action to send them), then dismiss.
     */
    fun actions(p: ParsedNotification, smartReplies: Boolean = false, texts: WatchTexts = WatchTexts.ENGLISH): List<WatchAction> = buildList {
        p.reply?.let { add(WatchAction(Gncs.ACTION_REPLY_MESSAGES, it.title.ifBlank { texts.reply }, Gncs.ICON_BOTTOM)) }
        val custom = p.customActions.take(NotificationParser.MAX_CUSTOM_ACTIONS)
        custom.forEachIndexed { i, a -> add(WatchAction(Gncs.ACTION_CUSTOM_1 + i, a.title)) }
        smartReplyTexts(p, smartReplies).forEachIndexed { i, text ->
            add(WatchAction(Gncs.ACTION_CUSTOM_1 + custom.size + i, text))
        }
        add(WatchAction(Gncs.ACTION_DISMISS, texts.dismiss, Gncs.ICON_LEFT))
    }

    /** Smart replies that fit into the free CUSTOM slots (CUSTOM_1…5). */
    fun smartReplyTexts(p: ParsedNotification, enabled: Boolean): List<String> {
        if (!enabled || p.reply == null) return emptyList()
        val free = (Gncs.ACTION_CUSTOM_5 - Gncs.ACTION_CUSTOM_1 + 1) - p.customActions.take(NotificationParser.MAX_CUSTOM_ACTIONS).size
        return p.ai.smartReplies.take(minOf(MAX_SMART_REPLIES, free))
    }

    private const val MAX_SMART_REPLIES = 3

    /** One notification for everything that arrived during a pause; shows the newest content. */
    fun summary(
        p: ParsedNotification,
        id: Int,
        count: Int,
        appNameInTitle: Boolean,
        defaultSmsPackage: String? = null,
        useSummary: Boolean = false,
        smartReplies: Boolean = false,
        texts: WatchTexts = WatchTexts.ENGLISH,
    ): WatchNotification {
        val n = toWatch(p, id, appNameInTitle, defaultSmsPackage, useSummary, smartReplies, texts)
        return n.copy(message = "${texts.more(count, isChat(p))}\n${n.message}")
    }

    /**
     * Which picture goes to the watch: a photo first, else the sender's picture (chats only,
     * since for other apps the large icon is usually just a logo). Second = is a contact picture.
     */
    fun <T : Any> chooseImage(photo: T?, contact: T?, isChat: Boolean, photos: Boolean, contacts: Boolean): Pair<T, Boolean>? =
        when {
            photos && photo != null -> photo to false
            contacts && isChat && contact != null -> contact to true
            else -> null
        }

    /** No extra app name if the title already starts with it. */
    fun needsAppName(app: String, title: String): Boolean =
        app.isNotBlank() && !title.startsWith(app, ignoreCase = true)

    /** The newest chat lines; the sender is left out when it is the chat's title (1:1 chat). */
    fun chatText(p: ParsedNotification, title: String): String =
        p.lines.takeLast(MAX_CHAT_LINES).joinToString("\n") { line ->
            val sender = line.sender
            if (sender.isNullOrBlank() || (!p.isGroupConversation && sender == title)) line.text else "$sender: ${line.text}"
        }

    /**
     * The watch picks the notification icon by category, so this follows Garmin Connect 5.31:
     * its table of known apps first, then the app's own category, then the default SMS app.
     */
    fun category(p: ParsedNotification, defaultSmsPackage: String? = null): Int {
        KNOWN_APPS[p.pkg]?.let { return it }
        return when (p.category) {
            Notification.CATEGORY_SOCIAL -> Gncs.CAT_SOCIAL
            Notification.CATEGORY_MESSAGE -> Gncs.CAT_SMS
            Notification.CATEGORY_EMAIL -> Gncs.CAT_EMAIL
            Notification.CATEGORY_EVENT -> Gncs.CAT_SCHEDULE
            Notification.CATEGORY_MISSED_CALL -> Gncs.CAT_MISSED_CALL
            else -> if (p.pkg == defaultSmsPackage) Gncs.CAT_SMS else Gncs.CAT_OTHER
        }
    }

    /** App → category table, as in Garmin Connect (package names only, no code). */
    private val KNOWN_APPS: Map<String, Int> = buildMap {
        listOf(
            "com.google.android.email", "com.google.android.gm", "com.yahoo.mobile.client.android.mail",
            "com.fsck.k9", "com.outlook.Z7", "org.kman.AquaMail", "com.maildroid", "com.android.email",
            "com.samsung.android.email.provider", "com.microsoft.office.outlook",
        ).forEach { put(it, Gncs.CAT_EMAIL) }
        listOf(
            "com.google.android.calendar", "com.android.calendar", "com.samsung.android.calendar",
            "com.htc.calendar", "com.asus.calendar",
        ).forEach { put(it, Gncs.CAT_SCHEDULE) }
        listOf(
            "com.google.android.apps.plus", "com.google.android.apps.fireball", "com.facebook.katana",
            "com.facebook.orca", "com.twitter.android", "com.whatsapp", "com.linkedin.android",
            "jp.naver.line.android", "com.tencent.mm", "com.tencent.mobileqq", "com.immomo.momo", "com.xiaomi.channel",
        ).forEach { put(it, Gncs.CAT_SOCIAL) }
        listOf(
            "com.jb.gosms", "de.shapeservices.impluslite", "de.shapeservices.implus", "com.google.android.talk",
            "com.google.android.apps.babel", "com.samsung.android.messaging", "com.google.android.apps.messaging",
            "com.p1.chompsms", "com.android.mms.service", "com.android.mms",
        ).forEach { put(it, Gncs.CAT_SMS) }
        listOf("com.garmin.android.apps.connectmobile", "com.garmin.android.apps.vivokid", "com.garmin.android.apps.vivokid.beta")
            .forEach { put(it, Gncs.CAT_HEALTH) }
        put("com.google.android.apps.magazines", Gncs.CAT_NEWS)
        listOf("com.ubercab", "me.lyft.android", "com.google.android.googlequicksearchbox")
            .forEach { put(it, Gncs.CAT_OTHER) }
    }
}
