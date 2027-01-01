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
import io.github.asdoos.wristgate.notify.ChatLine
import io.github.asdoos.wristgate.notify.Forwarder
import io.github.asdoos.wristgate.notify.parsed
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class ChatAndPauseTest {

    private val now = LocalDateTime.of(2026, 11, 28, 12, 0)

    private fun decide(rule: AppRule, title: String = "Anna", conversation: String? = null) =
        Rules.decide(parsed(title = title, conversationTitle = conversation), RuleConfig(appRule = { rule }), false, now)

    @Test
    fun chatNameUsesConversationTitleAndDropsCounters() {
        assertEquals("Family", chatName(parsed(title = "Anna", conversationTitle = "Family (3 messages)")))
        assertEquals("Anna", chatName(parsed(title = "Anna")))
        assertEquals("Projekt (alt)", cleanTitle("Projekt (alt)")) // no number → not a counter
        assertEquals("Family", Forwarder.toWatch(parsed(conversationTitle = "Family (12 messages)"), 1).title)
    }

    @Test
    fun onlySelectedChats() {
        val rule = AppRule(enabled = true, chatMode = ChatMode.ONLY, chats = setOf("family"))
        assertEquals(Decision.Send, decide(rule, conversation = "Family"))
        assertEquals("\"Work\" is not selected", (decide(rule, conversation = "Work") as Decision.Drop).reason)
        // senders of non-chat apps (e.g. mail) are matched by title
        assertTrue(decide(rule, title = "Newsletter") is Decision.Drop)
    }

    @Test
    fun allExceptSelectedChats() {
        val rule = AppRule(enabled = true, chatMode = ChatMode.EXCEPT, chats = setOf("Work"))
        assertEquals(Decision.Send, decide(rule, conversation = "Family"))
        assertTrue(decide(rule, conversation = "Work") is Decision.Drop)
        assertEquals(Decision.Send, decide(rule.copy(chatMode = ChatMode.ALL), conversation = "Work"))
    }

    @Test
    fun chatsPauseSeparatelyFromApps() {
        assertTrue(isChat(parsed(lines = listOf(ChatLine("Anna", "hi")))))
        assertTrue(isChat(parsed(category = Notification.CATEGORY_MESSAGE)))
        assertFalse(isChat(parsed(category = Notification.CATEGORY_EMAIL)))
    }

    @Test
    fun pauseHoldsAndFlushesOneSummary() {
        val t = PauseTracker()
        val p = parsed(text = "1")
        val pause = 60_000L
        assertEquals(PauseTracker.Result.SendNow, t.offer("k", p, 0, pause))
        assertEquals(PauseTracker.Result.Held(60_000, 1, isNew = true), t.offer("k", parsed(text = "2"), 10_000, pause))
        assertEquals(PauseTracker.Result.Held(60_000, 2, isNew = false), t.offer("k", parsed(text = "3"), 20_000, pause))
        // other chats are independent
        assertEquals(PauseTracker.Result.SendNow, t.offer("other", p, 20_000, pause))

        val hold = t.flush("k", 60_000)!!
        assertEquals(2, hold.count)
        assertEquals("3", hold.latest.text)
        assertNull(t.flush("k", 60_000))
        // the summary starts a new pause
        assertTrue(t.offer("k", p, 61_000, pause) is PauseTracker.Result.Held)
        // its flush timer never ran (e.g. process restart): an overdue hold must not swallow messages
        assertEquals(PauseTracker.Result.SendNow, t.offer("k", p, 121_000, pause))
        assertNull(t.flush("k", 121_000))
    }

    @Test
    fun pauseOffAlwaysSends() {
        val t = PauseTracker()
        repeat(3) { assertEquals(PauseTracker.Result.SendNow, t.offer("k", parsed(), it * 1000L, 0)) }
    }

    @Test
    fun readOnPhoneCancelsTheSummary() {
        val t = PauseTracker()
        val p = parsed()
        t.offer("k", p, 0, 60_000)
        t.offer("k", p, 1_000, 60_000)
        t.offer("k", p, 2_000, 60_000)
        assertEquals(2, t.cancelForNotification(p.key))
        assertNull(t.flush("k", 60_000))
    }

    @Test
    fun summaryText() {
        val lines = listOf(ChatLine("Anna", "one"), ChatLine("Ben", "two"))
        val chat = parsed(conversationTitle = "Family", group = true, lines = lines)
        val n = Forwarder.summary(chat, 9, 3, appNameInTitle = true)
        assertEquals("WhatsApp", n.title)
        assertEquals("Family", n.subtitle)
        assertEquals("+3 more messages\nAnna: one\nBen: two", n.message)
        assertEquals("+1 more notification\nHello", Forwarder.summary(parsed(category = "email"), 9, 1, false).message)
    }
}
