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
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.asdoos.wristgate.Hub
import io.github.asdoos.wristgate.data.Outcome
import io.github.asdoos.wristgate.link.WatchBattery
import io.github.asdoos.wristgate.link.WatchLink
import io.github.asdoos.wristgate.rules.Schedule
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.time.LocalDateTime
import java.util.Date
import java.util.Locale

/** How the connection to the watch is doing, in the words of the overview. */
private enum class Health { NO_WATCH, NO_ACCESS, STOPPED, WAITING, CONNECTING, BLOCKED, OK }

@Composable
fun HomeScreen(nav: Nav) {
    val ctx = LocalContext.current
    val s = Hub.settings
    val link by Hub.link.collectAsState()
    val battery by Hub.battery.collectAsState()
    val entries by Hub.log.entries.collectAsState()
    val version by s.version.collectAsState()
    val schedules by s.schedules.collectAsState()
    val listener by Hub.listenerConnected.collectAsState()
    val tick = LocalResumeTick.current
    val hasAccess = remember(tick, listener) { Setup.hasListenerAccess(ctx) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(15_000)
            now = System.currentTimeMillis()
        }
    }
    var sheet by rememberSaveable { mutableStateOf(false) }

    val health = when {
        s.watchAddress.also { version } == null -> Health.NO_WATCH
        !hasAccess -> Health.NO_ACCESS
        link.state == WatchLink.State.STOPPED -> Health.STOPPED
        link.state == WatchLink.State.WAITING -> Health.WAITING
        link.state == WatchLink.State.CONNECTING -> Health.CONNECTING
        !link.subscribed -> Health.BLOCKED
        else -> Health.OK
    }
    val today = remember(now) { startOfToday() }
    val sentToday = entries.count { it.time >= today && it.outcome == Outcome.SENT }
    val keptToday = entries.count { it.time >= today && it.outcome == Outcome.DROPPED }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { LargeTitle(stringResource(R.string.tab_overview), Modifier.padding(bottom = 0.dp)) }
        item {
            WatchCard(
                health = health,
                name = link.watchName ?: s.watchName ?: stringResource(R.string.home_your_watch),
                battery = battery.takeIf { link.state == WatchLink.State.READY },
                infoLine = infoLine(s.mutedUntil.also { version }, now, schedules, s.onlyWhenLocked),
                muted = s.isMuted(now),
                onFix = {
                    when (health) {
                        Health.NO_WATCH -> nav.open(2, "watch")
                        Health.NO_ACCESS -> Setup.openOwnListenerSettings(ctx)
                        Health.STOPPED -> Hub.startService(ctx)
                        Health.BLOCKED -> sheet = true
                        else -> Unit
                    }
                },
                onMute = { s.mutedUntil = if (s.isMuted()) 0L else System.currentTimeMillis() + 60 * 60_000L },
            )
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Counter(sentToday, stringResource(R.string.home_today_on_watch), Modifier.weight(1f)) { nav.push("history:watch") }
                Counter(keptToday, stringResource(R.string.home_today_kept), Modifier.weight(1f)) { nav.push("history:kept") }
            }
        }
        item {
            Row(Modifier.fillMaxWidth().padding(start = 4.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.home_recent), Modifier.weight(1f), fontSize = 20.sp, fontWeight = FontWeight.Bold, color = C.text)
                if (entries.isNotEmpty()) PlainButton(stringResource(R.string.home_see_all), { nav.push("history") })
            }
        }
        item {
            GroupCard {
                if (entries.isEmpty()) {
                    Text(
                        stringResource(R.string.home_empty),
                        Modifier.padding(16.dp), fontSize = 15.sp, lineHeight = 21.sp, color = C.secondary,
                    )
                }
                entries.take(3).forEachIndexed { i, e ->
                    if (i > 0) RowDivider(AppInset)
                    EntryRow(e, expanded = false, onClick = { nav.push("history") })
                }
            }
        }
    }

    if (sheet) GarminConnectSheet(onDismiss = { sheet = false })
}

/** Quiet state of the watch, if any: muted, a quiet time now, or one starting later today. */
@Composable
private fun infoLine(mutedUntil: Long, now: Long, schedules: List<Schedule>, onlyWhenLocked: Boolean): Pair<ImageVector, String>? {
    val t = LocalDateTime.now()
    val minute = t.hour * 60 + t.minute
    val active = schedules.firstOrNull { it.isActive(t) }
    val next = schedules.filter { it.enabled && it.isOn(t.dayOfWeek) && it.startMin > minute }.minByOrNull { it.startMin }
    return when {
        now < mutedUntil -> Ic.BellOff to stringResource(R.string.home_muted_until, timeText(mutedUntil))
        active != null -> Ic.Moon to stringResource(R.string.home_quiet_until, active.name, hhmm(active.endMin))
        next != null -> Ic.Moon to stringResource(R.string.home_quiet_from, next.name, hhmm(next.startMin))
        onlyWhenLocked -> Ic.Lock to stringResource(R.string.home_when_locked)
        else -> null
    }
}

