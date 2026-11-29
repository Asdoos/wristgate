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
package io.github.asdoos.wristgate.link

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Garmin GFDI framing: `[length u16][type u16][payload][crc u16]`, little endian, COBS-encoded on the wire.
 * Protocol knowledge ported from Gadgetbridge (AGPL-3.0) and verified with the proof of concept.
 */
object Gfdi {
    const val RESPONSE = 5000
    const val BATTERY_STATUS = 5023
    const val DEVICE_INFORMATION = 5024
    const val SYSTEM_EVENT = 5030
    const val NOTIFICATION_UPDATE = 5033
    const val NOTIFICATION_CONTROL = 5034
    const val NOTIFICATION_DATA = 5035
    const val NOTIFICATION_SUBSCRIPTION = 5036
    const val PROTOBUF_REQUEST = 5043
    const val PROTOBUF_RESPONSE = 5044
    const val CONFIGURATION = 5050
    const val CURRENT_TIME_REQUEST = 5052
    const val AUTH_NEGOTIATION = 5101

    const val ACK = 0
    const val NAK = 1
    const val UNSUPPORTED = 2

    /** System events (ordinal values). */
    const val EVENT_SYNC_READY = 8

    fun typeName(type: Int): String = when (type) {
        RESPONSE -> "RESPONSE"
        BATTERY_STATUS -> "BATTERY_STATUS"
        DEVICE_INFORMATION -> "DEVICE_INFORMATION"
        SYSTEM_EVENT -> "SYSTEM_EVENT"
        NOTIFICATION_UPDATE -> "NOTIFICATION_UPDATE"
        NOTIFICATION_CONTROL -> "NOTIFICATION_CONTROL"
        NOTIFICATION_DATA -> "NOTIFICATION_DATA"
        NOTIFICATION_SUBSCRIPTION -> "NOTIFICATION_SUBSCRIPTION"
        PROTOBUF_REQUEST -> "PROTOBUF_REQUEST"
        PROTOBUF_RESPONSE -> "PROTOBUF_RESPONSE"
        CONFIGURATION -> "CONFIGURATION"
        CURRENT_TIME_REQUEST -> "CURRENT_TIME_REQUEST"
        AUTH_NEGOTIATION -> "AUTH_NEGOTIATION"
        else -> type.toString()
    }

    // ---- CRC (Garmin nibble table) -----------------------------------------------------------

    private val CRC_TABLE = intArrayOf(
        0x0000, 0xCC01, 0xD801, 0x1400, 0xF001, 0x3C00, 0x2800, 0xE401,
        0xA001, 0x6C00, 0x7800, 0xB401, 0x5000, 0x9C01, 0x8801, 0x4400,
    )

    fun crc(start: Int, data: ByteArray, off: Int = 0, len: Int = data.size): Int {
        var crc = start
        for (i in off until off + len) {
            val b = data[i].toInt()
            crc = (((crc shr 4) and 4095) xor CRC_TABLE[crc and 15]) xor CRC_TABLE[b and 15]
            crc = (((crc shr 4) and 4095) xor CRC_TABLE[crc and 15]) xor CRC_TABLE[(b shr 4) and 15]
        }
        return crc
    }

    // ---- COBS (Garmin variant with a leading and a trailing zero) -----------------------------

    fun cobsEncode(data: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(data.size + data.size / 254 + 4)
        out.write(0)
        var pos = 0
        var lastByteWasZero = false
        while (pos < data.size) {
            var start = pos
            var zeroIndex = pos
            while (pos < data.size) {
                val c = data[pos++]
                if (c.toInt() == 0) break
                zeroIndex++
            }
            lastByteWasZero = pos > zeroIndex
            var size = zeroIndex - start
            while (size >= 0xFE) {
                out.write(0xFF)
                out.write(data, start, 0xFE)
                size -= 0xFE
                start += 0xFE
            }
            out.write(size + 1)
            out.write(data, start, size)
        }
        if (lastByteWasZero) out.write(0x01)
        out.write(0)
        return out.toByteArray()
    }

