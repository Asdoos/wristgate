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

import io.github.asdoos.wristgate.link.Gfdi
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Serves notifications to the watch: announces them (NOTIFICATION_UPDATE), answers the watch's
 * attribute requests with chunked NOTIFICATION_DATA uploads and reports button presses.
 * Not thread-safe: call everything on the link thread.
 */
class GncsServer(
    private val send: (ByteArray) -> Unit,
    private val appLabel: (String) -> String,
    private val log: (String) -> Unit,
    private val onAction: (WatchNotification, Int, String?) -> Unit,
    /** The notification is unknown right now but about to be sent again (a call after reconnecting). */
    private val isExpected: (Int) -> Boolean = { false },
) {
    /** [callId]: set if this is the content of an incoming call, for the connection log. */
    private class Upload(val data: ByteArray, val callId: Int?)

    private val store = LinkedHashMap<Int, WatchNotification>()
    private val pendingUploads = ArrayDeque<Upload>()
    private var upload: Upload? = null
    private var uploadOffset = 0
    private var uploadCrc = 0

    val size: Int get() = store.size

    fun get(id: Int): WatchNotification? = store[id]

    fun post(n: WatchNotification) {
        // the same call can arrive twice around a reconnect; announcing it again could ring again
        if (n.category == Gncs.CAT_INCOMING_CALL && store[n.id] == n) return
        val isUpdate = store.remove(n.id) != null
        store[n.id] = n
        while (store.size > MAX_STORED) {
            val oldest = store.keys.first()
            store.remove(oldest)?.let { sendUpdate(Gncs.UPDATE_REMOVE, it) }
        }
        sendUpdate(if (isUpdate) Gncs.UPDATE_MODIFY else Gncs.UPDATE_ADD, n)
    }

    /** Swaps the content behind an id the watch already has, without a new alert; else returns false. */
    fun replace(n: WatchNotification): Boolean {
        if (n.id !in store) return false
        post(n)
        return true
    }

    fun remove(id: Int) {
        val n = store.remove(id) ?: return
        sendUpdate(Gncs.UPDATE_REMOVE, n)
    }

    /** Forget everything (link lost); the watch drops its list on disconnect anyway. */
    fun reset() {
        store.clear()
        pendingUploads.clear()
        upload = null
    }

    private fun sendUpdate(type: Int, n: WatchNotification) {
        val count = store.values.count { it.category == n.category }
        val phoneFlags = when {
            type == Gncs.UPDATE_REMOVE -> 0
            else -> (if (n.actions.isEmpty()) 0 else Gncs.PHONE_FLAG_NEW_ACTIONS) or
                (if (n.hasImage) Gncs.PHONE_FLAG_HAS_ATTACHMENTS else 0)
        }
        send(
            Gfdi.Writer(Gfdi.NOTIFICATION_UPDATE)
                .u8(type).u8(Gncs.EVENT_FLAGS).u8(n.category).u8(count).u32(n.id).u8(phoneFlags)
                .build()
        )
    }

    private fun sendRemoved(id: Int) {
        send(
            Gfdi.Writer(Gfdi.NOTIFICATION_UPDATE)
                .u8(Gncs.UPDATE_REMOVE).u8(Gncs.EVENT_FLAGS).u8(Gncs.CAT_OTHER).u8(0).u32(id).u8(0)
                .build()
        )
    }

    // ---- requests from the watch ---------------------------------------------------------------

    fun onControl(r: Gfdi.Reader) {
        when (val cmd = r.u8()) {
            Gncs.CMD_GET_NOTIFICATION_ATTRIBUTES -> {
                val id = r.i32()
                val attrs = LinkedHashMap<Int, Int>()
                while (r.remaining() > 0) {
                    val a = r.u8()
                    var max = 0
                    when (a) {
                        Gncs.ATTR_TITLE, Gncs.ATTR_SUBTITLE, Gncs.ATTR_MESSAGE -> max = r.u16()
                        Gncs.ATTR_ACTIONS -> {
                            max = r.u16()
                            r.u8()
                        }
                    }
                    attrs[a] = max
                }
                ackControl()
                val n = store[id]
                if (n == null) {
                    log("Watch asks for unknown notification $id")
                    // like Garmin Connect: tell the watch that it is gone
                    if (!isExpected(id)) sendRemoved(id)
                    return
                }
                val callId = id.takeIf { n.category == Gncs.CAT_INCOMING_CALL }
                if (callId != null) log("Watch asks for call $id")
                startUpload(encodeAttributes(n, attrs), callId)
            }
            Gncs.CMD_GET_APP_ATTRIBUTES -> {
                val app = r.zstr()
                val o = ByteArrayOutputStream()
                o.write(Gncs.CMD_GET_APP_ATTRIBUTES)
                o.writeBytes(app.toByteArray(Charsets.UTF_8))
                o.write(0)
                while (r.remaining() > 0) {
                    val a = r.u8()
                    if (a == 0) writeAttr(o, 0, appLabel(app).toByteArray(Charsets.UTF_8))
                }
                ackControl()
                startUpload(o.toByteArray())
            }
            Gncs.CMD_PERFORM_ACTION -> {
                val id = r.i32()
                val action = r.u8()
                val text = if (r.remaining() > 0) r.zstr() else null
                ackControl()
                val n = store[id]
                if (n == null) {
                    log("Action ${Gncs.actionName(action)} for unknown notification $id")
                    return
                }
                onAction(n, action, text)
            }
            Gncs.CMD_PERFORM_LEGACY_ACTION -> {
                val id = r.i32()
                val action = r.u8()
                ackControl()
                log("Old action $action for notification $id ignored")
            }
            else -> {
                ackControl()
                log("Unknown GNCS command $cmd")
            }
        }
    }

    /** The watch acknowledged a NOTIFICATION_DATA chunk. */
    fun onDataStatus(status: Int, transfer: Int) {
        if (upload == null) return
        if (status == Gfdi.ACK && transfer == 0) {
            sendNextChunk()
        } else {
            log("Watch cancels the transfer (status $status, transfer $transfer)")
            upload = null
            startNextUpload()
        }
    }

    private fun ackControl() {
        send(Gfdi.Writer(Gfdi.RESPONSE).u16(Gfdi.NOTIFICATION_CONTROL).u8(Gfdi.ACK).u8(0).u8(0).build())
    }

    private fun encodeAttributes(n: WatchNotification, attrs: Map<Int, Int>): ByteArray {
        val o = ByteArrayOutputStream()
        o.write(Gncs.CMD_GET_NOTIFICATION_ATTRIBUTES)
        writeInt(o, n.id)
        var sizeRequested = false
        for ((a, max) in attrs) {
            if (a == Gncs.ATTR_MESSAGE_SIZE) {
                sizeRequested = true
                continue
            }
            writeAttr(o, a, attrValue(n, a, max))
        }
        // MESSAGE_SIZE always goes last, like Garmin Connect and Gadgetbridge do it
        if (sizeRequested) writeAttr(o, Gncs.ATTR_MESSAGE_SIZE, attrValue(n, Gncs.ATTR_MESSAGE_SIZE, 0))
        return o.toByteArray()
    }

    private fun attrValue(n: WatchNotification, attr: Int, max: Int): ByteArray {
        val s = when (attr) {
            Gncs.ATTR_APP_IDENTIFIER -> n.app
            Gncs.ATTR_TITLE -> n.title
            Gncs.ATTR_SUBTITLE -> n.subtitle
            Gncs.ATTR_MESSAGE -> n.message
            Gncs.ATTR_MESSAGE_SIZE -> n.message.length.toString()
            Gncs.ATTR_DATE -> SimpleDateFormat("yyyyMMdd'T'HHmmss", Locale.ROOT).format(Date(n.whenMs))
            Gncs.ATTR_ACTIONS -> return encodeActions(n.actions)
            Gncs.ATTR_MEDIA_OBJECT_COUNT -> if (n.hasImage) "1" else "0"
            Gncs.ATTR_CONVERSATION_ID -> n.conversationId
            else -> ""
        }
        return truncate(s, max).toByteArray(Charsets.UTF_8)
    }

    private fun encodeActions(actions: List<WatchAction>): ByteArray {
        if (actions.isEmpty()) return ByteArray(4)
        val o = ByteArrayOutputStream()
        o.write(actions.size)
        for (a in actions) {
            val l = a.label.toByteArray(Charsets.UTF_8).let { if (it.size > 255) it.copyOf(255) else it }
            o.write(a.code)
            o.write(a.icon)
            o.write(l.size)
            o.writeBytes(l)
        }
        return o.toByteArray()
    }

    private fun startUpload(data: ByteArray, callId: Int? = null) {
        pendingUploads.addLast(Upload(data, callId))
        if (upload == null) startNextUpload()
    }

    private fun startNextUpload() {
        val next = pendingUploads.removeFirstOrNull() ?: return
        upload = next
        uploadOffset = 0
        uploadCrc = 0
        sendNextChunk()
    }

    private fun sendNextChunk() {
        val current = upload ?: return
        val data = current.data
        if (uploadOffset >= data.size) {
            current.callId?.let { log("Watch received call $it") }
            upload = null
            startNextUpload()
            return
        }
        val n = minOf(CHUNK, data.size - uploadOffset)
        val chunk = data.copyOfRange(uploadOffset, uploadOffset + n)
        uploadCrc = Gfdi.crc(uploadCrc, chunk)
        send(
            Gfdi.Writer(Gfdi.NOTIFICATION_DATA)
                .u16(data.size).u16(uploadCrc).u16(uploadOffset).bytes(chunk)
                .build()
        )
        uploadOffset += n
    }

    companion object {
        private const val MAX_STORED = 64
        private const val CHUNK = 300

        /** Cuts at [max] characters (0 = unlimited) without splitting a surrogate pair. */
        fun truncate(s: String, max: Int): String {
            if (max <= 0 || s.length <= max) return s
            var end = max
            if (Character.isHighSurrogate(s[end - 1])) end--
            return s.substring(0, end)
        }

        private fun writeAttr(o: ByteArrayOutputStream, attr: Int, value: ByteArray) {
            o.write(attr)
            o.write(value.size and 0xFF)
            o.write((value.size shr 8) and 0xFF)
            o.writeBytes(value)
        }

        private fun writeInt(o: ByteArrayOutputStream, v: Int) {
            o.write(v and 0xFF)
            o.write((v shr 8) and 0xFF)
            o.write((v shr 16) and 0xFF)
            o.write((v ushr 24) and 0xFF)
        }
    }
}
