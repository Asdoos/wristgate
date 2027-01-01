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
import io.github.asdoos.wristgate.rules.DuplicateFilter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Shared test fixture. */
fun parsed(
    pkg: String = "com.whatsapp",
    title: String = "Anna",
    text: String = "Hello",
    category: String? = null,
    channel: String? = "msg",
    conversationTitle: String? = null,
    group: Boolean = false,
    lines: List<ChatLine> = emptyList(),
    ongoing: Boolean = false,
    summary: Boolean = false,
    call: CallInfo? = null,
) = ParsedNotification(
    key = "0|$pkg|1|null|10001", pkg = pkg, appLabel = "WhatsApp", channelId = channel, category = category,
    title = title, text = text, subText = "", conversationTitle = conversationTitle, isGroupConversation = group,
    lines = lines, isOngoing = ongoing, isGroupSummary = summary, postTime = 1_000L, call = call,
)

class ForwarderTest {

    @Test
    fun incomingCallMapsToCallScreenActions() {
        val call = CallInfo(Notification.CallStyle.CALL_TYPE_INCOMING, "Mom", null, null)
        val w = Forwarder.toWatch(parsed(pkg = "com.google.android.dialer", call = call), 7, appNameInTitle = true)
        assertEquals(Gncs.CAT_INCOMING_CALL, w.category)
        assertEquals("Mom", w.title) // no app name for calls
        assertEquals(
            listOf(Gncs.ACTION_REPLY_INCOMING_CALL, Gncs.ACTION_REJECT_INCOMING_CALL, Gncs.ACTION_ACCEPT_INCOMING_CALL),
            w.actions.map { it.code },
        )
    }

    @Test
    fun chatTextLeavesOutSenderInDirectChats() {
        val lines = listOf(ChatLine("Anna", "one"), ChatLine("Anna", "two"))
        val w = Forwarder.toWatch(parsed(lines = lines, category = Notification.CATEGORY_MESSAGE), 1)
        assertEquals("Anna", w.title)
        assertEquals("one\ntwo", w.message)
        assertEquals(Gncs.CAT_SOCIAL, w.category) // WhatsApp is "social" for Garmin Connect
    }

    @Test
    fun categoriesFollowGarminConnect() {
        fun cat(pkg: String, category: String? = null, sms: String? = null) =
            Forwarder.category(parsed(pkg = pkg, category = category), sms)
        assertEquals(Gncs.CAT_SOCIAL, cat("com.whatsapp", Notification.CATEGORY_MESSAGE)) // table wins
        assertEquals(Gncs.CAT_SMS, cat("com.google.android.apps.messaging"))
        assertEquals(Gncs.CAT_EMAIL, cat("com.google.android.gm"))
        assertEquals(Gncs.CAT_SCHEDULE, cat("com.google.android.calendar"))
        assertEquals(Gncs.CAT_HEALTH, cat("com.garmin.android.apps.connectmobile"))
        assertEquals(Gncs.CAT_SMS, cat("org.thoughtcrime.securesms", Notification.CATEGORY_MESSAGE)) // Signal
        assertEquals(Gncs.CAT_SOCIAL, cat("org.telegram.messenger", Notification.CATEGORY_SOCIAL))
        assertEquals(Gncs.CAT_SCHEDULE, cat("some.app", Notification.CATEGORY_EVENT))
        assertEquals(Gncs.CAT_OTHER, cat("some.app", Notification.CATEGORY_REMINDER))
        assertEquals(Gncs.CAT_OTHER, cat("some.app"))
        assertEquals(Gncs.CAT_SMS, cat("my.sms.app", sms = "my.sms.app"))
    }

    @Test
    fun callsAndMissedCallsUseGarminIdentifiers() {
        val call = CallInfo(Notification.CallStyle.CALL_TYPE_INCOMING, "Mom", null, null)
        assertEquals(Gncs.APP_INCOMING_CALL, Forwarder.toWatch(parsed(pkg = "com.google.android.dialer", call = call), 1).app)
        val missed = parsed(pkg = "com.google.android.dialer", category = Notification.CATEGORY_MISSED_CALL)
        val w = Forwarder.toWatch(missed, 1)
        assertEquals(Gncs.CAT_MISSED_CALL, w.category)
        assertEquals(Gncs.APP_MISSED_CALL, w.app)
        assertEquals("com.whatsapp", Forwarder.toWatch(parsed(), 1).app)
    }

