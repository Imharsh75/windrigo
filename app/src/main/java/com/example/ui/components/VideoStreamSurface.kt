package com.example.ui.components

import android.media.MediaCodec
import android.media.MediaFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.viewinterop.AndroidView
import com.example.data.VideoScaleMode
import java.io.BufferedInputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Hardware-accelerated low-latency H.264 SurfaceView backed by Android MediaCodec.
 * Connects directly to the Windrigo PC companion's authenticated TCP :5445 Annex-B stream
 * and renders decoded frames directly to hardware composition with minimal latency.
 */
@Composable
fun VideoStreamSurface(
    host: String,
    port: Int,
    authToken: String,
    initialWidth: Int,
    initialHeight: Int,
    scaleMode: VideoScaleMode,
    onStreamConnected: (width: Int, height: Int) -> Unit,
    onStreamError: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val latestOnConnected by rememberUpdatedState(onStreamConnected)
    val latestOnError by rememberUpdatedState(onStreamError)

    var surfaceRef by remember { mutableStateOf<Surface?>(null) }
    var reportedWidth by remember(initialWidth) { mutableIntStateOf(initialWidth.coerceAtLeast(320)) }
    var reportedHeight by remember(initialHeight) { mutableIntStateOf(initialHeight.coerceAtLeast(180)) }

    // Start / restart native MediaCodec hardware decoder whenever surface or target endpoint changes
    DisposableEffect(host, port, authToken, surfaceRef) {
        val surface = surfaceRef
        val decoder = if (surface != null && surface.isValid && host.isNotBlank() && authToken.isNotBlank()) {
            H264HardwareDecoder(
                host = host,
                port = port,
                authToken = authToken,
                surface = surface,
                fallbackWidth = reportedWidth,
                fallbackHeight = reportedHeight,
                onConnected = { w, h ->
                    reportedWidth = w
                    reportedHeight = h
                    latestOnConnected(w, h)
                },
                onError = { msg -> latestOnError(msg) }
            ).also { it.start() }
        } else {
            null
        }

        onDispose {
            decoder?.stop()
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
            .clipToBounds()
            .testTag("video_stream_surface_container"),
        contentAlignment = Alignment.Center
    ) {
        val containerW = maxWidth
        val containerH = maxHeight
        val videoAspect = (reportedWidth.toFloat() / reportedHeight.toFloat()).coerceIn(0.5f, 3.5f)
        val containerAspect = if (containerH.value > 0f) containerW.value / containerH.value else 16f / 9f

        val (targetW, targetH) = when (scaleMode) {
            VideoScaleMode.FIT -> {
                if (containerAspect > videoAspect) {
                    (containerH * videoAspect) to containerH
                } else {
                    containerW to (containerW / videoAspect)
                }
            }
            VideoScaleMode.FILL -> {
                if (containerAspect > videoAspect) {
                    containerW to (containerW / videoAspect)
                } else {
                    (containerH * videoAspect) to containerH
                }
            }
        }

        AndroidView(
            modifier = Modifier
                .requiredSize(width = targetW, height = targetH)
                .testTag("video_stream_surface_view"),
            factory = { ctx ->
                SurfaceView(ctx).apply {
                    holder.addCallback(object : SurfaceHolder.Callback {
                        override fun surfaceCreated(holder: SurfaceHolder) {
                            surfaceRef = holder.surface
                        }

                        override fun surfaceChanged(
                            holder: SurfaceHolder,
                            format: Int,
                            width: Int,
                            height: Int
                        ) {
                            if (surfaceRef !== holder.surface) {
                                surfaceRef = holder.surface
                            }
                        }

                        override fun surfaceDestroyed(holder: SurfaceHolder) {
                            surfaceRef = null
                        }
                    })
                }
            }
        )
    }
}

/**
 * Splits a continuous H.264 Annex-B byte stream (3-byte `00 00 01` or 4-byte `00 00 00 01` start codes)
 * into complete NAL units across arbitrary TCP chunk boundaries with minimal allocation.
 */
internal class AnnexBNalSplitter(
    initialCapacity: Int = 512 * 1024,
    private val maxBufferBytes: Int = 4 * 1024 * 1024
) {
    private var buf = ByteArray(initialCapacity)
    private var size = 0

    fun feed(chunk: ByteArray, length: Int, onNalUnit: (ByteArray) -> Unit) {
        if (length <= 0) return
        if (size + length > maxBufferBytes) {
            // Protect memory if stream is malformed: drop stale buffered bytes
            size = 0
        }
        ensureCapacity(size + length)
        System.arraycopy(chunk, 0, buf, size, length)
        size += length

        var firstStart = findStartCode(buf, 0, size)
        if (firstStart < 0) {
            // Keep only last 3 bytes in case a start code splits across chunk boundary
            if (size > 3) {
                System.arraycopy(buf, size - 3, buf, 0, 3)
                size = 3
            }
            return
        }

        // Discard leading garbage before first start code
        if (firstStart > 0) {
            val remaining = size - firstStart
            System.arraycopy(buf, firstStart, buf, 0, remaining)
            size = remaining
        }

        var nalStart = 0
        while (true) {
            val scLen = startCodeLength(buf, nalStart, size)
            val nextStart = findStartCode(buf, nalStart + scLen, size)
            if (nextStart < 0) {
                break
            }
            val nalLen = nextStart - nalStart
            if (nalLen > scLen) {
                val nal = ByteArray(nalLen)
                System.arraycopy(buf, nalStart, nal, 0, nalLen)
                onNalUnit(nal)
            }
            nalStart = nextStart
        }

        if (nalStart > 0) {
            val remaining = size - nalStart
            System.arraycopy(buf, nalStart, buf, 0, remaining)
            size = remaining
        }
    }

    fun reset() {
        size = 0
    }

    private fun ensureCapacity(needed: Int) {
        if (needed <= buf.size) return
        var newCap = buf.size
        while (newCap < needed) {
            newCap = (newCap * 2).coerceAtMost(maxBufferBytes)
            if (newCap < needed && newCap == maxBufferBytes) {
                newCap = needed
                break
            }
        }
        buf = buf.copyOf(newCap)
    }

    companion object {
        fun extractNalType(nal: ByteArray): Int {
            val scLen = startCodeLength(nal, 0, nal.size)
            if (scLen == 0 || scLen >= nal.size) return -1
            return nal[scLen].toInt() and 0x1F
        }

        private fun startCodeLength(data: ByteArray, offset: Int, limit: Int): Int {
            if (offset + 3 < limit &&
                data[offset] == 0.toByte() &&
                data[offset + 1] == 0.toByte() &&
                data[offset + 2] == 0.toByte() &&
                data[offset + 3] == 1.toByte()
            ) {
                return 4
            }
            if (offset + 2 < limit &&
                data[offset] == 0.toByte() &&
                data[offset + 1] == 0.toByte() &&
                data[offset + 2] == 1.toByte()
            ) {
                return 3
            }
            return 0
        }

        private fun findStartCode(data: ByteArray, from: Int, limit: Int): Int {
            var i = from.coerceAtLeast(0)
            val end = limit - 3
            while (i <= end) {
                if (data[i] == 0.toByte() && data[i + 1] == 0.toByte()) {
                    if (data[i + 2] == 1.toByte()) {
                        return i
                    }
                    if (i + 3 < limit && data[i + 2] == 0.toByte() && data[i + 3] == 1.toByte()) {
                        return i
                    }
                }
                i++
            }
            return -1
        }
    }
}

private class H264HardwareDecoder(
    private val host: String,
    private val port: Int,
    private val authToken: String,
    private val surface: Surface,
    private val fallbackWidth: Int,
    private val fallbackHeight: Int,
    private val onConnected: (width: Int, height: Int) -> Unit,
    private val onError: (String) -> Unit
) {
    private val running = AtomicBoolean(false)
    private val mainHandler = Handler(Looper.getMainLooper())
    @Volatile
    private var activeSocket: Socket? = null
    private var workerThread: Thread? = null

    fun start() {
        if (!running.compareAndSet(false, true)) return
        workerThread = Thread(::runDecoderLoop, "windrigo-h264-decoder").apply {
            priority = Thread.MAX_PRIORITY
            isDaemon = true
            start()
        }
    }

    fun stop() {
        if (!running.compareAndSet(true, false)) return
        try {
            activeSocket?.close()
        } catch (_: Exception) {
        }
        workerThread?.interrupt()
        workerThread = null
    }

    private fun runDecoderLoop() {
        var codec: MediaCodec? = null
        var socket: Socket? = null
        val splitter = AnnexBNalSplitter()
        val bufferInfo = MediaCodec.BufferInfo()

        var streamW = fallbackWidth
        var streamH = fallbackHeight
        var cachedSps: ByteArray? = null
        var cachedPps: ByteArray? = null
        var codecConfigured = false
        var frameIndex = 0L

        fun drainOutput(mc: MediaCodec) {
            while (running.get()) {
                val outIdx = try {
                    mc.dequeueOutputBuffer(bufferInfo, 0L)
                } catch (_: Exception) {
                    break
                }
                when {
                    outIdx >= 0 -> {
                        // Render immediately to hardware Surface for minimum glass-to-glass latency
                        try {
                            mc.releaseOutputBuffer(outIdx, true)
                        } catch (_: Exception) {
                            break
                        }
                    }
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val fmt = mc.outputFormat
                        val w = fmt.getInteger(MediaFormat.KEY_WIDTH)
                        val h = fmt.getInteger(MediaFormat.KEY_HEIGHT)
                        if (w > 0 && h > 0) {
                            streamW = w
                            streamH = h
                            mainHandler.post { onConnected(w, h) }
                        }
                    }
                    else -> break
                }
            }
        }

        fun configureCodec(sps: ByteArray, pps: ByteArray): MediaCodec? {
            if (!surface.isValid) return null
            val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, streamW, streamH).apply {
                setByteBuffer("csd-0", ByteBuffer.wrap(sps))
                setByteBuffer("csd-1", ByteBuffer.wrap(pps))
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    setInteger(MediaFormat.KEY_LOW_LATENCY, 1)
                }
                setInteger(MediaFormat.KEY_PRIORITY, 0)
                setInteger(MediaFormat.KEY_OPERATING_RATE, Short.MAX_VALUE.toInt())
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, streamW * streamH)
            }
            return try {
                MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_VIDEO_AVC).apply {
                    configure(format, surface, null, 0)
                    start()
                }
            } catch (_: Exception) {
                // Retry with minimal compatible format if vendor codec rejects optional keys
                try {
                    val minimal = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, streamW, streamH).apply {
                        setByteBuffer("csd-0", ByteBuffer.wrap(sps))
                        setByteBuffer("csd-1", ByteBuffer.wrap(pps))
                    }
                    MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_VIDEO_AVC).apply {
                        configure(minimal, surface, null, 0)
                        start()
                    }
                } catch (e: Exception) {
                    mainHandler.post { onError("Hardware H.264 decoder error: ${e.message}") }
                    null
                }
            }
        }

        fun queueNal(mc: MediaCodec, nal: ByteArray, flags: Int) {
            if (!running.get()) return
            val inIdx = try {
                mc.dequeueInputBuffer(15_000L)
            } catch (_: Exception) {
                return
            }
            if (inIdx >= 0) {
                val inputBuf = mc.getInputBuffer(inIdx) ?: return
                inputBuf.clear()
                if (nal.size <= inputBuf.capacity()) {
                    inputBuf.put(nal)
                    val ptsUs = frameIndex++ * 16_666L
                    try {
                        mc.queueInputBuffer(inIdx, 0, nal.size, ptsUs, flags)
                    } catch (_: Exception) {
                    }
                } else {
                    mc.queueInputBuffer(inIdx, 0, 0, 0L, 0)
                }
            }
            drainOutput(mc)
        }

        try {
            var attempt = 0
            while (running.get() && attempt < 4) {
                attempt++
                try {
                    val s = Socket()
                    activeSocket = s
                    socket = s
                    s.tcpNoDelay = true
                    s.receiveBufferSize = 262_144
                    s.connect(InetSocketAddress(host, port), 3500)
                    s.soTimeout = 4000

                    val out: OutputStream = s.getOutputStream()
                    out.write("AUTH $authToken\n".toByteArray(Charsets.UTF_8))
                    out.flush()

                    val input = BufferedInputStream(s.getInputStream(), 65_536)
                    val headerLine = readAsciiLine(input)
                    if (!headerLine.startsWith("OK")) {
                        mainHandler.post { onError("PC rejected stream auth ($headerLine).") }
                        return
                    }

                    val parts = headerLine.split(" ")
                    if (parts.size >= 3) {
                        parts[1].toIntOrNull()?.takeIf { it > 0 }?.let { streamW = it }
                        parts[2].toIntOrNull()?.takeIf { it > 0 }?.let { streamH = it }
                    }
                    mainHandler.post { onConnected(streamW, streamH) }
                    attempt = 0

                    val readBuf = ByteArray(32_768)
                    while (running.get()) {
                        val read = try {
                            input.read(readBuf)
                        } catch (_: SocketTimeoutException) {
                            codec?.let { drainOutput(it) }
                            continue
                        }
                        if (read == -1) break

                        splitter.feed(readBuf, read) { nal ->
                            if (!running.get()) return@feed
                            val nalType = AnnexBNalSplitter.extractNalType(nal)
                            when (nalType) {
                                7 -> {
                                    cachedSps = nal
                                    val pps = cachedPps
                                    if (!codecConfigured && pps != null) {
                                        codec = configureCodec(nal, pps)
                                        codecConfigured = codec != null
                                    } else if (codecConfigured) {
                                        codec?.let { queueNal(it, nal, MediaCodec.BUFFER_FLAG_CODEC_CONFIG) }
                                    }
                                }
                                8 -> {
                                    cachedPps = nal
                                    val sps = cachedSps
                                    if (!codecConfigured && sps != null) {
                                        codec = configureCodec(sps, nal)
                                        codecConfigured = codec != null
                                    } else if (codecConfigured) {
                                        codec?.let { queueNal(it, nal, MediaCodec.BUFFER_FLAG_CODEC_CONFIG) }
                                    }
                                }
                                1, 5 -> {
                                    val activeCodec = codec
                                    if (activeCodec != null && codecConfigured) {
                                        queueNal(activeCodec, nal, 0)
                                    }
                                }
                            }
                        }
                    }
                } catch (e: Exception) {
                    if (!running.get()) break
                    if (attempt >= 4) {
                        mainHandler.post { onError("Video stream disconnected: ${e.message ?: "unreachable"}") }
                    } else {
                        try {
                            Thread.sleep(500L)
                        } catch (_: InterruptedException) {
                            break
                        }
                    }
                } finally {
                    splitter.reset()
                    try {
                        socket?.close()
                    } catch (_: Exception) {
                    }
                    socket = null
                    activeSocket = null
                }
            }
        } finally {
            try {
                codec?.stop()
            } catch (_: Exception) {
            }
            try {
                codec?.release()
            } catch (_: Exception) {
            }
            try {
                socket?.close()
            } catch (_: Exception) {
            }
            activeSocket = null
        }
    }

    private fun readAsciiLine(input: BufferedInputStream): String {
        val sb = StringBuilder(64)
        var count = 0
        while (count < 256) {
            val b = input.read()
            if (b == -1 || b == '\n'.code) break
            if (b != '\r'.code) {
                sb.append(b.toChar())
            }
            count++
        }
        return sb.toString().trim()
    }
}
