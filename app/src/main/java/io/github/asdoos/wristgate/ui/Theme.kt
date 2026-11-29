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

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/** The app's own calm palette (no dynamic colors): grouped grey background, white cards, one blue. */
@Immutable
data class Palette(
    val background: Color,
    val card: Color,
    val text: Color,
    val secondary: Color,
    val hairline: Color,
    /** Links, selected tabs, icons. */
    val accent: Color,
    /** Filled buttons (white text on it). */
    val button: Color,
    val accentSoft: Color,
    val onAccentSoft: Color,
    val green: Color,
    val greenText: Color,
    val greenSoft: Color,
    val orange: Color,
    val orangeText: Color,
    val orangeSoft: Color,
    val onOrangeSoft: Color,
    val red: Color,
    val switchOff: Color,
    val switchOffBorder: Color,
    val chevron: Color,
    val fill: Color,
    val segmentSelected: Color,
    val watchCase: Color,
    val watchBezel: Color,
    val watchStrap: Color,
    val dark: Boolean,
)

val LightPalette = Palette(
    background = Color(0xFFF2F3F5),
    card = Color(0xFFFFFFFF),
    text = Color(0xFF111318),
    secondary = Color(0xFF5B616B),
    hairline = Color(0xFFECEEF1),
    accent = Color(0xFF1D63D8),
    button = Color(0xFF1D63D8),
    accentSoft = Color(0xFFEEF3FD),
    onAccentSoft = Color(0xFF1D63D8),
    green = Color(0xFF1E9E62),
    greenText = Color(0xFF17784B),
    greenSoft = Color(0xFFE7F5EE),
    orange = Color(0xFFE07400),
    orangeText = Color(0xFFB25000),
    orangeSoft = Color(0xFFFFF1E3),
    onOrangeSoft = Color(0xFF9A4500),
    red = Color(0xFFC62828),
    switchOff = Color(0xFFE6E8EC),
    switchOffBorder = Color(0xFF8E949C),
    chevron = Color(0xFF8E949C),
    fill = Color(0xFFE4E6EA),
    segmentSelected = Color(0xFFFFFFFF),
    watchCase = Color(0xFFCBD0D6),
    watchBezel = Color(0xFF3A3F47),
    watchStrap = Color(0xFF2B2F36),
    dark = false,
)

val DarkPalette = Palette(
    background = Color(0xFF0E0F11),
    card = Color(0xFF1C1D21),
    text = Color(0xFFF2F3F5),
    secondary = Color(0xFFA3A9B3),
    hairline = Color(0xFF2C2E33),
    accent = Color(0xFF7AA8FF),
    button = Color(0xFF2F6BDB),
    accentSoft = Color(0xFF1B2A44),
    onAccentSoft = Color(0xFF9DBEFF),
    green = Color(0xFF2FB574),
    greenText = Color(0xFF4CCB8A),
    greenSoft = Color(0xFF15301F),
    orange = Color(0xFFF08A24),
    orangeText = Color(0xFFF5A35B),
    orangeSoft = Color(0xFF3A2612),
    onOrangeSoft = Color(0xFFF7B474),
    red = Color(0xFFFF6B6B),
    switchOff = Color(0xFF2C2E33),
    switchOffBorder = Color(0xFF8E949C),
    chevron = Color(0xFF7D838C),
    fill = Color(0xFF2C2E33),
    segmentSelected = Color(0xFF3C3F46),
    watchCase = Color(0xFF8C929A),
    watchBezel = Color(0xFF3A3F47),
    watchStrap = Color(0xFF3A3E46),
    dark = true,
)

val LocalPalette = staticCompositionLocalOf { LightPalette }

/** Shortcut: `C.accent`. */
val C: Palette
    @Composable get() = LocalPalette.current

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    val p = if (isSystemInDarkTheme()) DarkPalette else LightPalette
    val scheme = if (p.dark) {
        darkColorScheme(
            primary = p.button, onPrimary = Color.White, background = p.background, onBackground = p.text,
            surface = p.card, onSurface = p.text, onSurfaceVariant = p.secondary, surfaceContainerHigh = p.card,
            surfaceContainer = p.card, surfaceContainerLow = p.card, outline = p.switchOffBorder, error = p.red,
            primaryContainer = p.accentSoft, onPrimaryContainer = p.onAccentSoft,
        )
    } else {
        lightColorScheme(
            primary = p.button, onPrimary = Color.White, background = p.background, onBackground = p.text,
            surface = p.card, onSurface = p.text, onSurfaceVariant = p.secondary, surfaceContainerHigh = p.card,
            surfaceContainer = p.card, surfaceContainerLow = p.card, outline = p.switchOffBorder, error = p.red,
            primaryContainer = p.accentSoft, onPrimaryContainer = p.onAccentSoft,
        )
    }
    CompositionLocalProvider(LocalPalette provides p) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}

/** App tile colors for icons drawn by us (calls, settings rows). */
object TileColors {
    val green = Color(0xFF1E9E62)
    val blue = Color(0xFF1D63D8)
    val indigo = Color(0xFF4F46E5)
    val slate = Color(0xFF475569)
    val pink = Color(0xFFDB2777)
    val orange = Color(0xFFEA580C)
    val teal = Color(0xFF0D9488)
    val purple = Color(0xFF7C3AED)
    val grey = Color(0xFF64748B)
    val dark = Color(0xFF3A404A)
    val watch = Color(0xFF2B2F36)
}
