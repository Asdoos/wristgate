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

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Log
import io.github.asdoos.wristgate.R
import io.github.asdoos.wristgate.gncs.Gncs
import io.github.asdoos.wristgate.gncs.GncsServer
import io.github.asdoos.wristgate.gncs.Transfers
import io.github.asdoos.wristgate.gncs.WatchNotification
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

/**
 * Our own Multi-Link client next to Garmin Connect: registers a GFDI handle on a free Multi-Link
 * characteristic, does the GFDI handshake and serves notifications via [GncsServer].
 * All state lives on one HandlerThread; the public methods may be called from any thread.
 */
@SuppressLint("MissingPermission")
class WatchLink(context: Context, private val listener: Listener) {

    enum class State { STOPPED, WAITING, CONNECTING, READY }

    interface Listener {
        fun onState(state: State, subscribed: Boolean, watchName: String?)
        fun onAction(n: WatchNotification, action: Int, text: String?)

        /** The watch takes notifications from us in a new, empty session (> 0), or the session ended (0). */
        fun onSession(session: Int)

        /** Encoded picture of watch notification [id] for a MediaRequest, or null. */
        fun picture(id: Int, width: Int, maxBytes: Int, quality: Int, jpeg: Boolean): ByteArray?

        /** The watch reported its battery; null when the session ends. */
        fun onBattery(battery: WatchBattery?)
        fun log(msg: String)
    }

    private val ctx = context.applicationContext
    private val h = Handler(HandlerThread("watch-link").apply { start() }.looper)
    private val gncs = GncsServer(::sendGfdi, ::appLabel, ::log, { n, a, t -> listener.onAction(n, a, t) }, ::isRinging)