    /** Collects BLE fragments until a complete COBS frame (ending in 0x00) has arrived. */
    class CobsDecoder {
        private val buf = ByteArrayOutputStream()

        fun reset() = buf.reset()

        /** Returns a decoded message, or null while the frame is still incomplete. */
        fun feed(bytes: ByteArray, off: Int, len: Int): ByteArray? {
            if (buf.size() + len > 65536) {
                buf.reset()
                return null
            }
            buf.write(bytes, off, len)
            val b = buf.toByteArray()
            if (b.size < 4 || b[b.size - 1].toInt() != 0) return null
            buf.reset()
            if (b[0].toInt() != 0) return null
            val dec = ByteArrayOutputStream(b.size)
            var i = 1
            val end = b.size - 1
            try {
                while (i < end) {
                    val code = b[i++].toInt() and 0xFF
                    if (code == 0) break
                    for (k in 0 until code - 1) dec.write(b[i++].toInt())
                    if (code != 0xFF && i < end) dec.write(0)
                }
            } catch (e: IndexOutOfBoundsException) {
                return null
            }
            return dec.toByteArray()
        }
    }

    // ---- Outgoing messages ---------------------------------------------------------------------

    class Writer(type: Int) {
        private val out = ByteArrayOutputStream(64)

        init {
            u16(0)
            u16(type)
        }

        fun u8(v: Int) = apply { out.write(v and 0xFF) }

        fun u16(v: Int) = apply {
            out.write(v and 0xFF)
            out.write((v shr 8) and 0xFF)
        }

        fun u32(v: Int) = apply {
            u16(v and 0xFFFF)
            u16((v ushr 16) and 0xFFFF)
        }

        fun bytes(v: ByteArray) = apply { out.write(v, 0, v.size) }

        /** Length-prefixed string (u8 length, at most 255 bytes). */
        fun str(s: String) = apply {
            var x = s.toByteArray(Charsets.UTF_8)
            if (x.size > 255) x = x.copyOf(255)
            u8(x.size)
            bytes(x)
        }

        fun build(): ByteArray {
            val b = out.toByteArray()
            val len = b.size + 2
            b[0] = (len and 0xFF).toByte()
            b[1] = ((len shr 8) and 0xFF).toByte()
            val c = crc(0, b)
            return b + byteArrayOf((c and 0xFF).toByte(), ((c shr 8) and 0xFF).toByte())
        }
    }

    fun status(originalType: Int, status: Int): ByteArray =
        Writer(RESPONSE).u16(originalType).u8(status).build()

    // ---- Incoming messages ---------------------------------------------------------------------

    class Reader private constructor(val type: Int, private val p: ByteBuffer) {

        fun u8(): Int = p.get().toInt() and 0xFF
        fun u16(): Int = p.short.toInt() and 0xFFFF
        fun u32(): Long = p.int.toLong() and 0xFFFFFFFFL
        fun i32(): Int = p.int
        fun bytes(n: Int): ByteArray = ByteArray(n).also { p.get(it) }
        fun str(): String = String(bytes(u8()), Charsets.UTF_8)
        fun remaining(): Int = p.remaining()

        /** Zero-terminated string (or until the end). */
        fun zstr(): String {
            val o = ByteArrayOutputStream()
            while (p.hasRemaining()) {
                val c = p.get()
                if (c.toInt() == 0) break
                o.write(c.toInt())
            }
            return String(o.toByteArray(), Charsets.UTF_8)
        }

