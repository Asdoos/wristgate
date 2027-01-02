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
package io.github.asdoos.wristgate.notify

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.Icon
import android.net.Uri
import androidx.core.graphics.drawable.toBitmap
import androidx.core.graphics.scale
import java.io.ByteArrayOutputStream

/** Where a notification's picture comes from. */
sealed interface ImageRef {
    /** A picture in the last chat message (MessagingStyle data URI). */
    data class FromUri(val uri: Uri) : ImageRef

    /** BigPictureStyle picture. */
    data class FromBitmap(val bitmap: Bitmap) : ImageRef
    data class FromIcon(val icon: Icon) : ImageRef
}

/**
 * Pictures for the watch: loaded when the notification is forwarded (URI grants may not last),
 * kept for the newest few watch notifications, encoded on request in the size the watch asks for.
 */
class Images {
    private val cache = object : LinkedHashMap<Int, Bitmap>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, Bitmap>?) = size > MAX_CACHED
    }

    @Synchronized
    fun put(watchId: Int, bitmap: Bitmap) {
        cache[watchId] = bitmap
    }

    @Synchronized
    fun get(watchId: Int): Bitmap? = cache[watchId]

    @Synchronized
    fun remove(watchId: Int) {
        cache.remove(watchId)
    }

    companion object {
        private const val MAX_CACHED = 6
        private const val MAX_SIDE = 800

        fun load(ctx: Context, ref: ImageRef): Bitmap? = when (ref) {
            is ImageRef.FromBitmap -> shrink(ref.bitmap)
            is ImageRef.FromIcon -> ref.icon.loadDrawable(ctx)?.toBitmap()?.let(::shrink)
            is ImageRef.FromUri -> {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                ctx.contentResolver.openInputStream(ref.uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
                var sample = 1
                while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= MAX_SIDE) sample *= 2
                val opts = BitmapFactory.Options().apply { inSampleSize = sample }
                ctx.contentResolver.openInputStream(ref.uri)?.use { BitmapFactory.decodeStream(it, null, opts) }?.let(::shrink)
            }
        }

        private fun shrink(b: Bitmap): Bitmap {
            val side = maxOf(b.width, b.height)
            if (side <= MAX_SIDE) return b
            val f = MAX_SIDE.toFloat() / side
            return b.scale((b.width * f).toInt().coerceAtLeast(1), (b.height * f).toInt().coerceAtLeast(1))
        }

        /**
         * Scales to the width the watch asked for (like Gadgetbridge) and compresses until it fits
         * [maxBytes]: first lower quality, then smaller.
         */
        fun encode(b: Bitmap, width: Int, maxBytes: Int, quality: Int, jpeg: Boolean): ByteArray {
            val startQuality = if (quality in 1..100) quality else 75
            // never enlarge: small contact pictures would only get blurry
            var w = (if (width > 0) width else 240).coerceAtMost(b.width)
            var q = startQuality
            while (true) {
                val h = (b.height.toLong() * w / b.width).toInt().coerceIn(1, w * 3)
                val scaled = b.scale(w, h)
                val out = ByteArrayOutputStream()
                scaled.compress(if (jpeg) Bitmap.CompressFormat.JPEG else Bitmap.CompressFormat.PNG, q, out)
                if (maxBytes <= 0 || out.size() <= maxBytes || w <= 32) return out.toByteArray()
                if (jpeg && q > 30) {
                    q -= 15
                } else {
                    w = (w * 0.8).toInt()
                    q = startQuality
                }
            }
        }
    }
}