@Composable
private fun WatchCard(
    health: Health,
    name: String,
    battery: WatchBattery?,
    infoLine: Pair<ImageVector, String>?,
    muted: Boolean,
    onFix: () -> Unit,
    onMute: () -> Unit,
) {
    val (dot, status, statusColor) = when (health) {
        Health.OK -> Triple(C.green, stringResource(R.string.common_connected), C.greenText)
        Health.NO_ACCESS, Health.BLOCKED -> Triple(C.orange, stringResource(R.string.home_gets_nothing), C.orangeText)
        Health.NO_WATCH -> Triple(C.switchOffBorder, stringResource(R.string.home_no_watch), C.secondary)
        Health.STOPPED -> Triple(C.switchOffBorder, stringResource(R.string.common_switched_off), C.secondary)
        Health.WAITING -> Triple(C.switchOffBorder, stringResource(R.string.common_not_nearby), C.secondary)
        Health.CONNECTING -> Triple(C.switchOffBorder, stringResource(R.string.common_connecting), C.secondary)
    }
    val detail: Pair<ImageVector, String>? = when (health) {
        Health.OK -> infoLine
        Health.NO_ACCESS -> Ic.Info to stringResource(R.string.home_no_access)
        Health.BLOCKED -> Ic.Info to notSubscribedText()
        Health.NO_WATCH -> null
        Health.STOPPED -> Ic.Info to stringResource(R.string.home_not_running)
        Health.WAITING -> Ic.Bluetooth to stringResource(R.string.home_waiting)
        Health.CONNECTING -> null
    }
    var time by remember { mutableStateOf(clock()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(10_000)
            time = clock()
        }
    }
    GroupCard {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                WatchArt(72.dp) { sc -> WatchClockFace(sc, time) }
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(name, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = C.text)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Dot(dot)
                        Text(status, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = statusColor)
                        if (battery != null) BatteryLabel(battery, Modifier.padding(start = 6.dp))
                    }
                    if (detail != null) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(detail.first, null, Modifier.size(16.dp), tint = C.secondary)
                            Text(detail.second, fontSize = 14.sp, color = C.secondary)
                        }
                    }
                }
            }
            when (health) {
                Health.OK -> if (muted) TonalButton(stringResource(R.string.home_unmute), onMute, leading = Ic.Bell)
                else TonalButton(stringResource(R.string.home_mute), onMute, leading = Ic.BellOff)
                Health.NO_ACCESS -> TonalButton(stringResource(R.string.home_allow_access), onFix, container = C.orangeSoft, content = C.onOrangeSoft)
                Health.BLOCKED -> TonalButton(stringResource(R.string.common_fix_it), onFix, container = C.orangeSoft, content = C.onOrangeSoft)
                Health.NO_WATCH -> TonalButton(stringResource(R.string.common_choose_watch), onFix)
                Health.STOPPED -> TonalButton(stringResource(R.string.home_turn_on), onFix)
                Health.WAITING, Health.CONNECTING -> Unit
            }
        }
    }
}

private fun clock() = clockText()

@Composable
private fun Counter(value: Int, label: String, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier.clip(RoundedCornerShape(20.dp)).background(C.card).clickable(role = Role.Button, onClick = onClick).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text("$value", fontSize = 30.sp, lineHeight = 33.sp, fontWeight = FontWeight.ExtraBold, color = C.text)
        Text(label, fontSize = 14.sp, color = C.secondary)
    }
}

/**
 * Step-by-step help when the watch is connected but takes no notifications from us: turn off Garmin Connect's
 * access or, if it is off already, Bluetooth off and on. Some watches only change over on a new connection (#5).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GarminConnectSheet(onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val gcAccess = garminConnectHasAccess()
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = C.card) {
        Column(
            Modifier.padding(horizontal = 24.dp).padding(bottom = 16.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Box(Modifier.size(52.dp).clip(RoundedCornerShape(16.dp)).background(C.orangeSoft), contentAlignment = Alignment.Center) {
                Icon(if (gcAccess) Ic.Bell else Ic.Bluetooth, null, Modifier.size(28.dp), tint = C.orangeText)
            }
            Text(
                stringResource(if (gcAccess) R.string.gc_sheet_title else R.string.bt_sheet_title), fontSize = 24.sp, lineHeight = 29.sp,
                fontWeight = FontWeight.ExtraBold, color = C.text,
            )
            Text(
                stringResource(if (gcAccess) R.string.gc_sheet_body else R.string.bt_sheet_body),
                fontSize = 16.sp, lineHeight = 23.sp, color = C.secondary,
            )
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                NumberedStep(1, stringResource(R.string.gc_step1))
                NumberedStep(2, stringResource(if (gcAccess) R.string.gc_step2 else R.string.bt_step2))
                NumberedStep(3, stringResource(if (gcAccess) R.string.gc_step3 else R.string.bt_step3))
            }
            Spacer(Modifier.height(4.dp))
            PrimaryButton(stringResource(R.string.common_open_settings), {
                onDismiss()
                if (gcAccess) openGarminConnectAccess(ctx) else Setup.openBluetoothSettings(ctx)
            }, trailing = Ic.External)
            PlainButton(stringResource(R.string.common_later), onDismiss, Modifier.fillMaxWidth())
        }
    }
}

@Composable
fun NumberedStep(n: Int, text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(28.dp).clip(CircleShape).background(C.button), contentAlignment = Alignment.Center) {
            Text("$n", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        }
        Text(text, fontSize = 16.sp, lineHeight = 22.sp, color = C.text)
    }
}
