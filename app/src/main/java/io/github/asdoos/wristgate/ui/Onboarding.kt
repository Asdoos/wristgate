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
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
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
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.asdoos.wristgate.Hub
import io.github.asdoos.wristgate.link.WatchLink
import kotlinx.coroutines.delay

private enum class Step { WELCOME, ACCESS, WATCH, GARMIN_CONNECT, APPS, TEST }

/** First start: welcome, four steps, then a test on the watch. [onDone] true = it did not arrive. */
@Composable
fun Onboarding(onDone: (needHelp: Boolean) -> Unit, dryRun: Boolean = false) {
    val ctx = LocalContext.current
    val hasGc = remember { Setup.isInstalled(ctx, Setup.GARMIN_CONNECT) }
    val flow = remember(hasGc) {
        listOfNotNull(Step.WELCOME, Step.ACCESS, Step.WATCH, Step.GARMIN_CONNECT.takeIf { hasGc }, Step.APPS, Step.TEST)
    }
    var index by rememberSaveable { mutableIntStateOf(0) }
    val step = flow[index.coerceIn(flow.indices)]
    val numbered = flow.filter { it != Step.WELCOME && it != Step.TEST }
    val next = { index = (index + 1).coerceAtMost(flow.lastIndex) }
    val back = { index = (index - 1).coerceAtLeast(0) }
    BackHandler(enabled = index > 0) { back() }

    Column(Modifier.fillMaxSize().background(C.card).systemBarsPadding().padding(horizontal = 24.dp)) {
        if (step in numbered) StepHeader(numbered.indexOf(step) + 1, numbered.size, back)
        when (step) {
            Step.WELCOME -> Welcome(next)
            Step.ACCESS -> AccessStep(numbered.indexOf(step) + 1, numbered.size, next)
            Step.WATCH -> WatchStep(numbered.indexOf(step) + 1, numbered.size, next)
            Step.GARMIN_CONNECT -> GarminConnectStep(numbered.indexOf(step) + 1, numbered.size, next)
            Step.APPS -> AppsStep(numbered.indexOf(step) + 1, numbered.size, next, dryRun)
            Step.TEST -> TestStep(onDone)
        }
    }
}

@Composable
private fun StepHeader(number: Int, total: Int, back: () -> Unit) {
    val backDesc = stringResource(R.string.common_back)
    val stepDesc = stringResource(R.string.ob_step_desc, number, total)
    Row(Modifier.fillMaxWidth().height(52.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .padding(start = 0.dp)
                .size(44.dp)
                .clip(RoundedCornerShape(12.dp))
                .selectable(selected = false, role = Role.Button, onClick = back)
                .semantics { contentDescription = backDesc },
            contentAlignment = Alignment.CenterStart,
        ) { Icon(Ic.ChevronLeft, null, Modifier.size(26.dp), tint = C.text) }
        Row(
            Modifier.weight(1f).semantics { contentDescription = stepDesc },
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            repeat(total) { i ->
                Box(
                    Modifier.weight(1f).height(4.dp).clip(RoundedCornerShape(2.dp))
                        .background(if (i < number) C.button else C.fill)
                )
            }
        }
        Spacer(Modifier.width(44.dp))
    }
}

/** Scrollable content above, buttons pinned below. */
@Composable
private fun ColumnScope.StepLayout(content: @Composable ColumnScope.() -> Unit, buttons: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(top = 12.dp, bottom = 16.dp), content = content)
    Column(Modifier.fillMaxWidth().padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = buttons)
}

@Composable
private fun StepTitle(number: Int, total: Int, title: String, body: String) {
    Text(
        stringResource(R.string.ob_step, number, total), color = C.accent, fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp,
    )
    Spacer(Modifier.height(8.dp))
    Text(title, color = C.text, fontSize = 28.sp, lineHeight = 33.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.4).sp)
    Spacer(Modifier.height(12.dp))
    Text(body, color = C.secondary, fontSize = 16.sp, lineHeight = 23.sp)
}

