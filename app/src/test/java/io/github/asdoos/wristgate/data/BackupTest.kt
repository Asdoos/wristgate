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

class BackupTest {

    private val prefs: Map<String, Any> = mapOf(
        "watch_address" to "E0:48:24:6B:56:ED",
        "watch_name" to "Venu 3S",
        "association_id" to 15,
        "only_locked" to true,
        "dedupe_minutes" to 5,
        "app.com.whatsapp" to true,
        "app.com.whatsapp.pause" to 2,
        "app.com.whatsapp.chats" to setOf("Family", "Work"),
        "app.com.whatsapp.chat_mode" to "ONLY",
        "schedules" to """[{"id":"n","name":"Night"}]""",
        "some_long" to 1234567890123L,
        "some_float" to 1.5f,
    )

    @Test
    fun roundTripKeepsTypesAndLeavesOutThePairing() {
        val json = Backup.toJson(prefs, "0.5.0", 1_000L)
        assertFalse(json.contains("E0:48:24"))
        val parsed = Backup.fromJson(json)
        assertEquals(1_000L, parsed.exported)
        assertEquals("0.5.0", parsed.appVersion)
        val expected = prefs.filterKeys { it !in Backup.DEVICE_KEYS }
        assertEquals(expected, parsed.values)
        assertTrue(parsed.values["app.com.whatsapp.pause"] is Int)
        assertTrue(parsed.values["some_long"] is Long)
        assertTrue(parsed.values["app.com.whatsapp.chats"] is Set<*>)
    }

    @Test
    fun pairingInAForeignFileIsIgnored() {
        val json = """{"format":"garminnotify-rules","version":1,"settings":{"watch_address":{"s":"AA"},"only_locked":{"b":false}}}"""
        assertEquals(mapOf("only_locked" to false), Backup.fromJson(json).values)
    }

    @Test
    fun rejectsOtherFiles() {
        fun problem(text: String) = (runCatching { Backup.fromJson(text) }.exceptionOrNull() as? Backup.InvalidBackup)?.problem
        assertEquals(Backup.Problem.NOT_JSON, problem("not json"))
        assertEquals(Backup.Problem.NOT_A_BACKUP, problem("""{"format":"other"}"""))
        assertEquals(Backup.Problem.TOO_NEW, problem("""{"format":"wristgate-settings","version":99}"""))
        assertEquals(Backup.Problem.NO_SETTINGS, problem("""{"format":"wristgate-settings","version":1}"""))
    }
}
