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
import android.util.LruCache
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import io.github.asdoos.wristgate.link.WatchBattery
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

// ---- text -------------------------------------------------------------------------------------------

@Composable
fun LargeTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier = modifier.padding(start = 4.dp, top = 8.dp, bottom = 12.dp).semantics { heading() },
        fontSize = 34.sp, lineHeight = 38.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.5).sp, color = C.text,
    )
}

@Composable
fun SectionHeader(text: String, modifier: Modifier = Modifier) {
    Text(
        text.uppercase(Locale.GERMANY),
        modifier = modifier.padding(start = 20.dp, end = 20.dp, top = 24.dp, bottom = 8.dp).semantics { heading() },
        fontSize = 13.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.5.sp, color = C.secondary,
    )
}

@Composable
fun Footnote(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier = modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp),
        fontSize = 13.sp, lineHeight = 18.sp, color = C.secondary,
    )
}

// ---- containers -------------------------------------------------------------------------------------

@Composable
fun GroupCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(C.card),
        content = content,
    )
}

@Composable
fun RowDivider(inset: Dp = 16.dp) {
    Box(Modifier.padding(start = inset).fillMaxWidth().height(1.dp).background(C.hairline))
}

/** Inset of the divider after a row with a 30 dp tile. */
val TileInset = 58.dp

/** Inset of the divider after a row with a 38 dp app icon. */
val AppInset = 66.dp

// ---- icons ------------------------------------------------------------------------------------------

@Composable
fun IconTile(icon: ImageVector, color: Color, size: Dp = 30.dp, iconSize: Dp = size * 0.6f) {
    Box(
        Modifier.size(size).clip(RoundedCornerShape(size * 0.27f)).background(color),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, Modifier.size(iconSize), tint = Color.White) }
}

private val iconCache = LruCache<String, ImageBitmap>(80)

/** The app's real launcher icon; a letter tile if it cannot be loaded. */
@Composable
fun AppIcon(pkg: String, label: String, size: Dp = 38.dp) {
    val ctx = LocalContext.current
    val px = with(LocalDensity.current) { size.roundToPx() }
    val key = "$pkg@$px"
    val bitmap = remember(key) {
        iconCache.get(key) ?: runCatching {
            ctx.packageManager.getApplicationIcon(pkg).toBitmap(px, px).asImageBitmap()
        }.getOrNull()?.also { iconCache.put(key, it) }
    }
    if (bitmap != null) {
        Image(bitmap, null, Modifier.size(size))
    } else {
        Box(
            Modifier.size(size).clip(RoundedCornerShape(size * 0.27f)).background(TileColors.grey),
            contentAlignment = Alignment.Center,
        ) {
            Text(label.take(1).uppercase(), color = Color.White, fontWeight = FontWeight.Bold, fontSize = (size.value * 0.45f).sp)
        }
    }
}

/** A round avatar with initials, for chats and senders. */
@Composable
fun Avatar(name: String, group: Boolean, size: Dp = 36.dp) {
    val colors = listOf(
        Color(0xFFFCE4E8) to Color(0xFF9F1239), Color(0xFFDFEAFD) to Color(0xFF1E40AF),
        Color(0xFFDDF5E5) to Color(0xFF166534), Color(0xFFFDF0D0) to Color(0xFF8A4B08),
        Color(0xFFEDE4FB) to Color(0xFF5B2BB5),
    )
    val (bg, fg) = colors[(name.lowercase().hashCode() and 0x7fffffff) % colors.size]
    Box(Modifier.size(size).clip(CircleShape).background(bg), contentAlignment = Alignment.Center) {
        if (group) Icon(Ic.People, null, Modifier.size(size * 0.5f), tint = fg)
        else Text(name.trim().take(1).uppercase(), color = fg, fontWeight = FontWeight.Bold, fontSize = 15.sp)
    }
}

// ---- rows -------------------------------------------------------------------------------------------

@Composable
fun GnSwitch(checked: Boolean, enabled: Boolean = true) {
    Switch(
        checked = checked,
        onCheckedChange = null, // the whole row toggles
        enabled = enabled,
        colors = SwitchDefaults.colors(
            checkedThumbColor = Color.White,
            checkedTrackColor = C.green,
            checkedBorderColor = C.green,
            uncheckedThumbColor = C.switchOffBorder,
            uncheckedTrackColor = C.switchOff,
            uncheckedBorderColor = C.switchOffBorder,
        ),
    )
}

