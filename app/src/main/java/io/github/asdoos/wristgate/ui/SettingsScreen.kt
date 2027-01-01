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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.asdoos.wristgate.Hub
import io.github.asdoos.wristgate.link.WatchLink
import io.github.asdoos.wristgate.notify.NotificationParser

private val AD_CATEGORIES = setOf("promotions", "recs")

@Composable
fun SettingsScreen(nav: Nav) {
    val ctx = LocalContext.current
    val s = Hub.settings
    val version by s.version.collectAsState()
    val link by Hub.link.collectAsState()
    val schedules by s.schedules.collectAsState()
    val ai by Hub.ai.collectAsState()
    val appVersion = remember {
        runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: ""
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp)) {
        item {
            LargeTitle(stringResource(R.string.tab_settings))
            GroupCard {
                // Preference getters are not Compose state. Read the version in the scopes that use them.
                version
                val (status, color) = watchStatus(link)
                NavRow(
                    s.watchName ?: stringResource(R.string.common_choose_watch), { nav.push("watch") }, subtitle = status, subtitleColor = color,
                    leading = { IconTile(Ic.Watch, TileColors.watch, 44.dp) },
                )
                RowDivider()
                ActionRow(stringResource(R.string.common_send_test), Ic.Send, { Setup.sendTest(ctx) }, enabled = link.subscribed)
            }
        }
        item {
            val onlyWhenLocked = remember(version) { s.onlyWhenLocked }
            SectionHeader(stringResource(R.string.common_when))
            GroupCard {
                version
                SwitchRow(
                    stringResource(R.string.set_only_locked), onlyWhenLocked, { s.onlyWhenLocked = it },
                    leading = { IconTile(Ic.Lock, TileColors.slate) },
                )
                RowDivider(TileInset)
                NavRow(
                    stringResource(R.string.common_quiet_times), { nav.push("schedules") },
                    value = schedules.filter { it.enabled }.let { on -> if (on.isEmpty()) stringResource(R.string.common_off) else on.joinToString(", ") { it.name } },
                    leading = { IconTile(Ic.Moon, TileColors.indigo) },
                )
                RowDivider(TileInset)
                NavRow(
                    stringResource(R.string.common_workout), { nav.push("workout") },
                    value = stringResource(if (s.workoutFilter) R.string.workout_value_on else R.string.common_off),
                    leading = { IconTile(Ic.Activity, TileColors.orange) },
                )
                RowDivider(TileInset)
                SwitchRow(
                    stringResource(R.string.set_calls), s.forwardCalls, { s.forwardCalls = it },
                    leading = { IconTile(Ic.Phone, TileColors.green) },
                )
            }
            Footnote(
                if (onlyWhenLocked) stringResource(R.string.set_when_on)
                else stringResource(R.string.set_when_off),
            )
        }
        item {
            SectionHeader(stringResource(R.string.common_on_watch))
            GroupCard {
                version
                SwitchRow(
                    stringResource(R.string.set_app_names), s.appNameInTitle, { s.appNameInTitle = it }, subtitle = stringResource(R.string.set_app_names_sub),
                    leading = { IconTile(Ic.Type, TileColors.blue) },
                )
                RowDivider(TileInset)
                SwitchRow(
                    stringResource(R.string.set_photos), s.sendPhotos, { s.sendPhotos = it }, subtitle = stringResource(R.string.set_photos_sub),
                    leading = { IconTile(Ic.Photo, TileColors.pink) },
                )
                RowDivider(TileInset)
                SwitchRow(
                    stringResource(R.string.set_profiles), s.sendContactPictures, { s.sendContactPictures = it }, subtitle = stringResource(R.string.set_profiles_sub),
                    leading = { IconTile(Ic.Person, TileColors.orange) },
                )
                RowDivider(TileInset)
                SwitchRow(
                    stringResource(R.string.common_dedupe), s.dedupe, { s.dedupe = it },
                    subtitle = stringResource(R.string.set_dedupe_sub, minutesText(s.dedupeMinutes)),
                    leading = { IconTile(Ic.Copy, TileColors.teal) },
                )
            }
        }
        item {
            SectionHeader(stringResource(R.string.set_smart))
            GroupCard {
                version
                val blocked = s.aiBlockedCategories
                SwitchRow(
                    stringResource(R.string.set_ads), blocked.containsAll(AD_CATEGORIES),
                    { s.aiBlockedCategories = if (it) blocked + AD_CATEGORIES else blocked - AD_CATEGORIES },
                    subtitle = stringResource(R.string.set_ads_sub), leading = { IconTile(Ic.ShieldMinus, TileColors.purple) },
                )
                RowDivider(TileInset)
                val waiting = NotificationParser.summariesSupported && ai.lastSummary == 0L
                SwitchRow(
                    stringResource(R.string.set_summaries), s.aiSummaries, { s.aiSummaries = it },
                    subtitle = when {
                        !NotificationParser.summariesSupported -> stringResource(R.string.set_summaries_unsupported)
                        waiting -> stringResource(R.string.set_summaries_waiting)
                        else -> stringResource(R.string.set_summaries_sub)
                    },
                    leading = { IconTile(Ic.Lines, TileColors.purple) },
                )
                if (waiting && s.aiSummaries) {
                    Box(Modifier.padding(start = 42.dp)) {
                        ActionRow(stringResource(R.string.set_summaries_enable), Ic.External, { Setup.openNotificationSettings(ctx) })
                    }
                }
                RowDivider(TileInset)
                SwitchRow(
                    stringResource(R.string.set_replies), s.aiSmartReplies, { s.aiSmartReplies = it }, subtitle = stringResource(R.string.set_replies_sub),
                    leading = { IconTile(Ic.Reply, TileColors.purple) },
                )
            }
            Footnote(stringResource(R.string.set_smart_hint))
        }
        item {
            SectionHeader(stringResource(R.string.common_more))
            GroupCard {
                NavRow(stringResource(R.string.common_history), { nav.push("history") }, leading = { IconTile(Ic.History, TileColors.grey) })
                RowDivider(TileInset)
                NavRow(stringResource(R.string.common_backup), { nav.push("backup") }, leading = { IconTile(Ic.Cloud, TileColors.blue) })
                RowDivider(TileInset)
                NavRow(stringResource(R.string.common_help), { nav.push("help") }, leading = { IconTile(Ic.Help, TileColors.green) })
                RowDivider(TileInset)
                NavRow(
                    stringResource(R.string.common_advanced), { nav.push("advanced") }, subtitle = stringResource(R.string.set_advanced_sub),
                    leading = { IconTile(Ic.Terminal, TileColors.dark) },
                )
            }
            Text(
                stringResource(R.string.set_footer, appVersion),
                Modifier.fillMaxWidth().padding(top = 28.dp, start = 24.dp, end = 24.dp), textAlign = TextAlign.Center,
                fontSize = 13.sp, lineHeight = 19.sp, color = C.secondary,
            )
        }
    }
}

