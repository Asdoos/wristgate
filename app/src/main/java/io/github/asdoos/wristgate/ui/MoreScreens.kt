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
import androidx.compose.ui.res.stringArrayResource
import io.github.asdoos.wristgate.R
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.asdoos.wristgate.Hub
import io.github.asdoos.wristgate.data.Backup
import io.github.asdoos.wristgate.link.WatchLink
import io.github.asdoos.wristgate.notify.NotificationParser
import io.github.asdoos.wristgate.notify.SelfTest
import io.github.asdoos.wristgate.rules.Schedule
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

@Composable
fun daysText(days: Int): String {
    val short = stringArrayResource(R.array.days_short)
    return when (days) {
        Schedule.ALL_DAYS -> stringResource(R.string.days_every)
        Schedule.WORKDAYS -> stringResource(R.string.days_workdays)
        0x60 -> stringResource(R.string.days_weekend)
        0 -> stringResource(R.string.days_never)
        else -> short.filterIndexed { i, _ -> days and (1 shl i) != 0 }.joinToString(", ")
    }
}

// ---- quiet times ---------------------------------------------------------------------------------------------

@Composable
fun SchedulesScreen(nav: Nav) {
    val s = Hub.settings
    val schedules by s.schedules.collectAsState()
    val version by s.version.collectAsState()
    val bypass = remember(version) { s.appsBypassingQuiet() }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp)) {
        item {
            BackLink(nav.backLabel) { nav.pop() }
            LargeTitle(stringResource(R.string.common_quiet_times))
            GroupCard {
                if (schedules.isEmpty()) {
                    Text(stringResource(R.string.quiet_none), Modifier.padding(16.dp), fontSize = 15.sp, color = C.secondary)
                }
                schedules.forEachIndexed { i, sch ->
                    val switchDesc = stringResource(R.string.quiet_switch_desc, sch.name)
                    if (i > 0) RowDivider()
                    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(
                            Modifier.weight(1f).clickable(role = Role.Button) { nav.push("schedule:${sch.id}") }
                                .padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 8.dp),
                        ) {
                            Text(sch.name, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = C.text)
                            Text(
                                stringResource(
                                    if (sch.allowCalls) R.string.quiet_item_calls else R.string.quiet_item,
                                    hhmm(sch.startMin), hhmm(sch.endMin), daysText(sch.days),
                                ),
                                fontSize = 13.sp, color = C.secondary,
                            )
                        }
                        Box(
                            Modifier.toggleable(value = sch.enabled, role = Role.Switch) { s.saveSchedule(sch.copy(enabled = it)) }
                                .semantics { contentDescription = switchDesc }
                                .padding(start = 4.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
                        ) { GnSwitch(sch.enabled) }
                    }
                }
                RowDivider()
                ActionRow(stringResource(R.string.quiet_add), Ic.Plus, { nav.push("schedule:new") })
            }
            Footnote(
                if (bypass.isEmpty()) stringResource(R.string.quiet_hint_none)
                else stringResource(R.string.quiet_hint_apps, bypass.joinToString(", ") { it.label }),
            )
        }
    }
}

// ---- during workouts ------------------------------------------------------------------------------------------