@Composable
private fun Done(text: String = stringResource(R.string.common_done)) {
    Row(
        Modifier.clip(RoundedCornerShape(50)).background(C.greenSoft).padding(horizontal = 14.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(Ic.Check, null, Modifier.size(18.dp), tint = C.greenText)
        Text(text, color = C.greenText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** How a switch in Android's settings looks, with a ring around it. */
@Composable
private fun SettingPreview(caption: String, label: String, icon: ImageVector, tile: Color, on: Boolean, hint: String) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(C.background).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(caption, fontSize = 13.sp, color = C.secondary)
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(C.card)
                .border(3.dp, C.button, RoundedCornerShape(14.dp)).padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            IconTile(icon, tile, 36.dp)
            Text(label, Modifier.weight(1f), fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = C.text)
            GnSwitch(on)
        }
        Text(hint, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = C.accent)
    }
}

// ---- welcome ------------------------------------------------------------------------------------------

@Composable
private fun ColumnScope.Welcome(next: () -> Unit) {
    StepLayout(
        content = {
            Spacer(Modifier.height(32.dp))
            WatchArt(168.dp, Modifier.align(Alignment.CenterHorizontally)) { s ->
                WatchNotificationFace(s, Color(0xFF128C4F), Ic.Chat, stringResource(R.string.ob_demo_name), stringResource(R.string.ob_demo_text), stringResource(R.string.ob_demo_reply))
            }
            Spacer(Modifier.height(28.dp))
            Text(
                stringResource(R.string.ob_welcome_title), Modifier.fillMaxWidth(), textAlign = TextAlign.Center,
                fontSize = 30.sp, lineHeight = 35.sp, fontWeight = FontWeight.ExtraBold, color = C.text, letterSpacing = (-0.5).sp,
            )
            Spacer(Modifier.height(12.dp))
            Text(
                stringResource(R.string.ob_welcome_body), Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center, fontSize = 17.sp, lineHeight = 24.sp, color = C.secondary,
            )
            Spacer(Modifier.height(28.dp))
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Feature(Ic.Person, stringResource(R.string.ob_feature1), stringResource(R.string.ob_feature1_sub))
                Feature(Ic.Moon, stringResource(R.string.ob_feature2), stringResource(R.string.ob_feature2_sub))
                Feature(Ic.Reply, stringResource(R.string.ob_feature3), stringResource(R.string.ob_feature3_sub))
            }
        },
        buttons = {
            PrimaryButton(stringResource(R.string.ob_start), next)
            Text(stringResource(R.string.ob_duration), Modifier.fillMaxWidth(), textAlign = TextAlign.Center, fontSize = 13.sp, color = C.secondary)
        },
    )
}

@Composable
private fun Feature(icon: ImageVector, title: String, text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(C.accentSoft), contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(22.dp), tint = C.accent)
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = C.text)
            Text(text, fontSize = 14.sp, color = C.secondary)
        }
    }
}

// ---- 1: notification access -------------------------------------------------------------------------------

@Composable
private fun ColumnScope.AccessStep(number: Int, total: Int, next: () -> Unit) {
    val ctx = LocalContext.current
    val tick = LocalResumeTick.current
    val listener by Hub.listenerConnected.collectAsState()
    val granted = remember(tick, listener) { Setup.hasListenerAccess(ctx) }
    var opened by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(granted) {
        if (granted && opened) {
            opened = false
            next()
        }
    }
    StepLayout(
        content = {
            StepTitle(
                number, total, stringResource(R.string.ob_access_title),
                stringResource(R.string.ob_access_body),
            )
            Spacer(Modifier.height(24.dp))
            if (granted) {
                Done()
            } else {
                SettingPreview(
                    stringResource(R.string.ob_preview_caption), stringResource(R.string.app_name), Ic.Watch, TileColors.blue, true,
                    stringResource(R.string.ob_switch_on),
                )
                Spacer(Modifier.height(16.dp))
                InfoBox(
                    stringResource(R.string.ob_access_warning),
                    Ic.Shield,
                )
            }
        },
        buttons = {
            if (granted) {
                PrimaryButton(stringResource(R.string.common_next), next)
            } else {
                PrimaryButton(stringResource(R.string.common_open_settings), {
                    opened = true
                    Setup.openOwnListenerSettings(ctx)
                }, trailing = Ic.External)
                Text(
                    stringResource(R.string.ob_access_hint), Modifier.fillMaxWidth(),
                    textAlign = TextAlign.Center, fontSize = 13.sp, color = C.secondary,
                )
            }
        },
    )
}

