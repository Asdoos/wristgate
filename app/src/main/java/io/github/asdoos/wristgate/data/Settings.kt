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

import android.content.Context
import android.content.SharedPreferences
import io.github.asdoos.wristgate.rules.AppRule
import io.github.asdoos.wristgate.rules.ChatMode
import io.github.asdoos.wristgate.rules.RuleConfig
import io.github.asdoos.wristgate.rules.Schedule
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/** An app in the list: it posted something, or was chosen in the setup ([count] 0, [lastSeen] 0). */
data class SeenApp(val pkg: String, val label: String, val lastSeen: Long, val count: Int)

/** Persistent settings (SharedPreferences). Thread-safe. */
class Settings(context: Context) {
    private val p = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    private val _apps = MutableStateFlow(loadSeen())
    val apps: StateFlow<List<SeenApp>> = _apps.asStateFlow()

    private val _schedules = MutableStateFlow(loadSchedules())
    val schedules: StateFlow<List<Schedule>> = _schedules.asStateFlow()

    private val _version = MutableStateFlow(0)

    /** Bumped on every settings change, so the UI can recompose. */
    val version: StateFlow<Int> = _version.asStateFlow()

    // ---- watch --------------------------------------------------------------------------------

    var watchAddress: String?
        get() = p.getString(KEY_WATCH_ADDRESS, null)
        set(v) = edit { putString(KEY_WATCH_ADDRESS, v) }

    var watchName: String?
        get() = p.getString(KEY_WATCH_NAME, null)
        set(v) = edit { putString(KEY_WATCH_NAME, v) }

    var associationId: Int
        get() = p.getInt(KEY_ASSOCIATION_ID, -1)
        set(v) = edit { putInt(KEY_ASSOCIATION_ID, v) }

    /** The first-start setup was finished (or skipped because everything was in place). */
    var setupDone: Boolean
        get() = p.getBoolean(KEY_SETUP_DONE, false)
        set(v) = edit { putBoolean(KEY_SETUP_DONE, v) }

    /** The watch stays quiet until this time (epoch ms); 0 = not muted. */
    var mutedUntil: Long
        get() = p.getLong(KEY_MUTED_UNTIL, 0L)
        set(v) = edit { putLong(KEY_MUTED_UNTIL, v) }

    fun isMuted(now: Long = System.currentTimeMillis()) = now < mutedUntil

    // ---- global rules ---------------------------------------------------------------------------

    /** Forward incoming calls (independent of the dialer's app switch). */
    var forwardCalls: Boolean
        get() = p.getBoolean(KEY_FORWARD_CALLS, true)
        set(v) = edit { putBoolean(KEY_FORWARD_CALLS, v) }

    /** Whether apps nobody has switched yet are forwarded. */
    var newAppsEnabled: Boolean
        get() = p.getBoolean(KEY_NEW_APPS_ENABLED, false)
        set(v) = edit { putBoolean(KEY_NEW_APPS_ENABLED, v) }

    /** Only forward while the phone is not in use (screen off or lock screen showing). */
    var onlyWhenLocked: Boolean
        get() = p.getBoolean(KEY_ONLY_LOCKED, true)
        set(v) = edit { putBoolean(KEY_ONLY_LOCKED, v) }

    /** During a workout on the watch only apps that are let through get there. */
    var workoutFilter: Boolean
        get() = p.getBoolean(KEY_WORKOUT_FILTER, false)
        set(v) = edit { putBoolean(KEY_WORKOUT_FILTER, v) }

    /** Calls still ring on the watch during a workout. */
    var workoutAllowsCalls: Boolean
        get() = p.getBoolean(KEY_WORKOUT_CALLS, true)
        set(v) = edit { putBoolean(KEY_WORKOUT_CALLS, v) }

    var dedupe: Boolean
        get() = p.getBoolean(KEY_DEDUPE, true)
        set(v) = edit { putBoolean(KEY_DEDUPE, v) }

    var dedupeMinutes: Int
        get() = p.getInt(KEY_DEDUPE_MINUTES, 5)
        set(v) = edit { putInt(KEY_DEDUPE_MINUTES, v.coerceIn(1, 120)) }

    /** Photos from messages and big pictures go to the watch. */
    var sendPhotos: Boolean
        get() = p.getBoolean(KEY_SEND_PHOTOS, true)
        set(v) = edit { putBoolean(KEY_SEND_PHOTOS, v) }

    /** The sender's picture goes along with chat messages that have no photo. */
    var sendContactPictures: Boolean
        get() = p.getBoolean(KEY_SEND_CONTACT_PICTURES, true)
        set(v) = edit { putBoolean(KEY_SEND_CONTACT_PICTURES, v) }

