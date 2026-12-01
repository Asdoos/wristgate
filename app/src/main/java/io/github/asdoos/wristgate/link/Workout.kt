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

import io.github.asdoos.wristgate.link.Gfdi.int

/** Whether the watch is recording an activity, as its GetCurrentActivityStatusResponse says. */
enum class Workout {
    NONE,

    /** Timer stopped, not saved or discarded yet. */
    STOPPED,
    PAUSED,
    RUNNING;

    /** Running, paused or stopped but not yet saved: the person is still in their workout. */
    val active: Boolean get() = this != NONE

    companion object {
        /** An empty response means OFF (the field's default). */
        fun fromStatusResponse(b: ByteArray): Workout = when (Gfdi.pbFields(b).int(1)) {
            1 -> STOPPED
            2 -> PAUSED
            3 -> RUNNING
            else -> NONE
        }
    }
}