// ---- 2: the watch --------------------------------------------------------------------------------------

@Composable
private fun ColumnScope.WatchStep(number: Int, total: Int, next: () -> Unit) {
    val ctx = LocalContext.current
    val actions = LocalActions.current
    val tick = LocalResumeTick.current
    val s = Hub.settings
    val version by s.version.collectAsState()
    var refresh by remember { mutableIntStateOf(0) }
    val hasBt = remember(tick) { Setup.hasBluetooth(ctx) }
    val watches = remember(tick, hasBt, refresh) { Setup.bondedWatches(ctx) }
    var picked by rememberSaveable { mutableStateOf(s.watchAddress) }
    val selected = picked?.takeIf { p -> watches.any { it.address.equals(p, true) } }
        ?: watches.firstOrNull { it.address.equals(s.watchAddress, true) }?.address
        ?: watches.firstOrNull()?.address
    val watch = watches.firstOrNull { it.address.equals(selected, true) }
    val associated = remember(tick, version) { Setup.isAssociated(ctx) }
    val ready = associated && watch != null && s.watchAddress.equals(watch.address, true)
    var connecting by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(ready, connecting) {
        if (ready && connecting) {
            connecting = false
            next()
        }
    }
    StepLayout(
        content = {
            StepTitle(
                number, total, stringResource(R.string.ob_watch_title),
                when {
                    !hasBt -> stringResource(R.string.ob_watch_need_bt)
                    watches.isEmpty() -> stringResource(R.string.ob_watch_none)
                    watches.size == 1 -> stringResource(R.string.ob_watch_one)
                    else -> stringResource(R.string.ob_watch_many)
                },
            )
            Spacer(Modifier.height(20.dp))
            if (hasBt && watches.isEmpty()) {
                InfoBox(stringResource(R.string.ob_watch_pair_first))
            }
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                watches.forEach { w ->
                    val on = w.address.equals(selected, true)
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .background(C.card)
                            .border(if (on) 2.dp else 1.dp, if (on) C.button else C.hairline, RoundedCornerShape(18.dp))
                            .selectable(selected = on, role = Role.RadioButton) { picked = w.address }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        IconTile(Ic.Watch, TileColors.watch, 44.dp)
                        Column(Modifier.weight(1f)) {
                            Text(w.name, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = C.text)
                            Text(stringResource(R.string.ob_watch_paired), fontSize = 14.sp, color = C.secondary)
                        }
                        RoundCheck(on)
                    }
                }
            }
            if (watch != null && !ready) {
                Spacer(Modifier.height(20.dp))
                InfoBox(stringResource(R.string.ob_watch_cdm))
            }
            if (ready) {
                Spacer(Modifier.height(20.dp))
                Done(stringResource(R.string.common_connected))
            }
        },
        buttons = {
            when {
                !hasBt -> PrimaryButton(stringResource(R.string.ob_watch_search), actions.requestPermissions)
                watches.isEmpty() -> PrimaryButton(stringResource(R.string.ob_watch_search_again), { refresh++ })
                ready -> PrimaryButton(stringResource(R.string.common_next), next)
                watch != null -> PrimaryButton(stringResource(R.string.ob_watch_connect, watch.name), {
                    s.watchAddress = watch.address
                    s.watchName = watch.name
                    connecting = true
                    actions.associate(watch.address)
                    Hub.startService(ctx)
                })
            }
        },
    )
}