@Composable
private fun RowTexts(title: String, subtitle: String?, subtitleColor: Color, titleWeight: FontWeight, modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, fontSize = 16.sp, lineHeight = 21.sp, color = C.text, fontWeight = titleWeight)
        if (!subtitle.isNullOrBlank()) Text(subtitle, fontSize = 13.sp, lineHeight = 17.sp, color = subtitleColor)
    }
}

@Composable
fun SwitchRow(
    title: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    subtitle: String? = null,
    leading: (@Composable () -> Unit)? = null,
    enabled: Boolean = true,
    titleWeight: FontWeight = FontWeight.Normal,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onChange)
            .heightIn(min = 56.dp)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        leading?.invoke()
        RowTexts(title, subtitle, C.secondary, titleWeight, Modifier.weight(1f))
        GnSwitch(checked, enabled)
    }
}

@Composable
fun NavRow(
    title: String,
    onClick: () -> Unit,
    subtitle: String? = null,
    value: String? = null,
    leading: (@Composable () -> Unit)? = null,
    subtitleColor: Color = C.secondary,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 56.dp)
            .padding(start = 16.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        leading?.invoke()
        RowTexts(title, subtitle, subtitleColor, FontWeight.Normal, Modifier.weight(1f))
        if (value != null) Text(value, fontSize = 15.sp, color = C.secondary, maxLines = 1)
        Icon(Ic.ChevronRight, null, Modifier.size(20.dp), tint = C.chevron)
    }
}

/** A blue text action inside a card, e.g. "Send a test to the watch". */
@Composable
fun ActionRow(text: String, icon: ImageVector?, onClick: () -> Unit, enabled: Boolean = true, color: Color = C.accent) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .heightIn(min = 52.dp)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        val c = if (enabled) color else C.secondary
        if (icon != null) Icon(icon, null, Modifier.size(20.dp), tint = c)
        Text(text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = c)
    }
}

/** One choice of a single-choice list, with a check mark when selected. */
@Composable
fun ChoiceRow(text: String, selected: Boolean, onClick: () -> Unit, enabled: Boolean = true) {
    Row(
        Modifier
            .fillMaxWidth()
            .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .heightIn(min = 52.dp)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text, Modifier.weight(1f), fontSize = 16.sp, color = if (enabled) C.text else C.secondary,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        )
        if (selected) Icon(Ic.Check, null, Modifier.size(22.dp), tint = C.accent)
    }
}

/** A round check box, filled when selected. */
@Composable
fun RoundCheck(checked: Boolean, enabled: Boolean = true) {
    if (checked) {
        Box(
            Modifier.size(24.dp).clip(CircleShape).background(if (enabled) C.button else C.switchOffBorder),
            contentAlignment = Alignment.Center,
        ) { Icon(Ic.Check, null, Modifier.size(14.dp), tint = Color.White) }
    } else {
        Box(Modifier.size(24.dp).clip(CircleShape).background(C.switchOffBorder).padding(2.dp).clip(CircleShape).background(C.card))
    }
}

// ---- buttons ----------------------------------------------------------------------------------------

@Composable
fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    trailing: ImageVector? = null,
) {
    Row(
        modifier
            .fillMaxWidth()
            .height(56.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(if (enabled) C.button else C.fill)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val color = if (enabled) Color.White else C.secondary
        Text(text, color = color, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        if (trailing != null) {
            Spacer(Modifier.width(8.dp))
            Icon(trailing, null, Modifier.size(20.dp), tint = color)
        }
    }
}

@Composable
fun TonalButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leading: ImageVector? = null,
    height: Dp = 48.dp,
    container: Color = C.accentSoft,
    content: Color = C.onAccentSoft,
    fontSize: TextUnit = 16.sp,
    enabled: Boolean = true,
) {
    Row(
        modifier
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(14.dp))
            .background(container)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) {
            Icon(leading, null, Modifier.size(20.dp), tint = content)
            Spacer(Modifier.width(8.dp))
        }
        Text(text, color = content, fontSize = fontSize, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, maxLines = 2)
    }
}

@Composable
fun PlainButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, color: Color = C.accent, bold: Boolean = true) {
    Box(
        modifier
            .defaultMinSize(minHeight = 48.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = color, fontSize = 16.sp, fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal)
    }
}

