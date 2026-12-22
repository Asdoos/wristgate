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
import androidx.compose.ui.res.pluralStringResource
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.asdoos.wristgate.Hub
import io.github.asdoos.wristgate.data.Outcome
import io.github.asdoos.wristgate.data.SeenApp
import io.github.asdoos.wristgate.rules.AppRule
import io.github.asdoos.wristgate.rules.ChatMode

@Composable
fun AppsScreen(nav: Nav) {
    val s = Hub.settings
    val apps by s.apps.collectAsState()
    val version by s.version.collectAsState()
    var query by rememberSaveable { mutableStateOf("") }
    val newApps = remember(apps, version) { s.newApps() }
    val newPkgs = newApps.map { it.pkg }.toSet()
    val matching = remember(apps, query) {
        apps.filter { query.isBlank() || it.label.contains(query.trim(), ignoreCase = true) }.sortedBy { it.label.lowercase() }
    }
    val on = matching.filter { s.isAppEnabled(it.pkg).also { version } }
    val off = matching.filter { !s.isAppEnabled(it.pkg) && it.pkg !in newPkgs }
    val callsLabel = stringResource(R.string.common_calls)
    val showCalls = query.isBlank() || callsLabel.contains(query.trim(), ignoreCase = true)

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp)) {
        item {
            LargeTitle(stringResource(R.string.common_apps))
            SearchField(query) { query = it }
        }
        if (newApps.isNotEmpty() && query.isBlank()) {
            item { SectionHeader(stringResource(R.string.apps_new)) }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    newApps.forEach { NewAppCard(it) }
                }
            }
        }
        item { SectionHeader(stringResource(R.string.common_on_watch)) }
        item {
            GroupCard {
                if (showCalls && s.forwardCalls) CallsRow()
                on.forEachIndexed { i, app ->
                    if (i > 0 || (showCalls && s.forwardCalls)) RowDivider(AppInset)
                    AppRow(app, s.appRule(app.pkg), nav)
                }
                if (on.isEmpty() && !(showCalls && s.forwardCalls)) EmptyRow(stringResource(R.string.apps_none_on))
            }
        }
        if (off.isNotEmpty() || (showCalls && !s.forwardCalls)) {
            item { SectionHeader(stringResource(R.string.common_not_on_watch)) }
            item {
                GroupCard {
                    if (showCalls && !s.forwardCalls) CallsRow()
                    off.forEachIndexed { i, app ->
                        if (i > 0 || (showCalls && !s.forwardCalls)) RowDivider(AppInset)
                        AppRow(app, s.appRule(app.pkg), nav)
                    }
                }
            }
        }
        if (apps.isEmpty()) {
            item { Footnote(stringResource(R.string.apps_empty)) }
        }
        item {
            Spacer(Modifier.height(24.dp))
            GroupCard {
                SwitchRow(stringResource(R.string.apps_new_auto), s.newAppsEnabled, { s.newAppsEnabled = it })
            }
            Footnote(
                if (s.newAppsEnabled) stringResource(R.string.apps_new_auto_on)
                else stringResource(R.string.apps_new_auto_off),
            )
        }
    }
}

