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
package io.github.asdoos.wristgate.link

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GfdiTest {

    @Test
    fun writerProducesLengthAndCrcThatReaderAccepts() {
        val msg = Gfdi.Writer(Gfdi.NOTIFICATION_UPDATE).u8(0).u8(0x12).u8(0).u8(1).u32(-123456).u8(2).build()
        assertEquals(msg.size, (msg[0].toInt() and 0xFF) or ((msg[1].toInt() and 0xFF) shl 8))
        val r = Gfdi.Reader.parse(msg)
        assertEquals(Gfdi.NOTIFICATION_UPDATE, r.type)
        assertEquals(0, r.u8())
        assertEquals(0x12, r.u8())
        assertEquals(0, r.u8())
        assertEquals(1, r.u8())
        assertEquals(-123456, r.i32())
        assertEquals(2, r.u8())
        assertEquals(0, r.remaining())
    }

    @Test(expected = IllegalArgumentException::class)
    fun readerRejectsBadCrc() {
        val msg = Gfdi.status(Gfdi.CONFIGURATION, Gfdi.ACK)
        msg[msg.size - 1] = (msg[msg.size - 1] + 1).toByte()
        Gfdi.Reader.parse(msg)
    }

    @Test
    fun compactTypeIsNormalized() {
        // 0x8000 flag: type is (low byte + 5000), as the watch sends it
        val raw = Gfdi.Writer(0x8000 or (Gfdi.PROTOBUF_REQUEST - 5000)).u8(7).build()
        assertEquals(Gfdi.PROTOBUF_REQUEST, Gfdi.Reader.parse(raw).type)
    }

    @Test
    fun cobsRoundTripWithZerosAndLongRuns() {
        val inputs = listOf(
            byteArrayOf(1, 2, 3),
            byteArrayOf(0, 0, 0),
            byteArrayOf(5, 0, 6, 0),
            ByteArray(700) { (it % 251 + 1).toByte() },
            ByteArray(600) { if (it % 300 == 299) 0 else 7 },
        )
        for (input in inputs) {
            val enc = Gfdi.cobsEncode(input)
            assertEquals(0, enc.first().toInt())
            assertEquals(0, enc.last().toInt())
            val dec = Gfdi.CobsDecoder()
            // feed in BLE-sized pieces
            var out: ByteArray? = null
            var pos = 0
            while (pos < enc.size) {
                val n = minOf(20, enc.size - pos)
                val r = dec.feed(enc, pos, n)
                pos += n
                if (pos < enc.size) assertNull(r) else out = r
            }
            assertArrayEquals(input, out)
        }
    }

    @Test
    fun protobufMatchesWhatTheWatchAccepted() {
        // feature_capabilities_request sent by the proof of concept (watch answered with gncs nc_version 1)
        val gncs = Gfdi.Pb().uint(1, ((7 shl 16) or (4 shl 8) or 32).toLong())
            .str(4, "com.google.android.dialer")
        val request = Gfdi.Pb().str(3, "GarminNotify").msg(12, gncs) // bytes captured before the rename
        val smart = Gfdi.Pb().msg(13, Gfdi.Pb().msg(8, request)).build()
        assertEquals(
            "6a31422f1a0c4761726d696e4e6f74696679621f08a0881c2219636f6d2e676f6f676c652e616e64726f69642e6469616c6572",
            Gfdi.hex(smart, 1000),
        )
    }
}
