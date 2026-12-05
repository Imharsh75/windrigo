package com.example.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Ultra-low-latency authenticated binary UDP trackpad streamer.
 *
 * Wire format (32 bytes, Big-Endian):
 *   [0..1]   magic        = 0x57, 0x47 ("WG")
 *   [2]      type         = 1:MOVE, 2:SCROLL, 3:BUTTON/CMD, 4:PING, 5:PONG
 *   [3]      flags        = button/cmd code (1:left, 2:right, 3:double, 4:drag_toggle, 5:zoom_in, 6:zoom_out)
 *   [4..7]   session_id   = uint32 assigned by /auth
 *   [8..11]  seq          = uint32 strictly monotonic sequence number (anti-jitter & anti-replay)
 *   [12..15] dx           = float32
 *   [16..19] dy           = float32
 *   [20..21] scroll       = int16
 *   [22..23] reserved     = 0x0000
 *   [24..31] hmac_tag     = first 8 bytes of HMAC-SHA256(udp_key, bytes[0..23])
 *
 * Zero UI-thread blocking:
 *   Touch deltas accumulate atomically and flush immediately on a dedicated high-priority
 *   background writer thread, coalescing micro-bursts for silky-smooth cursor motion.
 */
class UdpTrackpadClient {

    private val sendExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "windrigo-udp-tx").apply {
            priority = Thread.MAX_PRIORITY - 1
            isDaemon = true
        }
    }
    private val recvExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "windrigo-udp-rx").apply { isDaemon = true }
    }
    private val pingScheduler = Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "windrigo-udp-ping").apply { isDaemon = true }
    }

    private val _udpActive = MutableStateFlow(false)
    val udpActive: StateFlow<Boolean> = _udpActive.asStateFlow()

    private val _latencyMs = MutableStateFlow<Int?>(null)
    val latencyMs: StateFlow<Int?> = _latencyMs.asStateFlow()

    @Volatile
    private var socket: DatagramSocket? = null

    @Volatile
    private var targetAddress: InetAddress? = null

    @Volatile
    private var targetPort: Int = 5444

    @Volatile
    private var sessionId: Int = 0

    @Volatile
    private var keyBytes: ByteArray = ByteArray(0)

    private val running = AtomicBoolean(false)
    private val seqCounter = AtomicInteger(0)
    private val lastPingSeq = AtomicInteger(0)
    private val lastPingSentNanos = AtomicLong(0L)
    private val lastPongReceivedMs = AtomicLong(0L)

    // Lock-free coalescing accumulator for high-frequency pointer moves
    private val deltaLock = Any()
    private var pendingDx: Float = 0f
    private var pendingDy: Float = 0f
    private val flushScheduled = AtomicBoolean(false)

    private var pingFuture: ScheduledFuture<*>? = null

    // Thread-local reusable HMAC instance & buffer on the single TX thread
    private var txMac: Mac? = null
    private val txBuffer = ByteArray(PACKET_SIZE)

    fun start(host: String, params: UdpSessionParams) {
        stop()
        val decodedKey = hexToBytes(params.keyHex)
        if (decodedKey.isEmpty()) return

        sendExecutor.execute {
            try {
                val addr = InetAddress.getByName(host)
                val sock = DatagramSocket().apply {
                    soTimeout = 1000
                    trafficClass = 0x10 // IPTOS_LOWDELAY
                }
                targetAddress = addr
                targetPort = params.port
                sessionId = params.sessionId
                keyBytes = decodedKey
                txMac = Mac.getInstance("HmacSHA256").apply {
                    init(SecretKeySpec(decodedKey, "HmacSHA256"))
                }
                seqCounter.set(0)
                lastPongReceivedMs.set(0L)
                socket = sock
                running.set(true)

                startReceiveLoop(sock, decodedKey)
                sendPingInternal()
                scheduleHeartbeat()
            } catch (_: Exception) {
                _udpActive.value = false
                _latencyMs.value = null
            }
        }
    }

    fun stop() {
        running.set(false)
        pingFuture?.cancel(false)
        pingFuture = null
        _udpActive.value = false
        _latencyMs.value = null
        val oldSock = socket
        socket = null
        sendExecutor.execute {
            try {
                oldSock?.close()
            } catch (_: Exception) {
            }
            synchronized(deltaLock) {
                pendingDx = 0f
                pendingDy = 0f
            }
            flushScheduled.set(false)
        }
    }

    fun pauseHeartbeat() {
        pingFuture?.cancel(false)
        pingFuture = null
    }

    fun resumeHeartbeat() {
        if (running.get()) {
            sendExecutor.execute { sendPingInternal() }
            scheduleHeartbeat()
        }
    }

    /**
     * Non-blocking O(1) touch delta enqueue — safe to call from Compose UI pointerInput at 120-240Hz.
     */
    fun enqueueMove(dx: Float, dy: Float): Boolean {
        if (!running.get() || !_udpActive.value) return false
        synchronized(deltaLock) {
            pendingDx += dx
            pendingDy += dy
        }
        if (flushScheduled.compareAndSet(false, true)) {
            sendExecutor.execute { flushPendingMove() }
        }
        return true
    }

    fun sendScroll(amount: Int): Boolean {
        if (!running.get() || !_udpActive.value) return false
        val clamped = amount.coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        sendExecutor.execute {
            sendPacketInternal(
                type = TYPE_SCROLL,
                flags = 0,
                dx = 0f,
                dy = 0f,
                scroll = clamped
            )
        }
        return true
    }

    fun sendCommand(cmd: String): Boolean {
        if (!running.get() || !_udpActive.value) return false
        val code = commandToFlag(cmd) ?: return false
        sendExecutor.execute {
            sendPacketInternal(
                type = TYPE_BUTTON,
                flags = code,
                dx = 0f,
                dy = 0f,
                scroll = 0
            )
        }
        return true
    }

    private fun flushPendingMove() {
        flushScheduled.set(false)
        val dx: Float
        val dy: Float
        synchronized(deltaLock) {
            dx = pendingDx
            dy = pendingDy
            pendingDx = 0f
            pendingDy = 0f
        }
        if (dx != 0f || dy != 0f) {
            sendPacketInternal(
                type = TYPE_MOVE,
                flags = 0,
                dx = dx,
                dy = dy,
                scroll = 0
            )
        }
    }

    private fun scheduleHeartbeat() {
        pingFuture?.cancel(false)
        pingFuture = pingScheduler.scheduleWithFixedDelay(
            {
                if (!running.get()) return@scheduleWithFixedDelay
                val lastPong = lastPongReceivedMs.get()
                if (lastPong > 0L && System.currentTimeMillis() - lastPong > 12_000L) {
                    // UDP path stopped responding — drop cleanly to WebSocket fallback
                    _udpActive.value = false
                    _latencyMs.value = null
                }
                sendExecutor.execute { sendPingInternal() }
            },
            3L,
            5L,
            TimeUnit.SECONDS
        )
    }

    private fun sendPingInternal() {
        if (!running.get()) return
        val seq = sendPacketInternal(
            type = TYPE_PING,
            flags = 0,
            dx = 0f,
            dy = 0f,
            scroll = 0
        )
        if (seq > 0) {
            lastPingSeq.set(seq)
            lastPingSentNanos.set(System.nanoTime())
        }
    }

    private fun sendPacketInternal(
        type: Byte,
        flags: Byte,
        dx: Float,
        dy: Float,
        scroll: Short
    ): Int {
        val sock = socket ?: return -1
        val addr = targetAddress ?: return -1
        val mac = txMac ?: return -1
        val seq = seqCounter.incrementAndGet()

        encodePacketInto(
            buffer = txBuffer,
            type = type,
            flags = flags,
            sessionId = sessionId,
            seq = seq,
            dx = dx,
            dy = dy,
            scroll = scroll,
            mac = mac
        )

        return try {
            val packet = DatagramPacket(txBuffer, PACKET_SIZE, addr, targetPort)
            sock.send(packet)
            seq
        } catch (_: Exception) {
            -1
        }
    }

    private fun startReceiveLoop(sock: DatagramSocket, key: ByteArray) {
        recvExecutor.execute {
            val rxBuf = ByteArray(64)
            val rxPacket = DatagramPacket(rxBuf, rxBuf.size)
            val rxMac = try {
                Mac.getInstance("HmacSHA256").apply {
                    init(SecretKeySpec(key, "HmacSHA256"))
                }
            } catch (_: Exception) {
                return@execute
            }

            while (running.get() && !sock.isClosed) {
                try {
                    rxPacket.length = rxBuf.size
                    sock.receive(rxPacket)
                    if (rxPacket.length == PACKET_SIZE &&
                        rxBuf[0] == MAGIC_0 &&
                        rxBuf[1] == MAGIC_1 &&
                        rxBuf[2] == TYPE_PONG
                    ) {
                        if (verifyHmac(rxBuf, rxMac)) {
                            val bb = ByteBuffer.wrap(rxBuf, 4, 8).order(ByteOrder.BIG_ENDIAN)
                            val sid = bb.int
                            val pongSeq = bb.int
                            if (sid == sessionId) {
                                lastPongReceivedMs.set(System.currentTimeMillis())
                                if (pongSeq == lastPingSeq.get()) {
                                    val rttMs = ((System.nanoTime() - lastPingSentNanos.get()) / 1_000_000L)
                                        .toInt()
                                        .coerceIn(1, 999)
                                    _latencyMs.value = rttMs
                                }
                                _udpActive.value = true
                            }
                        }
                    }
                } catch (_: Exception) {
                    // Socket timeout or closed cleanly
                }
            }
        }
    }

    fun shutdown() {
        stop()
        sendExecutor.shutdownNow()
        recvExecutor.shutdownNow()
        pingScheduler.shutdownNow()
    }

    companion object {
        const val PACKET_SIZE = 32
        const val MAGIC_0: Byte = 0x57 // 'W'
        const val MAGIC_1: Byte = 0x47 // 'G'

        const val TYPE_MOVE: Byte = 1
        const val TYPE_SCROLL: Byte = 2
        const val TYPE_BUTTON: Byte = 3
        const val TYPE_PING: Byte = 4
        const val TYPE_PONG: Byte = 5

        fun commandToFlag(cmd: String): Byte? = when (cmd) {
            "left_click" -> 1
            "right_click" -> 2
            "double_click" -> 3
            "drag_toggle" -> 4
            "zoom_in" -> 5
            "zoom_out" -> 6
            else -> null
        }

        fun encodePacket(
            type: Byte,
            flags: Byte,
            sessionId: Int,
            seq: Int,
            dx: Float,
            dy: Float,
            scroll: Short,
            keyBytes: ByteArray
        ): ByteArray {
            val out = ByteArray(PACKET_SIZE)
            val mac = Mac.getInstance("HmacSHA256").apply {
                init(SecretKeySpec(keyBytes, "HmacSHA256"))
            }
            encodePacketInto(out, type, flags, sessionId, seq, dx, dy, scroll, mac)
            return out
        }

        private fun encodePacketInto(
            buffer: ByteArray,
            type: Byte,
            flags: Byte,
            sessionId: Int,
            seq: Int,
            dx: Float,
            dy: Float,
            scroll: Short,
            mac: Mac
        ) {
            val bb = ByteBuffer.wrap(buffer, 0, 24).order(ByteOrder.BIG_ENDIAN)
            bb.put(MAGIC_0)
            bb.put(MAGIC_1)
            bb.put(type)
            bb.put(flags)
            bb.putInt(sessionId)
            bb.putInt(seq)
            bb.putFloat(dx)
            bb.putFloat(dy)
            bb.putShort(scroll)
            bb.putShort(0)

            mac.reset()
            mac.update(buffer, 0, 24)
            val digest = mac.doFinal()
            System.arraycopy(digest, 0, buffer, 24, 8)
        }

        fun verifyHmac(packet: ByteArray, mac: Mac): Boolean {
            if (packet.size < PACKET_SIZE) return false
            mac.reset()
            mac.update(packet, 0, 24)
            val expected = mac.doFinal()
            var diff = 0
            for (i in 0 until 8) {
                diff = diff or ((packet[24 + i].toInt() xor expected[i].toInt()) and 0xFF)
            }
            return diff == 0
        }

        fun hexToBytes(hex: String): ByteArray {
            val clean = hex.trim()
            if (clean.length % 2 != 0 || clean.isEmpty()) return ByteArray(0)
            return try {
                ByteArray(clean.length / 2) { i ->
                    clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
                }
            } catch (_: Exception) {
                ByteArray(0)
            }
        }
    }
}