@Composable
fun WorkoutScreen(nav: Nav) {
    val s = Hub.settings
    val version by s.version.collectAsState()
    val seen by s.apps.collectAsState()
    val workoutFilter = remember(version) { s.workoutFilter }
    val apps = remember(version, seen) { seen.filter { s.isAppEnabled(it.pkg) }.sortedBy { it.label.lowercase() } }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp)) {
        item {
            BackLink(nav.backLabel) { nav.pop() }
            LargeTitle(stringResource(R.string.common_workout))
            GroupCard {
                version
                SwitchRow(
                    stringResource(R.string.workout_filter), workoutFilter, { s.workoutFilter = it },
                    subtitle = stringResource(R.string.workout_filter_sub),
                )
                if (workoutFilter) {
                    RowDivider()
                    SwitchRow(stringResource(R.string.workout_calls), s.workoutAllowsCalls, { s.workoutAllowsCalls = it })
                }
            }
            Footnote(stringResource(R.string.workout_hint))
        }
        if (workoutFilter) {
            item {
                SectionHeader(stringResource(R.string.workout_apps))
                GroupCard {
                    version
                    if (apps.isEmpty()) {
                        Text(stringResource(R.string.workout_no_apps), Modifier.padding(16.dp), fontSize = 15.sp, color = C.secondary)
                    }
                    apps.forEachIndexed { i, app ->
                        if (i > 0) RowDivider(AppInset)
                        SwitchRow(
                            app.label, s.appRule(app.pkg).bypassWorkout, { s.setBypassWorkout(app.pkg, it) },
                            leading = { AppIcon(app.pkg, app.label) },
                        )
                    }
                }
                Footnote(stringResource(R.string.workout_apps_hint))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScheduleEditScreen(nav: Nav, id: String) {
    val s = Hub.settings
    val schedules by s.schedules.collectAsState()
    val version by s.version.collectAsState()
    val existing = schedules.firstOrNull { it.id == id }
    val defaultName = stringResource(if (schedules.isEmpty()) R.string.common_night else R.string.common_quiet_time)
    val fallbackName = stringResource(R.string.common_quiet_time)
    val nameDesc = stringResource(R.string.quiet_name_desc)
    val locale = LocalConfiguration.current.locales[0]
    val initial = remember(id) {
        existing ?: Schedule(UUID.randomUUID().toString(), defaultName, true, Schedule.ALL_DAYS, 22 * 60, 7 * 60, true)
    }
    var name by rememberSaveable { mutableStateOf(initial.name) }
    var days by rememberSaveable { mutableIntStateOf(initial.days) }
    var start by rememberSaveable { mutableIntStateOf(initial.startMin) }
    var end by rememberSaveable { mutableIntStateOf(initial.endMin) }
    var calls by rememberSaveable { mutableStateOf(initial.allowCalls) }
    var picking by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    val bypass = remember(version) { s.appsBypassingQuiet() }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp)) {
        item {
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                PlainButton(stringResource(R.string.common_cancel), { nav.pop() }, bold = false)
                Text(
                    name.ifBlank { fallbackName }, Modifier.weight(1f), textAlign = TextAlign.Center,
                    fontSize = 17.sp, fontWeight = FontWeight.Bold, color = C.text, maxLines = 1,
                )
                PlainButton(stringResource(R.string.quiet_finish), {
                    if (days != 0) {
                        s.saveSchedule(initial.copy(name = name.ifBlank { fallbackName }.trim(), days = days, startMin = start, endMin = end, allowCalls = calls))
                        nav.pop()
                    }
                }, color = if (days != 0) C.accent else C.secondary)
            }
            Spacer(Modifier.height(16.dp))
            GroupCard {
                Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.common_name), fontSize = 16.sp, color = C.secondary, modifier = Modifier.padding(end = 16.dp))
                    BasicTextField(
                        name, { name = it.take(30) }, Modifier.weight(1f).semantics { contentDescription = nameDesc },
                        singleLine = true, textStyle = TextStyle(fontSize = 16.sp, color = C.text, textAlign = TextAlign.End),
                        cursorBrush = SolidColor(C.accent),
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            GroupCard {
                Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        TimeTile(stringResource(R.string.quiet_start), start, Ic.Moon, C.accentSoft, C.onAccentSoft, Modifier.weight(1f)) { picking = "start" }
                        TimeTile(stringResource(R.string.quiet_end), end, Ic.Sun, C.orangeSoft, C.onOrangeSoft, Modifier.weight(1f)) { picking = "end" }
                    }
                    Text(durationText(start, end), Modifier.fillMaxWidth(), textAlign = TextAlign.Center, fontSize = 14.sp, color = C.secondary)
                }
            }
            SectionHeader(stringResource(R.string.quiet_days))
            GroupCard {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        stringArrayResource(R.array.days_short).forEachIndexed { i, short ->
                            val long = java.time.DayOfWeek.of(i + 1).getDisplayName(java.time.format.TextStyle.FULL, locale)
                            val bit = 1 shl i
                            val on = days and bit != 0
                            Box(
                                Modifier.size(42.dp).clip(CircleShape).background(if (on) C.button else C.fill)
                                    .toggleable(value = on, role = Role.Checkbox) { days = days xor bit }
                                    .semantics { contentDescription = long },
                                contentAlignment = Alignment.Center,
                            ) { Text(short, color = if (on) Color.White else C.text, fontSize = 14.sp, fontWeight = FontWeight.Bold) }
                        }
                    }
                    Text(daysText(days), fontSize = 14.sp, color = if (days == 0) C.red else C.secondary)
                }
            }
            SectionHeader(stringResource(R.string.quiet_let_through))
            GroupCard {
                SwitchRow(
                    stringResource(R.string.common_calls), calls, { calls = it }, subtitle = stringResource(R.string.quiet_calls_sub),
                    leading = { IconTile(Ic.Phone, TileColors.green) },
                )
                RowDivider(TileInset)
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    IconTile(Ic.Grid, TileColors.blue)
                    Column {
                        Text(stringResource(R.string.common_apps), fontSize = 16.sp, color = C.text)
                        Text(
                            if (bypass.isEmpty()) stringResource(R.string.quiet_apps_none) else bypass.joinToString(", ") { it.label },
                            fontSize = 13.sp, color = C.secondary,
                        )
                    }
                }
            }
            if (existing != null) {
                Spacer(Modifier.height(24.dp))
                PlainButton(stringResource(R.string.quiet_delete), { confirmDelete = true }, Modifier.fillMaxWidth(), color = C.red)
            }
        }
    }

    picking?.let { which ->
        key(which) {
            val initialMin = if (which == "start") start else end
            val state = rememberTimePickerState(initialHour = initialMin / 60, initialMinute = initialMin % 60, is24Hour = true)
            AlertDialog(
                onDismissRequest = { picking = null },
                title = { Text(if (which == "start") stringResource(R.string.quiet_start) else stringResource(R.string.quiet_end)) },
                text = { TimePicker(state = state) },
                confirmButton = {
                    TextButton(onClick = {
                        val m = state.hour * 60 + state.minute
                        if (which == "start") start = m else end = m
                        picking = null
                    }) { Text(stringResource(R.string.common_ok)) }
                },
                dismissButton = { TextButton(onClick = { picking = null }) { Text(stringResource(R.string.common_cancel)) } },
                containerColor = C.card,
            )
        }
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.quiet_delete_q, initial.name)) },
            text = { Text(stringResource(R.string.quiet_delete_body)) },
            confirmButton = {
                TextButton(onClick = {
                    s.deleteSchedule(initial.id)
                    confirmDelete = false
                    nav.pop()
                }) { Text(stringResource(R.string.quiet_delete_yes), color = C.red) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.common_cancel)) } },
            containerColor = C.card,
        )
    }
}