    /** Android's classifications that never go to the watch. */
    var aiBlockedCategories: Set<String>
        get() = p.getStringSet(KEY_AI_BLOCKED, null)?.toSet() ?: setOf("promotions", "recs")
        set(v) = edit { putStringSet(KEY_AI_BLOCKED, v) }

    /** Show Android's summary instead of the chat lines once it is available. */
    var aiSummaries: Boolean
        get() = p.getBoolean(KEY_AI_SUMMARIES, true)
        set(v) = edit { putBoolean(KEY_AI_SUMMARIES, v) }

    /** Android's smart replies as extra buttons on the watch. */
    var aiSmartReplies: Boolean
        get() = p.getBoolean(KEY_AI_SMART_REPLIES, true)
        set(v) = edit { putBoolean(KEY_AI_SMART_REPLIES, v) }

    var appNameInTitle: Boolean
        get() = p.getBoolean(KEY_APP_NAME_TITLE, true)
        set(v) = edit { putBoolean(KEY_APP_NAME_TITLE, v) }

    // ---- per app ----------------------------------------------------------------------------------

    fun isAppEnabled(pkg: String): Boolean = p.getBoolean(KEY_APP_PREFIX + pkg, newAppsEnabled)

    fun setAppEnabled(pkg: String, enabled: Boolean) = edit { putBoolean(KEY_APP_PREFIX + pkg, enabled) }

    /** Whether the user has switched this app on or off at least once. */
    fun hasAppDecision(pkg: String): Boolean = p.contains(KEY_APP_PREFIX + pkg)

    /**
     * Apps that showed up recently and nobody has decided about yet (only while new apps start
     * switched off), newest first.
     */
    fun newApps(now: Long = System.currentTimeMillis()): List<SeenApp> =
        if (newAppsEnabled) emptyList()
        else _apps.value.filter { now - it.lastSeen < NEW_APP_MS && !hasAppDecision(it.pkg) }
            .sortedByDescending { it.lastSeen }
            .take(MAX_NEW_APPS)

    /** Seen apps that come through during quiet hours. */
    fun appsBypassingQuiet(): List<SeenApp> = _apps.value.filter { appRule(it.pkg).bypassQuiet }.sortedBy { it.label.lowercase() }

    /** Seen apps that come through during a workout. */
    fun appsBypassingWorkout(): List<SeenApp> = _apps.value.filter { appRule(it.pkg).bypassWorkout }.sortedBy { it.label.lowercase() }

    fun appRule(pkg: String) = AppRule(
        enabled = isAppEnabled(pkg),
        mutedChannels = mutedChannels(pkg),
        sendWhenUnlocked = p.getBoolean(KEY_APP_PREFIX + pkg + SUFFIX_UNLOCKED, false),
        bypassQuiet = p.getBoolean(KEY_APP_PREFIX + pkg + SUFFIX_QUIET, false),
        bypassWorkout = p.getBoolean(KEY_APP_PREFIX + pkg + SUFFIX_WORKOUT, false),
        pauseMinutes = p.getInt(KEY_APP_PREFIX + pkg + SUFFIX_PAUSE, 0),
        chatMode = try {
            ChatMode.valueOf(p.getString(KEY_APP_PREFIX + pkg + SUFFIX_CHAT_MODE, null) ?: "ALL")
        } catch (e: IllegalArgumentException) {
            ChatMode.ALL
        },
        chats = p.getStringSet(KEY_APP_PREFIX + pkg + SUFFIX_CHATS, null)?.toSet().orEmpty(),
    )

    fun setPauseMinutes(pkg: String, minutes: Int) = edit { putInt(KEY_APP_PREFIX + pkg + SUFFIX_PAUSE, minutes) }

    fun setChatMode(pkg: String, mode: ChatMode) = edit { putString(KEY_APP_PREFIX + pkg + SUFFIX_CHAT_MODE, mode.name) }

    @Synchronized
    fun setChatSelected(pkg: String, name: String, selected: Boolean) {
        val chats = appRule(pkg).chats.filterNot { it.equals(name, ignoreCase = true) }.toMutableSet()
        if (selected) chats += name
        edit { putStringSet(KEY_APP_PREFIX + pkg + SUFFIX_CHATS, chats) }
    }