        companion object {
            /** Parses a decoded frame. Throws IllegalArgumentException on length or CRC errors. */
            fun parse(m: ByteArray): Reader {
                require(m.size >= 6) { "too short: ${m.size}" }
                val bb = ByteBuffer.wrap(m).order(ByteOrder.LITTLE_ENDIAN)
                val len = bb.short.toInt() and 0xFFFF
                require(len == m.size) { "length $len != ${m.size}" }
                val crcGot = (m[len - 2].toInt() and 0xFF) or ((m[len - 1].toInt() and 0xFF) shl 8)
                require(crcGot == crc(0, m, 0, len - 2)) { "bad crc" }
                var type = bb.short.toInt() and 0xFFFF
                if (type and 0x8000 != 0) type = (type and 0xFF) + 5000
                bb.limit(len - 2)
                return Reader(type, bb)
            }
        }
    }

    // ---- Minimal protobuf writer -----------------------------------------------------------------

    class Pb {
        private val out = ByteArrayOutputStream()

        private fun varint(value: Long) {
            var v = value
            while (v and 0x7FL.inv() != 0L) {
                out.write(((v and 0x7F) or 0x80).toInt())
                v = v ushr 7
            }
            out.write(v.toInt())
        }

        fun uint(field: Int, value: Long) = apply {
            varint(field.toLong() shl 3)
            varint(value)
        }

        fun bytes(field: Int, value: ByteArray) = apply {
            varint((field.toLong() shl 3) or 2)
            varint(value.size.toLong())
            out.write(value, 0, value.size)
        }

        fun str(field: Int, value: String) = bytes(field, value.toByteArray(Charsets.UTF_8))
        fun msg(field: Int, value: Pb) = bytes(field, value.build())
        fun build(): ByteArray = out.toByteArray()
    }

    /** One protobuf field: [value] for varints, [bytes] for length-delimited fields. */
    class PbField(val field: Int, val value: Long, val bytes: ByteArray?)

    /** Minimal protobuf reader (varint and length-delimited fields; fixed widths are skipped). */
    fun pbFields(b: ByteArray): List<PbField> {
        val out = ArrayList<PbField>()
        var pos = 0
        fun varint(): Long {
            var result = 0L
            var shift = 0
            while (true) {
                val c = b[pos++].toInt() and 0xFF
                result = result or ((c and 0x7F).toLong() shl shift)
                if (c and 0x80 == 0) return result
                shift += 7
            }
        }
        while (pos < b.size) {
            val key = varint()
            val field = (key ushr 3).toInt()
            when ((key and 7).toInt()) {
                0 -> out += PbField(field, varint(), null)
                1 -> pos += 8
                2 -> {
                    val len = varint().toInt()
                    out += PbField(field, 0, b.copyOfRange(pos, pos + len))
                    pos += len
                }
                5 -> pos += 4
                else -> throw IllegalArgumentException("unsupported wire type in field $field")
            }
        }
        return out
    }

    fun List<PbField>.bytes(field: Int): ByteArray? = firstOrNull { it.field == field && it.bytes != null }?.bytes

    fun List<PbField>.int(field: Int): Int? = firstOrNull { it.field == field && it.bytes == null }?.value?.toInt()

    /** Repeated varints, packed or not. */
    fun List<PbField>.ints(field: Int): List<Int> = filter { it.field == field }.flatMap { f ->
        val packed = f.bytes ?: return@flatMap listOf(f.value.toInt())
        val values = ArrayList<Int>()
        var pos = 0
        while (pos < packed.size) {
            var result = 0L
            var shift = 0
            while (true) {
                val c = packed[pos++].toInt() and 0xFF
                result = result or ((c and 0x7F).toLong() shl shift)
                if (c and 0x80 == 0) break
                shift += 7
            }
            values += result.toInt()
        }
        values
    }

    fun hex(b: ByteArray, max: Int = 64): String {
        val sb = StringBuilder()
        for (i in 0 until minOf(b.size, max)) sb.append("%02x".format(b[i].toInt() and 0xFF))
        if (b.size > max) sb.append("…(").append(b.size).append(')')
        return sb.toString()
    }
}