@Composable
fun minutesText(m: Int) = if (m < 60) stringResource(R.string.minutes_short, m) else stringResource(R.string.hours_short, m / 60)

@Composable
fun watchStatus(link: io.github.asdoos.wristgate.LinkStatus): Pair<String, androidx.compose.ui.graphics.Color> = when {
    Hub.settings.watchAddress == null -> stringResource(R.string.set_no_watch) to C.secondary
    link.state == WatchLink.State.READY && link.subscribed -> stringResource(R.string.common_connected) to C.greenText
    link.state == WatchLink.State.READY -> stringResource(R.string.common_gc_in_way) to C.orangeText
    link.state == WatchLink.State.CONNECTING -> stringResource(R.string.common_connecting) to C.secondary
    link.state == WatchLink.State.WAITING -> stringResource(R.string.common_not_nearby) to C.secondary
    else -> stringResource(R.string.common_switched_off) to C.secondary
}

// ---- the watch ----------------------------------------------------------------------------------------------

@Composable
fun WatchScreen(nav: Nav) {
    val ctx = LocalContext.current
    val actions = LocalActions.current
    val tick = LocalResumeTick.current
    val s = Hub.settings
    val version by s.version.collectAsState()
    val link by Hub.link.collectAsState()
    val hasBt = remember(tick) { Setup.hasBluetooth(ctx) }
    val watches = remember(tick, hasBt) { Setup.bondedWatches(ctx) }
    var gcSheet by rememberSaveable { mutableStateOf(false) }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp)) {
        item {
            // Read the settings version where the lazy items use the saved watch.
            val watchAddress = remember(version) { s.watchAddress }
            val watchName = remember(version) { s.watchName }
            val associated = remember(tick, version) { Setup.isAssociated(ctx) }
            BackLink(nav.backLabel) { nav.pop() }
            Column(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                WatchArt(120.dp) { sc -> WatchClockFace(sc, clockText()) }
                Text(watchName ?: stringResource(R.string.watch_none), Modifier.padding(top = 12.dp), fontSize = 26.sp, fontWeight = FontWeight.ExtraBold, color = C.text)
                val (status, color) = watchStatus(link)
                Text(status, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = color)
                val battery by Hub.battery.collectAsState()
                battery?.takeIf { link.state == WatchLink.State.READY }?.let { BatteryLabel(it, Modifier.padding(top = 6.dp)) }
            }
            if (link.state == WatchLink.State.READY && !link.subscribed) {
                Column(Modifier.padding(top = 16.dp)) {
                    TonalButton(stringResource(R.string.common_fix_it), { gcSheet = true }, container = C.orangeSoft, content = C.onOrangeSoft)
                }
            }
            SectionHeader(stringResource(R.string.common_connection))
            GroupCard {
                ActionRow(stringResource(R.string.common_send_test), Ic.Send, { Setup.sendTest(ctx) }, enabled = link.subscribed)
                RowDivider()
                ActionRow(stringResource(R.string.common_reconnect), Ic.Refresh, { Hub.service?.link?.restart() ?: Hub.startService(ctx) }, enabled = watchAddress != null)
                if (watchAddress != null && !associated) {
                    RowDivider()
                    ActionRow(stringResource(R.string.watch_associate), Ic.Watch, { actions.associate(s.watchAddress!!) })
                }
            }
            if (!associated && watchAddress != null) {
                Footnote(stringResource(R.string.watch_associate_hint))
            }
            SectionHeader(stringResource(R.string.watch_other))
        }
        item {
            GroupCard {
                version
                when {
                    !hasBt -> ActionRow(stringResource(R.string.watch_search), Ic.Search, actions.requestPermissions)
                    watches.isEmpty() -> Text(
                        stringResource(R.string.watch_none_found),
                        Modifier.padding(16.dp), fontSize = 15.sp, color = C.secondary,
                    )
                    else -> watches.forEachIndexed { i, w ->
                        if (i > 0) RowDivider()
                        ChoiceRow(w.name, w.address.equals(s.watchAddress, true), {
                            s.watchAddress = w.address
                            s.watchName = w.name
                            actions.associate(w.address)
                            Hub.service?.link?.restart() ?: Hub.startService(ctx)
                        })
                    }
                }
            }
            Footnote(stringResource(R.string.watch_list_hint))
        }
    }
    if (gcSheet) GarminConnectSheet { gcSheet = false }
}