    /** Chat and sender names this app has shown, newest first. */
    fun seenChats(pkg: String): List<String> = try {
        val arr = JSONArray(p.getString(KEY_APP_PREFIX + pkg + SUFFIX_SEEN_CHATS, "[]"))
        (0 until arr.length()).map { arr.getJSONObject(it) }
            .sortedByDescending { it.optLong("last") }
            .map { it.getString("name") }
    } catch (e: Exception) {
        emptyList()
    }

    /** Remembers a chat or sender name for the selection list (not bumping [version]). */
    @Synchronized
    fun noteChat(pkg: String, name: String, now: Long = System.currentTimeMillis()) {
        if (name.isBlank()) return
        val key = KEY_APP_PREFIX + pkg + SUFFIX_SEEN_CHATS
        val arr = try {
            JSONArray(p.getString(key, "[]"))
        } catch (e: Exception) {
            JSONArray()
        }
        val entries = (0 until arr.length()).map { arr.getJSONObject(it) }
            .filterNot { it.getString("name").equals(name, ignoreCase = true) }
            .toMutableList()
        entries += JSONObject().put("name", name).put("last", now)
        val kept = entries.sortedByDescending { it.optLong("last") }.take(MAX_SEEN_CHATS)
        p.edit().putString(key, JSONArray(kept).toString()).apply()
    }

    fun mutedChannels(pkg: String): Set<String> =
        p.getStringSet(KEY_APP_PREFIX + pkg + SUFFIX_CHANNELS_OFF, null)?.toSet().orEmpty()

    @Synchronized
    fun setChannelEnabled(pkg: String, channelId: String, enabled: Boolean) {
        val muted = mutedChannels(pkg).toMutableSet()
        if (enabled) muted -= channelId else muted += channelId
        edit { putStringSet(KEY_APP_PREFIX + pkg + SUFFIX_CHANNELS_OFF, muted) }
    }

    fun setSendWhenUnlocked(pkg: String, v: Boolean) = edit { putBoolean(KEY_APP_PREFIX + pkg + SUFFIX_UNLOCKED, v) }

    fun setBypassQuiet(pkg: String, v: Boolean) = edit { putBoolean(KEY_APP_PREFIX + pkg + SUFFIX_QUIET, v) }

    fun setBypassWorkout(pkg: String, v: Boolean) = edit { putBoolean(KEY_APP_PREFIX + pkg + SUFFIX_WORKOUT, v) }

    /** Snapshot for the rule engine. */
    fun ruleConfig() = RuleConfig(
        forwardCalls = forwardCalls,
        onlyWhenLocked = onlyWhenLocked,
        dedupe = dedupe,
        dedupeWindowMs = dedupeMinutes * 60_000L,
        appNameInTitle = appNameInTitle,
        schedules = _schedules.value,
        appRule = ::appRule,
        blockedSystemCategories = aiBlockedCategories,
        mutedUntil = mutedUntil.takeIf { isMuted() }?.let {
            java.text.SimpleDateFormat("HH:mm", java.util.Locale.GERMANY).format(java.util.Date(it))
        },
        workoutFilter = workoutFilter,
        workoutAllowsCalls = workoutAllowsCalls,
    )

    // ---- quiet hours --------------------------------------------------------------------------------

    @Synchronized
    fun saveSchedule(s: Schedule) {
        val list = _schedules.value.toMutableList()
        val i = list.indexOfFirst { it.id == s.id }
        if (i >= 0) list[i] = s else list += s
        storeSchedules(list)
    }

    @Synchronized
    fun deleteSchedule(id: String) = storeSchedules(_schedules.value.filter { it.id != id })

    private fun storeSchedules(list: List<Schedule>) {
        _schedules.value = list
        val arr = JSONArray()
        list.forEach {
            arr.put(
                JSONObject().put("id", it.id).put("name", it.name).put("enabled", it.enabled).put("days", it.days)
                    .put("start", it.startMin).put("end", it.endMin).put("calls", it.allowCalls)
            )
        }
        edit { putString(KEY_SCHEDULES, arr.toString()) }
    }

    private fun loadSchedules(): List<Schedule> = try {
        val arr = JSONArray(p.getString(KEY_SCHEDULES, "[]"))
        (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            Schedule(
                id = o.getString("id"), name = o.optString("name", "Quiet time"), enabled = o.optBoolean("enabled", true),
                days = o.optInt("days", Schedule.ALL_DAYS), startMin = o.optInt("start", 22 * 60),
                endMin = o.optInt("end", 7 * 60), allowCalls = o.optBoolean("calls", false),
            )
        }
    } catch (e: Exception) {
        emptyList()
    }

    // ---- backup ---------------------------------------------------------------------------------------

    fun exportJson(appVersion: String): String = Backup.toJson(p.all, appVersion, System.currentTimeMillis())

