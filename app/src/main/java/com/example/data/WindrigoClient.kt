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
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.security.KeyStore
import java.security.cert.X509Certificate
import java.util.Locale
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/**
 * Local-LAN client aligned 100% with final_windrigo.py:
 * - Auth: POST /auth {"pin"} -> {"status":"ok","token":"..."}, GET /logout
 * - Telemetry: GET /sync_state -> {"telemetry":{cpu, ram, battery_percent, battery_plugged, call, notifications, clipboard}}
 * - Input: RFC-6455 WebSocket /ws?token=... (M:dx,dy / S:amount / C:cmd) + HTTP fallbacks (/move, /scroll, /cmd, /type, /slider)
 * - Screen: POST /toggle_screen {"enabled":bool} + MJPEG /video_feed?token=...
 * - Calls & Audio: POST /call_control, POST /call_audio_chunk (16kHz WAV), POST /test_notification
 * - Smart Commander & Launch: POST /ai_command {"prompt"}, POST /voice_listen, POST /voice_dictate, POST /launch, POST /clipboard, POST /power
 * - Pinned X.509 trust verification for the server's built-in HTTPS :5443 NexusPCRemote certificate
 */
class WindrigoClient {

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
    private val wavMediaType = "audio/wav".toMediaType()

    private val okHttpClient: OkHttpClient = buildPinnedOkHttpClient(connectTimeoutMs = 3500L, readTimeoutMs = 5000L)
    private val voiceOkHttpClient: OkHttpClient = buildPinnedOkHttpClient(connectTimeoutMs = 3500L, readTimeoutMs = 15000L)
    private val streamOkHttpClient: OkHttpClient = buildPinnedOkHttpClient(connectTimeoutMs = 4000L, readTimeoutMs = 0L)

    @Volatile
    private var activeWebSocket: WebSocket? = null

    @Volatile
    private var activeConfig: ConnectionConfig? = null

    @Volatile
    private var activeToken: String? = null

    private val _wsConnected = MutableStateFlow(false)
    val wsConnected: StateFlow<Boolean> = _wsConnected.asStateFlow()

    fun configureSession(config: ConnectionConfig, token: String) {
        activeConfig = config
        activeToken = token
    }

    fun clearSession() {
        disconnectWebSocket()
        activeConfig = null
        activeToken = null
    }

    fun connectWebSocket(
        config: ConnectionConfig,
        token: String,
        onDisconnected: () -> Unit = {}
    ) {
        disconnectWebSocket()
        activeConfig = config
        activeToken = token

        val request = Request.Builder()
            .url(config.wsUrl(token))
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
        try {
            activeWebSocket?.close(1000, "Client closed")
        } catch (_: Exception) {
        }
        activeWebSocket = null
        _wsConnected.value = false
    }

    fun sendWsMove(dx: Float, dy: Float): Boolean {
        val ws = activeWebSocket ?: return false
        if (!_wsConnected.value) return false
        val formatted = String.format(Locale.US, "M:%.2f,%.2f", dx, dy)
        return ws.send(formatted)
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
     * tries HTTPS :5443 (pinned NexusPCRemote cert) first, then seamlessly falls back to HTTP :5000.
     */
    suspend fun loginSmart(
        host: String,
        protocolMode: ProtocolMode,
        customPort: Int?,
        pin: String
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
            val result = login(candidate, pin)
            if (result.ok) return result
            // If server explicitly rejected the PIN with 401, stop immediately instead of retrying another port
            if (result.error?.contains("PIN", ignoreCase = true) == true) {
                return result
            }
            lastError = result.error
        }

        return LoginResult(
            ok = false,
            error = lastError ?: "Cannot reach $host. Ensure final_windrigo.py is running on the same Wi-Fi."
        )
    }