// ---- help ------------------------------------------------------------------------------------------------------

@Composable
fun HelpScreen(nav: Nav) {
    val ctx = LocalContext.current
    val tick = LocalResumeTick.current
    val s = Hub.settings
    val link by Hub.link.collectAsState()
    val listener by Hub.listenerConnected.collectAsState()
    val hasAccess = remember(tick, listener) { Setup.hasListenerAccess(ctx) }
    var gcSheet by rememberSaveable { mutableStateOf(false) }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp)) {
        item {
            BackLink(nav.backLabel) { nav.pop() }
            LargeTitle(stringResource(R.string.common_help))
            SectionHeader(stringResource(R.string.help_nothing_arrives))
            GroupCard {
                CheckRow(stringResource(R.string.help_check_access), hasAccess, stringResource(R.string.help_allow)) { Setup.openOwnListenerSettings(ctx) }
                RowDivider(52.dp)
                CheckRow(stringResource(R.string.help_check_watch), link.state == WatchLink.State.READY, stringResource(R.string.common_reconnect)) {
                    Hub.service?.link?.restart() ?: Hub.startService(ctx)
                }
                RowDivider(52.dp)
                CheckRow(stringResource(R.string.help_check_gc), link.subscribed, stringResource(R.string.help_fix)) { gcSheet = true }
            }
            Footnote(
                stringResource(R.string.help_all_green),
            )
            SectionHeader(stringResource(R.string.help_good_to_know))
            GroupCard {
                HelpText(
                    stringResource(R.string.help_gc_q),
                    stringResource(R.string.help_gc_a),
                )
                RowDivider()
                HelpText(
                    stringResource(R.string.help_double_q),
                    stringResource(R.string.help_double_a),
                )
                RowDivider()
                HelpText(
                    stringResource(R.string.help_buzz_q),
                    stringResource(R.string.help_buzz_a),
                )
            }
            SectionHeader(stringResource(R.string.help_restart))
            GroupCard { ActionRow(stringResource(R.string.help_restart_setup), Ic.Refresh, { s.setupDone = false }) }
        }
    }
    if (gcSheet) GarminConnectSheet { gcSheet = false }
}

@Composable
private fun CheckRow(text: String, ok: Boolean, fixLabel: String, onFix: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (ok) IconTile(Ic.Check, C.green, 24.dp, 16.dp) else IconTile(Ic.Minus, C.orange, 24.dp, 16.dp)
        Text(text, Modifier.weight(1f), fontSize = 15.sp, lineHeight = 20.sp, color = C.text)
        if (!ok) PlainButton(fixLabel, onFix)
    }
}

@Composable
private fun HelpText(title: String, text: String) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = C.text)
        Text(text, fontSize = 14.sp, lineHeight = 20.sp, color = C.secondary)
    }
}
