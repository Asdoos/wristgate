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

import android.service.notification.StatusBarNotification
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Runs the real listener on Android's stubs, so only what needs no system service. */
class NotificationListenerTest {

    @Suppress("DEPRECATION")
    private class Posted(private val k: String) :
        StatusBarNotification("app", "app", 1, null, 0, 0, 0, null, null, 0L) {
        override fun getKey() = k
        override fun getPackageName() = "app"
    }

    private val listener = NotificationListener()
    private val handedOver = mutableListOf<Pair<Int, List<String>>>()

    init {
        listener.onRepeatsLeft = { id, repeats -> handedOver.add(id to repeats) }
    }

    private fun isDuplicate(key: String) = listener.duplicates.isDuplicate(key, "app", "t", "m", 0, 60_000)

    @Test
    fun removalReachesTheDuplicateFilter() {
        assertFalse(isDuplicate("a"))
        listener.ids["a"] = 7
        listener.onNotificationRemoved(Posted("a"))
        assertFalse(isDuplicate("b"))
        assertTrue(handedOver.isEmpty())
    }

    @Test
    fun skippedRepeatTakesOverTheWatchId() {
        assertFalse(isDuplicate("a"))
        listener.ids["a"] = 7
        assertTrue(isDuplicate("b"))
        listener.onNotificationRemoved(Posted("a"))
        assertEquals(listOf(7 to listOf("b")), handedOver)
    }

    @Test
    fun removingTheSkippedRepeatChangesNothing() {
        assertFalse(isDuplicate("a"))
        listener.ids["a"] = 7
        assertTrue(isDuplicate("b"))
        listener.onNotificationRemoved(Posted("b"))
        assertEquals(7, listener.ids["a"])
        listener.onNotificationRemoved(Posted("a"))
        assertTrue(handedOver.isEmpty())
    }
}
