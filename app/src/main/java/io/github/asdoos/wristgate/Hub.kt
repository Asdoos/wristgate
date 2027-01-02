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
package io.github.asdoos.wristgate

import android.app.Application
import android.content.Context
import android.content.Intent
import io.github.asdoos.wristgate.data.EventLog
import io.github.asdoos.wristgate.data.Settings
import io.github.asdoos.wristgate.gncs.Gncs
import io.github.asdoos.wristgate.gncs.WatchNotification
import io.github.asdoos.wristgate.link.WatchBattery
import io.github.asdoos.wristgate.link.WatchLink
import io.github.asdoos.wristgate.link.Workout
import io.github.asdoos.wristgate.notify.Images
import io.github.asdoos.wristgate.notify.NotificationListener
import io.github.asdoos.wristgate.notify.RingingCalls
import io.github.asdoos.wristgate.service.WatchService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** When the phone last delivered which AI result (0 = not seen since the app started). */
data class AiStatus(
    val lastCategory: Long = 0,
    val lastCategoryName: String? = null,
    val lastSummary: Long = 0,
    val lastSmartReplies: Long = 0,
)

data class LinkStatus(
    val state: WatchLink.State = WatchLink.State.STOPPED,
    val subscribed: Boolean = false,
    val watchName: String? = null,
)

/** Process-wide wiring between the watch service, the notification listener and the UI. */
object Hub {
    lateinit var settings: Settings
        private set
    val log = EventLog()
    val images = Images()
    val calls = RingingCalls()

    /** Number of the current session in which the watch takes notifications from us; 0 = none. */
    @Volatile
    var watchSession = 0
        private set

    /** Called on the link thread. A new session starts empty, so calls still ringing are sent again. */
    fun setWatchSession(session: Int) {
        watchSession = session
        if (session != 0) listener?.onWatchSession()
    }

    private val _link = MutableStateFlow(LinkStatus())
    val link: StateFlow<LinkStatus> = _link.asStateFlow()

    private val _ai = MutableStateFlow(AiStatus())
    val ai: StateFlow<AiStatus> = _ai.asStateFlow()

    fun noteAi(r: io.github.asdoos.wristgate.notify.AiResults) {
        val now = System.currentTimeMillis()
        val s = _ai.value
        if (r.category == null && r.summary == null && r.smartReplies.isEmpty()) return
        _ai.value = s.copy(
            lastCategory = if (r.category != null) now else s.lastCategory,
            lastCategoryName = r.category ?: s.lastCategoryName,
            lastSummary = if (r.summary != null) now else s.lastSummary,
            lastSmartReplies = if (r.smartReplies.isNotEmpty()) now else s.lastSmartReplies,
        )
    }

    private val _listenerConnected = MutableStateFlow(false)
    val listenerConnected: StateFlow<Boolean> = _listenerConnected.asStateFlow()

    @Volatile
    var service: WatchService? = null

    @Volatile
    var listener: NotificationListener? = null
        set(v) {
            field = v
            _listenerConnected.value = v != null
        }

    fun init(app: Application) {
        settings = Settings(app)
        log.attach(app)
    }

    fun setLink(status: LinkStatus) {
        _link.value = status
    }

    private val _battery = MutableStateFlow<WatchBattery?>(null)

    /** The watch's battery while it is connected; null when unknown. */
    val battery: StateFlow<WatchBattery?> = _battery.asStateFlow()

    /** Returns true if the value changed. */
    fun setBattery(b: WatchBattery?): Boolean {
        if (_battery.value == b) return false
        _battery.value = b
        return true
    }

    /** Posted while the service was not running yet; handed over in [drainPending]. */
    private val pendingPosts = java.util.concurrent.ConcurrentLinkedQueue<WatchNotification>()

    fun post(ctx: Context, n: WatchNotification) {
        val s = service
        if (s != null) {
            s.link.post(n)
        } else {
            // calls do not wait here: the listener sends those that still ring once the watch is ready
            if (n.category != Gncs.CAT_INCOMING_CALL) pendingPosts.add(n)
            while (pendingPosts.size > 20) pendingPosts.poll()
            startService(ctx)
        }
    }

    fun drainPending(link: WatchLink) {
        while (true) link.post(pendingPosts.poll() ?: break)
    }

    /**
     * Swaps the content of a notification that is on the watch or still waits, without a new alert.
     * [missing] is called, possibly on the link thread, if it is neither.
     */
    fun replace(n: WatchNotification, missing: () -> Unit) {
        if (pendingPosts.removeIf { it.id == n.id }) {
            pendingPosts.add(n)
            return
        }
        service?.link?.replace(n, missing) ?: missing()
    }

    fun remove(id: Int) {
        pendingPosts.removeIf { it.id == id }
        service?.link?.remove(id)
    }

    /** Asks the watch whether a workout is running; null if it cannot tell. [done] runs on the link thread. */
    fun workout(done: (Workout?) -> Unit) {
        service?.link?.queryWorkout(done) ?: done(null)
    }

    fun onWatchAction(n: WatchNotification, action: Int, text: String?) {
        listener?.onWatchAction(n, action, text)
            ?: log.link("Action from the watch, but notification access is missing")
    }

    fun startService(ctx: Context) {
        if (settings.watchAddress == null) return
        try {
            ctx.startForegroundService(Intent(ctx, WatchService::class.java))
        } catch (e: Exception) {
            log.link("Service cannot start: ${e.javaClass.simpleName}")
        }
    }

    fun stopService(ctx: Context) {
        ctx.startService(Intent(ctx, WatchService::class.java).setAction(WatchService.ACTION_STOP))
    }
}

class WristgateApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Hub.init(this)
    }
}
