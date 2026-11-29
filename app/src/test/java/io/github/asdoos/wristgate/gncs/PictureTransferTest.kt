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
package io.github.asdoos.wristgate.gncs

import io.github.asdoos.wristgate.link.Gfdi
import io.github.asdoos.wristgate.link.Gfdi.bytes
import io.github.asdoos.wristgate.link.Gfdi.int
import io.github.asdoos.wristgate.link.Gfdi.ints
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PictureTransferTest {

    @Test
    fun readsANestedMediaRequest() {
        // Smart { gncs_service(49) { media_request(1) { uid, index, attributes { 454, 454, 30000, 80 }, types [JPEG] } } }
        val attrs = Gfdi.Pb().uint(1, 454).uint(2, 454).uint(3, 30000).uint(4, 80)
        val request = Gfdi.Pb().uint(1, 123456789).uint(2, 0).msg(3, attrs).uint(4, 1)
        val smart = Gfdi.Pb().msg(49, Gfdi.Pb().msg(1, request)).build()

        val gncs = Gfdi.pbFields(smart).bytes(49)!!
        val mr = Gfdi.pbFields(Gfdi.pbFields(gncs).bytes(1)!!)
        assertEquals(123456789, mr.int(1))
        assertEquals(0, mr.int(2))
        val a = Gfdi.pbFields(mr.bytes(3)!!)
        assertEquals(listOf(454, 454, 30000, 80), (1..4).map { a.int(it) })
        assertEquals(listOf(1), mr.ints(4))
        assertNull(mr.bytes(9))
    }

    @Test
    fun packedRepeatedEnums() {
        val packed = Gfdi.Pb().bytes(4, byteArrayOf(0, 1)).build() // [PNG, JPEG] packed
        assertEquals(listOf(0, 1), Gfdi.pbFields(packed).ints(4))
    }

    @Test
    fun largeVarintsAndSkippedFixedFields() {
        val b = Gfdi.Pb().uint(1, 0xFFFFFFFFL).build() + byteArrayOf(0x15, 1, 2, 3, 4) + Gfdi.Pb().uint(3, 7).build()
        val f = Gfdi.pbFields(b)
        assertEquals(0xFFFFFFFFL, f.first { it.field == 1 }.value)
        assertEquals(7, f.int(3))
    }

    @Test
    fun transferChunksUntilTheEnd() {
        val t = Transfers()
        val data = ByteArray(1000) { it.toByte() }
        val id = t.register(data)
        val out = java.io.ByteArrayOutputStream()
        var offset = 0
        var last = false
        while (!last) {
            val c = t.chunk(id, offset, 440) as Transfers.Chunk.Ok
            out.write(c.payload)
            offset += c.payload.size
            last = c.isLast
        }
        assertArrayEquals(data, out.toByteArray())
        // the watch may ask again
        assertTrue(t.chunk(id, 880, 440) is Transfers.Chunk.Ok)
        assertEquals(Transfers.Chunk.InvalidOffset, t.chunk(id, 2000, 440))
        assertEquals(Transfers.Chunk.InvalidId, t.chunk(id + 1, 0, 440))
    }

    @Test
    fun transfersExpire() {
        val t = Transfers(maxAgeMs = 1000)
        val old = t.register(ByteArray(10), now = 0)
        t.register(ByteArray(10), now = 5000) // registering cleans up
        assertEquals(Transfers.Chunk.InvalidId, t.chunk(old, 0, 10))
    }

    @Test
    fun picturesAreFlaggedForTheWatch() {
        val sent = mutableListOf<Gfdi.Reader>()
        val server = GncsServer({ sent += Gfdi.Reader.parse(it) }, { it }, {}, { _, _, _ -> })
        val n = WatchNotification(1, "k", "app", "t", "", "m", 0, Gncs.CAT_SMS, emptyList(), hasImage = true)
        server.post(n)
        val m = sent.single()
        repeat(8) { m.u8() } // type, flags, category, count, id (4)
        assertEquals(Gncs.PHONE_FLAG_HAS_ATTACHMENTS, m.u8())
        sent.clear()
        server.post(n.copy(id = 2, hasImage = false))
        val m2 = sent.single()
        repeat(8) { m2.u8() }
        assertFalse(m2.u8() and Gncs.PHONE_FLAG_HAS_ATTACHMENTS != 0)
    }
}
