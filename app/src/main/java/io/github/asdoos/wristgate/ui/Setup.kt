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
package io.github.asdoos.wristgate.ui

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationManager
import android.bluetooth.BluetoothManager
import android.companion.AssociationInfo
import android.companion.AssociationRequest
import android.companion.BluetoothDeviceFilter
import android.companion.CompanionDeviceManager
import android.companion.ObservingDevicePresenceRequest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.service.notification.NotificationListenerService
import io.github.asdoos.wristgate.Hub
import io.github.asdoos.wristgate.R
import io.github.asdoos.wristgate.data.LogReport
import io.github.asdoos.wristgate.data.Outcome
import io.github.asdoos.wristgate.gncs.Gncs
import io.github.asdoos.wristgate.gncs.WatchAction
import io.github.asdoos.wristgate.gncs.WatchNotification
import io.github.asdoos.wristgate.notify.NotificationListener
import io.github.asdoos.wristgate.notify.NotificationParser
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** A bonded Bluetooth device that looks like a Garmin watch. */
data class BondedWatch(val address: String, val name: String)

/** Permission and pairing checks, system settings shortcuts and the test notification. */
object Setup {

    const val GARMIN_CONNECT = "com.garmin.android.apps.connectmobile"

    /** Android's setting with the apps that may read notifications. */
    const val ENABLED_LISTENERS = "enabled_notification_listeners"

    /** Apps suggested for the watch in the setup (if installed): messengers and the calendar. */
    private val RECOMMENDED = listOf(
        "com.google.android.apps.messaging", "com.samsung.android.messaging", "com.whatsapp", "org.thoughtcrime.securesms",
        "org.telegram.messenger", "com.facebook.orca", "ch.threema.app", "com.google.android.calendar",
        "com.samsung.android.calendar",
    )

    /** Further common apps offered (switched off) in the setup if installed. */
    private val OTHERS = listOf(
        "com.google.android.gm", "com.microsoft.office.outlook", "com.instagram.android", "com.facebook.katana",
        "com.linkedin.android", "com.twitter.android", "com.ebay.kleinanzeigen", "com.google.android.apps.tasks",
        "com.amazon.mShop.android.shopping", "com.google.android.keep",
    )

    fun isInstalled(ctx: Context, pkg: String) = try {
        ctx.packageManager.getApplicationInfo(pkg, 0)
        true
    } catch (e: PackageManager.NameNotFoundException) {
        false
    }

    fun label(ctx: Context, pkg: String) = NotificationParser.appLabel(ctx, pkg)

    /** Recommended and other apps for the setup, installed ones only. */
    fun setupApps(ctx: Context): Pair<List<String>, List<String>> {
        val sms = try {
            android.provider.Telephony.Sms.getDefaultSmsPackage(ctx)
        } catch (e: RuntimeException) {
            null
        }
        val recommended = (listOfNotNull(sms) + RECOMMENDED).distinct().filter { isInstalled(ctx, it) }
        val seen = Hub.settings.apps.value.map { it.pkg }
        val others = (OTHERS + seen).distinct().filter { it !in recommended && it != ctx.packageName && isInstalled(ctx, it) }
        return recommended to others
    }

    /** Garmin Connect's notification listener, if installed. */
    fun garminConnectListener(ctx: Context): ComponentName? = try {
        ctx.packageManager.queryIntentServices(
            Intent(NotificationListenerService.SERVICE_INTERFACE).setPackage(GARMIN_CONNECT), 0,
        ).firstOrNull()?.serviceInfo?.let { ComponentName(it.packageName, it.name) }
    } catch (e: Exception) {
        null
    }

    /**
     * Whether Garmin Connect may read notifications. Android only answers isNotificationListenerAccessGranted()
     * for our own listener, so this reads the list behind it. True if that list cannot be read.
     */
    fun garminConnectHasAccess(ctx: Context): Boolean = garminConnectAccess(ctx) ?: true

    /** Like [garminConnectHasAccess], but null if the list cannot be read. */
    private fun garminConnectAccess(ctx: Context): Boolean? = try {
        Settings.Secure.getString(ctx.contentResolver, ENABLED_LISTENERS)?.let { hasListener(it, GARMIN_CONNECT) }
    } catch (e: RuntimeException) {
        null
    }

    private fun versionName(ctx: Context, pkg: String): String? = try {
        ctx.packageManager.getPackageInfo(pkg, 0).versionName ?: "unknown version"
    } catch (e: PackageManager.NameNotFoundException) {
        null
    }

    /** The whole connection log with the details a bug report needs. */
    fun logReport(ctx: Context): String = LogReport(
        appVersion = versionName(ctx, ctx.packageName) ?: "unknown version",
        android = "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
        phone = "${Build.MANUFACTURER} ${Build.MODEL}",
        // the connected watch also tells its model
        watch = Hub.link.value.watchName ?: Hub.settings.watchName,
        garminConnect = versionName(ctx, GARMIN_CONNECT),
        garminConnectAccess = garminConnectAccess(ctx),
        log = Hub.log.link.value,
    ).text()

    /** Hands [text] to an app the user picks in Android's share menu. */
    fun shareText(ctx: Context, text: String) {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        ctx.startActivity(Intent.createChooser(send, null))
    }

