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
package io.github.asdoos.wristgate.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class LogReportTest {

    private val report = LogReport(
        appVersion = "0.8.2", android = "17 (API 37)", phone = "Google Pixel 9", watch = "Venu 3S",
        garminConnect = "5.31", garminConnectAccess = false, log = emptyList(),
    )

    @Test
    fun detailsComeFirstThenTheLogOldestFirst() {
        fun at(t: Long) = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).format(Date(t))
        assertEquals(
            """
            Wristgate: 0.8.2
            Android: 17 (API 37)
            Phone: Google Pixel 9
            Watch: Venu 3S
            Garmin Connect: 5.31
            Garmin Connect's notification access: off

            Connection log, oldest first:
            ${at(1_000)}  Connecting to Venu 3S
            ${at(5_000)}  Bluetooth connected
            """.trimIndent(),
            report.copy(log = listOf(5_000L to "Bluetooth connected", 1_000L to "Connecting to Venu 3S")).text(),
        )
    }

    @Test
    fun theWholeLogIsIncluded() {
        val text = report.copy(log = List(300) { it.toLong() to "message $it." }).text()
        repeat(300) { assertTrue(text.contains("message $it.")) }
    }

    @Test
    fun missingDetailsAreNamed() {
        val text = report.copy(watch = null, garminConnect = null, garminConnectAccess = null).text()
        assertTrue(text.contains("Watch: none chosen"))
        assertTrue(text.contains("Garmin Connect: not installed"))
        assertFalse(text.contains("notification access"))
        assertTrue(text.endsWith("(empty)"))
    }

    @Test
    fun unreadableAccessIsUnknown() {
        assertTrue(report.copy(garminConnectAccess = null).text().contains("notification access: unknown"))
    }
}