@Composable
private fun TimeTile(label: String, minutes: Int, icon: androidx.compose.ui.graphics.vector.ImageVector, bg: Color, fg: Color, modifier: Modifier, onClick: () -> Unit) {
    val desc = stringResource(R.string.quiet_change, label, hhmm(minutes))
    Column(
        modifier.clip(RoundedCornerShape(18.dp)).background(bg).clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = desc }.padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(icon, null, Modifier.size(18.dp), tint = fg)
            Text(label, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = fg)
        }
        Text(hhmm(minutes), fontSize = 40.sp, lineHeight = 42.sp, fontWeight = FontWeight.Bold, color = C.text)
    }
}

@Composable
private fun durationText(start: Int, end: Int): String {
    val length = if (end > start) end - start else 24 * 60 - start + end
    val h = length / 60
    val m = length % 60
    val text = when {
        start == end -> stringResource(R.string.dur_all_day)
        m == 0 -> pluralStringResource(R.plurals.dur_hours, h, h)
        h == 0 -> pluralStringResource(R.plurals.dur_minutes, m, m)
        else -> stringResource(R.string.dur_hm, h, m)
    }
    return if (end < start) stringResource(R.string.dur_next_morning, text) else text
}

// ---- backup ------------------------------------------------------------------------------------------------------

