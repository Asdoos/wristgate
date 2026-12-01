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

import androidx.compose.ui.res.stringResource
import io.github.asdoos.wristgate.R
import android.Manifest
import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.asdoos.wristgate.Hub

/** What screens need from the activity (permission and pairing dialogs). */
class Actions(val requestPermissions: () -> Unit, val associate: (String) -> Unit)

val LocalActions = staticCompositionLocalOf { Actions({}, {}) }

/** Debug builds started with `--ez preview_setup true` show the setup without saving anything. */
val LocalPreviewSetup = staticCompositionLocalOf { false }

/** Bumped when the activity resumes or a system dialog returns: re-check permissions. */
val LocalResumeTick = compositionLocalOf { 0 }

/** Set before sending the user to Garmin Connect's notification access; on return we reconnect. */
object PendingFix {
    @Volatile
    var garminConnect = false
}

class MainActivity : ComponentActivity() {

    private var resumeTick by mutableIntStateOf(0)

    private val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        resumeTick++
    }
    private val association = registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
        resumeTick++
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val actions = Actions(
            requestPermissions = {
                permissions.launch(arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.POST_NOTIFICATIONS))
            },
            associate = { address ->
                Setup.associate(this, address) { sender ->
                    association.launch(IntentSenderRequest.Builder(sender).build())
                }
            },
        )
        val preview = intent.getBooleanExtra("preview_setup", false) &&
            applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0
        setContent {
            AppTheme {
                CompositionLocalProvider(
                    LocalActions provides actions, LocalResumeTick provides resumeTick, LocalPreviewSetup provides preview,
                ) {
                    Root()
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        resumeTick++
        if (PendingFix.garminConnect) {
            PendingFix.garminConnect = false
            // Garmin Connect may have let go of the notifications: subscribe again
            Hub.service?.link?.restart() ?: Hub.startService(this)
        }
    }
}

/** Opens Garmin Connect's notification-access switch and reconnects when the user comes back. */
fun openGarminConnectAccess(ctx: Context) {
    PendingFix.garminConnect = true
    Setup.openListenerDetail(ctx, Setup.garminConnectListener(ctx))
}

@Composable
private fun Root() {
    val ctx = LocalContext.current
    val s = Hub.settings
    val version by s.version.collectAsState()
    // existing installations that are fully set up skip the welcome flow
    remember {
        if (!s.setupDone && s.watchAddress != null && Setup.hasListenerAccess(ctx) && Setup.isAssociated(ctx)) s.setupDone = true
        true
    }
    var openHelp by rememberSaveable { mutableStateOf(false) }
    val preview = LocalPreviewSetup.current
    var previewing by rememberSaveable { mutableStateOf(preview) }
    if (previewing) {
        Onboarding(dryRun = true, onDone = { previewing = false })
    } else if (!s.setupDone.also { version }) {
        Onboarding(onDone = { needHelp ->
            openHelp = needHelp
            s.setupDone = true
        })
    } else {
        MainTabs(openHelp = openHelp, helpOpened = { openHelp = false })
    }
}

/** Simple navigation: three tabs, each with its own stack of routes. */
class Nav(private val stacks: List<SnapshotStateList<String>>, private val tabState: MutableIntState) {
    val tab: Int get() = tabState.intValue
    val current: String? get() = stacks[tab].lastOrNull()
    val previous: String? get() = stacks[tab].let { if (it.size >= 2) it[it.size - 2] else null }
    val depth: Int get() = stacks[tab].size

    fun push(route: String) {
        stacks[tab].add(route)
    }

    fun pop() {
        stacks[tab].removeLastOrNull()
    }

    fun select(t: Int) {
        if (t == tab) stacks[t].clear() else tabState.intValue = t
    }

    /** Switches to [t] and shows [route] there. */
    fun open(t: Int, route: String) {
        tabState.intValue = t
        stacks[t].clear()
        stacks[t].add(route)
    }

    /** Label for the back link: the screen below, else the tab. */
    val backLabel: String
        @Composable get() = previous?.let { routeTitle(it) } ?: stringResource(TABS[tab].first)
}

private val TABS = listOf(R.string.tab_overview to Ic.Home, R.string.common_apps to Ic.Grid, R.string.tab_settings to Ic.Sliders)

@Composable
private fun routeTitle(route: String): String = when {
    route.startsWith("app:") -> Hub.settings.apps.value.firstOrNull { it.pkg == route.removePrefix("app:") }?.label ?: stringResource(R.string.route_app)
    route.startsWith("channels:") -> stringResource(R.string.route_kinds)
    route.startsWith("history") -> stringResource(R.string.common_history)
    route == "schedules" -> stringResource(R.string.common_quiet_times)
    route == "workout" -> stringResource(R.string.common_workout)
    route.startsWith("schedule:") -> stringResource(R.string.common_quiet_time)
    route == "watch" -> stringResource(R.string.route_watch)
    route == "help" -> stringResource(R.string.common_help)
    route == "backup" -> stringResource(R.string.route_backup)
    route == "advanced" -> stringResource(R.string.route_advanced)
    else -> stringResource(R.string.common_back)
}

@Composable
private fun rememberStack(): SnapshotStateList<String> =
    rememberSaveable(saver = listSaver(save = { it.toList() }, restore = { it.toMutableStateList() })) { mutableStateListOf() }

@Composable
private fun MainTabs(openHelp: Boolean, helpOpened: () -> Unit) {
    val tabState = rememberSaveable(saver = listSaver(save = { listOf(it.intValue) }, restore = { mutableIntStateOf(it[0]) })) {
        mutableIntStateOf(0)
    }
    val stacks = listOf(rememberStack(), rememberStack(), rememberStack())
    val nav = remember(stacks) { Nav(stacks, tabState) }
    val version by Hub.settings.version.collectAsState()
    val apps by Hub.settings.apps.collectAsState()
    val newApps = remember(version, apps) { Hub.settings.newApps().size }

    LaunchedEffect(openHelp) {
        if (openHelp) {
            nav.open(0, "help")
            helpOpened()
        }
    }
    BackHandler(enabled = nav.depth > 0) { nav.pop() }

    val route = nav.current
    val modal = route?.startsWith("schedule:") == true
    Scaffold(
        containerColor = C.background,
        bottomBar = {
            if (!modal) {
                NavigationBar(containerColor = C.card, tonalElevation = 0.dp) {
                    TABS.forEachIndexed { i, (label, icon) ->
                        val selected = nav.tab == i
                        NavigationBarItem(
                            selected = selected,
                            onClick = { nav.select(i) },
                            icon = {
                                if (i == 1 && newApps > 0) {
                                    BadgedBox(badge = { Badge(containerColor = C.red) { Text("$newApps") } }) {
                                        Icon(icon, null, Modifier.size(26.dp))
                                    }
                                } else {
                                    Icon(icon, null, Modifier.size(26.dp))
                                }
                            },
                            label = { Text(stringResource(label), fontSize = 12.sp, fontWeight = FontWeight.SemiBold) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = C.accent,
                                selectedTextColor = C.accent,
                                unselectedIconColor = C.secondary,
                                unselectedTextColor = C.secondary,
                                indicatorColor = Color.Transparent,
                            ),
                        )
                    }
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when {
                route == null -> when (nav.tab) {
                    0 -> HomeScreen(nav)
                    1 -> AppsScreen(nav)
                    else -> SettingsScreen(nav)
                }
                route.startsWith("app:") -> AppDetailScreen(nav, route.removePrefix("app:"))
                route.startsWith("channels:") -> ChannelsScreen(nav, route.removePrefix("channels:"))
                route.startsWith("history") -> HistoryScreen(nav, route.removePrefix("history").removePrefix(":"))
                route == "help" -> HelpScreen(nav)
                route == "watch" -> WatchScreen(nav)
                route == "schedules" -> SchedulesScreen(nav)
                route == "workout" -> WorkoutScreen(nav)
                route.startsWith("schedule:") -> ScheduleEditScreen(nav, route.removePrefix("schedule:"))
                route == "backup" -> BackupScreen(nav)
                route == "advanced" -> AdvancedScreen(nav)
                else -> LaunchedEffect(route) { nav.pop() }
            }
        }
    }
}
