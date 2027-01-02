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
package io.github.asdoos.wristgate.service

import io.github.asdoos.wristgate.LinkStatus
import io.github.asdoos.wristgate.link.WatchLink.State
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SubscriptionWarningTest {

    private var timer = false
    private var timersStarted = 0
    private var allowed = true
    private var shown = 0
    private var visible = false

    private val warning = SubscriptionWarning(
        startTimer = { timer = true; timersStarted++ },
        stopTimer = { timer = false },
        canShow = { allowed },
        show = { shown++; visible = true },
        hide = { visible = false },
    )

    private fun connected() = warning.onState(LinkStatus(State.READY, subscribed = false))
    private fun subscribed() = warning.onState(LinkStatus(State.READY, subscribed = true))
    private fun disconnected() = warning.onState(LinkStatus(State.WAITING))

    private fun timeUp() {
        assertTrue("no timer runs", timer)
        timer = false
        warning.onTimer()
    }

    @Test
    fun warnsWhenTheWatchDoesNotSubscribe() {
        connected()
        assertEquals(0, shown)
        timeUp()
        assertEquals(1, shown)
    }

    @Test
    fun subscribingInTimeStopsTheTimer() {
        connected()
        subscribed()
        assertFalse(timer)
        assertEquals(0, shown)
    }

    @Test
    fun repeatedStatesKeepTheFirstTimer() {
        connected()
        connected()
        assertEquals(1, timersStarted)
    }

    @Test
    fun disconnectingStopsTheTimerAndReconnectingStartsItAgain() {
        connected()
        disconnected()
        assertFalse(timer)
        connected()
        timeUp()
        assertEquals(1, shown)
    }

    @Test
    fun warnsOncePerOutageEvenAcrossReconnects() {
        connected()
        timeUp()
        disconnected()
        connected()
        assertFalse(timer)
        assertEquals(1, shown)
    }

    @Test
    fun subscribingHidesTheWarningAndTheNextOutageWarnsAgain() {
        connected()
        timeUp()
        subscribed()
        assertFalse(visible)
        connected()
        timeUp()
        assertEquals(2, shown)
    }

    @Test
    fun waitsUntilTheWarningCanBeSeen() {
        allowed = false
        connected()
        timeUp()
        assertEquals(0, shown)
        allowed = true
        timeUp()
        assertEquals(1, shown)
    }

    @Test
    fun nothingHappensAfterClosing() {
        connected()
        timeUp()
        warning.close()
        assertFalse(visible)
        connected()
        warning.onTimer()
        assertFalse(timer)
        assertEquals(1, shown)
    }

    @Test
    fun closingStopsTheTimer() {
        connected()
        warning.close()
        assertFalse(timer)
    }
}
