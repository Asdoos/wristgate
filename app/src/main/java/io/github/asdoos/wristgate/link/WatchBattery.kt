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

/** The watch's battery as it last reported it. */
data class WatchBattery(
    /** 0 to 100. */
    val percent: Int,
    val charging: Boolean = false,
    /** The watch itself calls the level low or critical. */
    val lowByWatch: Boolean = false,
) {
    /** Low by the watch's word or below [LOW_PERCENT]; never while charging. */
    val low: Boolean get() = !charging && (lowByWatch || percent <= LOW_PERCENT)

    companion object {
        const val LOW_PERCENT = 15

        // DeviceStatusService.RemoteDeviceBatteryStatusResponse
        private const val RESPONSE_OK = 1
        private const val ST_LOW = 2
        private const val ST_CRITICAL = 3
        private const val ST_CHARGING = 4

        /**
         * Parses a RemoteDeviceBatteryStatusResponse (status, level, battery status); null if the
         * watch reports no level. The Venu 3S sends no estimate of the hours left (field 4).
         */
        fun fromStatusResponse(b: ByteArray): WatchBattery? {
            val f = Gfdi.pbFields(b)
            if (f.int(1) != RESPONSE_OK) return null
            val level = f.int(2)?.takeIf { it in 0..100 } ?: return null
            val status = f.int(3)
            return WatchBattery(
                percent = level,
                charging = status == ST_CHARGING,
                lowByWatch = status == ST_LOW || status == ST_CRITICAL,
            )
        }
    }
}