/** "‹ Apps": back to the previous screen. */
@Composable
fun BackLink(label: String, onBack: () -> Unit) {
    val desc = stringResource(R.string.common_back_to, label)
    Row(
        Modifier
            .padding(top = 4.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(role = Role.Button, onClick = onBack)
            .height(44.dp)
            .padding(end = 10.dp)
            .semantics { contentDescription = desc },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Ic.ChevronLeft, null, Modifier.size(26.dp), tint = C.accent)
        Text(label, color = C.accent, fontSize = 17.sp)
    }
}

/** A segmented control for 2–5 short options. */
@Composable
fun <T> Segmented(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit, enabled: Boolean = true) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(C.fill).padding(2.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        options.forEach { (value, label) ->
            val on = value == selected
            Box(
                Modifier
                    .weight(1f)
                    .height(36.dp)
                    .then(if (on) Modifier.shadow(1.dp, RoundedCornerShape(10.dp)) else Modifier)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (on) C.segmentSelected else Color.Transparent)
                    .selectable(selected = on, enabled = enabled, role = Role.RadioButton) { onSelect(value) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label, fontSize = 13.sp, maxLines = 1,
                    fontWeight = if (on) FontWeight.Bold else FontWeight.SemiBold,
                    color = if (on) C.text else C.secondary,
                )
            }
        }
    }
}

@Composable
fun Dot(color: Color, size: Dp = 10.dp) {
    Box(Modifier.size(size).clip(CircleShape).background(color))
}

/** The watch's battery: a small gauge and the percentage, orange when low, green while charging. */
@Composable
fun BatteryLabel(battery: WatchBattery, modifier: Modifier = Modifier) {
    val (fill, textColor) = when {
        battery.charging -> C.green to C.greenText
        battery.low -> C.orange to C.orangeText
        else -> C.secondary to C.secondary
    }
    val text = stringResource(if (battery.charging) R.string.battery_charging else R.string.battery_percent, battery.percent)
    val a11y = stringResource(if (battery.charging) R.string.battery_a11y_charging else R.string.battery_a11y, battery.percent)
    val outline = C.secondary
    Row(
        modifier.clearAndSetSemantics { contentDescription = a11y },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Canvas(Modifier.size(width = 23.dp, height = 12.dp)) {
            val stroke = 1.5.dp.toPx()
            val nub = 2.dp.toPx()
            val bodyWidth = size.width - nub - 0.5.dp.toPx()
            drawRoundRect(
                outline, Offset(stroke / 2, stroke / 2), Size(bodyWidth - stroke, size.height - stroke),
                CornerRadius(3.dp.toPx()), style = Stroke(stroke),
            )
            drawRoundRect(
                outline, Offset(size.width - nub, size.height * 0.3f), Size(nub, size.height * 0.4f),
                CornerRadius(1.dp.toPx()),
            )
            val inset = stroke + 1.dp.toPx()
            val level = (bodyWidth - 2 * inset) * battery.percent.coerceIn(0, 100) / 100f
            if (battery.percent > 0) {
                drawRoundRect(
                    fill, Offset(inset, inset), Size(maxOf(level, 1.5.dp.toPx()), size.height - 2 * inset),
                    CornerRadius(1.5.dp.toPx()),
                )
            }
        }
        Text(text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = textColor)
    }
}

/** A soft info box with an icon, e.g. "Android will warn you …". */
@Composable
fun InfoBox(text: String, icon: ImageVector = Ic.Info, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(C.accentSoft).padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(icon, null, Modifier.size(22.dp), tint = C.accent)
        Text(text, fontSize = 14.sp, lineHeight = 20.sp, color = C.text)
    }
}

// ---- the watch ------------------------------------------------------------------------------------------

/** A drawn round watch (200 × 260 units); [content] goes on its screen. */
@Composable
fun WatchArt(width: Dp, modifier: Modifier = Modifier, content: @Composable BoxScope.(scale: Float) -> Unit) {
    val p = C
    val scale = width.value / 200f
    Box(modifier.size(width, width * 1.3f), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(width, width * 1.3f)) {
            val s = size.width / 200f
            val strap = p.watchStrap
            val button = Color(0xFFA3A9B1)
            drawRoundRect(strap, Offset(64 * s, 0f), Size(72 * s, 64 * s), CornerRadius(16 * s))
            drawRoundRect(strap, Offset(64 * s, 196 * s), Size(72 * s, 64 * s), CornerRadius(16 * s))
            drawRoundRect(button, Offset(178 * s, 100 * s), Size(9 * s, 22 * s), CornerRadius(4 * s))
            drawRoundRect(button, Offset(178 * s, 138 * s), Size(9 * s, 22 * s), CornerRadius(4 * s))
            drawRoundRect(button, Offset(13 * s, 108 * s), Size(9 * s, 20 * s), CornerRadius(4 * s))
            val center = Offset(100 * s, 130 * s)
            drawCircle(p.watchCase, 84 * s, center)
            drawCircle(p.watchBezel, 77 * s, center)
            drawCircle(Color(0xFF0D0F12), 71 * s, center)
        }
        Box(Modifier.size(width * 0.62f), contentAlignment = Alignment.Center) { content(scale) }
    }
}

