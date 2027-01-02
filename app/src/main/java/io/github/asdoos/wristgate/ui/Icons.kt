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

import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** Line icons (24 × 24, stroke 2) drawn for this app, same as in the mockups. */
object Ic {
    private fun circle(cx: Float, cy: Float, r: Float) =
        "M${cx - r},${cy}a$r,$r 0 1,0 ${2 * r},0a$r,$r 0 1,0 ${-2 * r},0"

    private fun rect(x: Float, y: Float, w: Float, h: Float, rx: Float) =
        "M${x + rx},${y}h${w - 2 * rx}a$rx,$rx 0 0 1 $rx,$rx" +
            "v${h - 2 * rx}a$rx,$rx 0 0 1 ${-rx},$rx" +
            "h${-(w - 2 * rx)}a$rx,$rx 0 0 1 ${-rx},${-rx}" +
            "v${-(h - 2 * rx)}a$rx,$rx 0 0 1 $rx,${-rx}z"

    private fun icon(name: String, vararg paths: String, width: Float = 2f): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            paths.forEach {
                addPath(
                    pathData = addPathNodes(it),
                    stroke = SolidColor(androidx.compose.ui.graphics.Color.Black),
                    strokeLineWidth = width,
                    strokeLineCap = StrokeCap.Round,
                    strokeLineJoin = StrokeJoin.Round,
                )
            }
        }.build()

    val ChevronRight = icon("chevronRight", "M9 6l6 6-6 6")
    val ChevronLeft = icon("chevronLeft", "M15 6l-6 6 6 6")
    val Check = icon("check", "M5 12.5l4.5 4.5L19 7.5", width = 2.6f)
    val Person = icon("person", circle(12f, 8f, 4f), "M4 21a8 8 0 0 1 16 0")
    val People = icon("people", circle(9f, 8f, 3.5f), "M2.5 20a6.5 6.5 0 0 1 13 0", "M16 4.5a3.5 3.5 0 0 1 0 7M18 14a6.5 6.5 0 0 1 3.5 6")
    val Moon = icon("moon", "M20 14.5A8 8 0 1 1 9.5 4a6.5 6.5 0 0 0 10.5 10.5z")
    val Sun = icon("sun", circle(12f, 12f, 4f), "M12 2v2M12 20v2M4.9 4.9l1.4 1.4M17.7 17.7l1.4 1.4M2 12h2M20 12h2M4.9 19.1l1.4-1.4M17.7 6.3l1.4-1.4")
    val Reply = icon("reply", "M10 8L5 12l5 4", "M5 12h9a5 5 0 0 1 5 5v1")
    val Watch = icon("watch", circle(12f, 12f, 6f), "M9 6.8L9.5 3h5l.5 3.8M9 17.2l.5 3.8h5l.5-3.8", "M12 10v2l1.5 1")
    val Shield = icon("shield", "M12 3l8 3v6c0 4.5-3.4 8.3-8 9-4.6-.7-8-4.5-8-9V6z", "M8.5 12l2.5 2.5 4.5-5")
    val ShieldMinus = icon("shieldMinus", "M12 3l9 4v5c0 4.5-3.8 8.3-9 9-5.2-.7-9-4.5-9-9V7z", "M8 12h8")
    val Info = icon("info", circle(12f, 12f, 9f), "M12 11v5M12 8h0")
    val External = icon("external", "M7 17L17 7M8 7h9v9")
    val Activity = icon("activity", "M3 12h4l3-8 4 16 3-8h4")
    val Phone = icon("phone", "M5 4h4l2 5-2.5 1.5a11 11 0 0 0 5 5L15 13l5 2v4a2 2 0 0 1-2 2A16 16 0 0 1 3 6a2 2 0 0 1 2-2")
    val Chat = icon("chat", "M21 12a8 8 0 0 1-11.8 7L4 20l1.1-4.6A8 8 0 1 1 21 12z")
    val Search = icon("search", circle(11f, 11f, 7f), "M20 20l-3.5-3.5")
    val Home = icon("home", "M3 11l9-8 9 8", "M5 10v10h14V10")
    val Grid = icon("grid", rect(4f, 4f, 7f, 7f, 2f), rect(13f, 4f, 7f, 7f, 2f), rect(4f, 13f, 7f, 7f, 2f), rect(13f, 13f, 7f, 7f, 2f))
    val Sliders = icon("sliders", "M4 6h9M17 6h3M4 12h3M11 12h9M4 18h11M19 18h1", circle(15f, 6f, 2f), circle(9f, 12f, 2f), circle(17f, 18f, 2f))
    val Bell = icon("bell", "M6 16V11a6 6 0 0 1 12 0v5l2 2H4z", "M10 20a2 2 0 0 0 4 0")
    val BellOff = icon("bellOff", "M6 16V11a6 6 0 0 1 9.5-4.9M18 11v5l2 2H8", "M10 20a2 2 0 0 0 4 0", "M3 3l18 18")
    val Minus = icon("minus", circle(12f, 12f, 9f), "M8 12h8")
    val Layers = icon("layers", "M12 3l9 5-9 5-9-5z", "M3 13l9 5 9-5")
    val Lock = icon("lock", rect(5f, 11f, 14f, 10f, 2f), "M8 11V7a4 4 0 0 1 8 0v4")
    val Type = icon("type", "M5 6h14M12 6v13M9 19h6")
    val Photo = icon("photo", rect(3f, 4f, 18f, 16f, 3f), circle(9f, 10f, 2f), "M21 16l-5-5-9 9")
    val Copy = icon("copy", rect(8f, 8f, 12f, 12f, 2f), "M16 8V6a2 2 0 0 0-2-2H6a2 2 0 0 0-2 2v8a2 2 0 0 0 2 2h2")
    val Lines = icon("lines", "M4 6h16M4 11h16M4 16h9")
    val History = icon("history", "M3 12a9 9 0 1 0 3-6.7L3 8", "M3 3v5h5", "M12 7v5l3 2")
    val Cloud = icon("cloud", "M7 18a5 5 0 0 1-.5-10A6 6 0 0 1 18 9a4.5 4.5 0 0 1-1 9", "M12 12v8M9 15l3-3 3 3")
    val Help = icon("help", circle(12f, 12f, 9f), "M9.5 9a2.5 2.5 0 1 1 3.5 2.3c-.7.3-1 .9-1 1.7M12 17h0")
    val Terminal = icon("terminal", "M4 17l6-5-6-5M12 19h8")
    val Send = icon("send", "M21 3L10 14", "M21 3l-7 18-4-7-7-4z")
    val Share = icon("share", "M12 15V3M8 7l4-4 4 4", "M5 12v7a2 2 0 0 0 2 2h10a2 2 0 0 0 2-2v-7")
    val Plus = icon("plus", "M12 5v14M5 12h14")
    val Refresh = icon("refresh", "M20 11a8 8 0 1 0-2.3 5.7", "M20 4v7h-7")
    val Bluetooth = icon("bluetooth", "M7 7l10 10-5 4V3l5 4L7 17")
}
