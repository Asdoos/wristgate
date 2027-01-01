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

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.Executors

enum class Outcome { SENT, DROPPED, HELD, ACTION }

/** One decision about a notification. */
data class LogEntry(
    val time: Long,
    val pkg: String,
    val appLabel: String,
    val title: String,
    val outcome: Outcome,
    val reason: String,
) {
    /**
     * The line for Android's system log. People attach that log to bug reports, so it must not
     * contain the title or private text from the reason. The full entry stays in the app's history.
     */
    fun forSystemLog(): String = "$outcome $appLabel: ${reason.replace(PRIVATE_TEXT, "…")}"

    private companion object {
        // Everything quoted in a reason is private: chat names, replies, buttons, quiet times. Greedy,
        // because a reply can contain quotes and line breaks itself. Channel ids can be email addresses;
        // that reason can also follow another one ("summary dropped: channel is off (…)").
        val PRIVATE_TEXT = Regex("""".*"|(?<=channel is off )\(.*\)""", RegexOption.DOT_MATCHES_ALL)
    }
}

/**
 * Notification decisions (kept in SQLite, the newest [MAX_ENTRIES] in memory for the UI) and
 * connection messages (memory only).
 */
class EventLog {
    private val _entries = MutableStateFlow<List<LogEntry>>(emptyList())
    val entries: StateFlow<List<LogEntry>> = _entries.asStateFlow()

    private val _link = MutableStateFlow<List<Pair<Long, String>>>(emptyList())
    val link: StateFlow<List<Pair<Long, String>>> = _link.asStateFlow()

    private val io = Executors.newSingleThreadExecutor()
    private var db: Db? = null

    /** Opens the database, drops old entries and loads the newest ones. */
    fun attach(context: Context) {
        val d = Db(context.applicationContext)
        db = d
        io.execute {
            try {
                d.prune(System.currentTimeMillis() - KEEP_MS, KEEP_ROWS)
                val loaded = d.newest(MAX_ENTRIES)
                Log.i(TAG, "History loaded: ${loaded.size} entries")
                _entries.update { (it + loaded).distinct().sortedByDescending { e -> e.time }.take(MAX_ENTRIES) }
            } catch (e: Exception) {
                Log.w(TAG, "History not readable: $e")
            }
        }
    }

    fun add(pkg: String, appLabel: String, title: String, outcome: Outcome, reason: String) {
        val e = LogEntry(System.currentTimeMillis(), pkg, appLabel, title, outcome, reason)
        Log.i(TAG, e.forSystemLog())
        _entries.update { (listOf(e) + it).take(MAX_ENTRIES) }
        db?.let { d -> io.execute { runCatching { d.insert(e) } } }
    }

    fun clear() {
        _entries.value = emptyList()
        db?.let { d -> io.execute { runCatching { d.clear() } } }
    }

    fun link(msg: String) {
        Log.i(TAG, msg)
        _link.update { (listOf(System.currentTimeMillis() to msg) + it).take(MAX_LINK) }
    }

    private class Db(ctx: Context) : SQLiteOpenHelper(ctx, "log.db", null, 1) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE log (id INTEGER PRIMARY KEY AUTOINCREMENT, time INTEGER NOT NULL, pkg TEXT NOT NULL, " +
                    "label TEXT NOT NULL, title TEXT NOT NULL, outcome TEXT NOT NULL, reason TEXT NOT NULL)"
            )
            db.execSQL("CREATE INDEX log_time ON log(time)")
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

        fun insert(e: LogEntry) {
            writableDatabase.insert("log", null, ContentValues().apply {
                put("time", e.time)
                put("pkg", e.pkg)
                put("label", e.appLabel)
                put("title", e.title)
                put("outcome", e.outcome.name)
                put("reason", e.reason)
            })
        }

        fun newest(limit: Int): List<LogEntry> =
            readableDatabase.rawQuery(
                "SELECT time, pkg, label, title, outcome, reason FROM log ORDER BY time DESC LIMIT $limit", null
            ).use { c ->
                buildList {
                    while (c.moveToNext()) {
                        val outcome = runCatching { Outcome.valueOf(c.getString(4)) }.getOrDefault(Outcome.DROPPED)
                        add(LogEntry(c.getLong(0), c.getString(1), c.getString(2), c.getString(3), outcome, c.getString(5)))
                    }
                }
            }

        fun prune(before: Long, keepRows: Int) {
            writableDatabase.delete("log", "time < ?", arrayOf(before.toString()))
            writableDatabase.execSQL(
                "DELETE FROM log WHERE id NOT IN (SELECT id FROM log ORDER BY time DESC LIMIT $keepRows)"
            )
        }

        fun clear() {
            writableDatabase.delete("log", null, null)
        }
    }

    companion object {
        const val TAG = "Wristgate"
        private const val MAX_ENTRIES = 500
        private const val MAX_LINK = 300
        private const val KEEP_MS = 30L * 24 * 60 * 60_000
        private const val KEEP_ROWS = 5000
    }
}
