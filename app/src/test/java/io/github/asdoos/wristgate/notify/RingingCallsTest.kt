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

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RingingCallsTest {
    private val calls = RingingCalls()

    @Test
    fun callIsSentAgainOnlyToANewSession() {
        assertTrue(calls.needsSending("a", 1))
        calls.handedOver("a", 10, 1)
        assertFalse(calls.needsSending("a", 1)) // reposted or subscribed twice
        assertFalse(calls.needsSending("a", 0)) // disconnected: nothing to send to
        assertTrue(calls.needsSending("a", 2))
        assertEquals(10, calls.id("a")) // keeps its id
        calls.handedOver("a", 10, 2)
        assertFalse(calls.needsSending("a", 2))
    }

    @Test
    fun callWithoutConnectionWaitsForTheFirstSession() {
        assertTrue(calls.needsSending("a", 0))
        calls.handedOver("a", 10, 0)
        assertFalse(calls.needsSending("a", 0))
        assertTrue(calls.needsSending("a", 1))
    }

    @Test
    fun endedCallsAreForgotten() {
        calls.handedOver("a", 10, 1)
        assertEquals(10, calls.ended("a"))
        assertNull(calls.ended("a"))
        assertNull(calls.id("a"))
    }

    @Test
    fun callsThatEndedUnnoticedAreReported() {
        calls.handedOver("a", 10, 1)
        calls.handedOver("b", 11, 1)
        assertEquals(mapOf("a" to 10), calls.endAllExcept(setOf("b")))
        assertNull(calls.id("a"))
        assertEquals(11, calls.id("b"))
    }

    @Test
    fun reasonsAreNotedOncePerCall() {
        assertTrue(calls.isNewReason("a", "x"))
        assertFalse(calls.isNewReason("a", "x"))
        assertTrue(calls.isNewReason("a", "y"))
        calls.forgetReason("a")
        assertTrue(calls.isNewReason("a", "y"))
    }
}