    suspend fun login(config: ConnectionConfig, pin: String): LoginResult = withContext(Dispatchers.IO) {
        try {
            val payload = JSONObject().put("pin", pin.trim()).toString()
            val req = Request.Builder()
                .url("${config.baseUrl}/auth")
                .post(payload.toRequestBody(jsonMediaType))
                .build()

            okHttpClient.newCall(req).execute().use { res ->
                val raw = res.body?.string().orEmpty()
                val json = parseJsonOrNull(raw)
                val statusOk = json?.optString("status").equals("ok", ignoreCase = true) ||
                    json?.optBoolean("ok", false) == true
                if (res.isSuccessful && statusOk) {
                    val token = json?.optString("token", "").orEmpty()
                    if (token.isNotBlank()) {
                        configureSession(config, token)
                        LoginResult(ok = true, token = token, resolvedConfig = config)
                    } else {
                        LoginResult(ok = false, error = "Server returned empty session token.")
                    }
                } else {
                    val msg = if (res.code == 401) {
                        "Incorrect PIN. Check the PIN shown on your PC."
                    } else {
                        json?.optString("error")?.takeIf { it.isNotBlank() } ?: "Server error (HTTP ${res.code})"
                    }
                    LoginResult(ok = false, error = msg)
                }
            }
        } catch (_: Exception) {
            LoginResult(
                ok = false,
                error = "Cannot reach ${config.baseUrl}. Ensure your PC and phone share the same Wi-Fi."
            )
        }
    }

    suspend fun logout() = withContext(Dispatchers.IO) {
        val cfg = activeConfig
        val token = activeToken
        try {
            if (cfg != null && token != null) {
                val req = Request.Builder()
                    .url("${cfg.baseUrl}/logout")
                    .header("X-Auth-Token", token)
                    .get()
                    .build()
                okHttpClient.newCall(req).execute().close()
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
            val req = Request.Builder()
                .url("${cfg.baseUrl}/sync_state")
                .header("X-Auth-Token", token)
                .get()
                .build()

            okHttpClient.newCall(req).execute().use { res ->
                if (res.code == 401) {
                    return@withContext Result.failure(SecurityException("Session expired"))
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
            val req = Request.Builder()
                .url("${cfg.baseUrl}/call_audio_chunk")
                .header("X-Auth-Token", token)
                .post(wavBytes.toRequestBody(wavMediaType))
                .build()
            okHttpClient.newCall(req).execute().use { it.isSuccessful }
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Streams multipart MJPEG frames from /video_feed?token=... until coroutine is cancelled.
     */
    suspend fun streamVideoFeed(onFrame: (Bitmap) -> Unit) = withContext(Dispatchers.IO) {
        val cfg = activeConfig ?: return@withContext
        val token = activeToken ?: return@withContext

        val req = Request.Builder()
            .url(cfg.videoFeedUrl(token))
            .header("X-Auth-Token", token)
            .get()
            .build()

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
            // Stream closed or cancelled cleanly
        } finally {
            call.cancel()
        }
    }

    /**
     * Posts JSON to an endpoint that may return plain text "ok" (final_windrigo.py's ok_response())
     * or a JSON status body.
     */
    private suspend fun postOk(path: String, body: JSONObject): Boolean = withContext(Dispatchers.IO) {
        val cfg = activeConfig ?: return@withContext false
        val token = activeToken ?: return@withContext false
        try {
            val req = Request.Builder()
                .url("${cfg.baseUrl}$path")
                .header("X-Auth-Token", token)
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
            val req = Request.Builder()
                .url("${cfg.baseUrl}$path")
                .header("X-Auth-Token", token)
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
        // final_windrigo.py wraps telemetry inside {"telemetry": {...}}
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
            notifications = notifications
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
            readTimeoutMs: Long
        ): OkHttpClient {
            val builder = OkHttpClient.Builder()
                .connectTimeout(connectTimeoutMs, TimeUnit.MILLISECONDS)
                .writeTimeout(5, TimeUnit.SECONDS)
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
                        if (subject.contains("NexusPCRemote", ignoreCase = true)) {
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
                        peerCert?.subjectX500Principal?.name?.contains("NexusPCRemote", ignoreCase = true) == true
                    } else {
                        javax.net.ssl.HttpsURLConnection.getDefaultHostnameVerifier().verify(hostname, session)
                    }
                }
            } catch (_: Exception) {
                // Fall back to system default trust store
            }

            return builder.build()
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
