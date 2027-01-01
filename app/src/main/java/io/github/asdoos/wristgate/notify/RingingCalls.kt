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

/**
 * Remembers which ringing call was handed to which watch session. The watch forgets everything
 * when a session ends, so a call that still rings has to be sent again on the next one, with the
 * same id. Outlives the notification listener, which Android may replace while the phone rings.
 * Session 0 means "watch not connected". Thread-safe.
 */
class RingingCalls {
    private class Entry(val id: Int, val session: Int)

    private val entries = HashMap<String, Entry>()
    private val notes = HashMap<String, String>()

    /** The watch id of the call behind notification [key], if it is known. */
    @Synchronized
    fun id(key: String): Int? = entries[key]?.id

    @Synchronized
    fun handedOver(key: String, id: Int, session: Int) {
        entries[key] = Entry(id, session)
    }

    /** New calls always; known ones only if the watch has started a new session since. */
    @Synchronized
    fun needsSending(key: String, session: Int): Boolean {
        val e = entries[key] ?: return true
        return session != 0 && e.session != session
    }

    /** The call is over (or no longer rings). Returns its watch id. */
    @Synchronized
    fun ended(key: String): Int? = entries.remove(key)?.id

    /** Forgets all calls that are not in [ringing]; returns key → watch id of those. */
    @Synchronized
    fun endAllExcept(ringing: Set<String>): Map<String, Int> {
        val gone = entries.filterKeys { it !in ringing }.mapValues { it.value.id }
        gone.keys.forEach { entries.remove(it) }
        return gone
    }

    /** True if [reason] is new for this call notification, so reposts do not flood the history. */
    @Synchronized
    fun isNewReason(key: String, reason: String): Boolean = notes.put(key, reason) != reason

    @Synchronized
    fun forgetReason(key: String) {
        notes.remove(key)
    }
}