@Composable
fun BackupScreen(nav: Nav) {
    val ctx = LocalContext.current
    val res = LocalResources.current
    var message by remember { mutableStateOf<String?>(null) }
    var pending by remember { mutableStateOf<Backup.Parsed?>(null) }
    val appVersion = remember {
        runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: "?"
    }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        message = try {
            ctx.contentResolver.openOutputStream(uri)?.use { it.write(Hub.settings.exportJson(appVersion).toByteArray()) }
            res.getString(R.string.backup_saved)
        } catch (e: Exception) {
            res.getString(R.string.backup_failed, e.message ?: e.javaClass.simpleName)
        }
    }
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        try {
            val text = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty()
            pending = Backup.fromJson(text)
            message = null
        } catch (e: Backup.InvalidBackup) {
            message = res.getString(
                when (e.problem) {
                    Backup.Problem.NOT_JSON -> R.string.backup_err_json
                    Backup.Problem.NOT_A_BACKUP -> R.string.backup_err_format
                    Backup.Problem.TOO_NEW -> R.string.backup_err_version
                    Backup.Problem.NO_SETTINGS -> R.string.backup_err_empty
                },
            )
        } catch (e: Exception) {
            message = res.getString(R.string.backup_unreadable)
        }
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp)) {
        item {
            BackLink(nav.backLabel) { nav.pop() }
            LargeTitle(stringResource(R.string.common_backup))
            Text(
                stringResource(R.string.backup_intro),
                Modifier.padding(start = 4.dp, end = 4.dp, bottom = 16.dp), fontSize = 16.sp, lineHeight = 23.sp, color = C.secondary,
            )
            GroupCard {
                ActionRow(stringResource(R.string.backup_save), Ic.Cloud, {
                    val date = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date())
                    export.launch("Wristgate-$date.json")
                })
                RowDivider()
                ActionRow(stringResource(R.string.backup_load), Ic.History, { import.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) })
            }
            message?.let { Footnote(it) }
        }
    }

    pending?.let { backup ->
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text(stringResource(R.string.backup_load_q)) },
            text = {
                Text(
                    stringResource(
                        R.string.backup_load_body,
                        java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT).format(Date(backup.exported)),
                    ),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    Hub.settings.import(backup)
                    pending = null
                    message = res.getString(R.string.backup_loaded)
                }) { Text(stringResource(R.string.backup_replace)) }
            },
            dismissButton = { TextButton(onClick = { pending = null }) { Text(stringResource(R.string.common_cancel)) } },
            containerColor = C.card,
        )
    }
}

// ---- advanced -------------------------------------------------------------------------------------------------------

