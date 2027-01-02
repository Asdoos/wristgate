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
import io.github.asdoos.wristgate.notify.CallInfo
import io.github.asdoos.wristgate.notify.parsed
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class RulesTest {

    // Saturday 28.11.2026
    private val saturdayNoon = LocalDateTime.of(2026, 11, 28, 12, 0)
    private val on = AppRule(enabled = true)

    private fun cfg(
        rule: AppRule = on,
        onlyWhenLocked: Boolean = true,
        schedules: List<Schedule> = emptyList(),
        calls: Boolean = true,
    ) = RuleConfig(forwardCalls = calls, onlyWhenLocked = onlyWhenLocked, schedules = schedules, appRule = { rule })

    private fun reason(d: Decision) = (d as Decision.Drop).reason

    private val night = Schedule("n", "Night", true, Schedule.ALL_DAYS, 22 * 60, 7 * 60, allowCalls = false)
    private val incoming = CallInfo(Notification.CallStyle.CALL_TYPE_INCOMING, "Mom", null, null)

    @Test
    fun appSwitch() {
        assertEquals(Decision.Send, Rules.decide(parsed(), cfg(), false, saturdayNoon))
        assertEquals("app is off", reason(Rules.decide(parsed(), cfg(AppRule(false)), false, saturdayNoon)))
    }

    @Test
    fun ongoingSummariesAndEmptyAreIgnored() {
        assertEquals(Decision.Ignore, Rules.decide(parsed(ongoing = true), cfg(), false, saturdayNoon))
        assertEquals(Decision.Ignore, Rules.decide(parsed(summary = true), cfg(), false, saturdayNoon))
        assertEquals(Decision.Ignore, Rules.decide(parsed(title = "", text = ""), cfg(), false, saturdayNoon))
    }

    @Test
    fun mutedChannel() {
        val rule = on.copy(mutedChannels = setOf("promo"))
        assertEquals(Decision.Send, Rules.decide(parsed(channel = "msg"), cfg(rule), false, saturdayNoon))
        assertTrue(reason(Rules.decide(parsed(channel = "promo"), cfg(rule), false, saturdayNoon)).startsWith("channel"))
    }

    @Test
    fun onlyWhenLockedWithPerAppException() {
        assertEquals("phone in use", reason(Rules.decide(parsed(), cfg(), true, saturdayNoon)))
        assertEquals(Decision.Send, Rules.decide(parsed(), cfg(onlyWhenLocked = false), true, saturdayNoon))
        assertEquals(Decision.Send, Rules.decide(parsed(), cfg(on.copy(sendWhenUnlocked = true)), true, saturdayNoon))
    }

    @Test
    fun quietHoursWithAppBypass() {
        val late = saturdayNoon.withHour(23)
        assertEquals("quiet time \"Night\"", reason(Rules.decide(parsed(), cfg(schedules = listOf(night)), false, late)))
        assertEquals(Decision.Send, Rules.decide(parsed(), cfg(schedules = listOf(night)), false, saturdayNoon))
        assertEquals(
            Decision.Send,
            Rules.decide(parsed(), cfg(on.copy(bypassQuiet = true), schedules = listOf(night)), false, late),
        )
    }

    @Test
    fun callsIgnoreLockButFollowQuietHoursAndTheirSwitch() {
        val p = parsed(pkg = "com.google.android.dialer", ongoing = true, call = incoming)
        val off = AppRule(enabled = false)
        assertEquals(Decision.Send, Rules.decide(p, cfg(off), true, saturdayNoon))
        assertTrue(Rules.decide(p, cfg(off, calls = false), false, saturdayNoon) is Decision.Drop)
        val late = saturdayNoon.withHour(2)
        assertTrue(Rules.decide(p, cfg(off, schedules = listOf(night)), false, late) is Decision.Drop)
        assertEquals(Decision.Send, Rules.decide(p, cfg(off, schedules = listOf(night.copy(allowCalls = true))), false, late))
    }

    @Test
    fun endedCallsAreRemoved() {
        val ongoingCall = CallInfo(Notification.CallStyle.CALL_TYPE_ONGOING, "Mom", null, null)
        assertEquals(Decision.RemoveCall, Rules.decide(parsed(call = ongoingCall, ongoing = true), cfg(), false, saturdayNoon))
        // what the Pixel phone app posts right after a call was rejected on the watch
        val ending = parsed(pkg = "com.google.android.dialer", category = Notification.CATEGORY_CALL, ongoing = true)
        assertEquals(Decision.RemoveCall, Rules.decide(ending, cfg(), false, saturdayNoon))
    }

    @Test
    fun scheduleAcrossMidnightBelongsToTheStartDay() {
        // Fridays only, 22:00–07:00
        val fri = Schedule("f", "Fr", true, 1 shl 4, 22 * 60, 7 * 60, false)
        val friday = LocalDateTime.of(2026, 11, 27, 0, 0)
        assertFalse(fri.isActive(friday.withHour(21)))
        assertTrue(fri.isActive(friday.withHour(23)))
        assertTrue(fri.isActive(friday.plusDays(1).withHour(6).withMinute(59))) // Saturday morning
        assertFalse(fri.isActive(friday.plusDays(1).withHour(7)))
        assertFalse(fri.isActive(friday.withHour(3))) // Friday morning belongs to Thursday
    }

    @Test
    fun scheduleWithinADayAndDisabled() {
        val lunch = Schedule("l", "Mittag", true, Schedule.WORKDAYS, 12 * 60, 13 * 60, false)
        val monday = LocalDateTime.of(2026, 11, 30, 12, 30)
        assertTrue(lunch.isActive(monday))
        assertFalse(lunch.isActive(monday.withHour(13)))
        assertFalse(lunch.isActive(monday.minusDays(2))) // Saturday
        assertFalse(lunch.copy(enabled = false).isActive(monday))
        assertTrue(lunch.copy(startMin = 0, endMin = 0).isActive(monday.withHour(18))) // whole day
    }

    @Test
    fun duplicateFilterWindow() {
        val f = DuplicateFilter()
        assertFalse(f.isDuplicate("k1", "a", "t", "m", 0, 60_000))
        assertTrue(f.isDuplicate("k1", "a", "t", "m", 30_000, 60_000))
        assertFalse(f.isDuplicate("k1", "a", "t", "other", 30_000, 60_000))
        assertFalse(f.isDuplicate("k1", "a", "t", "m", 200_000, 60_000)) // expired
    }

    @Test
    fun removedNotificationIsNoDuplicate() {
        val f = DuplicateFilter()
        // an app replaces its notification with an identical one, e.g. a second calendar reminder
        assertFalse(f.isDuplicate("k1", "a", "t", "m", 0, 60_000))
        f.forget("k1")
        assertFalse(f.isDuplicate("k1", "a", "t", "m", 1_000, 60_000))
        // a repeat that was skipped goes away: the first one is still on the watch
        assertTrue(f.isDuplicate("k2", "a", "t", "m", 2_000, 60_000))
        f.forget("k2")
        assertTrue(f.isDuplicate("k3", "a", "t", "m", 3_000, 60_000))
    }

    @Test
    fun skippedRepeatsAreKnownWhenTheShownOneGoes() {
        val f = DuplicateFilter()
        assertFalse(f.isDuplicate("k1", "a", "t", "m", 0, 60_000))
        f.sent("k1", "a", "t", "m")
        assertTrue(f.isDuplicate("k2", "a", "t", "m", 1_000, 60_000))
        assertTrue(f.isDuplicate("k3", "a", "t", "m", 2_000, 60_000))
        assertTrue(f.isDuplicate("k4", "a", "t", "m", 3_000, 60_000))
        assertFalse(f.isDuplicate("k3", "a", "t", "new", 4_000, 60_000)) // no repeat any more
        // still known long after the window
        assertFalse(f.isDuplicate("k5", "a", "t", "other", 500_000, 60_000))
        assertEquals(listOf("k4", "k2"), f.forget("k1").keys)
        assertEquals(emptyList<String>(), f.forget("k1").keys)
    }

    @Test
    fun onlyRepeatsOfWhatTheWatchShowsTakeOver() {
        val f = DuplicateFilter()
        assertFalse(f.isDuplicate("k1", "a", "t", "x", 0, 60_000))
        f.sent("k1", "a", "t", "x")
        assertTrue(f.isDuplicate("k2", "a", "t", "x", 1_000, 60_000))
        assertFalse(f.isDuplicate("k1", "a", "t", "y", 2_000, 60_000)) // changed
        f.sent("k1", "a", "t", "y")
        assertTrue(f.isDuplicate("k3", "a", "t", "y", 3_000, 60_000))
        assertTrue(f.isDuplicate("k4", "a", "t", "x", 4_000, 60_000)) // newest, but no longer shown
        assertEquals(listOf("k3"), f.forget("k1").keys)
    }

    @Test
    fun takeoverLeavesANewerEntryAlone() {
        val f = DuplicateFilter()
        assertFalse(f.isDuplicate("k1", "a", "t", "m", 0, 60_000))
        f.sent("k1", "a", "t", "m")
        assertTrue(f.isDuplicate("k2", "a", "t", "m", 1_000, 60_000))
        assertFalse(f.isDuplicate("k3", "a", "t", "m", 62_000, 60_000)) // expired: sent as well
        f.sent("k3", "a", "t", "m")
        val repeats = f.forget("k1")
        assertEquals(listOf("k2"), repeats.keys)
        f.takeOver("k2", repeats.content, emptyList(), 63_000)
        f.forget("k2")
        assertTrue(f.isDuplicate("k4", "a", "t", "m", 64_000, 60_000)) // k3 is still on the watch
    }

    @Test
    fun removedOrSentRepeatCannotTakeOver() {
        val f = DuplicateFilter()
        assertFalse(f.isDuplicate("k1", "a", "t", "m", 0, 60_000))
        f.sent("k1", "a", "t", "m")
        assertTrue(f.isDuplicate("k2", "a", "t", "m", 1_000, 60_000))
        assertTrue(f.isDuplicate("k3", "a", "t", "m", 1_000, 60_000))
        f.forget("k2")
        f.sent("k3", "a", "t", "new") // with the filter switched off in between
        assertEquals(emptyList<String>(), f.forget("k1").keys)
    }

    @Test
    fun repeatTakesOverOnlyIfItsContentIsAllowed() {
        fun may(p: io.github.asdoos.wristgate.notify.ParsedNotification, c: RuleConfig) = Rules.mayTakeOver(p, c, saturdayNoon)
        // what only avoids alerts does not matter
        val quiet = cfg().copy(
            mutedUntil = "15:35", onlyWhenLocked = true, workoutFilter = true,
            schedules = listOf(Schedule("q", "q", true, Schedule.ALL_DAYS, 0, 0, false)),
        )
        assertTrue(may(parsed(), quiet))
        assertFalse(may(parsed(), cfg(AppRule(enabled = false))))
        assertFalse(may(parsed(), cfg(on.copy(mutedChannels = setOf("msg")))))
        val promotion = parsed().let { it.copy(ai = it.ai.copy(category = "promotions")) }
        assertTrue(may(promotion, cfg()))
        assertFalse(may(promotion, cfg().copy(blockedSystemCategories = setOf("promotions"))))
    }

    @Test
    fun mutedWatchKeepsEverythingIncludingCalls() {
        val muted = cfg().copy(mutedUntil = "15:35")
        assertEquals("watch muted until 15:35", reason(Rules.decide(parsed(), muted, false, saturdayNoon)))
        assertEquals("watch muted until 15:35", reason(Rules.decide(parsed(call = incoming), muted, false, saturdayNoon)))
        // a switched-off app still says so first
        assertEquals("app is off", reason(Rules.decide(parsed(), muted.copy(appRule = { AppRule(false) }), false, saturdayNoon)))
        assertEquals(Decision.Send, Rules.decide(parsed(), cfg(), false, saturdayNoon))
    }

    @Test
    fun workoutLetsOnlySelectedAppsThrough() {
        val filter = cfg().copy(workoutFilter = true)
        assertEquals(Rules.WORKOUT, reason(Rules.decide(parsed(), filter, false, saturdayNoon, inWorkout = true)))
        assertEquals(Decision.Send, Rules.decide(parsed(), filter, false, saturdayNoon, inWorkout = false))
        val selected = filter.copy(appRule = { on.copy(bypassWorkout = true) })
        assertEquals(Decision.Send, Rules.decide(parsed(), selected, false, saturdayNoon, inWorkout = true))
        // without the setting a workout changes nothing
        assertEquals(Decision.Send, Rules.decide(parsed(), cfg(), false, saturdayNoon, inWorkout = true))
        // the other rules still come first
        assertEquals("app is off", reason(Rules.decide(parsed(), filter.copy(appRule = { AppRule(false) }), false, saturdayNoon, inWorkout = true)))
    }

    @Test
    fun callsDuringWorkoutFollowTheirOwnSwitch() {
        val p = parsed(pkg = "com.google.android.dialer", ongoing = true, call = incoming)
        val filter = cfg(AppRule(enabled = false)).copy(workoutFilter = true)
        assertEquals(Decision.Send, Rules.decide(p, filter, false, saturdayNoon, inWorkout = true))
        val noCalls = filter.copy(workoutAllowsCalls = false)
        assertEquals(Rules.WORKOUT_CALLS, reason(Rules.decide(p, noCalls, false, saturdayNoon, inWorkout = true)))
        assertEquals(Decision.Send, Rules.decide(p, noCalls, false, saturdayNoon, inWorkout = false))
    }
}
