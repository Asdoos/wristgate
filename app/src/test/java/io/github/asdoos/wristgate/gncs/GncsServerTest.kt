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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

class GncsServerTest {

    private val sent = mutableListOf<Gfdi.Reader>()
    private val logged = mutableListOf<String>()
    private var expected: Int? = null
    private var action: Triple<Int, Int, String?>? = null
    private val server = GncsServer(
        send = { sent += Gfdi.Reader.parse(it) },
        appLabel = { "Label of $it" },
        log = { logged += it },
        onAction = { n, a, t -> action = Triple(n.id, a, t) },
        isExpected = { it == expected },
    )

    private fun notification(id: Int, message: String = "Hello world") = WatchNotification(
        id = id, key = "k$id", app = "com.example", title = "Title", subtitle = "", message = message,
        whenMs = 0L, category = Gncs.CAT_SMS,
        actions = listOf(WatchAction(Gncs.ACTION_DISMISS, "Dismiss", Gncs.ICON_LEFT)),
        conversationId = "conv-$id",
    )

    /** What the Venu 3S asked for in the proof of concept. */
    private fun attributeRequest(id: Int): Gfdi.Reader = Gfdi.Reader.parse(
        Gfdi.Writer(Gfdi.NOTIFICATION_CONTROL).u8(0).u32(id)
            .u8(0).u8(5).u8(1).u16(43).u8(2).u16(43).u8(3).u16(83).u8(127).u16(1330).u8(1).u8(129).u8(4)
            .build()
    )

    @Test
    fun announcesWithCategoryCountAndActionsFlag() {
        server.post(notification(42))
        val m = sent.single()
        assertEquals(Gfdi.NOTIFICATION_UPDATE, m.type)
        assertEquals(Gncs.UPDATE_ADD, m.u8())
        assertEquals(Gncs.EVENT_FLAGS, m.u8())
        assertEquals(Gncs.CAT_SMS, m.u8())
        assertEquals(1, m.u8())
        assertEquals(42, m.i32())
        assertEquals(Gncs.PHONE_FLAG_NEW_ACTIONS, m.u8())

        sent.clear()
        server.post(notification(42, "changed"))
        assertEquals(Gncs.UPDATE_MODIFY, sent.single().u8())

        sent.clear()
        server.remove(42)
        assertEquals(Gncs.UPDATE_REMOVE, sent.single().u8())
    }

    @Test
    fun replacingNeverAlerts() {
        server.replace(notification(42)) // e.g. after a reconnect: the watch no longer has it
        assertTrue(sent.isEmpty())
        server.post(notification(42))
        sent.clear()
        server.replace(notification(42).copy(key = "other"))
        assertEquals(Gncs.UPDATE_MODIFY, sent.single().u8())
        assertEquals("other", server.get(42)?.key)
    }

    private fun call(id: Int, caller: String = "Anna") =
        notification(id, caller).copy(category = Gncs.CAT_INCOMING_CALL, app = Gncs.APP_INCOMING_CALL)

    @Test
    fun sameCallIsAnnouncedOncePerSession() {
        server.post(call(5))
        server.post(call(5))
        assertEquals(Gncs.UPDATE_ADD, sent.single().u8())

        // new session: the watch has forgotten it, so it is announced as new
        sent.clear()
        server.reset()
        server.post(call(5))
        assertEquals(Gncs.UPDATE_ADD, sent.single().u8())

        // the phone found the caller's name
        sent.clear()
        server.post(call(5, "Anna Smith"))
        assertEquals(Gncs.UPDATE_MODIFY, sent.single().u8())
    }

    @Test
    fun logsHowFarACallGot() {
        server.post(call(5))
        sent.clear()
        server.onControl(attributeRequest(5))
        assertEquals(listOf("Watch asks for call 5"), logged)
        collectUpload()
        assertEquals("Watch received call 5", logged.last())
    }

    @Test
    fun unknownNotificationsAreRemovedFromTheWatch() {
        server.onControl(attributeRequest(8))
        assertEquals(2, sent.size) // acknowledgement, then the removal
        val m = sent[1]
        assertEquals(Gfdi.NOTIFICATION_UPDATE, m.type)
        assertEquals(Gncs.UPDATE_REMOVE, m.u8())
        repeat(3) { m.u8() }
        assertEquals(8, m.i32())

        // a call that is about to be sent again stays
        sent.clear()
        expected = 8
        server.onControl(attributeRequest(8))
        assertEquals(Gfdi.RESPONSE, sent.single().type)
    }