@Composable
fun AdvancedScreen(nav: Nav) {
    val ctx = LocalContext.current
    val s = Hub.settings
    val version by s.version.collectAsState()
    val link by Hub.link.collectAsState()
    val linkLog by Hub.log.link.collectAsState()
    val ai by Hub.ai.collectAsState()
    var confirmClear by remember { mutableStateOf(false) }
    var report by rememberSaveable { mutableStateOf<String?>(null) }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp)) {
        item {
            BackLink(nav.backLabel) { nav.pop() }
            LargeTitle(stringResource(R.string.common_advanced))
            SectionHeader(stringResource(R.string.common_connection))
            GroupCard {
                ActionRow(stringResource(R.string.common_reconnect), Ic.Refresh, { Hub.service?.link?.restart() ?: Hub.startService(ctx) })
                RowDivider()
                ActionRow(stringResource(R.string.adv_test_reply), Ic.Reply, { SelfTest.post(ctx) }, enabled = link.subscribed)
                RowDivider()
                if (link.state == WatchLink.State.STOPPED) {
                    ActionRow(stringResource(R.string.adv_start), Ic.Watch, { Hub.startService(ctx) })
                } else {
                    ActionRow(stringResource(R.string.adv_stop), Ic.Minus, { Hub.stopService(ctx) }, color = C.red)
                }
            }
            Footnote(stringResource(R.string.adv_stop_hint))

            SectionHeader(stringResource(R.string.common_dedupe))
            GroupCard {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    version
                    Text(stringResource(R.string.adv_dedupe_text), fontSize = 15.sp, color = C.text)
                    Segmented(listOf(1, 5, 15, 60).map { it to minutesText(it) }, s.dedupeMinutes, { s.dedupeMinutes = it }, enabled = s.dedupe)
                }
            }

            SectionHeader(stringResource(R.string.adv_classification))
            GroupCard {
                version
                val blocked = s.aiBlockedCategories
                listOf("promotions", "recs", "news", "social").forEachIndexed { i, c ->
                    if (i > 0) RowDivider()
                    SwitchRow(
                        stringResource(advCategoryLabel(c)), c in blocked,
                        { s.aiBlockedCategories = if (it) blocked + c else blocked - c },
                    )
                }
            }
            Footnote(
                stringResource(
                    R.string.adv_ai_status,
                    seenText(ai.lastCategory),
                    if (NotificationParser.summariesSupported) seenText(ai.lastSummary) else stringResource(R.string.adv_needs_newer),
                    seenText(ai.lastSmartReplies),
                ),
            )

            SectionHeader(stringResource(R.string.adv_link_log))
            GroupCard {
                ActionRow(stringResource(R.string.adv_share_log), Ic.Share, { report = Setup.logReport(ctx) })
                RowDivider()
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    val t = remember { SimpleDateFormat("HH:mm:ss", Locale.GERMANY) }
                    if (linkLog.isEmpty()) Text(stringResource(R.string.adv_link_empty), fontSize = 13.sp, color = C.secondary)
                    linkLog.take(40).forEach { (time, msg) ->
                        Text("${t.format(Date(time))}  $msg", fontSize = 12.sp, lineHeight = 16.sp, fontFamily = FontFamily.Monospace, color = C.text)
                    }
                }
            }

            SectionHeader(stringResource(R.string.common_history))
            GroupCard { ActionRow(stringResource(R.string.adv_clear), Ic.Minus, { confirmClear = true }, color = C.red) }
        }
    }

    report?.let { text -> ShareLogSheet(text) { report = null } }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text(stringResource(R.string.adv_clear_q)) },
            text = { Text(stringResource(R.string.adv_clear_body)) },
            confirmButton = {
                TextButton(onClick = {
                    Hub.log.clear()
                    confirmClear = false
                }) { Text(stringResource(R.string.adv_clear_yes), color = C.red) }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text(stringResource(R.string.common_cancel)) } },
            containerColor = C.card,
        )
    }
}

/** Shows exactly the text that will be shared: it can contain personal names. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ShareLogSheet(text: String, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = C.card) {
        Column(
            Modifier.padding(horizontal = 24.dp).padding(bottom = 16.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(stringResource(R.string.adv_share_log), fontSize = 24.sp, lineHeight = 29.sp, fontWeight = FontWeight.ExtraBold, color = C.text)
            Text(stringResource(R.string.adv_share_body), fontSize = 16.sp, lineHeight = 23.sp, color = C.secondary)
            Box(
                Modifier.weight(1f, fill = false).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(C.fill)
                    .verticalScroll(rememberScrollState()).padding(12.dp),
            ) {
                Text(text, fontSize = 12.sp, lineHeight = 16.sp, fontFamily = FontFamily.Monospace, color = C.text)
            }
            PrimaryButton(stringResource(R.string.adv_share), {
                onDismiss()
                Setup.shareText(ctx, text)
            }, trailing = Ic.Share)
            PlainButton(stringResource(R.string.common_cancel), onDismiss, Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun seenText(t: Long) =
    if (t == 0L) stringResource(R.string.adv_not_yet) else stringResource(R.string.adv_last, relativeTime(t))

private fun advCategoryLabel(c: String) = when (c) {
    "promotions" -> R.string.adv_cat_promotions
    "recs" -> R.string.adv_cat_recs
    "news" -> R.string.adv_cat_news
    else -> R.string.adv_cat_social
}
