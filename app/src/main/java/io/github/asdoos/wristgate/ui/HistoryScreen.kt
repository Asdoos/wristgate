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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.asdoos.wristgate.Hub
import io.github.asdoos.wristgate.data.Explain
import io.github.asdoos.wristgate.data.Explain.Fix
import io.github.asdoos.wristgate.data.Explain.Kind
import io.github.asdoos.wristgate.data.LogEntry
import io.github.asdoos.wristgate.data.Outcome
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class Filter { ALL, WATCH, KEPT }

/** [param]: "", "watch", "kept" or "app:<package>". */
@Composable
fun HistoryScreen(nav: Nav, param: String) {
    val entries by Hub.log.entries.collectAsState()
    val version by Hub.settings.version.collectAsState()
    var filter by rememberSaveable {
        mutableStateOf(when (param) { "watch" -> Filter.WATCH; "kept" -> Filter.KEPT; else -> Filter.ALL })
    }
    var app by rememberSaveable { mutableStateOf(param.removePrefix("app:").takeIf { param.startsWith("app:") }) }
    var expanded by rememberSaveable { mutableStateOf<String?>(null) }
    val shown = remember(entries, filter, app) {
        entries.filter { e ->
            val kind = Explain.of(e).kind
            (app == null || e.pkg == app) && when (filter) {
                Filter.ALL -> true
                Filter.WATCH -> kind != Kind.KEPT
                Filter.KEPT -> kind == Kind.KEPT
            }
        }
    }
    val groups = remember(shown) { shown.groupBy { dayStart(it.time) }.toList() }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
    ) {
        item {
            BackLink(nav.backLabel) { nav.pop() }
            LargeTitle(stringResource(R.string.common_history))
            Segmented(
                listOf(Filter.ALL to stringResource(R.string.common_all), Filter.WATCH to stringResource(R.string.common_on_watch), Filter.KEPT to stringResource(R.string.common_kept)),
                filter, { filter = it },
            )
            app?.let { pkg ->
                val label = entries.firstOrNull { it.pkg == pkg }?.appLabel ?: pkg
                Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.history_only, label),
                        Modifier.clip(RoundedCornerShape(50)).background(C.accentSoft).clickable(role = Role.Button) { app = null }
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        color = C.onAccentSoft, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                    )
                }
            }
            Text(
                when {
                    entries.isEmpty() -> stringResource(R.string.history_empty)
                    shown.isEmpty() -> stringResource(R.string.history_none_here)
                    else -> stringResource(R.string.history_tap_hint)
                },
                Modifier.padding(start = 4.dp, top = 10.dp), fontSize = 13.sp, color = C.secondary,
            )
        }
        groups.forEach { (day, list) ->
            item(key = "day-$day") { SectionHeader(dayLabel(day)) }
            list.forEachIndexed { i, e ->
                val key = "${e.time}|${e.pkg}|${e.title}|${e.outcome}"
                item(key = "$day-$i-${e.time}") {
                    val shape = RoundedCornerShape(
                        topStart = if (i == 0) 20.dp else 0.dp, topEnd = if (i == 0) 20.dp else 0.dp,
                        bottomStart = if (i == list.lastIndex) 20.dp else 0.dp, bottomEnd = if (i == list.lastIndex) 20.dp else 0.dp,
                    )
                    Column(Modifier.clip(shape).background(C.card)) {
                        if (i > 0) RowDivider(AppInset)
                        EntryRow(e, expanded = expanded == key, onClick = { expanded = if (expanded == key) null else key }, version = version)
                    }
                }
            }
        }
    }
}