@Composable
private fun SearchField(value: String, onChange: (String) -> Unit) {
    val searchLabel = stringResource(R.string.apps_search)
    Row(
        Modifier.fillMaxWidth().height(42.dp).clip(RoundedCornerShape(12.dp)).background(C.fill).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(Ic.Search, null, Modifier.size(20.dp), tint = C.secondary)
        Box(Modifier.weight(1f)) {
            if (value.isEmpty()) Text(stringResource(R.string.apps_search), fontSize = 16.sp, color = C.secondary)
            BasicTextField(
                value, onChange, Modifier.fillMaxWidth().semantics { contentDescription = searchLabel },
                singleLine = true, textStyle = TextStyle(fontSize = 16.sp, color = C.text), cursorBrush = SolidColor(C.accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            )
        }
        if (value.isNotEmpty()) {
            Text("✕", Modifier.clickable(role = Role.Button) { onChange("") }.padding(4.dp), color = C.secondary, fontSize = 16.sp)
        }
    }
}

@Composable
private fun EmptyRow(text: String) {
    Text(text, Modifier.padding(16.dp), fontSize = 15.sp, color = C.secondary)
}

/** Calls are not an app here but one global switch. */
@Composable
private fun CallsRow() {
    val s = Hub.settings
    SwitchRow(
        stringResource(R.string.common_calls), s.forwardCalls, { s.forwardCalls = it }, subtitle = stringResource(R.string.apps_calls_sub),
        leading = { IconTile(Ic.Phone, TileColors.green, 38.dp) }, titleWeight = FontWeight.SemiBold,
    )
}

@Composable
private fun AppRow(app: SeenApp, rule: AppRule, nav: Nav) {
    val s = Hub.settings
    val switchDesc = stringResource(R.string.apps_switch_desc, app.label)
    Row(Modifier.fillMaxWidth().heightIn(min = 62.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier
                .weight(1f)
                .clickable(role = Role.Button) { nav.push("app:${app.pkg}") }
                .padding(start = 16.dp, top = 10.dp, bottom = 10.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            AppIcon(app.pkg, app.label, 38.dp)
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(app.label, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = C.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(appSummary(app, rule), fontSize = 13.sp, color = C.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Box(
            Modifier
                .toggleable(value = rule.enabled, role = Role.Switch) { s.setAppEnabled(app.pkg, it) }
                .semantics { contentDescription = switchDesc }
                .padding(start = 4.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
        ) { GnSwitch(rule.enabled) }
    }
}

/** "3 chats · at most every 5 min" or when it last showed up. */
@Composable
private fun appSummary(app: SeenApp, rule: AppRule): String {
    val last = if (app.count == 0) stringResource(R.string.apps_never) else stringResource(R.string.apps_last, relativeTime(app.lastSeen))
    if (!rule.enabled) return last
    val parts = buildList {
        when (rule.chatMode) {
            ChatMode.ALL -> Unit
            ChatMode.ONLY -> add(pluralStringResource(R.plurals.apps_only_chats, rule.chats.size, rule.chats.size))
            ChatMode.EXCEPT -> add(pluralStringResource(R.plurals.apps_without_chats, rule.chats.size, rule.chats.size))
        }
        if (rule.pauseMinutes > 0) add(stringResource(R.string.apps_at_most, rule.pauseMinutes))
        if (rule.sendWhenUnlocked && Hub.settings.onlyWhenLocked) add(stringResource(R.string.apps_also_in_use))
        if (rule.bypassQuiet) add(stringResource(R.string.apps_also_quiet))
        if (rule.bypassWorkout && Hub.settings.workoutFilter) add(stringResource(R.string.apps_also_workout))
        if (rule.mutedChannels.isNotEmpty()) add(pluralStringResource(R.plurals.apps_kinds_off, rule.mutedChannels.size, rule.mutedChannels.size))
    }
    return if (parts.isEmpty()) last else parts.joinToString(" · ")
}

@Composable
private fun NewAppCard(app: SeenApp) {
    val s = Hub.settings
    GroupCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                AppIcon(app.pkg, app.label, 44.dp)
                Column {
                    Text(app.label, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = C.text)
                    Text(
                        if (app.count <= 1) stringResource(R.string.apps_first_time) else stringResource(R.string.apps_n_times, app.count),
                        fontSize = 13.sp, color = C.secondary,
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TonalButton(stringResource(R.string.common_to_watch), { s.setAppEnabled(app.pkg, true) }, Modifier.weight(1f), height = 44.dp, fontSize = 15.sp)
                TonalButton(
                    stringResource(R.string.common_not_to_watch), { s.setAppEnabled(app.pkg, false) }, Modifier.weight(1f), height = 44.dp, fontSize = 15.sp,
                    container = C.background, content = C.text,
                )
            }
        }
    }
}

// ---- one app ----------------------------------------------------------------------------------------------

@Composable
fun AppDetailScreen(nav: Nav, pkg: String) {
    val ctx = LocalContext.current
    val s = Hub.settings
    val apps by s.apps.collectAsState()
    val version by s.version.collectAsState()
    val entries by Hub.log.entries.collectAsState()
    val schedules by s.schedules.collectAsState()
    val label = apps.firstOrNull { it.pkg == pkg }?.label ?: remember(pkg) { Setup.label(ctx, pkg) }
    val rule = remember(version, pkg) { s.appRule(pkg) }
    val channels = remember(pkg) { Hub.listener?.channels(pkg) }
    val chatNames = remember(version, pkg) {
        val seen = s.seenChats(pkg)
        seen + rule.chats.filter { c -> seen.none { it.equals(c, ignoreCase = true) } }.sorted()
    }
    val today = startOfToday()
    val todayAll = entries.count { it.pkg == pkg && it.time >= today && it.outcome != Outcome.ACTION }
    val todaySent = entries.count { it.pkg == pkg && it.time >= today && it.outcome == Outcome.SENT }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp)) {
        item {
            BackLink(nav.backLabel) { nav.pop() }
            Column(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                AppIcon(pkg, label, 72.dp)
                Spacer(Modifier.height(12.dp))
                Text(label, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold, color = C.text)
                Spacer(Modifier.height(4.dp))
                Text(
                    when (todayAll) {
                        0 -> stringResource(R.string.detail_today_none)
                        1 -> stringResource(if (todaySent == 1) R.string.detail_today_one_on else R.string.detail_today_one_off)
                        else -> stringResource(R.string.detail_today_many, todayAll, todaySent)
                    },
                    fontSize = 14.sp, color = C.secondary,
                )
            }
            Spacer(Modifier.height(20.dp))
            GroupCard { SwitchRow(stringResource(R.string.common_to_watch), rule.enabled, { s.setAppEnabled(pkg, it) }, titleWeight = FontWeight.SemiBold) }
            if (!rule.enabled) Footnote(stringResource(R.string.detail_off_hint))
        }
        if (rule.enabled) {
            if (chatNames.isNotEmpty() || rule.chatMode != ChatMode.ALL) {
                item {
                    SectionHeader(stringResource(R.string.detail_from_whom))
                    GroupCard {
                        ChoiceRow(stringResource(R.string.detail_from_all), rule.chatMode == ChatMode.ALL, { s.setChatMode(pkg, ChatMode.ALL) })
                        RowDivider()
                        ChoiceRow(stringResource(R.string.detail_from_selected), rule.chatMode == ChatMode.ONLY, { s.setChatMode(pkg, ChatMode.ONLY) })
                        RowDivider()
                        ChoiceRow(stringResource(R.string.detail_from_except), rule.chatMode == ChatMode.EXCEPT, { s.setChatMode(pkg, ChatMode.EXCEPT) })
                    }
                }
                if (rule.chatMode != ChatMode.ALL) {
                    item {
                        Spacer(Modifier.height(12.dp))
                        GroupCard {
                            if (chatNames.isEmpty()) EmptyRow(stringResource(R.string.detail_no_chats))
                            chatNames.forEachIndexed { i, name ->
                                if (i > 0) RowDivider(64.dp)
                                val selected = rule.chatSelected(name)
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .toggleable(value = selected, role = Role.Checkbox) { s.setChatSelected(pkg, name, it) }
                                        .heightIn(min = 56.dp)
                                        .padding(horizontal = 16.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Avatar(name, group = false)
                                    Text(name, Modifier.weight(1f), fontSize = 16.sp, color = C.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    RoundCheck(selected)
                                }
                            }
                        }
                        Footnote(stringResource(R.string.detail_chats_hint))
                    }
                }
            }
            item {
                val showUnlocked = s.onlyWhenLocked
                val showWorkout = s.workoutFilter
                if (showUnlocked || schedules.isNotEmpty() || showWorkout) {
                    SectionHeader(stringResource(R.string.common_when))
                    GroupCard {
                        if (showUnlocked) {
                            SwitchRow(
                                stringResource(R.string.detail_in_use), rule.sendWhenUnlocked, { s.setSendWhenUnlocked(pkg, it) },
                                subtitle = stringResource(R.string.detail_in_use_sub),
                            )
                        }
                        if (schedules.isNotEmpty()) {
                            if (showUnlocked) RowDivider()
                            SwitchRow(
                                stringResource(R.string.detail_quiet), rule.bypassQuiet, { s.setBypassQuiet(pkg, it) },
                                subtitle = schedules.filter { it.enabled }.joinToString(", ") { "${it.name} ${hhmm(it.startMin)}–${hhmm(it.endMin)}" }
                                    .ifBlank { stringResource(R.string.detail_quiet_none) },
                            )
                        }
                        if (showWorkout) {
                            if (showUnlocked || schedules.isNotEmpty()) RowDivider()
                            SwitchRow(
                                stringResource(R.string.detail_workout), rule.bypassWorkout, { s.setBypassWorkout(pkg, it) },
                                subtitle = stringResource(R.string.detail_workout_sub),
                            )
                        }
                    }
                }
            }
            item {
                SectionHeader(stringResource(R.string.detail_not_too_often))
                GroupCard {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            stringResource(R.string.detail_pause_text),
                            fontSize = 15.sp, lineHeight = 21.sp, color = C.text,
                        )
                        val options = (listOf(0, 2, 5, 10, 30) + rule.pauseMinutes).distinct().sorted()
                        Segmented(options.map { it to if (it == 0) stringResource(R.string.detail_pause_now) else stringResource(R.string.minutes_short, it) }, rule.pauseMinutes, { s.setPauseMinutes(pkg, it) })
                    }
                }
                Footnote(stringResource(R.string.detail_pause_hint))
            }
            item {
                SectionHeader(stringResource(R.string.common_more))
                GroupCard {
                    val value = when {
                        channels == null -> null
                        channels.isEmpty() -> stringResource(R.string.common_none)
                        rule.mutedChannels.isEmpty() -> stringResource(R.string.detail_kinds_all_on)
                        else -> stringResource(R.string.detail_kinds_off, channels.count { it.id in rule.mutedChannels }, channels.size)
                    }
                    NavRow(stringResource(R.string.detail_kinds), { nav.push("channels:$pkg") }, value = value)
                    RowDivider()
                    NavRow(stringResource(R.string.detail_app_history), { nav.push("history:app:$pkg") })
                }
                Footnote(stringResource(R.string.detail_kinds_hint))
            }
        }
    }
}

@Composable
fun ChannelsScreen(nav: Nav, pkg: String) {
    val s = Hub.settings
    val version by s.version.collectAsState()
    val rule = remember(version, pkg) { s.appRule(pkg) }
    val channels = remember(pkg) { Hub.listener?.channels(pkg) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp)) {
        item {
            BackLink(nav.backLabel) { nav.pop() }
            LargeTitle(stringResource(R.string.detail_kinds))
            when {
                channels == null -> InfoBox(
                    stringResource(R.string.kinds_unreadable),
                )
                channels.isEmpty() -> InfoBox(stringResource(R.string.kinds_none))
                else -> {
                    GroupCard {
                        channels.forEachIndexed { i, ch ->
                            if (i > 0) RowDivider()
                            val sub = listOfNotNull(ch.group, if (ch.blockedOnPhone) stringResource(R.string.kinds_blocked) else null).joinToString(" · ")
                            SwitchRow(ch.name, ch.id !in rule.mutedChannels, { s.setChannelEnabled(pkg, ch.id, it) }, subtitle = sub)
                        }
                    }
                    Footnote(stringResource(R.string.kinds_hint))
                }
            }
        }
    }
}