/** What a notification looks like on the watch screen. */
@Composable
fun WatchNotificationFace(scale: Float, color: Color, icon: ImageVector, title: String, text: String, button: String) {
    val d = LocalDensity.current
    fun u(v: Float) = with(d) { (v * scale).dp.toSp() }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size((26 * scale).dp).clip(CircleShape).background(color), contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size((15 * scale).dp), tint = Color.White)
        }
        Spacer(Modifier.height((8 * scale).dp))
        Text(title, color = Color.White, fontSize = u(16f), fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(text, color = Color(0xFFC9CDD3), fontSize = u(12.5f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height((7 * scale).dp))
        Box(
            Modifier.clip(RoundedCornerShape(50)).background(Color(0xFF2A2F37)).padding(horizontal = (12 * scale).dp, vertical = (4 * scale).dp),
        ) { Text(button, color = Color.White, fontSize = u(11f), fontWeight = FontWeight.SemiBold) }
    }
}

@Composable
fun WatchClockFace(scale: Float, time: String) {
    val d = LocalDensity.current
    Text(time, color = Color.White, fontSize = with(d) { (40 * scale).dp.toSp() }, fontWeight = FontWeight.Bold)
}

// ---- formatting ---------------------------------------------------------------------------------------

fun hhmm(minutes: Int): String = "%02d:%02d".format(minutes / 60, minutes % 60)

fun dayStart(ms: Long): Long = Calendar.getInstance().apply {
    timeInMillis = ms
    set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
}.timeInMillis

fun startOfToday(): Long = dayStart(System.currentTimeMillis())

/** Short time in the user's locale, e.g. "14:35" or "2:35 PM". */
fun timeText(ms: Long): String = java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(Date(ms))

/** The time as a watch shows it: "14:35" or "2:35". */
fun clockText(): String = SimpleDateFormat(pattern("jmm").replace("a", "").trim(), Locale.getDefault()).format(Date())

private fun pattern(skeleton: String, locale: Locale = Locale.getDefault()): String =
    android.text.format.DateFormat.getBestDateTimePattern(locale, skeleton)

/** "today, 12:40", "yesterday, 22:41", "27.11., 08:15". */
@Composable
fun relativeTime(ms: Long): String {
    val today = startOfToday()
    return when {
        ms >= today -> stringResource(R.string.time_today, timeText(ms))
        ms >= today - 86_400_000L -> stringResource(R.string.time_yesterday, timeText(ms))
        else -> {
            val locale = LocalConfiguration.current.locales[0]
            SimpleDateFormat(pattern("dMM", locale), locale).format(Date(ms)) + ", " + timeText(ms)
        }
    }
}

/** "Today", "Yesterday", "Friday, 27.11." for the start of a day. */
@Composable
fun dayLabel(dayStart: Long): String {
    val today = startOfToday()
    return when {
        dayStart >= today -> stringResource(R.string.day_today)
        dayStart >= today - 86_400_000L -> stringResource(R.string.day_yesterday)
        else -> {
            val locale = LocalConfiguration.current.locales[0]
            SimpleDateFormat(pattern("EEEEdMM", locale), locale).format(Date(dayStart))
        }
    }
}

/** Resolves an explanation's text in the current language. */
@Composable
fun io.github.asdoos.wristgate.data.Explain.Text.text(): String = when (this) {
    is io.github.asdoos.wristgate.data.Explain.Text.Raw -> value
    is io.github.asdoos.wristgate.data.Explain.Text.Res -> stringResource(id, *args.map { textArg(it) }.toTypedArray())
}

@Composable
private fun textArg(a: Any): Any = when (a) {
    is io.github.asdoos.wristgate.data.Explain.Text -> a.text()
    is List<*> -> a.map { textArg(it ?: "") }.joinToString(" · ")
    else -> a
}
