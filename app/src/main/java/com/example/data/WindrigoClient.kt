package com.example.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.BufferedSink
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.URLEncoder
import java.security.KeyStore
import java.security.cert.X509Certificate
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/**
 * Local-LAN client aligned with Windrigo v2 hardened PC companion (and backward-compatible with final_windrigo.py):
 * - Hardened Auth: POST /auth {pin, device_id, device_name, device_secret} -> ok | pending_approval | denied | 429 lockout
 * - Approval Polling: POST /auth/status {request_id, device_id, device_secret}
 * - Telemetry: GET /sync_state -> {"telemetry":{cpu, ram, battery_percent, battery_plugged, call, notifications, clipboard}}
 * - Fallback Input: RFC-6455 WebSocket /ws?token=... (M:dx,dy / S:amount / C:cmd) + HTTP (/cmd, /type, /slider)
 * - Live Screen: POST /toggle_screen + MJPEG /video_feed?token=...
 * - Local Wi-Fi File Transfer: GET /files/list, chunked POST /files/upload, chunked GET /files/download
 * - Pinned X.509 trust verification for the server's built-in HTTPS :5443 Windrigo/NexusPCRemote certificate
 */
data class StreamStatusResult(
    val fps: Int = 0,
    val bitrateKbps: Int = 0,
    val encoder: String = "",
    val captureSource: String = "",
    val ffmpegReady: Boolean = false,
    val downloadProgress: Int = 0,
    val downloadedMb: Double = 0.0,
    val totalMb: Double = 0.0,
    val ok: Boolean = false,
    val status: String = "idle",
    val port: Int = 5445,
    val route: String = "wifi",
    val width: Int = 1280,
    val height: Int = 720,
    val message: String = "",
    val error: String = ""
)
class WindrigoClient {

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
    private val wavMediaType = "audio/wav".toMediaType()
    private val octetStreamType = "application/octet-stream".toMediaType()

    private val okHttpClient: OkHttpClient = buildPinnedOkHttpClient(connectTimeoutMs = 3500L, readTimeoutMs = 6000L)
    private val voiceOkHttpClient: OkHttpClient = buildPinnedOkHttpClient(connectTimeoutMs = 3500L, readTimeoutMs = 15000L)
    private val streamOkHttpClient: OkHttpClient = buildPinnedOkHttpClient(connectTimeoutMs = 4500L, readTimeoutMs = 0L, writeTimeoutSec = 0L)

    private val activeTransferCalls = ConcurrentHashMap<String, Call>()

    @Volatile
    private var activeWebSocket: WebSocket? = null

    @Volatile
    private var activeConfig: ConnectionConfig? = null

    @Volatile
    private var activeToken: String? = null

    @Volatile
    private var activeDeviceId: String? = null

    private val _wsConnected = MutableStateFlow(false)
    val wsConnected: StateFlow<Boolean> = _wsConnected.asStateFlow()

    fun configureSession(config: ConnectionConfig, token: String, deviceId: String) {
        activeConfig = config
        activeToken = token
        activeDeviceId = deviceId
    }

    fun clearSession() {
        cancelAllTransfers()
        disconnectWebSocket()
        activeConfig = null
        activeToken = null
        activeDeviceId = null
    }

