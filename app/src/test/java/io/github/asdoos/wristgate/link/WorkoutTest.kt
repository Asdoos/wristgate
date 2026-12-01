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
package io.github.asdoos.wristgate.link

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkoutTest {

    private fun status(v: Int) = Gfdi.Pb().uint(1, v.toLong()).build()

    @Test
    fun parsesTheVenu3sAnswer() {
        // recorded from a Venu 3S without an activity: OFF, sent explicitly
        assertEquals(Workout.NONE, Workout.fromStatusResponse(byteArrayOf(0x08, 0x00)))
    }

    @Test
    fun emptyAnswerMeansNoWorkout() {
        assertEquals(Workout.NONE, Workout.fromStatusResponse(ByteArray(0)))
    }

    @Test
    fun stoppedPausedAndRunningAreAllActive() {
        assertEquals(Workout.STOPPED, Workout.fromStatusResponse(status(1)))
        assertEquals(Workout.PAUSED, Workout.fromStatusResponse(status(2)))
        assertEquals(Workout.RUNNING, Workout.fromStatusResponse(status(3)))
        assertTrue(Workout.STOPPED.active && Workout.PAUSED.active && Workout.RUNNING.active)
        assertFalse(Workout.NONE.active)
    }
}