    /** Replaces all rules and app settings with the backup's; the watch pairing stays. */
    @Synchronized
    fun import(backup: Backup.Parsed) {
        val e = p.edit()
        p.all.keys.filter { it !in Backup.DEVICE_KEYS }.forEach { e.remove(it) }
        for ((key, value) in backup.values) {
            when (value) {
                is Boolean -> e.putBoolean(key, value)
                is Int -> e.putInt(key, value)
                is Long -> e.putLong(key, value)
                is Float -> e.putFloat(key, value)
                is String -> e.putString(key, value)
                is Set<*> -> e.putStringSet(key, value.map { it.toString() }.toSet())
            }
        }
        e.commit()
        _apps.value = loadSeen()
        _schedules.value = loadSchedules()
        _version.value++
    }

    // ---- seen apps ------------------------------------------------------------------------------------

    /** Records that [pkg] posted a notification. */
    @Synchronized
    fun noteApp(pkg: String, label: String, now: Long = System.currentTimeMillis()) {
        val list = _apps.value.toMutableList()
        val i = list.indexOfFirst { it.pkg == pkg }
        if (i >= 0) {
            val old = list[i]
            list[i] = old.copy(label = label, lastSeen = now, count = old.count + 1)
        } else {
            list += SeenApp(pkg, label, now, 1)
        }
        saveApps(list)
    }

    /** Lists an app chosen in the setup before it posted anything, so its settings can be opened right away. */
    fun addChosenApp(pkg: String, label: String) {
        if (_apps.value.none { it.pkg == pkg }) saveApps(_apps.value + SeenApp(pkg, label, lastSeen = 0, count = 0))
    }

    private fun saveApps(list: List<SeenApp>) {
        _apps.value = list
        val arr = JSONArray()
        list.forEach {
            arr.put(JSONObject().put("pkg", it.pkg).put("label", it.label).put("last", it.lastSeen).put("count", it.count))
        }
        p.edit().putString(KEY_SEEN, arr.toString()).apply()
    }

    private fun loadSeen(): List<SeenApp> = try {
        val arr = JSONArray(p.getString(KEY_SEEN, "[]"))
        (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            SeenApp(o.getString("pkg"), o.optString("label", o.getString("pkg")), o.optLong("last"), o.optInt("count"))
        }
    } catch (e: Exception) {
        emptyList()
    }

    private inline fun edit(block: SharedPreferences.Editor.() -> Unit) {
        p.edit().apply(block).apply()
        _version.value++
    }

    private companion object {
        const val KEY_WATCH_ADDRESS = "watch_address"
        const val KEY_WATCH_NAME = "watch_name"
        const val KEY_ASSOCIATION_ID = "association_id"
        const val KEY_FORWARD_CALLS = "forward_calls"
        const val KEY_NEW_APPS_ENABLED = "new_apps_enabled"
        const val KEY_ONLY_LOCKED = "only_locked"
        const val KEY_DEDUPE = "dedupe"
        const val KEY_WORKOUT_FILTER = "workout_filter"
        const val KEY_WORKOUT_CALLS = "workout_calls"
        const val KEY_DEDUPE_MINUTES = "dedupe_minutes"
        const val KEY_APP_NAME_TITLE = "app_name_title"
        const val KEY_SEND_PHOTOS = "send_photos"
        const val KEY_AI_BLOCKED = "ai_blocked_categories"
        const val KEY_AI_SUMMARIES = "ai_summaries"
        const val KEY_AI_SMART_REPLIES = "ai_smart_replies"
        const val KEY_SEND_CONTACT_PICTURES = "send_contact_pictures"
        const val KEY_SCHEDULES = "schedules"
        const val KEY_APP_PREFIX = "app."
        const val SUFFIX_CHANNELS_OFF = ".channels_off"
        const val SUFFIX_UNLOCKED = ".unlocked"
        const val SUFFIX_QUIET = ".quiet"
        const val SUFFIX_WORKOUT = ".workout"
        const val SUFFIX_PAUSE = ".pause"
        const val SUFFIX_CHAT_MODE = ".chat_mode"
        const val SUFFIX_CHATS = ".chats"
        const val SUFFIX_SEEN_CHATS = ".seen_chats"
        const val KEY_SEEN = "seen_apps"
        const val KEY_SETUP_DONE = "setup_done"
        const val KEY_MUTED_UNTIL = "muted_until"
        const val NEW_APP_MS = 7L * 24 * 60 * 60_000
        const val MAX_NEW_APPS = 3
        const val MAX_SEEN_CHATS = 40
    }
}