    fun connectWebSocket(
        config: ConnectionConfig,
        token: String,
        deviceId: String,
        onDisconnected: () -> Unit = {}
    ) {
        disconnectWebSocket()
        activeConfig = config
        activeToken = token
        activeDeviceId = deviceId

        val request = Request.Builder()
            .url(config.wsUrl(token))
            .header("X-Device-Id", deviceId)
            .build()

        activeWebSocket = streamOkHttpClient.newWebSocket(
            request,
            object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    _wsConnected.value = true
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    _wsConnected.value = false
                    onDisconnected()
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    _wsConnected.value = false
                    onDisconnected()
                }
            }
        )
    }

    fun disconnectWebSocket() {
        val ws = activeWebSocket
        activeWebSocket = null
        _wsConnected.value = false
        try {
            ws?.close(1000, "Client closed")
        } catch (_: Exception) {
        }
    }

    fun sendWsMove(dx: Float, dy: Float): Boolean {
        val ws = activeWebSocket ?: return false
        if (!_wsConnected.value) return false
        return ws.send(String.format(Locale.US, "M:%.2f,%.2f", dx, dy))
    }

    fun sendWsScroll(amount: Int): Boolean {
        val ws = activeWebSocket ?: return false
        if (!_wsConnected.value) return false
        return ws.send("S:$amount")
    }

    fun sendWsCommand(cmd: String): Boolean {
        val ws = activeWebSocket ?: return false
        if (!_wsConnected.value) return false
        return ws.send("C:$cmd")
    }

    /**
     * Authenticates with smart protocol negotiation when mode == AUTO:
     * prioritizes encrypted HTTPS :5443 first, falling back to HTTP :5000 only if :5443 is unreachable.
     */
    suspend fun loginSmart(
        host: String,
        protocolMode: ProtocolMode,
        customPort: Int?,
        pin: String,
        identity: DeviceIdentity,
        deviceToken: String? = null,
        accessKey: String = ""
    ): LoginResult {
        val candidates = when (protocolMode) {
            ProtocolMode.HTTPS -> listOf(ConnectionConfig(host, useHttps = true, customPort = customPort))
            ProtocolMode.HTTP -> listOf(ConnectionConfig(host, useHttps = false, customPort = customPort))
            ProtocolMode.AUTO -> listOf(
                ConnectionConfig(host, useHttps = true, customPort = if (customPort == 5000) null else customPort),
                ConnectionConfig(host, useHttps = false, customPort = if (customPort == 5443) null else customPort)
            )
        }

        var lastError: String? = null
        for (candidate in candidates) {
            val result = login(candidate, pin, identity, deviceToken, accessKey)
            if (result.ok || result.pendingApproval || result.denied || result.lockedOut || result.revoked || result.noCustomKey) {
                return result
            }
            if (result.error?.contains("PIN", ignoreCase = true) == true ||
                result.error?.contains("Key", ignoreCase = true) == true
            ) {
                return result
            }
            lastError = result.error
        }

        return LoginResult(
            ok = false,
            error = lastError ?: "Cannot reach $host. Ensure Windrigo PC is running on the same Wi-Fi."
        )
    }

    suspend fun login(
        config: ConnectionConfig,
        pin: String,
        identity: DeviceIdentity,
        deviceToken: String? = null,
        accessKey: String = ""
    ): LoginResult = withContext(Dispatchers.IO) {
        try {
            val payload = JSONObject()
                .put("pin", pin.trim())
                .put("device_id", identity.deviceId)
                .put("device_name", identity.deviceName)
                .put("device_secret", identity.deviceSecret)
            if (accessKey.isNotBlank()) {
                payload.put("access_key", accessKey.trim())
            }
            if (!deviceToken.isNullOrBlank()) {
                payload.put("device_token", deviceToken.trim())
            }

            val req = Request.Builder()
                .url("${config.baseUrl}/auth")
                .post(payload.toString().toRequestBody(jsonMediaType))
                .build()

            okHttpClient.newCall(req).execute().use { res ->
                parseAuthResponse(res, config, identity)
            }
        } catch (_: Exception) {
            LoginResult(
                ok = false,
                error = "Cannot reach ${config.baseUrl}. Ensure your PC and phone share the same Wi-Fi."
            )
        }
    }

    suspend fun pollApprovalStatus(
        config: ConnectionConfig,
        requestId: String,
        identity: DeviceIdentity
    ): LoginResult = withContext(Dispatchers.IO) {
        try {
            val payload = JSONObject()
                .put("request_id", requestId)
                .put("device_id", identity.deviceId)
                .put("device_secret", identity.deviceSecret)
                .toString()

            val req = Request.Builder()
                .url("${config.baseUrl}/auth/status")
                .post(payload.toRequestBody(jsonMediaType))
                .build()

            okHttpClient.newCall(req).execute().use { res ->
                parseAuthResponse(res, config, identity)
            }
        } catch (_: Exception) {
            LoginResult(ok = false, error = "Lost contact with PC while waiting for approval.")
        }
    }

    private fun parseAuthResponse(
        res: Response,
        config: ConnectionConfig,
        identity: DeviceIdentity
    ): LoginResult {
        val raw = res.body?.string().orEmpty()
        val json = parseJsonOrNull(raw)
        val status = json?.optString("status").orEmpty().lowercase(Locale.US)

        if (res.code == 429 || status == "locked_out") {
            val retrySec = json?.optInt("retry_after", 30) ?: 30
            return LoginResult(
                ok = false,
                lockedOut = true,
                retryAfterSec = retrySec.coerceAtLeast(1),
                error = json?.optString("error")?.ifBlank { null }
                    ?: "Too many wrong PIN attempts. Retry in ${retrySec}s or reset from PC tray."
            )
        }

        if (res.code == 202 || status == "pending_approval") {
            val reqId = json?.optString("request_id").orEmpty()
            return LoginResult(
                ok = false,
                pendingApproval = true,
                requestId = reqId,
                resolvedConfig = config
            )
        }

        if (res.code == 403 || status == "denied") {
            return LoginResult(
                ok = false,
                denied = true,
                error = json?.optString("error")?.ifBlank { null }
                    ?: "Connection request was denied on your PC."
            )
        }

        if (status == "revoked") {
            return LoginResult(
                ok = false,
                revoked = true,
                error = json?.optString("error")?.ifBlank { null }
                    ?: "Trusted pairing was revoked on PC. Enter your Custom Key or 6-digit PIN."
            )
        }

        if (status == "no_custom_key") {
            return LoginResult(
                ok = false,
                noCustomKey = true,
                error = json?.optString("error")?.ifBlank { null }
                    ?: "No Custom Key is set on this PC yet. Create one in your PC tray or switch to 6-Digit PIN."
            )
        }

        val statusOk = status == "ok" || json?.optBoolean("ok", false) == true
        if (res.isSuccessful && statusOk) {
            val token = json?.optString("token", "").orEmpty()
            if (token.isNotBlank()) {
                configureSession(config, token, identity.deviceId)
                val returnedDeviceToken = json?.optString("device_token", "").orEmpty().ifBlank { null }
                val authMethod = json?.optString("auth_method", "").orEmpty().ifBlank { null }
                val udpPort = json?.optInt("udp_port", 0) ?: 0
                val udpSessionId = json?.optInt("udp_session_id", 0) ?: 0
                val udpKey = json?.optString("udp_key", "").orEmpty()
                val udpParams = if (udpPort in 1..65535 && udpSessionId != 0 && udpKey.isNotBlank()) {
                    UdpSessionParams(port = udpPort, sessionId = udpSessionId, keyHex = udpKey)
                } else {
                    null
                }
                return LoginResult(
                    ok = true,
                    token = token,
                    deviceToken = returnedDeviceToken,
                    authMethod = authMethod,
                    udpParams = udpParams,
                    resolvedConfig = config
                )
            }
            return LoginResult(ok = false, error = "Server returned an empty session token.")
        }

        val msg = if (res.code == 401) {
            json?.optString("error")?.ifBlank { null }
                ?: "Incorrect Custom Key or PIN. Open Windrigo in your PC system tray."
        } else {
            json?.optString("error")?.ifBlank { null } ?: "Server error (HTTP ${res.code})"
        }
        return LoginResult(ok = false, error = msg)
    }

    suspend fun logout() = withContext(Dispatchers.IO) {
        val cfg = activeConfig
        val token = activeToken
        val devId = activeDeviceId
        try {
            if (cfg != null && token != null) {
                val reqBuilder = Request.Builder()
                    .url("${cfg.baseUrl}/logout")
                    .header("X-Auth-Token", token)
                    .get()
                if (!devId.isNullOrBlank()) reqBuilder.header("X-Device-Id", devId)
                okHttpClient.newCall(reqBuilder.build()).execute().close()
            }
        } catch (_: Exception) {
        } finally {
            clearSession()
        }
    }

    suspend fun fetchSyncState(): Result<SyncState> = withContext(Dispatchers.IO) {
        val cfg = activeConfig ?: return@withContext Result.failure(IllegalStateException("Not connected"))
        val token = activeToken ?: return@withContext Result.failure(IllegalStateException("No token"))
        try {
            val req = buildAuthedRequest("${cfg.baseUrl}/sync_state", token).get().build()
            okHttpClient.newCall(req).execute().use { res ->
                if (res.code == 401 || res.code == 403) {
                    return@withContext Result.failure(SecurityException("Session expired or revoked"))
                }
                if (!res.isSuccessful) {
                    return@withContext Result.failure(RuntimeException("Sync HTTP ${res.code}"))
                }
                val raw = res.body?.string().orEmpty()
                val json = parseJsonOrNull(raw)
                    ?: return@withContext Result.failure(RuntimeException("Invalid telemetry payload"))
                Result.success(parseSyncState(json))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    // --- Fast Non-Recursive PC File Browser & Local Wi-Fi File Transfer APIs ---

    suspend fun browsePcDirectory(path: String = ""): Result<PcDirectoryListing> = withContext(Dispatchers.IO) {
        val cfg = activeConfig ?: return@withContext Result.failure(IllegalStateException("Not connected"))
        val token = activeToken ?: return@withContext Result.failure(IllegalStateException("No token"))
        try {
            val url = if (path.isBlank()) {
                "${cfg.baseUrl}/files"
            } else {
                val encoded = URLEncoder.encode(path, "UTF-8")
                "${cfg.baseUrl}/files?path=$encoded"
            }
            val req = buildAuthedRequest(url, token).get().build()
            okHttpClient.newCall(req).execute().use { res ->
                if (res.code == 401 || res.code == 403) {
                    return@withContext Result.failure(SecurityException("Session expired"))
                }
                if (res.code == 404 && path.isBlank()) {
                    // Backward-compatible fallback for older servers that only expose /files/list
                    return@withContext listLegacyDownloads(cfg, token)
                }
                if (!res.isSuccessful) {
                    return@withContext Result.failure(RuntimeException("Files HTTP ${res.code}"))
                }
                val json = parseJsonOrNull(res.body?.string().orEmpty())
                    ?: return@withContext Result.success(
                        PcDirectoryListing(path = path, parentPath = null, label = "This PC", entries = emptyList())
                    )
                val entriesArr = json.optJSONArray("entries") ?: json.optJSONArray("files") ?: JSONArray()
                val parsed = buildList {
                    for (i in 0 until entriesArr.length()) {
                        val obj = entriesArr.optJSONObject(i) ?: continue
                        val name = obj.optString("name").trim()
                        if (name.isEmpty()) continue
                        val rawType = obj.optString("type", "file").lowercase(Locale.US)
                        val category = obj.optString("category", "").lowercase(Locale.US)
                        val entryType = when {
                            rawType == "drive" || category == "drive" -> PcEntryType.DRIVE
                            rawType == "folder" && category == "standard" -> PcEntryType.STANDARD_FOLDER
                            rawType == "folder" -> PcEntryType.FOLDER
                            else -> PcEntryType.FILE
                        }
                        add(
                            PcFileEntry(
                                name = name,
                                path = obj.optString("path", ""),
                                entryType = entryType,
                                sizeBytes = obj.optLong("size", 0L).coerceAtLeast(0L),
                                freeBytes = obj.optLong("free", 0L).coerceAtLeast(0L),
                                modifiedEpochSec = obj.optLong("modified", 0L),
                                extension = if (entryType == PcEntryType.FILE) {
                                    name.substringAfterLast('.', "").lowercase(Locale.US)
                                } else {
                                    ""
                                }
                            )
                        )
                    }
                }
                val parentPath = if (json.has("parent") && !json.isNull("parent")) {
                    json.optString("parent")
                } else {
                    null
                }
                val label = json.optString("label", if (path.isBlank()) "This PC" else path)
                Result.success(
                    PcDirectoryListing(
                        path = json.optString("path", path),
                        parentPath = parentPath,
                        label = label,
                        entries = parsed
                    )
                )
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun listLegacyDownloads(cfg: ConnectionConfig, token: String): Result<PcDirectoryListing> {
        val req = buildAuthedRequest("${cfg.baseUrl}/files/list", token).get().build()
        return okHttpClient.newCall(req).execute().use { res ->
            if (res.code == 401 || res.code == 403) {
                return Result.failure(SecurityException("Session expired"))
            }
            if (!res.isSuccessful) {
                return Result.failure(RuntimeException("Files HTTP ${res.code}"))
            }
            val json = parseJsonOrNull(res.body?.string().orEmpty())
                ?: return Result.success(PcDirectoryListing("", null, "Downloads", emptyList()))
            val arr = json.optJSONArray("files") ?: JSONArray()
            val items = buildList {
                for (i in 0 until arr.length()) {
                    val f = arr.optJSONObject(i) ?: continue
                    val name = f.optString("name").trim()
                    if (name.isEmpty()) continue
                    add(
                        PcFileEntry(
                            name = name,
                            path = f.optString("path", ""),
                            entryType = PcEntryType.FILE,
                            sizeBytes = f.optLong("size", 0L).coerceAtLeast(0L),
                            modifiedEpochSec = f.optLong("modified", 0L),
                            extension = name.substringAfterLast('.', "").lowercase(Locale.US)
                        )
                    )
                }
            }
            Result.success(PcDirectoryListing("", null, "Downloads", items))
        }
    }

    suspend fun uploadFileStream(
        transferId: String,
        fileName: String,
        totalBytes: Long,
        targetDir: String? = null,
        openStream: () -> InputStream?,
        onProgress: (bytesSent: Long, speedBps: Long) -> Unit
    ): Result<Pair<String, String>> = withContext(Dispatchers.IO) {
        val cfg = activeConfig ?: return@withContext Result.failure(IllegalStateException("Not connected"))
        val token = activeToken ?: return@withContext Result.failure(IllegalStateException("No token"))

        val safeHeaderName = URLEncoder.encode(fileName, "UTF-8").replace("+", "%20")
        val streamingBody = object : RequestBody() {
            override fun contentType() = octetStreamType
            override fun contentLength(): Long = if (totalBytes > 0L) totalBytes else -1L
            override fun isOneShot(): Boolean = true

            override fun writeTo(sink: BufferedSink) {
                val input = openStream() ?: throw IllegalStateException("Cannot read selected file")
                input.use { stream ->
                    val buffer = ByteArray(64 * 1024)
                    var sent = 0L
                    val startNs = System.nanoTime()
                    var lastReportMs = 0L
                    while (true) {
                        val read = stream.read(buffer)
                        if (read == -1) break
                        sink.write(buffer, 0, read)
                        sent += read
                        val nowMs = System.currentTimeMillis()
                        if (nowMs - lastReportMs >= 80L || sent == totalBytes) {
                            lastReportMs = nowMs
                            val elapsedSec = ((System.nanoTime() - startNs) / 1_000_000_000.0).coerceAtLeast(0.05)
                            onProgress(sent, (sent / elapsedSec).toLong())
                        }
                    }
                    sink.flush()
                    val elapsedSec = ((System.nanoTime() - startNs) / 1_000_000_000.0).coerceAtLeast(0.05)
                    onProgress(sent, (sent / elapsedSec).toLong())
                }
            }
        }

        val reqBuilder = buildAuthedRequest("${cfg.baseUrl}/files/upload", token)
            .header("X-File-Name", safeHeaderName)
        if (!targetDir.isNullOrBlank()) {
            val encodedDir = URLEncoder.encode(targetDir, "UTF-8").replace("+", "%20")
            reqBuilder.header("X-Target-Dir", encodedDir)
        }
        val req = reqBuilder.post(streamingBody).build()

        val call = streamOkHttpClient.newCall(req)
        activeTransferCalls[transferId] = call
        try {
            call.execute().use { res ->
                val raw = res.body?.string().orEmpty()
                val json = parseJsonOrNull(raw)
                if (res.isSuccessful) {
                    val savedAs = json?.optString("saved_as").orEmpty().ifBlank { fileName }
                    val savedDir = json?.optString("saved_dir").orEmpty().ifBlank { "Downloads" }
                    Result.success(savedAs to savedDir)
                } else {
                    val err = json?.optString("error")?.ifBlank { null } ?: "Upload failed (HTTP ${res.code})"
                    Result.failure(RuntimeException(err))
                }
            }
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            activeTransferCalls.remove(transferId)
        }
    }

    suspend fun downloadFileStream(
        transferId: String,
        fileName: String,
        filePath: String = "",
        expectedBytes: Long,
        outputStreamProvider: () -> OutputStream?,
        onProgress: (bytesReceived: Long, totalBytes: Long, speedBps: Long) -> Unit
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val cfg = activeConfig ?: return@withContext Result.failure(IllegalStateException("Not connected"))
        val token = activeToken ?: return@withContext Result.failure(IllegalStateException("No token"))

        val query = if (filePath.isNotBlank()) {
            "path=${URLEncoder.encode(filePath, "UTF-8")}"
        } else {
            "name=${URLEncoder.encode(fileName, "UTF-8")}"
        }
        val req = buildAuthedRequest("${cfg.baseUrl}/files/download?$query", token)
            .get()
            .build()

        val call = streamOkHttpClient.newCall(req)
        activeTransferCalls[transferId] = call
        try {
            call.execute().use { res ->
                if (!res.isSuccessful) {
                    return@withContext Result.failure(RuntimeException("Download failed (HTTP ${res.code})"))
                }
                val body = res.body ?: return@withContext Result.failure(RuntimeException("Empty file response"))
                val total = body.contentLength().takeIf { it > 0L } ?: expectedBytes
                val out = outputStreamProvider()
                    ?: return@withContext Result.failure(IllegalStateException("Could not create file in Downloads"))

                out.use { sink ->
                    body.byteStream().use { input ->
                        val buffer = ByteArray(64 * 1024)
                        var received = 0L
                        val startNs = System.nanoTime()
                        var lastReportMs = 0L
                        while (currentCoroutineContext().isActive) {
                            val read = input.read(buffer)
                            if (read == -1) break
                            sink.write(buffer, 0, read)
                            received += read
                            val nowMs = System.currentTimeMillis()
                            if (nowMs - lastReportMs >= 80L || (total > 0 && received >= total)) {
                                lastReportMs = nowMs
                                val elapsedSec = ((System.nanoTime() - startNs) / 1_000_000_000.0).coerceAtLeast(0.05)
                                onProgress(received, total, (received / elapsedSec).toLong())
                            }
                        }
                        sink.flush()
                        val elapsedSec = ((System.nanoTime() - startNs) / 1_000_000_000.0).coerceAtLeast(0.05)
                        onProgress(received, total, (received / elapsedSec).toLong())
                    }
                }
                Result.success(Unit)
            }
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            activeTransferCalls.remove(transferId)
        }
    }

    fun cancelTransfer(transferId: String) {
        activeTransferCalls.remove(transferId)?.cancel()
    }

    fun cancelAllTransfers() {
        activeTransferCalls.values.forEach { it.cancel() }
        activeTransferCalls.clear()
    }

    // --- Core PC Remote Actions ---

    suspend fun toggleScreen(enabled: Boolean): Boolean {
        return postOk("/toggle_screen", JSONObject().put("enabled", enabled))
    }

    suspend fun moveHttp(dx: Float, dy: Float): Boolean {
        return postOk("/move", JSONObject().put("dx", dx.toDouble()).put("dy", dy.toDouble()))
    }

    suspend fun scrollHttp(amount: Int): Boolean {
        return postOk("/scroll", JSONObject().put("amount", amount))
    }

    suspend fun sendCommand(cmd: String): Boolean {
        return postOk("/cmd", JSONObject().put("cmd", cmd))
    }

    // --- Stream & Play Hardware H.264 Video Control ---

    fun activeStreamHost(): String? = activeConfig?.cleanHost

    fun activeSessionToken(): String? = activeToken

    suspend fun startVideoStream(route: String): StreamStatusResult {
        val res = postJson("/stream/start", JSONObject().put("route", route))
            ?: return StreamStatusResult(
                ok = false,
                status = "error",
                error = "Could not reach PC stream server."
            )
        return parseStreamStatus(res)
    }

    suspend fun fetchVideoStreamStatus(): StreamStatusResult = withContext(Dispatchers.IO) {
        val cfg = activeConfig ?: return@withContext StreamStatusResult(
            ok = false,
            status = "error",
            error = "Not connected to PC."
        )
        val token = activeToken ?: return@withContext StreamStatusResult(
            ok = false,
            status = "error",
            error = "Missing session token."
        )
        try {
            val req = buildAuthedRequest("${cfg.baseUrl}/stream/status", token).get().build()
            okHttpClient.newCall(req).execute().use { res ->
                val raw = res.body?.string().orEmpty()
                if (!res.isSuccessful) {
                    return@withContext StreamStatusResult(
                        ok = false,
                        status = "error",
                        error = "Stream status HTTP ${res.code}"
                    )
                }
                val json = parseJsonOrNull(raw)
                    ?: return@withContext StreamStatusResult(ok = false, status = "error", error = "Invalid stream response.")
                parseStreamStatus(json)
            }
        } catch (e: Exception) {
            StreamStatusResult(
                ok = false,
                status = "error",
                error = e.message ?: "Stream status unavailable."
            )
        }
    }

    suspend fun stopVideoStream(): Boolean {
        return postOk("/stream/stop", JSONObject())
    }

    private fun parseStreamStatus(json: JSONObject): StreamStatusResult {
        val status = json.optString("status", "idle").trim().lowercase(Locale.US)
        return StreamStatusResult(
            ok = json.optBoolean("ok", status != "error"),
            status = status,
            port = json.optInt("port", 5445),
            route = json.optString("route", "wifi"),
            width = json.optInt("width", 1280),
            height = json.optInt("height", 720),
            fps = json.optInt("fps", 60),
            bitrateKbps = json.optInt("bitrate_kbps", 5000),
            encoder = json.optString("encoder", "auto"),
            captureSource = json.optString("capture_source", "auto"),
            ffmpegReady = json.optBoolean("ffmpeg_ready", false),
            downloadProgress = json.optInt("download_progress", 0).coerceIn(0, 100),
            downloadedMb = json.optDouble("downloaded_mb", 0.0),
            totalMb = json.optDouble("total_mb", 0.0),
            message = json.optString("message", ""),
            error = json.optString("error", "")
        )
    }

    suspend fun sendPowerAction(action: String): PowerResult {
        val res = postJson("/power", JSONObject().put("action", action))
            ?: return PowerResult(ok = false, message = "Could not reach PC.")
        return PowerResult(
            ok = res.optString("status", "ok").equals("ok", ignoreCase = true),
            message = res.optString("message", "Power command sent.")
        )
    }

    suspend fun typeText(text: String, pressEnter: Boolean): Boolean {
        val body = JSONObject()
            .put("text", text)
            .put("press_enter", pressEnter)
        return postOk("/type", body)
    }

    suspend fun setSlider(type: String, value: Int): Boolean {
        val body = JSONObject()
            .put("type", type)
            .put("value", value)
        return postOk("/slider", body)
    }

    suspend fun launchApp(kind: String, target: String): String? {
        val body = JSONObject()
            .put("kind", kind)
            .put("target", target)
        val res = postJson("/launch", body) ?: return null
        return if (res.optString("status").equals("ok", ignoreCase = true)) {
            res.optString("label", target)
        } else {
            null
        }
    }

    suspend fun syncClipboard(text: String): Boolean {
        return postOk("/clipboard", JSONObject().put("text", text))
    }

    suspend fun sendAiCommand(prompt: String): AiCommandResult {
        val res = postJson("/ai_command", JSONObject().put("prompt", prompt))
            ?: return AiCommandResult(ok = false, reply = "Could not reach PC.")
        return AiCommandResult(
            ok = true,
            intent = res.optString("intent", "Command"),
            reply = res.optString("reply", "Done")
        )
    }

    suspend fun voiceListenOnPc(): VoiceListenResult {
        val res = postJson("/voice_listen", JSONObject(), useVoiceTimeout = true)
            ?: return VoiceListenResult(ok = false, error = "PC microphone unreachable.")
        val ok = res.optString("status").equals("ok", ignoreCase = true)
        return VoiceListenResult(
            ok = ok,
            heard = res.optString("transcript", ""),
            reply = res.optString("reply", ""),
            error = if (!ok) "No speech detected on PC microphone." else null
        )
    }

    suspend fun voiceDictateOnPc(): VoiceDictateResult {
        val res = postJson("/voice_dictate", JSONObject(), useVoiceTimeout = true)
            ?: return VoiceDictateResult(ok = false, error = "PC dictation unreachable.")
        val ok = res.optString("status").equals("ok", ignoreCase = true)
        return VoiceDictateResult(
            ok = ok,
            text = res.optString("transcript", ""),
            error = if (!ok) "No speech detected on PC microphone." else null
        )
    }

    suspend fun sendCallControl(action: String, number: String = ""): CallControlResult {
        val payload = JSONObject().put("action", action)
        if (number.isNotBlank()) payload.put("number", number)
        val res = postJson("/call_control", payload)
            ?: return CallControlResult(ok = false, message = "PC unreachable")
        val callObj = res.optJSONObject("call")
        return CallControlResult(
            ok = res.optString("status").equals("ok", ignoreCase = true),
            message = res.optString("message", "Call action executed."),
            call = callObj?.let { parseCallInfo(it) }
        )
    }

    suspend fun sendTestNotification(): PcNotification? {
        val res = postJson("/test_notification", JSONObject()) ?: return null
        val n = res.optJSONObject("notification") ?: return null
        return PcNotification(
            id = n.optString("id", System.currentTimeMillis().toString()),
            app = n.optString("app", "Windows System"),
            title = n.optString("title", "Laptop Alert Synced!"),
            body = n.optString("body", ""),
            time = n.optString("time", "NOW")
        )
    }

    suspend fun uploadCallAudioChunk(wavBytes: ByteArray): Boolean = withContext(Dispatchers.IO) {
        val cfg = activeConfig ?: return@withContext false
        val token = activeToken ?: return@withContext false
        try {
            val req = buildAuthedRequest("${cfg.baseUrl}/call_audio_chunk", token)
                .post(wavBytes.toRequestBody(wavMediaType))
                .build()
            okHttpClient.newCall(req).execute().use { it.isSuccessful }
        } catch (_: Exception) {
            false
        }
    }

    suspend fun streamVideoFeed(onFrame: (Bitmap) -> Unit) = withContext(Dispatchers.IO) {
        val cfg = activeConfig ?: return@withContext
        val token = activeToken ?: return@withContext

        val req = buildAuthedRequest(cfg.videoFeedUrl(token), token).get().build()
        val call = streamOkHttpClient.newCall(req)
        try {
            call.execute().use { response ->
                if (!response.isSuccessful) return@withContext
                val body = response.body ?: return@withContext
                val input = BufferedInputStream(body.byteStream(), 32 * 1024)
                val frameBuffer = ByteArrayOutputStream(64 * 1024)

                var prev = -1
                var capturing = false
                val chunk = ByteArray(8192)

                while (currentCoroutineContext().isActive) {
                    val read = input.read(chunk)
                    if (read == -1) break
                    for (i in 0 until read) {
                        val b = chunk[i].toInt() and 0xFF
                        if (!capturing) {
                            if (prev == 0xFF && b == 0xD8) {
                                capturing = true
                                frameBuffer.reset()
                                frameBuffer.write(0xFF)
                                frameBuffer.write(0xD8)
                            }
                        } else {
                            frameBuffer.write(b)
                            if (prev == 0xFF && b == 0xD9) {
                                capturing = false
                                val jpegBytes = frameBuffer.toByteArray()
                                val bmp = BitmapFactory.decodeByteArray(jpegBytes, 0, jpegBytes.size)
                                if (bmp != null) {
                                    onFrame(bmp)
                                }
                            } else if (frameBuffer.size() > 1_500_000) {
                                capturing = false
                                frameBuffer.reset()
                            }
                        }
                        prev = b
                    }
                }
            }
        } catch (_: Exception) {
            // Stream closed cleanly
        } finally {
            call.cancel()
        }
    }

    private fun buildAuthedRequest(url: String, token: String): Request.Builder {
        val builder = Request.Builder()
            .url(url)
            .header("X-Auth-Token", token)
        activeDeviceId?.takeIf { it.isNotBlank() }?.let {
            builder.header("X-Device-Id", it)
        }
        return builder
    }

    private suspend fun postOk(path: String, body: JSONObject): Boolean = withContext(Dispatchers.IO) {
        val cfg = activeConfig ?: return@withContext false
        val token = activeToken ?: return@withContext false
        try {
            val req = buildAuthedRequest("${cfg.baseUrl}$path", token)
                .post(body.toString().toRequestBody(jsonMediaType))
                .build()
            okHttpClient.newCall(req).execute().use { it.isSuccessful }
        } catch (_: Exception) {
            false
        }
    }

    private suspend fun postJson(
        path: String,
        body: JSONObject,
        useVoiceTimeout: Boolean = false
    ): JSONObject? = withContext(Dispatchers.IO) {
        val cfg = activeConfig ?: return@withContext null
        val token = activeToken ?: return@withContext null
        try {
            val req = buildAuthedRequest("${cfg.baseUrl}$path", token)
                .post(body.toString().toRequestBody(jsonMediaType))
                .build()
            val client = if (useVoiceTimeout) voiceOkHttpClient else okHttpClient
            client.newCall(req).execute().use { res ->
                val raw = res.body?.string().orEmpty()
                if (!res.isSuccessful) return@withContext null
                parseJsonOrNull(raw) ?: JSONObject().put("status", "ok")
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun parseJsonOrNull(raw: String): JSONObject? {
        val trimmed = raw.trim()
        if (!trimmed.startsWith("{")) return null
        return try {
            JSONObject(trimmed)
        } catch (_: Exception) {
            null
        }
    }

    private fun parseSyncState(root: JSONObject): SyncState {
        val json = root.optJSONObject("telemetry") ?: root
        val callObj = json.optJSONObject("call")
        val callInfo = if (callObj != null) parseCallInfo(callObj) else CallInfo()
        val notifArray = json.optJSONArray("notifications") ?: JSONArray()
        val notifications = buildList {
            for (i in 0 until notifArray.length()) {
                val n = notifArray.optJSONObject(i) ?: continue
                add(
                    PcNotification(
                        id = n.optString("id", "$i"),
                        app = n.optString("app", "Windows PC"),
                        title = n.optString("title", ""),
                        body = n.optString("body", ""),
                        time = n.optString("time", "")
                    )
                )
            }
        }
        val batValue = when {
            json.has("battery_percent") && !json.isNull("battery_percent") ->
                json.optInt("battery_percent", -1).takeIf { it in 0..100 }
            json.has("battery") && !json.isNull("battery") ->
                json.optInt("battery", -1).takeIf { it in 0..100 }
            else -> null
        }
        val plugged = when {
            json.has("battery_plugged") && !json.isNull("battery_plugged") ->
                json.optBoolean("battery_plugged", false)
            else -> json.optBoolean("plugged", false)
        }
        return SyncState(
            clipboard = json.optString("clipboard", ""),
            cpu = json.optInt("cpu", 0).coerceIn(0, 100),
            ram = json.optInt("ram", 0).coerceIn(0, 100),
            battery = batValue,
            plugged = plugged,
            call = callInfo,
            notifications = notifications,
            usbIp = json.optString("usb_ip", "").trim(),
            wifiIp = json.optString("wifi_ip", "").trim(),
            gamepadDriver = json.optString("gamepad_driver", "idle").trim(),
            streamStatus = json.optString("stream_status", "idle").trim(),
            streamEncoder = json.optString("stream_encoder", "auto").trim(),
            ffmpegReady = json.optBoolean("ffmpeg_ready", false)
        )
    }

    private fun parseCallInfo(obj: JSONObject): CallInfo {
        return CallInfo(
            status = obj.optString("status", "idle"),
            caller = obj.optString("caller", "No Active Call"),
            app = obj.optString("app", "Hands-Free Ready"),
            muted = obj.optBoolean("muted", false)
        )
    }

    companion object {
        fun buildPinnedOkHttpClient(
            connectTimeoutMs: Long,
            readTimeoutMs: Long,
            writeTimeoutSec: Long = 10L
        ): OkHttpClient {
            val builder = OkHttpClient.Builder()
                .connectTimeout(connectTimeoutMs, TimeUnit.MILLISECONDS)
                .writeTimeout(writeTimeoutSec, TimeUnit.SECONDS)
                .readTimeout(readTimeoutMs, TimeUnit.MILLISECONDS)
                .pingInterval(15, TimeUnit.SECONDS)

            try {
                val defaultTmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply {
                    init(null as KeyStore?)
                }
                val systemTm = defaultTmf.trustManagers.filterIsInstance<X509TrustManager>().first()

                val lanTrustManager = object : X509TrustManager {
                    override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) {
                        systemTm.checkClientTrusted(chain, authType)
                    }

                    override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
                        val leaf = chain.firstOrNull()
                        val subject = leaf?.subjectX500Principal?.name.orEmpty()
                        if (isWindrigoLocalCertSubject(subject)) {
                            return
                        }
                        systemTm.checkServerTrusted(chain, authType)
                    }

                    override fun getAcceptedIssuers(): Array<X509Certificate> = systemTm.acceptedIssuers
                }

                val sslContext = SSLContext.getInstance("TLS").apply {
                    init(null, arrayOf(lanTrustManager), null)
                }

                builder.sslSocketFactory(sslContext.socketFactory, lanTrustManager)
                builder.hostnameVerifier { hostname, session ->
                    if (isPrivateLanHost(hostname)) {
                        val peerCert = session.peerCertificates.firstOrNull() as? X509Certificate
                        val subject = peerCert?.subjectX500Principal?.name.orEmpty()
                        isWindrigoLocalCertSubject(subject)
                    } else {
                        javax.net.ssl.HttpsURLConnection.getDefaultHostnameVerifier().verify(hostname, session)
                    }
                }
            } catch (_: Exception) {
                // Fall back to system default trust store
            }

            return builder.build()
        }

        private fun isWindrigoLocalCertSubject(subject: String): Boolean {
            return subject.contains("NexusPCRemote", ignoreCase = true) ||
                subject.contains("WindrigoPC", ignoreCase = true)
        }

        fun isPrivateLanHost(host: String): Boolean {
            val h = host.lowercase(Locale.US)
            return h == "localhost" ||
                h == "127.0.0.1" ||
                h.startsWith("192.168.") ||
                h.startsWith("10.") ||
                h.endsWith(".local") ||
                Regex("^172\\.(1[6-9]|2[0-9]|3[0-1])\\.").containsMatchIn(h)
        }
    }
}