    @Test
    fun answersAttributeRequestWithMessageSizeLast() {
        server.post(notification(7))
        sent.clear()
        server.onControl(attributeRequest(7))

        val ack = sent[0]
        assertEquals(Gfdi.RESPONSE, ack.type)
        assertEquals(Gfdi.NOTIFICATION_CONTROL, ack.u16())

        val data = collectUpload()
        val r = java.nio.ByteBuffer.wrap(data).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        assertEquals(0, r.get().toInt())
        assertEquals(7, r.int)
        val attrs = mutableListOf<Pair<Int, String>>()
        while (r.hasRemaining()) {
            val a = r.get().toInt() and 0xFF
            val len = r.short.toInt() and 0xFFFF
            val v = ByteArray(len).also { r.get(it) }
            attrs += a to String(v, Charsets.UTF_8)
        }
        assertEquals(listOf(0, 5, 1, 2, 3, 127, 129, 4), attrs.map { it.first })
        assertEquals("com.example", attrs[0].second)
        assertEquals("Title", attrs[2].second)
        assertEquals("Hello world", attrs[4].second)
        assertEquals("conv-7", attrs[6].second) // 129 = CONVERSATION_ID
        assertEquals("11", attrs.last().second) // length of "Hello world"
    }

    @Test
    fun longMessagesAreChunkedAndTruncatedToRequestedLength() {
        server.post(notification(9, "x".repeat(1000)))
        sent.clear()
        server.onControl(
            Gfdi.Reader.parse(Gfdi.Writer(Gfdi.NOTIFICATION_CONTROL).u8(0).u32(9).u8(3).u16(700).u8(4).build())
        )
        val data = collectUpload()
        // cmd + id + (attr, len, 700 bytes) + (attr, len, "1000")
        assertEquals(1 + 4 + 3 + 700 + 3 + 4, data.size)
    }

    @Test
    fun appNameRequest() {
        sent.clear()
        server.onControl(
            Gfdi.Reader.parse(
                Gfdi.Writer(Gfdi.NOTIFICATION_CONTROL).u8(1).bytes("com.example".toByteArray()).u8(0).u8(0).build()
            )
        )
        val data = collectUpload()
        assertTrue(String(data, Charsets.UTF_8).contains("Label of com.example"))
    }

    @Test
    fun watchActionsAreReported() {
        server.post(notification(5))
        server.onControl(Gfdi.Reader.parse(Gfdi.Writer(Gfdi.NOTIFICATION_CONTROL).u8(128).u32(5).u8(98).build()))
        assertEquals(Triple(5, Gncs.ACTION_DISMISS, null), action)

        action = null
        server.onControl(Gfdi.Reader.parse(Gfdi.Writer(Gfdi.NOTIFICATION_CONTROL).u8(128).u32(999).u8(98).build()))
        assertNull(action)
    }

    @Test
    fun truncateKeepsSurrogatePairsIntact() {
        assertEquals("ab", GncsServer.truncate("ab😀", 3))
        assertEquals("ab😀", GncsServer.truncate("ab😀", 4))
        assertEquals("abc", GncsServer.truncate("abc", 0))
    }

    /** Plays the watch: acknowledges every NOTIFICATION_DATA chunk and joins the payloads. */
    private fun collectUpload(): ByteArray {
        val out = ByteArrayOutputStream()
        var expectedCrc = 0
        var handled = 0
        while (true) {
            val chunks = sent.filter { it.type == Gfdi.NOTIFICATION_DATA }
            if (chunks.size == handled) break
            val c = chunks[handled++]
            val total = c.u16()
            val crc = c.u16()
            val offset = c.u16()
            assertEquals(out.size(), offset)
            val payload = c.bytes(c.remaining())
            expectedCrc = Gfdi.crc(expectedCrc, payload)
            assertEquals(expectedCrc, crc)
            assertTrue(payload.size <= 300)
            out.write(payload)
            assertTrue(out.size() <= total)
            server.onDataStatus(Gfdi.ACK, 0)
        }
        return out.toByteArray()
    }
}