    @Test
    fun photoBeforeContactPictureAndContactsOnlyForChats() {
        fun pick(photo: String?, contact: String?, chat: Boolean = true, photos: Boolean = true, contacts: Boolean = true) =
            Forwarder.chooseImage(photo, contact, chat, photos, contacts)
        assertEquals("foto" to false, pick("foto", "kontakt"))
        assertEquals("kontakt" to true, pick(null, "kontakt"))
        assertEquals(null, pick(null, "logo", chat = false)) // large icon of a non-chat app is usually a logo
        assertEquals("kontakt" to true, pick("foto", "kontakt", photos = false))
        assertEquals(null, pick(null, "kontakt", contacts = false))
        assertEquals("foto" to false, pick("foto", null, chat = false))
    }

    @Test
    fun conversationIdIsTheShortcutId() {
        assertEquals("chat-42", Forwarder.toWatch(parsed().copy(shortcutId = "chat-42"), 1).conversationId)
        assertEquals("", Forwarder.toWatch(parsed(), 1).conversationId)
    }

    @Test
    fun groupChatShowsSendersAndOnlyTheNewestLines() {
        val lines = (1..7).map { ChatLine(if (it % 2 == 0) "Ben" else "Anna", "m$it") }
        val p = parsed(title = "Ben", conversationTitle = "Family", group = true, lines = lines)
        val w = Forwarder.toWatch(p, 1)
        assertEquals("Family", w.title)
        assertEquals("Anna: m3\nBen: m4\nAnna: m5\nBen: m6\nAnna: m7", w.message)
    }

    @Test
    fun appNameInTitle() {
        val w = Forwarder.toWatch(parsed(conversationTitle = "Family"), 1, true)
        assertEquals("WhatsApp", w.title)
        assertEquals("Family", w.subtitle)
        assertEquals("WhatsApp · Family", w.fullTitle)
        // switched off: only the title
        val off = Forwarder.toWatch(parsed(conversationTitle = "Family"), 1, false)
        assertEquals("Family", off.title)
        assertEquals("", off.subtitle)
        // sender detection in 1:1 chats still compares against the plain title
        val lines = listOf(ChatLine("Anna", "hi"))
        assertEquals("hi", Forwarder.toWatch(parsed(lines = lines), 1, true).message)
        // no "WhatsApp" twice
        assertEquals("WhatsApp", Forwarder.toWatch(parsed(title = ""), 1, true).fullTitle)
        val web = Forwarder.toWatch(parsed(title = "WhatsApp Web active"), 1, true)
        assertEquals("WhatsApp Web active", web.title)
        assertEquals("", web.subtitle)
    }

    @Test
    fun differentTitlesWithTheSameTextAreNoDuplicates() {
        // e.g. two calendar reminders for the same time; the app name alone must not count as the title
        val f = DuplicateFilter()
        fun dup(title: String): Boolean {
            val n = Forwarder.toWatch(parsed(title = title), 1, true)
            return f.isDuplicate("key $title", n.app, n.fullTitle, n.message, 0, 60_000)
        }
        assertFalse(dup("Dentist"))
        assertFalse(dup("Standup"))
        assertTrue(dup("Dentist"))
    }

    @Test
    fun replyCustomButtonsAndDismissInThisOrder() {
        val p = parsed().copy(
            reply = ActionInfo("Reply", null),
            customActions = listOf(ActionInfo("Mark as read", null), ActionInfo("Mute", null)),
        )
        val a = Forwarder.toWatch(p, 1).actions
        assertEquals(
            listOf(Gncs.ACTION_REPLY_MESSAGES, Gncs.ACTION_CUSTOM_1, Gncs.ACTION_CUSTOM_1 + 1, Gncs.ACTION_DISMISS),
            a.map { it.code },
        )
        assertEquals(listOf("Reply", "Mark as read", "Mute", "Dismiss"), a.map { it.label })
        assertEquals(Gncs.ICON_BOTTOM, a.first().icon)
        // without buttons only dismiss remains; an unnamed reply action gets a label
        assertEquals(listOf(Gncs.ACTION_DISMISS), Forwarder.toWatch(parsed(), 1).actions.map { it.code })
        assertEquals("Reply", Forwarder.actions(parsed().copy(reply = ActionInfo("", null))).first().label)
    }

    @Test
    fun emptyTitleFallsBackToAppName() {
        assertEquals("WhatsApp", Forwarder.toWatch(parsed(title = ""), 1).title)
    }

    @Test
    fun contentHashChangesWithText() {
        val a = Forwarder.contentHash(parsed(text = "a"))
        val b = Forwarder.contentHash(parsed(text = "b"))
        assertTrue(a != b)
        assertEquals(a, Forwarder.contentHash(parsed(text = "a")))
    }
}
