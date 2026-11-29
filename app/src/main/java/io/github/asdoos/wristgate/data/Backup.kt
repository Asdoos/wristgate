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

import org.json.JSONArray
import org.json.JSONObject

/**
 * Rules backup as JSON: every setting with its type, except what belongs to this phone and watch
 * pairing. Typed values keep booleans, numbers, strings and string sets apart.
 */
object Backup {
    const val FORMAT = "wristgate-settings"

    /** Backups from before the app was renamed (GarminNotify) stay readable. */
    private const val LEGACY_FORMAT = "garminnotify-rules"
    const val VERSION = 1

    /** Device pairing and this phone's state: not exported, never overwritten by an import. */
    val DEVICE_KEYS = setOf("watch_address", "watch_name", "association_id", "muted_until", "setup_done")

    data class Parsed(val exported: Long, val appVersion: String, val values: Map<String, Any>)

    enum class Problem { NOT_JSON, NOT_A_BACKUP, TOO_NEW, NO_SETTINGS }

    /** Not a usable backup; the UI words [problem] in the user's language. */
    class InvalidBackup(val problem: Problem) : IllegalArgumentException(problem.name)

    fun toJson(all: Map<String, *>, appVersion: String, now: Long): String {
        val settings = JSONObject()
        for ((key, value) in all.toSortedMap()) {
            if (key in DEVICE_KEYS) continue
            val typed = JSONObject()
            when (value) {
                is Boolean -> typed.put("b", value)
                is Int -> typed.put("i", value)
                is Long -> typed.put("l", value)
                is Float -> typed.put("f", value.toDouble())
                is String -> typed.put("s", value)
                is Set<*> -> typed.put("set", JSONArray(value.map { it.toString() }.sorted()))
                else -> continue
            }
            settings.put(key, typed)
        }
        return JSONObject()
            .put("format", FORMAT)
            .put("version", VERSION)
            .put("app", appVersion)
            .put("exported", now)
            .put("settings", settings)
            .toString(2)
    }

    /** Throws [InvalidBackup] if this is not a usable backup. */
    fun fromJson(text: String): Parsed {
        val root = try {
            JSONObject(text)
        } catch (e: Exception) {
            throw InvalidBackup(Problem.NOT_JSON)
        }
        if (root.optString("format") !in setOf(FORMAT, LEGACY_FORMAT)) throw InvalidBackup(Problem.NOT_A_BACKUP)
        if (root.optInt("version", 0) !in 1..VERSION) throw InvalidBackup(Problem.TOO_NEW)
        val settings = root.optJSONObject("settings") ?: throw InvalidBackup(Problem.NO_SETTINGS)
        val values = LinkedHashMap<String, Any>()
        for (key in settings.keys()) {
            if (key in DEVICE_KEYS) continue
            val typed = settings.optJSONObject(key) ?: continue
            values[key] = when {
                typed.has("b") -> typed.getBoolean("b")
                typed.has("i") -> typed.getInt("i")
                typed.has("l") -> typed.getLong("l")
                typed.has("f") -> typed.getDouble("f").toFloat()
                typed.has("s") -> typed.getString("s")
                typed.has("set") -> typed.getJSONArray("set").let { a -> (0 until a.length()).map { a.getString(it) }.toSet() }
                else -> continue
            }
        }
        return Parsed(root.optLong("exported"), root.optString("app"), values)
    }
}