    /** Whether [pkg] is in Android's list of enabled listeners ("pkg/class:pkg/class"). */
    internal fun hasListener(enabled: String, pkg: String) = enabled.split(':').any { it.substringBefore('/') == pkg }

    fun openBluetoothSettings(ctx: Context) {
        try {
            ctx.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
        } catch (e: Exception) {
            ctx.startActivity(Intent(Settings.ACTION_SETTINGS))
        }
    }

    /** Opens the switch for one notification listener (falls back to the list of all). */
    fun openListenerDetail(ctx: Context, component: ComponentName?) {
        if (component != null) {
            val detail = Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, component.flattenToString())
            try {
                ctx.startActivity(detail)
                return
            } catch (e: Exception) {
                // some phones lack the detail page
            }
        }
        ctx.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
    }

    fun openOwnListenerSettings(ctx: Context) = openListenerDetail(ctx, ComponentName(ctx, NotificationListener::class.java))

    /** Android's notification settings (where summaries are switched on). */
    fun openNotificationSettings(ctx: Context) {
        for (action in listOf("android.settings.NOTIFICATION_SETTINGS", Settings.ACTION_SETTINGS)) {
            try {
                ctx.startActivity(Intent(action))
                return
            } catch (e: Exception) {
                // try the next one
            }
        }
    }

    /** A plain test notification straight to the watch. */
    fun sendTest(ctx: Context, text: String? = null) {
        val now = System.currentTimeMillis()
        val time = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(now))
        val message = text ?: ctx.getString(R.string.watch_test, time)
        Hub.post(
            ctx,
            WatchNotification(
                id = (now / 1000 % 1_000_000).toInt(),
                key = "test",
                app = ctx.packageName,
                title = ctx.getString(R.string.app_name),
                subtitle = "",
                message = message,
                whenMs = now,
                category = Gncs.CAT_OTHER,
                actions = listOf(WatchAction(Gncs.ACTION_DISMISS, ctx.getString(R.string.common_ok), Gncs.ICON_LEFT)),
            ),
        )
        Hub.log.add(ctx.packageName, ctx.getString(R.string.app_name), message, Outcome.SENT, "test button")
    }

    private val GARMIN_NAMES = Regex(
        "(venu|forerunner|fenix|fēnix|vivo|vívo|instinct|epix|enduro|approach|descent|lily|marq|quatix|tactix|garmin|bounty|d2)",
        RegexOption.IGNORE_CASE,
    )

    fun hasBluetooth(ctx: Context) =
        ctx.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    fun hasPostNotifications(ctx: Context) =
        ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    fun hasListenerAccess(ctx: Context) = ctx.getSystemService(NotificationManager::class.java)
        .isNotificationListenerAccessGranted(ComponentName(ctx, NotificationListener::class.java))

    fun isAssociated(ctx: Context): Boolean {
        val address = Hub.settings.watchAddress ?: return false
        return ctx.getSystemService(CompanionDeviceManager::class.java).myAssociations
            .any { it.deviceMacAddress?.toString().equals(address, ignoreCase = true) }
    }

    @SuppressLint("MissingPermission")
    fun bondedWatches(ctx: Context): List<BondedWatch> {
        if (!hasBluetooth(ctx)) return emptyList()
        val adapter = ctx.getSystemService(BluetoothManager::class.java).adapter ?: return emptyList()
        return adapter.bondedDevices
            .filter { GARMIN_NAMES.containsMatchIn(it.name.orEmpty()) }
            .map { BondedWatch(it.address, it.name ?: it.address) }
            .sortedBy { it.name }
    }

    /**
     * Associates the watch with the companion device manager: we get woken when it comes into range
     * and may start our foreground service from the background.
     */
    fun associate(ctx: Context, address: String, launch: (IntentSender) -> Unit) {
        val cdm = ctx.getSystemService(CompanionDeviceManager::class.java)
        cdm.myAssociations.firstOrNull { it.deviceMacAddress?.toString().equals(address, ignoreCase = true) }?.let {
            onAssociated(ctx, it)
            return
        }
        val request = AssociationRequest.Builder()
            .addDeviceFilter(BluetoothDeviceFilter.Builder().setAddress(address).build())
            .setSingleDevice(true)
            .build()
        cdm.associate(request, ctx.mainExecutor, object : CompanionDeviceManager.Callback() {
            override fun onAssociationPending(intentSender: IntentSender) = launch(intentSender)

            override fun onAssociationCreated(associationInfo: AssociationInfo) = onAssociated(ctx, associationInfo)

            override fun onFailure(error: CharSequence?) {
                Hub.log.link("Companion pairing with Android cancelled: ${error ?: "unknown"}")
            }
        })
    }

    private fun onAssociated(ctx: Context, info: AssociationInfo) {
        Hub.settings.associationId = info.id
        val cdm = ctx.getSystemService(CompanionDeviceManager::class.java)
        try {
            if (Build.VERSION.SDK_INT >= 36) {
                cdm.startObservingDevicePresence(
                    ObservingDevicePresenceRequest.Builder().setAssociationId(info.id).build()
                )
            } else {
                @Suppress("DEPRECATION")
                cdm.startObservingDevicePresence(info.deviceMacAddress.toString().uppercase())
            }
            Hub.log.link("Watch registered with Android as companion device")
        } catch (e: Exception) {
            Hub.log.link("Cannot observe the watch's presence: ${e.javaClass.simpleName}")
        }
        Hub.startService(ctx)
    }
}
