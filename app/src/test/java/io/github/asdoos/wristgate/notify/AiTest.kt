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

import io.github.asdoos.wristgate.gncs.Gncs
import io.github.asdoos.wristgate.rules.AppRule
import io.github.asdoos.wristgate.rules.Decision
import io.github.asdoos.wristgate.rules.RuleConfig
import io.github.asdoos.wristgate.rules.Rules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class AiTest {

    private val now = LocalDateTime.of(2026, 11, 28, 12, 0)
    private val cfg = RuleConfig(appRule = { AppRule(enabled = true) }, blockedSystemCategories = setOf("promotions", "recs"))

    @Test
    fun blockedClassificationIsDropped() {
        val promo = parsed().copy(ai = AiResults(category = "promotions"))
        assertEquals("Android classifies it as promotions", (Rules.decide(promo, cfg, false, now) as Decision.Drop).reason)
        assertEquals(Decision.Send, Rules.decide(parsed().copy(ai = AiResults(category = "news")), cfg, false, now))
        // without classification nothing changes
        assertEquals(Decision.Send, Rules.decide(parsed(), cfg, false, now))
        // a switched-off app still says so first
        val off = cfg.copy(appRule = { AppRule(enabled = false) })
        assertEquals("app is off", (Rules.decide(promo, off, false, now) as Decision.Drop).reason)
    }

    @Test
    fun summaryReplacesTheChatTextOnlyWhenWantedAndAvailable() {
        val lines = listOf(ChatLine("Anna", "one"), ChatLine("Anna", "two"))
        val p = parsed(lines = lines).copy(ai = AiResults(summary = "Anna asks about the meeting"))
        assertEquals("Anna asks about the meeting", Forwarder.toWatch(p, 1, useSummary = true).message)
        assertEquals("one\ntwo", Forwarder.toWatch(p, 1, useSummary = false).message)
        assertEquals("one\ntwo", Forwarder.toWatch(parsed(lines = lines), 1, useSummary = true).message)
    }

    @Test
    fun smartRepliesFillTheFreeCustomSlots() {
        val p = parsed().copy(
            reply = ActionInfo("Reply", null),
            customActions = listOf(ActionInfo("Read", null), ActionInfo("Mute", null), ActionInfo("Archive", null)),
            ai = AiResults(smartReplies = listOf("Yes", "No", "Later", "Maybe")),
        )
        val actions = Forwarder.toWatch(p, 1, smartReplies = true).actions
        // 3 own buttons use CUSTOM_1..3, so only 2 smart replies fit (CUSTOM_4, CUSTOM_5)
        assertEquals(
            listOf(Gncs.ACTION_REPLY_MESSAGES, 1, 2, 3, 4, 5, Gncs.ACTION_DISMISS),
            actions.map { it.code },
        )
        assertEquals(listOf("Yes", "No"), actions.filter { it.code in 4..5 }.map { it.label })
    }

    @Test
    fun smartRepliesNeedAReplyActionAndTheSwitch() {
        val withReplies = parsed().copy(ai = AiResults(smartReplies = listOf("Yes")))
        assertTrue(Forwarder.smartReplyTexts(withReplies, true).isEmpty()) // nothing to send them with
        val canReply = withReplies.copy(reply = ActionInfo("Reply", null))
        assertEquals(listOf("Yes"), Forwarder.smartReplyTexts(canReply, true))
        assertTrue(Forwarder.smartReplyTexts(canReply, false).isEmpty())
        assertEquals(3, Forwarder.smartReplyTexts(canReply.copy(ai = AiResults(smartReplies = List(6) { "r$it" })), true).size)
    }
}