/** One log entry: app, headline, time and a coloured status; expanded with the reason and a fix. */
@Composable
fun EntryRow(e: LogEntry, expanded: Boolean, onClick: () -> Unit, version: Int = 0) {
    val ex = remember(e) { Explain.of(e) }
    val time = remember(e.time) { timeText(e.time) }
    val (icon, color) = when (ex.kind) {
        Kind.WATCH -> Ic.Check to C.greenText
        Kind.FROM_WATCH -> Ic.Reply to C.accent
        Kind.HELD -> Ic.Layers to C.orangeText
        Kind.KEPT -> Ic.Minus to C.secondary
    }
    val headline = e.title.ifBlank { e.appLabel }
    Column(
        Modifier
            .fillMaxWidth()
            .background(if (expanded) C.background.copy(alpha = 0.5f) else C.card)
            .clickable(onClick = onClick),
    ) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (e.outcome == Outcome.ACTION) {
                Box(Modifier.size(38.dp).clip(RoundedCornerShape(10.dp)).background(C.accentSoft), contentAlignment = Alignment.Center) {
                    Icon(Ic.Reply, null, Modifier.size(20.dp), tint = C.accent)
                }
            } else {
                AppIcon(e.pkg, e.appLabel, 38.dp)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        headline, Modifier.weight(1f), fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = C.text,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    Text(time, fontSize = 13.sp, color = C.secondary)
                }
                if (e.title.isNotBlank()) Text(e.appLabel, fontSize = 14.sp, color = C.secondary, maxLines = 1)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Icon(icon, null, Modifier.size(14.dp), tint = color)
                    Text(ex.status.text(), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = color)
                }
            }
        }
        if (expanded) {
            Column(
                Modifier
                    .padding(start = AppInset, end = 16.dp, bottom = 14.dp)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(C.card)
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    ex.why?.text() ?: stringResource(R.string.history_no_more), fontSize = 14.sp, lineHeight = 20.sp, color = C.text,
                )
                ex.fix?.let { fix ->
                    val applied = remember(fix, version) { isApplied(fix) }
                    if (applied) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Ic.Check, null, Modifier.size(16.dp), tint = C.greenText)
                            Text(stringResource(R.string.history_fixed), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = C.greenText)
                        }
                    } else {
                        TonalButton(fixLabel(fix, e.appLabel), { apply(fix) }, height = 40.dp, fontSize = 14.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun fixLabel(fix: Fix, app: String): String = when (fix) {
    is Fix.EnableApp -> stringResource(R.string.fix_enable_app, app)
    is Fix.SendWhenUnlocked -> stringResource(R.string.fix_in_use, app)
    is Fix.BypassQuiet -> stringResource(R.string.fix_quiet, app)
    is Fix.BypassWorkout -> stringResource(R.string.fix_workout, app)
    is Fix.EnableChannel -> stringResource(R.string.fix_channel)
    is Fix.SelectChat -> stringResource(if (fix.selected) R.string.fix_select_chat else R.string.fix_allow_chat, fix.chat)
}

private fun isApplied(fix: Fix): Boolean {
    val s = Hub.settings
    val rule = s.appRule(fix.pkg)
    return when (fix) {
        is Fix.EnableApp -> rule.enabled
        is Fix.SendWhenUnlocked -> rule.sendWhenUnlocked || !s.onlyWhenLocked
        is Fix.BypassQuiet -> rule.bypassQuiet
        is Fix.BypassWorkout -> rule.bypassWorkout || !s.workoutFilter
        is Fix.EnableChannel -> fix.channelId !in rule.mutedChannels
        is Fix.SelectChat -> rule.chatSelected(fix.chat) == fix.selected
    }
}

private fun apply(fix: Fix) {
    val s = Hub.settings
    when (fix) {
        is Fix.EnableApp -> s.setAppEnabled(fix.pkg, true)
        is Fix.SendWhenUnlocked -> s.setSendWhenUnlocked(fix.pkg, true)
        is Fix.BypassQuiet -> s.setBypassQuiet(fix.pkg, true)
        is Fix.BypassWorkout -> s.setBypassWorkout(fix.pkg, true)
        is Fix.EnableChannel -> s.setChannelEnabled(fix.pkg, fix.channelId, true)
        is Fix.SelectChat -> s.setChatSelected(fix.pkg, fix.chat, fix.selected)
    }
}