// ---- 3: Garmin Connect ----------------------------------------------------------------------------------

@Composable
private fun ColumnScope.GarminConnectStep(number: Int, total: Int, next: () -> Unit) {
    val ctx = LocalContext.current
    val tick = LocalResumeTick.current
    val link by Hub.link.collectAsState()
    val handedOver = link.subscribed || !garminConnectHasAccess()
    var opened by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(tick) {
        if (opened) {
            opened = false
            next()
        }
    }
    StepLayout(
        content = {
            StepTitle(
                number, total, stringResource(R.string.ob_gc_title),
                stringResource(R.string.ob_gc_body),
            )
            Spacer(Modifier.height(20.dp))
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(C.background)) {
                RoleRow(Ic.Activity, TileColors.watch, "Garmin Connect", stringResource(R.string.ob_gc_role), stringResource(R.string.ob_role_stays), C.fill, C.text)
                RowDivider(AppInset)
                RoleRow(Ic.Watch, TileColors.blue, stringResource(R.string.app_name), stringResource(R.string.ob_wg_role), stringResource(R.string.ob_role_new), C.accentSoft, C.onAccentSoft)
            }
            Spacer(Modifier.height(16.dp))
            if (handedOver) {
                Done()
            } else {
                SettingPreview(stringResource(R.string.ob_gc_caption), "Garmin Connect", Ic.Activity, TileColors.watch, false, stringResource(R.string.ob_switch_off))
            }
        },
        buttons = {
            if (handedOver) {
                PrimaryButton(stringResource(R.string.common_next), next)
            } else {
                PrimaryButton(stringResource(R.string.common_open_settings), {
                    opened = true
                    openGarminConnectAccess(ctx)
                }, trailing = Ic.External)
                PlainButton(stringResource(R.string.ob_gc_done_already), next, Modifier.fillMaxWidth())
            }
        },
    )
}

@Composable
private fun RoleRow(icon: ImageVector, tile: Color, name: String, what: String, badge: String, badgeBg: Color, badgeFg: Color) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        IconTile(icon, tile, 38.dp)
        Column(Modifier.weight(1f)) {
            Text(name, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = C.text)
            Text(what, fontSize = 13.sp, color = C.secondary)
        }
        Text(
            badge, Modifier.clip(RoundedCornerShape(50)).background(badgeBg).padding(horizontal = 10.dp, vertical = 4.dp),
            fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = badgeFg,
        )
    }
}

// ---- 4: apps ----------------------------------------------------------------------------------------------

@Composable
private fun ColumnScope.AppsStep(number: Int, total: Int, next: () -> Unit, dryRun: Boolean) {
    val ctx = LocalContext.current
    val s = Hub.settings
    val (recommended, others) = remember { Setup.setupApps(ctx) }
    val choice = remember {
        mutableStateMapOf<String, Boolean>().apply {
            (recommended + others).forEach { put(it, if (s.hasAppDecision(it)) s.isAppEnabled(it) else it in recommended) }
        }
    }
    var calls by remember { mutableStateOf(s.forwardCalls) }
    StepLayout(
        content = {
            StepTitle(number, total, stringResource(R.string.ob_apps_title), stringResource(R.string.ob_apps_body))
            SectionHeader(stringResource(R.string.ob_apps_recommended), Modifier.padding(start = 0.dp))
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(C.background)) {
                SwitchRow(stringResource(R.string.common_calls), calls, { calls = it }, leading = { IconTile(Ic.Phone, TileColors.green, 32.dp) })
                recommended.forEach { pkg ->
                    RowDivider(60.dp)
                    val label = remember(pkg) { Setup.label(ctx, pkg) }
                    SwitchRow(label, choice[pkg] == true, { choice[pkg] = it }, leading = { AppIcon(pkg, label, 32.dp) })
                }
            }
            if (others.isNotEmpty()) {
                SectionHeader(stringResource(R.string.ob_apps_more), Modifier.padding(start = 0.dp))
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(C.background)) {
                    others.forEachIndexed { i, pkg ->
                        if (i > 0) RowDivider(60.dp)
                        val label = remember(pkg) { Setup.label(ctx, pkg) }
                        SwitchRow(label, choice[pkg] == true, { choice[pkg] = it }, leading = { AppIcon(pkg, label, 32.dp) })
                    }
                }
            }
            Footnote(stringResource(R.string.ob_apps_hint), Modifier.padding(start = 0.dp))
        },
        buttons = {
            PrimaryButton(stringResource(R.string.common_next), {
                if (!dryRun) {
                    s.forwardCalls = calls
                    choice.forEach { (pkg, on) ->
                        s.setAppEnabled(pkg, on)
                        if (on) s.addChosenApp(pkg, Setup.label(ctx, pkg))
                    }
                }
                next()
            })
        },
    )
}

