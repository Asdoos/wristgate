/*
 * Wristgate – filtered phone notifications on Garmin watches
 * Copyright (C) 2026 Wristgate contributors
 *
 * Based on the Garmin protocol implementation of Gadgetbridge
 * (https://codeberg.org/Freeyourgadget/Gadgetbridge), Copyright (C) 2023-2026 Petr Kadlec,
 * Daniele Gobbetti, José Rebelo, Thomas Kuehne and other Gadgetbridge contributors.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU Affero General Public License as published by the Free Software Foundation, either version 3
 * of the License, or (at your option) any later version. It is distributed WITHOUT ANY WARRANTY.
 * See the LICENSE file for details.
 *
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package io.github.asdoos.wristgate.gncs

import kotlin.random.Random

/**
 * Data the watch downloads in chunks via the protobuf DataTransferService (e.g. notification
 * pictures). Items expire after [maxAgeMs]. Thread-safe.
 */
class Transfers(private val maxAgeMs: Long = 10 * 60_000L) {

    sealed interface Chunk {
        class Ok(val payload: ByteArray, val isLast: Boolean) : Chunk
        data object InvalidId : Chunk
        data object InvalidOffset : Chunk
    }

    private class Item(val data: ByteArray, val created: Long)

    private val items = HashMap<Int, Item>()
    private var nextId = Random.nextInt(1, Int.MAX_VALUE / 2)

    @Synchronized
    fun register(data: ByteArray, now: Long = System.currentTimeMillis()): Int {
        items.entries.removeIf { now - it.value.created > maxAgeMs }
        val id = nextId++
        items[id] = Item(data, now)
        return id
    }

    @Synchronized
    fun chunk(id: Int, offset: Int, maxSize: Int): Chunk {
        val item = items[id] ?: return Chunk.InvalidId
        if (offset < 0 || offset > item.data.size) return Chunk.InvalidOffset
        val end = minOf(item.data.size, offset + maxOf(1, maxSize))
        // kept until it expires: the watch may ask for a chunk again
        return Chunk.Ok(item.data.copyOfRange(offset, end), isLast = end >= item.data.size)
    }

    @Synchronized
    fun size(id: Int): Int? = items[id]?.data?.size
}
