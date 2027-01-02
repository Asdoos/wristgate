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
import io.github.asdoos.wristgate.link.WatchLink

/**
 * A connected watch that does not subscribe gets nothing, and nobody would notice: [show] a warning after a
 * while, once until the watch subscribes again. Not thread-safe; the service uses it on the main thread.
 */
class SubscriptionWarning(
    private val startTimer: () -> Unit,
    private val stopTimer: () -> Unit,
    /** False while a warning would not help or not be seen; asked again each time the timer ends. */
    private val canShow: () -> Boolean,
    private val show: () -> Unit,
    private val hide: () -> Unit,
) {
    private var waiting = false
    private var warned = false
    private var closed = false

    fun onState(s: LinkStatus) {
        if (closed) return
        val ready = s.state == WatchLink.State.READY
        if (ready && !s.subscribed) {
            if (!warned && !waiting) startWait()
            return
        }
        cancelWait()
        if (ready) {
            warned = false
            hide()
        }
    }

    fun onTimer() {
        if (closed || !waiting) return
        waiting = false
        if (canShow()) {
            warned = true
            show()
        } else {
            startWait()
        }
    }

    fun close() {
        if (closed) return
        cancelWait()
        closed = true
        hide()
    }

    private fun startWait() {
        waiting = true
        startTimer()
    }

    private fun cancelWait() {
        if (waiting) stopTimer()
        waiting = false
    }
}