    private var address: String? = null
    private var gatt: BluetoothGatt? = null
    private var rx: BluetoothGattCharacteristic? = null
    private var tx: BluetoothGattCharacteristic? = null
    private val tried = mutableListOf<UUID>()
    private var mtu = 23
    private var handle = -1
    private var ready = false
    private var subscribed = false
    private var watchName: String? = null
    private var state = State.STOPPED
    private val cobs = Gfdi.CobsDecoder()
    private var protobufId = 1
    private var maxPacket = 512
    private val transfers = Transfers()
    private var boosted = false
    private var transferStart = 0L
    private val unboost = Runnable {
        if (boosted) {
            gatt?.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_BALANCED)
            boosted = false
        }
    }

    /** Outgoing protobuf messages larger than one GFDI packet, by request id (sent chunk by chunk). */
    private val outgoing = HashMap<Int, ByteArray>()

    /** Notifications posted while the watch has not subscribed us (yet). */
    private val pending = ArrayDeque<Pair<Long, WatchNotification>>()

    private val ops = ArrayDeque<() -> Unit>()
    private var opBusy = false
    private val opTimeout = Runnable {
        log("No answer to a GATT operation, carrying on")
        opDone()
    }

    /** Ids of calls that ring on the phone → when they were posted (elapsed realtime). */
    private val ringing = HashMap<Int, Long>()

    /** The watch refused us: wait out the retry delay even if a call comes in. */
    private var refused = false
    private var reconnectDue = 0L
    private val reconnect = Runnable {
        if (address != null && gatt == null) {
            // Handler delays stand still while the phone sleeps
            val late = SystemClock.elapsedRealtime() - reconnectDue
            if (late > LATE_MS) log("Reconnecting ${late / 1000} s late, the phone was asleep")
            openGatt()
        }
    }
    private var batteryLogged = false

    /** Message types of this session that we do not know; each is logged once. */
    private val unknownTypes = HashSet<Int>()

    /** Last workout state the watch reported, and when (elapsed realtime). */
    private var workout: Workout? = null
    private var workoutAt = 0L
    private var workoutAsked = false
    private var workoutLogged = false
    private val workoutWaiters = ArrayList<(Workout?) -> Unit>()
    private val workoutTimeout = Runnable {
        if (!workoutLogged) log("Watch does not say whether a workout is running")
        workoutLogged = true
        finishWorkoutQuery(null)
    }
    private val batteryPoll = object : Runnable {
        override fun run() {
            if (!ready) return
            requestBattery()
            h.postDelayed(this, BATTERY_POLL_MS)
        }
    }
    private val watchdog = Runnable {
        if (gatt != null && !ready) {
            log("Registration with the watch is stuck, trying again")
            restartGatt(RETRY_DELAY_MS)
        }
    }

    // ---- public API ------------------------------------------------------------------------------

    fun start(address: String) {
        h.post {
            if (this.address == address && gatt != null) return@post
            this.address = address
            h.removeCallbacks(reconnect)
            closeGatt()
            openGatt()
        }
    }

    fun stop() {
        h.post {
            address = null
            h.removeCallbacks(reconnect)
            h.removeCallbacks(watchdog)
            val g = gatt
            if (g != null && handle > 0 && tx != null) {
                log("Closing GFDI handle $handle")
                writeTx(mlCmd(ML_CLOSE_HANDLE_REQ, SVC_GFDI, byteArrayOf(handle.toByte())))
                enqueue {
                    closeGatt()
                    setState(State.STOPPED)
                }
            } else {
                closeGatt()
                setState(State.STOPPED)
            }
        }
    }

    /** Drops our client and registers again (the next session closes the old handle first). */
    fun restart() {
        h.post {
            if (address != null) {
                log("Reconnecting")
                restartGatt(1_000L)
            }
        }
    }

    /** Bluetooth was switched off: drop everything, [start] again once it is back. */
    fun bluetoothOff() {
        h.post {
            closeGatt()
            if (address != null) setState(State.WAITING)
        }
    }

    fun bluetoothOn() {
        h.post {
            if (address != null && gatt == null) openGatt()
        }
    }

    fun post(n: WatchNotification) {
        h.post {
            val call = n.category == Gncs.CAT_INCOMING_CALL
            if (call) ringing[n.id] = SystemClock.elapsedRealtime()
            if (ready && subscribed) {
                Log.d(TAG, "→ watch #${n.id} [${n.category}]")
                if (call) log("Announcing call ${n.id} to the watch")
                gncs.post(n)
            } else if (call) {
                // not queued: once the watch is ready, the listener sends the calls that still ring
                log("Call ${n.id} while the watch is not ready ($state)")
                if (address != null && gatt == null && !refused) {
                    log("Reconnecting now because of the call")
                    h.removeCallbacks(reconnect)
                    openGatt()
                }
            } else {
                pending.removeAll { it.second.id == n.id }
                pending.addLast(System.currentTimeMillis() to n)
                while (pending.size > MAX_PENDING) pending.removeFirst()
                log("Watch has not subscribed (yet), notification waits")
            }
        }
    }

    /** Like [post], but only if the watch has this id or it still waits, else calls [missing]: never a new alert. */
    fun replace(n: WatchNotification, missing: () -> Unit) {
        h.post {
            if (ready && subscribed) {
                Log.d(TAG, "↻ watch #${n.id}")
                if (!gncs.replace(n)) missing()
            } else {
                val i = pending.indexOfFirst { it.second.id == n.id }
                if (i >= 0) pending[i] = pending[i].first to n else missing()
            }
        }
    }

    fun remove(id: Int) {
        h.post {
            Log.d(TAG, "× watch #$id")
            ringing.remove(id)
            pending.removeAll { it.second.id == id }
            if (ready && subscribed) gncs.remove(id)
        }
    }

    /**
     * Asks the watch whether a workout is running. [done] runs on the link thread, usually within
     * half a second, with null if the watch is not connected or does not answer in time. Answers
     * younger than [WORKOUT_FRESH_MS] are reused, so a burst of messages asks only once.
     */
    fun queryWorkout(done: (Workout?) -> Unit) {
        h.post {
            val known = workout
            when {
                !ready -> done(null)
                known != null && SystemClock.elapsedRealtime() - workoutAt < WORKOUT_FRESH_MS -> done(known)
                else -> {
                    workoutWaiters += done
                    if (!workoutAsked) {
                        workoutAsked = true
                        requestWorkout()
                        h.postDelayed(workoutTimeout, WORKOUT_TIMEOUT_MS)
                    }
                }
            }
        }
    }

    // ---- GATT ---------------------------------------------------------------------------------------

    private fun openGatt() {
        val addr = address ?: return
        val adapter = (ctx.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter
        if (adapter == null || !adapter.isEnabled) {
            setState(State.WAITING)
            return
        }
        val device = try {
            adapter.getRemoteDevice(addr)
        } catch (e: IllegalArgumentException) {
            log("Invalid address $addr")
            return
        }
        log("Connecting to ${device.name ?: addr}")
        setState(State.CONNECTING)
        // autoConnect: Android connects as soon as the watch is reachable (or immediately, since
        // Garmin Connect usually holds the link already).
        gatt = device.connectGatt(ctx, true, callback, BluetoothDevice.TRANSPORT_LE)
    }

    private fun closeGatt() {
        h.removeCallbacks(watchdog)
        val g = gatt
        gatt = null
        resetSession()
        if (g != null) {
            // disconnect() only drops our client; the link stays up for Garmin Connect.
            g.disconnect()
            g.close()
        }
    }

    private fun restartGatt(delayMs: Long) {
        closeGatt()
        if (address != null) {
            setState(State.WAITING)
            h.removeCallbacks(reconnect)
            refused = delayMs >= LONG_RETRY_MS
            val delay = reconnectDelay(delayMs, ringing.keys.toList().any(::isRinging))
            reconnectDue = SystemClock.elapsedRealtime() + delay
            h.postDelayed(reconnect, delay)
        }
    }

    /** Limited in time, in case the end of a call was missed. */
    private fun isRinging(id: Int): Boolean {
        val since = ringing[id] ?: return false
        if (SystemClock.elapsedRealtime() - since < MAX_RINGING_MS) return true
        ringing.remove(id)
        return false
    }

    private fun resetSession() {
        if (subscribed) listener.onSession(0)
        rx = null
        tx = null
        handle = -1
        ready = false
        subscribed = false
        tried.clear()
        ops.clear()
        opBusy = false
        h.removeCallbacks(opTimeout)
        h.removeCallbacks(batteryPoll)
        batteryLogged = false
        unknownTypes.clear()
        workout = null
        workoutLogged = false
        finishWorkoutQuery(null)
        cobs.reset()
        gncs.reset()
        listener.onBattery(null)
    }

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            h.post {
                if (g != gatt) return@post
                if (newState == BluetoothProfile.STATE_CONNECTED) {
                    log("Bluetooth connected")
                    resetSession()
                    setState(State.CONNECTING)
                    h.removeCallbacks(watchdog)
                    h.postDelayed(watchdog, WATCHDOG_MS)
                    if (!g.discoverServices()) restartGatt(RETRY_DELAY_MS)
                } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                    log("Disconnected from the watch (status $status)")
                    restartGatt(RECONNECT_DELAY_MS)
                }
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            h.post {
                if (g != gatt) return@post
                if (g.getService(ML_SERVICE) == null) {
                    log("No Multi-Link service found (status $status)")
                    restartGatt(RETRY_DELAY_MS)
                    return@post
                }
                enqueue { if (!g.requestMtu(517)) opDone() }
                enqueue {
                    opDone()
                    startOnCharacteristic(null)
                }
            }
        }

        override fun onMtuChanged(g: BluetoothGatt, newMtu: Int, status: Int) {
            h.post {
                if (g != gatt) return@post
                mtu = newMtu
                opDone()
            }
        }

        override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) {
            h.post {
                if (g != gatt) return@post
                if (status != BluetoothGatt.GATT_SUCCESS) log("Enabling notifications: status $status")
                opDone()
            }
        }

        override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) {
            h.post {
                if (g != gatt) return@post
                if (status != BluetoothGatt.GATT_SUCCESS) log("Write failed: status $status")
                opDone()
            }
        }

        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) {
            val v = value.clone()
            h.post {
                if (g != gatt || c.uuid != rx?.uuid || v.isEmpty()) return@post
                when (v[0].toInt() and 0xFF) {
                    0 -> onHandleManagement(v)
                    handle -> cobs.feed(v, 1, v.size - 1).forEach(::onGfdi)
                    // other handles belong to other clients sharing this characteristic
                }
            }
        }
    }

    /** Picks a Multi-Link characteristic: the one the watch suggested, else the highest untried one. */
    private fun startOnCharacteristic(suggested: UUID?) {
        val g = gatt ?: return
        val ml = g.getService(ML_SERVICE) ?: return
        val pick = suggested?.let { ml.getCharacteristic(it) }
            ?: (9 downTo 0).map { mlUuid(0x2810 + it) }
                .firstOrNull { ml.getCharacteristic(it) != null && it !in tried }
                ?.let { ml.getCharacteristic(it) }
        if (pick == null) {
            log("No free Multi-Link channel")
            restartGatt(RETRY_DELAY_MS)
            return
        }
        tried += pick.uuid
        rx = pick
        tx = ml.getCharacteristic(mlUuid(shortOf(pick.uuid) + 0x10)) ?: pick
        enqueue {
            g.setCharacteristicNotification(pick, true)
            val d = pick.getDescriptor(CCCD)
            // Only ever enable notifications here: the CCCD is shared with Garmin Connect.
            if (d == null || g.writeDescriptor(d, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE) != BluetoothStatusCodes.SUCCESS) {
                opDone()
            }
        }
        writeTx(mlCmd(ML_CLOSE_ALL_REQ, 0, null))
    }

    // ---- Multi-Link handle management ------------------------------------------------------------------

    private fun onHandleManagement(v: ByteArray) {
        if (v.size < 12) return
        val b = ByteBuffer.wrap(v).order(ByteOrder.LITTLE_ENDIAN)
        b.get()
        val type = b.get().toInt() and 0xFF
        if (b.long != CLIENT_ID) return // response for another client (e.g. Garmin Connect)
        if (b.remaining() >= 2) b.short
        when (type) {
            ML_CLOSE_ALL_RESP -> writeTx(mlCmd(ML_REGISTER_REQ, SVC_GFDI, byteArrayOf(0)))
            ML_REGISTER_RESP -> {
                val st = b.get().toInt() and 0xFF
                when {
                    st == 0 -> {
                        val newHandle = b.get().toInt() and 0xFF
                        val reliable = if (b.hasRemaining()) b.get().toInt() and 0xFF else 0
                        if (reliable != 0) {
                            log("Watch asks for reliable Multi-Link (MLR), not supported")
                            restartGatt(LONG_RETRY_MS)
                            return
                        }
                        handle = newHandle
                        log("GFDI handle $handle on channel ${shortName(rx?.uuid)}")
                    }
                    st == 3 && b.remaining() >= 2 -> startOnCharacteristic(mlUuid(b.short.toInt() and 0xFFFF))
                    else -> {
                        log("Watch refuses registration (status $st)")
                        restartGatt(LONG_RETRY_MS)
                    }
                }
            }
            ML_UNKNOWN_HANDLE -> {
                log("Watch no longer knows our handle, registering again")
                restartGatt(RETRY_DELAY_MS)
            }
        }
    }

    // ---- GFDI ---------------------------------------------------------------------------------------------

    private fun onGfdi(raw: ByteArray) {
        val m = try {
            Gfdi.Reader.parse(raw)
        } catch (e: IllegalArgumentException) {
            log("Broken GFDI message: ${e.message}")
            return
        }
        try {
            handleGfdi(m)
        } catch (e: RuntimeException) {
            log("Error in ${Gfdi.typeName(m.type)}: $e")
        }
    }

    private fun handleGfdi(m: Gfdi.Reader) {
        when (m.type) {
            Gfdi.DEVICE_INFORMATION -> {
                val proto = m.u16()
                m.u16() // product
                m.u32() // unit id
                m.u16() // software version
                maxPacket = m.u16().takeIf { it in 64..4096 } ?: 512
                m.str() // bluetooth name
                val devName = m.str()
                val model = m.str()
                watchName = listOf(devName, model).filter { it.isNotBlank() }.joinToString(" ")
                sendGfdi(Gfdi.status(Gfdi.DEVICE_INFORMATION, Gfdi.ACK))
                val hostName = (ctx.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager)
                    .adapter?.name?.takeIf { it.isNotBlank() } ?: "Wristgate"
                sendGfdi(
                    Gfdi.Writer(Gfdi.RESPONSE).u16(Gfdi.DEVICE_INFORMATION).u8(Gfdi.ACK)
                        .u16(150).u16(0xFFFF).u32(-1).u16(7791).u16(0xFFFF)
                        .str(hostName).str(Build.MANUFACTURER).str(Build.DEVICE)
                        .u8(if (proto / 100 == 1) 1 else 0)
                        .build()
                )
            }
            Gfdi.CONFIGURATION -> {
                val caps = m.bytes(m.u8())
                sendGfdi(Gfdi.status(Gfdi.CONFIGURATION, Gfdi.ACK))
                val ours = ByteArray(17)
                ours[0] = 0x40 // GNCS only: everything else stays with Garmin Connect
                sendGfdi(Gfdi.Writer(Gfdi.CONFIGURATION).u8(ours.size).bytes(ours).build())
                if (caps.size > 11 && caps[11].toInt() and 0x80 != 0) sendFeatureCapabilities()
                sendGfdi(Gfdi.Writer(Gfdi.SYSTEM_EVENT).u8(Gfdi.EVENT_SYNC_READY).u8(0).build())
                ready = true
                h.removeCallbacks(watchdog)
                log("Registered with the watch (${watchName ?: "Garmin"})")
                setState(State.READY)
                h.removeCallbacks(batteryPoll)
                h.post(batteryPoll)
            }
            Gfdi.CURRENT_TIME_REQUEST -> sendGfdi(Gfdi.status(m.type, Gfdi.UNSUPPORTED))
            Gfdi.AUTH_NEGOTIATION -> {
                val unk = m.u8()
                val flags = m.i32()
                sendGfdi(
                    Gfdi.Writer(Gfdi.RESPONSE).u16(Gfdi.AUTH_NEGOTIATION).u8(Gfdi.ACK)
                        .u8(0).u8(unk).u32(flags).build()
                )
            }
            Gfdi.PROTOBUF_REQUEST, Gfdi.PROTOBUF_RESPONSE -> {
                val requestId = m.u16()
                val offset = m.i32()
                val total = m.i32()
                val length = m.i32()
                val payload = m.bytes(minOf(length, m.remaining()))
                // ACK, chunk KEPT, NO_ERROR (Gadgetbridge does the same for ConnectionReadyNotification)
                sendGfdi(
                    Gfdi.Writer(Gfdi.RESPONSE).u16(m.type).u8(Gfdi.ACK)
                        .u16(requestId).u32(offset).u8(0).u8(0).build()
                )
                if (offset == 0 && total == length) {
                    if (m.type == Gfdi.PROTOBUF_REQUEST) onProtobufRequest(requestId, payload) else onProtobufResponse(payload)
                }
            }
            Gfdi.NOTIFICATION_SUBSCRIPTION -> {
                val enable = m.u8() == 1
                val unk = if (m.remaining() > 0) m.u8() else 0
                sendGfdi(
                    Gfdi.Writer(Gfdi.RESPONSE).u16(Gfdi.NOTIFICATION_SUBSCRIPTION).u8(Gfdi.ACK)
                        .u8(0).u8(if (enable) 1 else 0).u8(unk).build()
                )
                if (enable != subscribed) {
                    subscribed = enable
                    log(if (enable) "Watch subscribed to notifications" else "Watch hands notifications to Garmin Connect")
                    if (!enable) gncs.reset()
                    setState(state)
                    listener.onSession(if (enable) sessions.incrementAndGet() else 0)
                    if (enable) flushPending()
                }
            }
            Gfdi.NOTIFICATION_CONTROL -> {
                Log.d(TAG, "← watch: NOTIFICATION_CONTROL (${m.remaining()} bytes)")
                gncs.onControl(m)
            }
            Gfdi.BATTERY_STATUS -> {
                Log.d(TAG, "← watch: BATTERY_STATUS ${Gfdi.hex(m.bytes(m.remaining()))}")
                sendGfdi(Gfdi.status(m.type, Gfdi.ACK))
            }
            Gfdi.SYSTEM_EVENT -> sendGfdi(Gfdi.status(m.type, Gfdi.ACK))
            Gfdi.RESPONSE -> {
                val orig = m.u16()
                val st = m.u8()
                when (orig) {
                    Gfdi.NOTIFICATION_DATA -> gncs.onDataStatus(st, if (m.remaining() > 0) m.u8() else -1)
                    Gfdi.PROTOBUF_RESPONSE -> if (m.remaining() >= 6) onProtobufStatus(m.u16(), m.i32(), st)
                    Gfdi.PROTOBUF_REQUEST -> if (st != Gfdi.ACK) Log.d(TAG, "Watch refuses protobuf request (status $st)")
                }
            }
            else -> {
                if (unknownTypes.add(m.type)) log("Unknown message type ${m.type} from the watch (${m.remaining()} bytes), answered \"unsupported\"")
                sendGfdi(Gfdi.status(m.type, Gfdi.UNSUPPORTED))
            }
        }
    }

    /** Same announcement Garmin Connect makes, without a customer GUID. */
    private fun sendFeatureCapabilities() {
        val gncsReq = Gfdi.Pb().uint(1, NP_VERSION)
        try {
            android.provider.Telephony.Sms.getDefaultSmsPackage(ctx)?.let { gncsReq.str(3, it) }
        } catch (_: RuntimeException) {
        }
        try {
            (ctx.getSystemService(Context.TELECOM_SERVICE) as android.telecom.TelecomManager)
                .defaultDialerPackage?.let { gncsReq.str(4, it) }
        } catch (_: RuntimeException) {
        }
        val request = Gfdi.Pb().str(3, "Wristgate").msg(12, gncsReq)
        val smart = Gfdi.Pb().msg(13, Gfdi.Pb().msg(8, request)).build()
        sendGfdi(
            Gfdi.Writer(Gfdi.PROTOBUF_REQUEST).u16(protobufId++).u32(0).u32(smart.size).u32(smart.size)
                .bytes(smart).build()
        )
    }

    // ---- protobuf services: notification pictures ---------------------------------------------------------

    private fun onProtobufRequest(requestId: Int, smart: ByteArray) {
        val top = try {
            Gfdi.pbFields(smart)
        } catch (e: RuntimeException) {
            return
        }
        with(Gfdi) {
            top.bytes(SMART_GNCS)?.let { pbFields(it).bytes(GNCS_MEDIA_REQUEST) }?.let { onMediaRequest(requestId, it) }
            top.bytes(SMART_DATA_TRANSFER)?.let { pbFields(it).bytes(DT_DOWNLOAD_REQUEST) }?.let { onDownloadRequest(requestId, it) }
            top.bytes(SMART_DEVICE_STATUS)?.let(::onDeviceStatus)
        }
    }

    /** Answers from the watch to our own protobuf requests. */
    private fun onProtobufResponse(smart: ByteArray) {
        val top = try {
            Gfdi.pbFields(smart)
        } catch (e: RuntimeException) {
            return
        }
        with(Gfdi) { top.bytes(SMART_DEVICE_STATUS)?.let(::onDeviceStatus) }
    }

    // ---- protobuf services: battery -----------------------------------------------------------------------

    private fun requestBattery() {
        val smart = Gfdi.Pb().msg(SMART_DEVICE_STATUS, Gfdi.Pb().msg(DS_BATTERY_REQUEST, Gfdi.Pb())).build()
        sendGfdi(
            Gfdi.Writer(Gfdi.PROTOBUF_REQUEST).u16(protobufId++).u32(0).u32(smart.size).u32(smart.size)
                .bytes(smart).build()
        )
    }

    private fun onDeviceStatus(service: ByteArray): Unit = with(Gfdi) {
        val f = try {
            pbFields(service)
        } catch (e: RuntimeException) {
            return
        }
        f.bytes(DS_BATTERY_RESPONSE)?.let { response ->
            Log.d(TAG, "← watch: battery ${hex(response)}")
            val battery = try {
                WatchBattery.fromStatusResponse(response)
            } catch (e: RuntimeException) {
                null
            }
            if (battery == null) {
                if (!batteryLogged) log("Watch does not report its battery")
            } else {
                if (!batteryLogged) log("Watch battery: ${battery.percent} %")
                listener.onBattery(battery)
            }
            batteryLogged = true
        }
        // the watch says its battery state changed (e.g. charger plugged in): ask for the new level
        if (f.any { it.field == DS_BATTERY_CHANGED }) requestBattery()
        f.bytes(DS_ACTIVITY_RESPONSE)?.let { response ->
            val w = try {
                Workout.fromStatusResponse(response)
            } catch (e: RuntimeException) {
                null
            }
            Log.d(TAG, "← watch: workout ${hex(response)} → $w")
            finishWorkoutQuery(w)
        }
    }

    // ---- protobuf services: workout -----------------------------------------------------------------------

    private fun requestWorkout() {
        val smart = Gfdi.Pb().msg(SMART_DEVICE_STATUS, Gfdi.Pb().msg(DS_ACTIVITY_REQUEST, Gfdi.Pb())).build()
        sendGfdi(
            Gfdi.Writer(Gfdi.PROTOBUF_REQUEST).u16(protobufId++).u32(0).u32(smart.size).u32(smart.size)
                .bytes(smart).build()
        )
    }

    private fun finishWorkoutQuery(w: Workout?) {
        h.removeCallbacks(workoutTimeout)
        workoutAsked = false
        if (w != null) {
            workout = w
            workoutAt = SystemClock.elapsedRealtime()
        }
        val waiting = workoutWaiters.toList()
        workoutWaiters.clear()
        waiting.forEach { it(w) }
    }

    /** Short connection interval for the duration of a transfer; back to balanced shortly after. */
    private fun boost() {
        if (!boosted && gatt?.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH) == true) boosted = true
        h.removeCallbacks(unboost)
        h.postDelayed(unboost, BOOST_MS)
    }

    /** The watch wants the picture of a notification in a given size. */
    private fun onMediaRequest(requestId: Int, request: ByteArray): Unit = with(Gfdi) {
        val f = pbFields(request)
        val uid = f.int(1) ?: return
        val index = f.int(2)
        val attrs = f.bytes(3)?.let(::pbFields).orEmpty()
        val width = attrs.int(1) ?: 0
        val maxBytes = attrs.int(3) ?: 0
        val quality = attrs.int(4) ?: 0
        val types = f.ints(4)
        val jpeg = types.isEmpty() || MEDIA_JPEG in types
        boost()
        transferStart = System.currentTimeMillis()
        val data = try {
            listener.picture(uid, width, maxBytes, quality, jpeg)
        } catch (e: Exception) {
            log("Cannot create the picture for the watch: ${e.javaClass.simpleName}")
            null
        }
        val response = Gfdi.Pb().uint(1, if (data != null) MEDIA_SUCCESS else MEDIA_INVALID_UID).uint(2, uid.toLong())
        index?.let { response.uint(3, it.toLong()) }
        if (data != null) {
            val id = transfers.register(data)
            response.uint(4, if (jpeg) MEDIA_JPEG.toLong() else MEDIA_PNG.toLong())
                .msg(5, Gfdi.Pb().uint(1, id.toLong()).uint(2, data.size.toLong()))
            log("Picture for the watch: ${data.size / 1024} KB (width $width px)")
        }
        sendProtobufResponse(requestId, Gfdi.Pb().msg(SMART_GNCS, Gfdi.Pb().msg(GNCS_MEDIA_RESPONSE, response)).build())
    }

    /** The watch fetches transfer data chunk by chunk. */
    private fun onDownloadRequest(requestId: Int, request: ByteArray): Unit = with(Gfdi) {
        val f = pbFields(request)
        val id = f.int(1) ?: return
        val offset = f.int(2) ?: 0
        // keep each answer within one GFDI packet: no protobuf chunking needed
        val cap = maxPacket - PROTOBUF_HEADER - DOWNLOAD_OVERHEAD
        val max = minOf(f.int(3)?.takeIf { it > 0 } ?: cap, cap)
        boost()
        val response = Gfdi.Pb()
        when (val c = transfers.chunk(id, offset, max)) {
            is Transfers.Chunk.Ok -> {
                response.uint(1, DL_SUCCESS).uint(2, id.toLong()).uint(3, offset.toLong()).bytes(4, c.payload)
                Log.d(TAG, "Picture $id: from $offset (watch wants max ${f.int(3)}), ${System.currentTimeMillis() - transferStart} ms")
                if (c.isLast) {
                    val ms = System.currentTimeMillis() - transferStart
                    log("Picture sent to the watch in ${"%.1f".format(ms / 1000.0)} s")
                }
            }
            Transfers.Chunk.InvalidId -> response.uint(1, DL_INVALID_ID).uint(2, id.toLong()).uint(3, offset.toLong())
            Transfers.Chunk.InvalidOffset -> response.uint(1, DL_INVALID_OFFSET).uint(2, id.toLong()).uint(3, offset.toLong())
        }
        sendProtobufResponse(requestId, Gfdi.Pb().msg(SMART_DATA_TRANSFER, Gfdi.Pb().msg(DT_DOWNLOAD_RESPONSE, response)).build())
    }

    private fun sendProtobufResponse(requestId: Int, smart: ByteArray) {
        val chunk = maxPacket - PROTOBUF_HEADER
        if (smart.size > chunk) outgoing[requestId] = smart
        sendProtobufChunk(requestId, smart, 0, chunk)
    }

    private fun sendProtobufChunk(requestId: Int, smart: ByteArray, offset: Int, chunk: Int) {
        val n = minOf(chunk, smart.size - offset)
        sendGfdi(
            Gfdi.Writer(Gfdi.PROTOBUF_RESPONSE).u16(requestId).u32(offset).u32(smart.size).u32(n)
                .bytes(smart.copyOfRange(offset, offset + n)).build()
        )
    }

    /** The watch acknowledged a chunk of a large protobuf response: send the next one. */
    private fun onProtobufStatus(requestId: Int, offset: Int, status: Int) {
        val smart = outgoing[requestId] ?: return
        val chunk = maxPacket - PROTOBUF_HEADER
        val next = offset + chunk
        if (status != Gfdi.ACK || next >= smart.size) {
            outgoing.remove(requestId)
            return
        }
        sendProtobufChunk(requestId, smart, next, chunk)
    }

    private fun flushPending() {
        val cutoff = System.currentTimeMillis() - PENDING_MAX_AGE_MS
        val due = pending.filter { it.first >= cutoff }.map { it.second }
        pending.clear()
        if (due.isNotEmpty()) log("Sending ${due.size} waiting notification(s)")
        due.forEach(gncs::post)
    }

    // ---- low level ------------------------------------------------------------------------------------------

    private fun sendGfdi(msg: ByteArray) {
        if (handle < 0) return
        val enc = Gfdi.cobsEncode(msg)
        val max = minOf(512, maxOf(23, mtu) - 3) - 1
        var pos = 0
        while (pos < enc.size) {
            val n = minOf(max, enc.size - pos)
            val frame = ByteArray(n + 1)
            frame[0] = handle.toByte()
            System.arraycopy(enc, pos, frame, 1, n)
            writeTx(frame, fast = true)
            pos += n
        }
    }

    /**
     * [fast]: write without response if the characteristic allows it (several packets per
     * connection event). Multi-Link management stays acknowledged.
     */
    private fun writeTx(value: ByteArray, fast: Boolean = false) {
        lateinit var op: () -> Unit
        op = {
            val g = gatt
            val c = tx
            val type = if (fast && c != null && c.properties and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE != 0) {
                BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
            } else {
                BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
            }
            if (g == null || c == null) {
                opDone()
            } else if (g.writeCharacteristic(c, value, type) != BluetoothStatusCodes.SUCCESS) {
                // stack busy (e.g. Garmin Connect is writing): retry shortly
                opBusy = false
                h.removeCallbacks(opTimeout)
                ops.addFirst(op)
                h.postDelayed({ nextOp() }, 100)
            }
        }
        enqueue(op)
    }

    private fun enqueue(op: () -> Unit) {
        ops.addLast(op)
        if (!opBusy) nextOp()
    }

    private fun nextOp() {
        if (opBusy) return
        val op = ops.removeFirstOrNull() ?: return
        opBusy = true
        h.postDelayed(opTimeout, OP_TIMEOUT_MS)
        op()
    }

    private fun opDone() {
        h.removeCallbacks(opTimeout)
        opBusy = false
        nextOp()
    }

    private fun setState(s: State) {
        state = s
        listener.onState(s, s == State.READY && subscribed, watchName)
    }

    private fun appLabel(pkg: String): String = if (pkg.startsWith("com.garmin.gncs.")) ctx.getString(R.string.watch_phone_app) else try {
        val pm = ctx.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    } catch (e: Exception) {
        pkg
    }

    private fun log(msg: String) = listener.log(msg)

    companion object {
        private const val TAG = "Wristgate"

        /** Counts across restarts of the service, so a session number never repeats. */
        private val sessions = AtomicInteger()

        // protobuf field numbers (Gadgetbridge's gdi_smart / gdi_gncs / gdi_data_transfer protos)
        private const val SMART_DATA_TRANSFER = 7
        private const val SMART_DEVICE_STATUS = 8
        private const val SMART_GNCS = 49
        private const val DS_BATTERY_CHANGED = 1
        private const val DS_BATTERY_REQUEST = 2
        private const val DS_BATTERY_RESPONSE = 3
        private const val DS_ACTIVITY_REQUEST = 4
        private const val DS_ACTIVITY_RESPONSE = 5
        private const val GNCS_MEDIA_REQUEST = 1
        private const val GNCS_MEDIA_RESPONSE = 2
        private const val DT_DOWNLOAD_REQUEST = 1
        private const val DT_DOWNLOAD_RESPONSE = 2
        private const val MEDIA_PNG = 0
        private const val MEDIA_JPEG = 1
        private const val MEDIA_SUCCESS = 1L
        private const val MEDIA_INVALID_UID = 2L
        private const val DL_SUCCESS = 1L
        private const val DL_INVALID_ID = 2L
        private const val DL_INVALID_OFFSET = 3L

        /** GFDI framing of a protobuf message: length, type, request id, offset, total, length, crc. */
        private const val PROTOBUF_HEADER = 20

        /**
         * Smart/DataTransferService/DataDownloadResponse wrapping around the payload: at most 22
         * bytes (tags, lengths, status, 5-byte id, 5-byte offset), plus some margin. With the
         * watch's 512-byte packets this still allows the 461-byte chunks it asks for.
         */
        private const val DOWNLOAD_OVERHEAD = 30
        val ML_SERVICE: UUID = UUID.fromString("6A4E2800-667B-11E3-949A-0800200C9A66")
        private val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

        /** Own Multi-Link client id. Garmin Connect uses 0x01, Gadgetbridge 0x02. */
        const val CLIENT_ID = 0x474E5031L // "GNP1"
        private const val SVC_GFDI = 1

        private const val ML_REGISTER_REQ = 0
        private const val ML_REGISTER_RESP = 1
        private const val ML_CLOSE_HANDLE_REQ = 2
        private const val ML_UNKNOWN_HANDLE = 4
        private const val ML_CLOSE_ALL_REQ = 5
        private const val ML_CLOSE_ALL_RESP = 6

        /** GNCS np_version of Garmin Connect 5.31 (7.4.32). */
        private const val NP_VERSION = ((7 shl 16) or (4 shl 8) or 32).toLong()

        private const val OP_TIMEOUT_MS = 4_000L
        private const val BOOST_MS = 5_000L
        private const val WATCHDOG_MS = 30_000L
        private const val RETRY_DELAY_MS = 5_000L
        private const val RECONNECT_DELAY_MS = 2_000L
        private const val LONG_RETRY_MS = 60_000L
        private const val CALL_RETRY_MS = 500L
        private const val MAX_RINGING_MS = 2 * 60_000L
        private const val LATE_MS = 3_000L
        private const val BATTERY_POLL_MS = 15 * 60_000L
        const val WORKOUT_FRESH_MS = 15_000L
        private const val WORKOUT_TIMEOUT_MS = 2_000L
        private const val MAX_PENDING = 20
        private const val PENDING_MAX_AGE_MS = 5 * 60_000L

        /** Hurry while a call rings, unless the watch refused us. */
        internal fun reconnectDelay(delayMs: Long, callRinging: Boolean): Long =
            if (callRinging && delayMs < LONG_RETRY_MS) minOf(delayMs, CALL_RETRY_MS) else delayMs

        private fun mlCmd(type: Int, service: Int, extra: ByteArray?): ByteArray {
            val b = ByteBuffer.allocate(12 + (extra?.size ?: 0)).order(ByteOrder.LITTLE_ENDIAN)
            b.put(0)
            b.put(type.toByte())
            b.putLong(CLIENT_ID)
            b.putShort(service.toShort())
            extra?.let { b.put(it) }
            return b.array()
        }

        private fun mlUuid(shortId: Int): UUID =
            UUID.fromString(String.format(Locale.US, "6A4E%04X-667B-11E3-949A-0800200C9A66", shortId))

        private fun shortOf(u: UUID): Int = ((u.mostSignificantBits ushr 32) and 0xFFFF).toInt()

        private fun shortName(u: UUID?): String = u?.let { "%04x".format(shortOf(it)) } ?: "-"
    }
}
