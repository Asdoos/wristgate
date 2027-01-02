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

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The connection log as text for a bug report, with the versions it depends on at the top.
 * Always in English, like the log itself.
 */
data class LogReport(
    val appVersion: String,
    val android: String,
    val phone: String,
    val watch: String?,
    /** Null if Garmin Connect is not installed. */
    val garminConnect: String?,
    /** Null if Android does not say. */
    val garminConnectAccess: Boolean?,
    /** Newest first, as in [EventLog.link]. */
    val log: List<Pair<Long, String>>,
) {
    fun text(): String = buildString {
        appendLine("Wristgate: $appVersion")
        appendLine("Android: $android")
        appendLine("Phone: $phone")
        appendLine("Watch: ${watch ?: "none chosen"}")
        appendLine("Garmin Connect: ${garminConnect ?: "not installed"}")
        if (garminConnect != null) {
            val access = when (garminConnectAccess) {
                true -> "on"
                false -> "off"
                null -> "unknown"
            }
            appendLine("Garmin Connect's notification access: $access")
        }
        appendLine()
        appendLine("Connection log, oldest first:")
        if (log.isEmpty()) appendLine("(empty)")
        val time = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT)
        log.asReversed().forEach { (at, msg) -> appendLine("${time.format(Date(at))}  $msg") }
    }.trimEnd()
}