// ---- test ---------------------------------------------------------------------------------------------------

@Composable
private fun ColumnScope.TestStep(onDone: (Boolean) -> Unit) {
    val ctx = LocalContext.current
    val res = LocalResources.current
    val link by Hub.link.collectAsState()
    var sent by rememberSaveable { mutableStateOf(false) }
    val gcAccess = garminConnectHasAccess()
    var waitedLong by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        Hub.startService(ctx)
        delay(6_000)
        waitedLong = true
    }
    LaunchedEffect(link.subscribed) {
        if (link.subscribed && !sent) {
            Setup.sendTest(ctx, res.getString(R.string.ob_test_message))
            sent = true
        }
    }
    StepLayout(
        content = {
            Spacer(Modifier.height(40.dp))
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                if (sent) Done(stringResource(R.string.ob_set_up)) else Spacer(Modifier.height(32.dp))
            }
            Spacer(Modifier.height(28.dp))
            WatchArt(200.dp, Modifier.align(Alignment.CenterHorizontally)) { sc ->
                if (sent) WatchNotificationFace(sc, TileColors.blue, Ic.Watch, stringResource(R.string.app_name), stringResource(R.string.ob_test_message), stringResource(R.string.common_ok))
                else CircularProgressIndicator(Modifier.size((40 * sc).dp), color = Color.White, strokeWidth = 3.dp)
            }
            Spacer(Modifier.height(32.dp))
            Text(
                if (sent) stringResource(R.string.ob_test_title) else stringResource(R.string.ob_test_connecting), Modifier.fillMaxWidth(), textAlign = TextAlign.Center,
                fontSize = 30.sp, lineHeight = 35.sp, fontWeight = FontWeight.ExtraBold, color = C.text,
            )
            Spacer(Modifier.height(12.dp))
            Text(
                when {
                    sent -> stringResource(R.string.ob_test_body)
                    waitedLong && link.state == WatchLink.State.READY -> stringResource(if (gcAccess) R.string.ob_test_gc else R.string.ob_test_bt)
                    waitedLong -> stringResource(R.string.ob_test_near)
                    else -> stringResource(R.string.ob_test_wait)
                },
                Modifier.fillMaxWidth(), textAlign = TextAlign.Center, fontSize = 17.sp, lineHeight = 24.sp, color = C.secondary,
            )
        },
        buttons = {
            if (sent) {
                PrimaryButton(stringResource(R.string.ob_test_yes), { onDone(false) })
                TonalButton(stringResource(R.string.ob_test_no), { onDone(true) }, height = 56.dp, fontSize = 17.sp)
            } else {
                if (waitedLong && link.state == WatchLink.State.READY) {
                    if (gcAccess) {
                        PrimaryButton(stringResource(R.string.ob_test_gc_off), { openGarminConnectAccess(ctx) }, trailing = Ic.External)
                    } else {
                        PrimaryButton(stringResource(R.string.ob_test_bt_open), { Setup.openBluetoothSettings(ctx) }, trailing = Ic.External)
                    }
                }
                PlainButton(stringResource(R.string.ob_test_later), { onDone(false) }, Modifier.fillMaxWidth().heightIn(min = 48.dp))
            }
        },
    )
}
