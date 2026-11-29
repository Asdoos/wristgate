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

import android.companion.AssociationInfo
import android.companion.CompanionDeviceService
import android.companion.DevicePresenceEvent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import io.github.asdoos.wristgate.Hub

/**
 * Woken by Android's companion device manager when the paired watch comes into range.
 * Being an associated companion app also lets us start the foreground service from the background.
 */
class PresenceService : CompanionDeviceService() {

    @Deprecated("Replaced by onDevicePresenceEvent on API 36+")
    override fun onDeviceAppeared(associationInfo: AssociationInfo) {
        Hub.log.link("Watch in range")
        Hub.startService(this)
    }

    override fun onDevicePresenceEvent(event: DevicePresenceEvent) {
        if (Build.VERSION.SDK_INT >= 36 && event.event == DevicePresenceEvent.EVENT_BLE_APPEARED) {
            Hub.log.link("Watch in range")
            Hub.startService(this)
        }
    }
}

/** Starts the service after a reboot or an app update. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED -> Hub.startService(context)
        }
    }
}
