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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchBatteryTest {

    private fun response(status: Int, level: Int? = null, batteryStatus: Int? = null): ByteArray {
        val pb = Gfdi.Pb().uint(1, status.toLong())
        level?.let { pb.uint(2, it.toLong()) }
        batteryStatus?.let { pb.uint(3, it.toLong()) }
        return pb.build()
    }

    @Test
    fun parsesTheVenu3sAnswer() {
        // recorded from a Venu 3S: status OK, 54 %, NORMAL
        val b = WatchBattery.fromStatusResponse(byteArrayOf(0x08, 0x01, 0x10, 0x36, 0x18, 0x01))!!
        assertEquals(54, b.percent)
        assertFalse(b.charging)
        assertFalse(b.low)
    }

    @Test
    fun chargingIsNeverLow() {
        val b = WatchBattery.fromStatusResponse(response(1, 8, 4))!!
        assertTrue(b.charging)
        assertFalse(b.low)
    }

    @Test
    fun lowByThresholdOrByTheWatch() {
        assertTrue(WatchBattery.fromStatusResponse(response(1, WatchBattery.LOW_PERCENT, 1))!!.low)
        assertFalse(WatchBattery.fromStatusResponse(response(1, WatchBattery.LOW_PERCENT + 1, 1))!!.low)
        assertTrue(WatchBattery.fromStatusResponse(response(1, 40, 2))!!.low) // LOW
        assertTrue(WatchBattery.fromStatusResponse(response(1, 40, 3))!!.low) // CRITICAL
    }

    @Test
    fun noLevelWithoutOkOrValue() {
        assertNull(WatchBattery.fromStatusResponse(response(2, 50))) // NO_REMOTE_DEVICE
        assertNull(WatchBattery.fromStatusResponse(response(1)))
        assertNull(WatchBattery.fromStatusResponse(response(1, 250)))
        assertNull(WatchBattery.fromStatusResponse(ByteArray(0)))
    }
}
