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

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.bluetooth.BluetoothAdapter
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.IBinder
import io.github.asdoos.wristgate.Hub
import io.github.asdoos.wristgate.LinkStatus
import io.github.asdoos.wristgate.R
import io.github.asdoos.wristgate.gncs.WatchNotification
import io.github.asdoos.wristgate.link.WatchBattery
import io.github.asdoos.wristgate.link.WatchLink
import io.github.asdoos.wristgate.notify.Images
import io.github.asdoos.wristgate.ui.MainActivity

/** Foreground service that keeps our Multi-Link client to the watch alive. */
class WatchService : Service() {

    lateinit var link: WatchLink
        private set

    private val btReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, -1)) {
                BluetoothAdapter.STATE_OFF -> link.bluetoothOff()
                BluetoothAdapter.STATE_ON -> link.bluetoothOn()
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.channel_status), NotificationManager.IMPORTANCE_LOW)
        )
        startForeground(NOTIFICATION_ID, buildNotification(Hub.link.value), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)

        link = WatchLink(this, object : WatchLink.Listener {
            override fun onState(state: WatchLink.State, subscribed: Boolean, watchName: String?) {
                val status = LinkStatus(state, subscribed, watchName ?: Hub.settings.watchName)
                Hub.setLink(status)
                nm.notify(NOTIFICATION_ID, buildNotification(status))
            }

            override fun onSession(session: Int) = Hub.setWatchSession(session)

            override fun onAction(n: WatchNotification, action: Int, text: String?) = Hub.onWatchAction(n, action, text)

            override fun picture(id: Int, width: Int, maxBytes: Int, quality: Int, jpeg: Boolean): ByteArray? =
                Hub.images.get(id)?.let { Images.encode(it, width, maxBytes, quality, jpeg) }

            override fun onBattery(battery: WatchBattery?) {
                if (Hub.setBattery(battery)) nm.notify(NOTIFICATION_ID, buildNotification(Hub.link.value))
            }

            override fun log(msg: String) = Hub.log.link(msg)
        })
        registerReceiver(btReceiver, IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED))
        Hub.service = this
        Hub.drainPending(link)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            Hub.log.link("Service stopping")
            link.stop()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        val address = Hub.settings.watchAddress
        if (address == null) {
            Hub.log.link("No watch paired, service stops")
            stopSelf()
            return START_NOT_STICKY
        }
        link.start(address)
        return START_STICKY
    }

    override fun onDestroy() {
        Hub.service = null
        unregisterReceiver(btReceiver)
        Hub.setBattery(null)
        link.stop()
        Hub.setLink(LinkStatus())
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun buildNotification(s: LinkStatus): Notification {
        val text = when {
            s.state == WatchLink.State.READY && s.subscribed -> getString(R.string.status_active)
            s.state == WatchLink.State.READY -> getString(R.string.status_gc_holds)
            s.state == WatchLink.State.CONNECTING -> getString(R.string.status_connecting)
            else -> getString(R.string.status_waiting)
        }
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val name = s.watchName ?: getString(R.string.app_name)
        val battery = Hub.battery.value.takeIf { s.state == WatchLink.State.READY }
        val title = if (battery == null) name else getString(
            if (battery.charging) R.string.status_title_charging else R.string.status_title_battery, name, battery.percent,
        )
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_watch)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(open)
            .setOngoing(true)
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    companion object {
        const val ACTION_STOP = "io.github.asdoos.wristgate.STOP"
        private const val CHANNEL = "status"
        private const val NOTIFICATION_ID = 1
    }
}
