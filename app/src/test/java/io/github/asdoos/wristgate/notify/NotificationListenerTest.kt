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

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import android.service.notification.StatusBarNotification
import io.github.asdoos.wristgate.Hub
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Proxy

/** Runs the real listener on Android's stubs; only reading the phone's notifications is replaced. */
class NotificationListenerTest {

    @Suppress("DEPRECATION")
    private class Posted(private val k: String) :
        StatusBarNotification("app", "app", 1, null, 0, 0, 0, null, null, 0L) {
        override fun getKey() = k
        override fun getPackageName() = "app"
    }

    /** Settings with only default values. */
    private class App : Application() {
        private val prefs = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(SharedPreferences::class.java)) { _, _, args ->
            args?.getOrNull(1)
        } as SharedPreferences

        override fun getApplicationContext(): Context = this
        override fun getSharedPreferences(name: String?, mode: Int) = prefs
    }

    private val app = App()
    private val listener = NotificationListener()

    /** What is on the phone: key → text. */
    private val phone = mutableMapOf<String, String>()

    init {
        Hub.init(app)
        listener.repeatsOnPhone = { keys ->
            keys.filter { it in phone }.map { k -> parsed(text = phone.getValue(k)).copy(key = k).let { it to Forwarder.toWatch(it, 0) } }
        }
    }

    private fun isDuplicate(key: String): Boolean {
        val n = Forwarder.toWatch(parsed(text = phone.getValue(key)), 0)
        return listener.duplicates.isDuplicate(key, n.app, n.fullTitle, n.message, System.currentTimeMillis(), 300_000)
    }

    /** Posts [key] as the listener's send does; true if it went to the watch as [id]. */
    private fun post(key: String, text: String, id: Int): Boolean {
        phone[key] = text
        if (isDuplicate(key)) return false
        val n = Forwarder.toWatch(parsed(text = text).copy(key = key), id)
        listener.ids[key] = id
        listener.duplicates.sent(key, n.app, n.fullTitle, n.message)
        Hub.post(app, n)
        return true
    }

    private fun remove(key: String) {
        phone.remove(key)
        listener.onNotificationRemoved(Posted(key))
    }

    @Test
    fun removalReachesTheDuplicateFilter() {
        assertTrue(post("a", "x", 1))
        remove("a")
        assertTrue(post("b", "x", 2))
    }

    @Test
    fun skippedRepeatTakesOverTheWatchId() {
        assertTrue(post("a", "x", 1))
        assertFalse(post("b", "x", 2))
        assertFalse(post("c", "x", 3))
        remove("a")
        assertEquals(mapOf("c" to 1), listener.ids.toMap()) // the newest
        assertFalse(post("d", "x", 4))
        remove("c")
        assertEquals(mapOf("d" to 1), listener.ids.toMap())
        remove("d")
        assertEquals(mapOf("b" to 1), listener.ids.toMap())
        remove("b")
        assertTrue(listener.ids.isEmpty())
        assertTrue(post("e", "x", 5))
    }

    @Test
    fun removingTheSkippedRepeatChangesNothing() {
        assertTrue(post("a", "x", 1))
        assertFalse(post("b", "x", 2))
        remove("b")
        assertEquals(mapOf("a" to 1), listener.ids.toMap())
        remove("a")
        assertTrue(listener.ids.isEmpty())
    }

    @Test
    fun takingOverPassesTheOwnEntryOn() {
        assertTrue(post("a", "x", 1))
        assertFalse(post("b", "x", 2))
        assertTrue(post("c", "y", 3))
        assertFalse(post("a", "y", 4)) // updated to what c shows; the watch still has x
        remove("c")
        assertEquals(mapOf("a" to 3, "b" to 1), listener.ids.toMap())
    }

    @Test
    fun removalNeverBringsBackOlderContent() {
        assertTrue(post("a", "x", 1))
        assertFalse(post("b", "x", 2))
        assertTrue(post("a", "y", 3))
        assertFalse(post("c", "y", 4))
        assertFalse(post("d", "x", 5)) // newest repeat, but the watch shows y
        listener.onPosted = { throw AssertionError("alerts again: ${it.key}") }
        remove("a")
        assertEquals(mapOf("c" to 3), listener.ids.toMap())
    }

    @Test
    fun contentTheWatchLostIsNoDuplicate() {
        assertTrue(post("a", "x", 1))
        assertFalse(post("b", "x", 2))
        remove("a")
        listener.notOnWatch("b", 99, emptyList()) // outdated answer
        assertEquals(1, listener.ids["b"])
        listener.notOnWatch("b", 1, emptyList())
        assertNull(listener.ids["b"])
        assertTrue(post("c", "x", 3))
    }

    @Test
    fun postBeforeTheWatchTurnsOutEmptyIsNotLost() {
        val again = mutableListOf<String>()
        listener.onPosted = { again += it.key }
        assertTrue(post("a", "x", 1))
        assertFalse(post("old", "x", 2))
        assertFalse(post("b", "x", 3))
        remove("a")
        assertFalse(post("c", "x", 4)) // the link has not answered yet
        listener.notOnWatch("b", 1, listOf("old"))
        assertEquals(listOf("c"), again)
        assertTrue(post("c", "x", 5))
    }

    @Test
    fun missingIdIsReported() {
        var missing = 0
        Hub.replace(Forwarder.toWatch(parsed(), 123_456)) { missing++ }
        assertEquals(1, missing)
        Hub.post(app, Forwarder.toWatch(parsed(), 123_456))
        Hub.replace(Forwarder.toWatch(parsed(), 123_456)) { missing++ }
        assertEquals(1, missing)
    }
}
