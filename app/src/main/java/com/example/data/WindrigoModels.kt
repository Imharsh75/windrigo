package com.example.data

import java.net.URI

enum class RemoteTab {
    REMOTE_HUB,
    CALLS_ALERTS,
    AI_APPS
}

enum class ProtocolMode {
    AUTO,
    HTTPS,
    HTTP
}

data class ParsedConnection(
    val host: String,
    val protocolMode: ProtocolMode,
    val customPort: Int? = null,
    val pinFromQr: String? = null
)

data class ConnectionConfig(
    val host: String,
    val useHttps: Boolean = true,
    val customPort: Int? = null
) {
    val cleanHost: String
        get() = host.trim()
            .removePrefix("http://")
            .removePrefix("https://")
            .substringBefore("/")
            .substringBefore("?")
            .substringBefore(":")
            .trim()

    val resolvedPort: Int
        get() {
            val inlinePort = host.trim()
                .removePrefix("http://")
                .removePrefix("https://")
                .substringBefore("/")
                .substringAfter(":", missingDelimiterValue = "")
                .toIntOrNull()
            return customPort ?: inlinePort ?: if (useHttps) 5443 else 5000
        }

    val hostAndPort: String
        get() = "$cleanHost:$resolvedPort"

    val baseUrl: String
        get() = "${if (useHttps) "https" else "http"}://$hostAndPort"

    fun wsUrl(token: String): String {
        val scheme = if (useHttps) "wss" else "ws"
        return "$scheme://$hostAndPort/ws?token=$token"
    }

    fun videoFeedUrl(token: String): String {
        return "$baseUrl/video_feed?token=$token"
    }

    companion object {
        /**
         * Parses manual IP entries or QR code URLs from final_windrigo.py's /welcome screen:
         * Examples:
         * - "https://192.168.1.42:5443"
         * - "http://192.168.1.42:5000"
         * - "https://192.168.1.42:5443/?pin=1234"
         * - "192.168.1.42:5443"
         * - "192.168.1.42"
         */
        fun parseUserInput(raw: String, defaultMode: ProtocolMode = ProtocolMode.AUTO): ParsedConnection? {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return null

            val hasScheme = trimmed.startsWith("http://", ignoreCase = true) ||
                trimmed.startsWith("https://", ignoreCase = true)
            val normalizedForUri = if (hasScheme) trimmed else "http://$trimmed"

            return try {
                val uri = URI(normalizedForUri)
                val host = uri.host?.takeIf { it.isNotBlank() }
                    ?: trimmed.removePrefix("http://").removePrefix("https://")
                        .substringBefore("/").substringBefore("?").substringBefore(":").trim()
                if (host.isBlank()) return null

                val port = uri.port.takeIf { it in 1..65535 }
                val mode = when {
                    trimmed.startsWith("https://", ignoreCase = true) -> ProtocolMode.HTTPS
                    trimmed.startsWith("http://", ignoreCase = true) -> ProtocolMode.HTTP
                    port == 5443 -> ProtocolMode.HTTPS
                    port == 5000 -> ProtocolMode.HTTP
                    else -> defaultMode
                }

                val pin = uri.rawQuery
                    ?.split("&")
                    ?.mapNotNull { pair ->
                        val parts = pair.split("=", limit = 2)
                        if (parts.size == 2 && parts[0].equals("pin", ignoreCase = true)) {
                            parts[1].filter { it.isDigit() }.take(8).ifBlank { null }
                        } else {
                            null
                        }
                    }
                    ?.firstOrNull()

                ParsedConnection(
                    host = host,
                    protocolMode = mode,
                    customPort = if (port != null && port != 5000 && port != 5443) port else port,
                    pinFromQr = pin
                )
            } catch (_: Exception) {
                val clean = trimmed.removePrefix("http://").removePrefix("https://")
                    .substringBefore("/").substringBefore("?").trim()
                val hostPart = clean.substringBefore(":").trim()
                val portPart = clean.substringAfter(":", "").toIntOrNull()
                if (hostPart.isBlank()) null
                else ParsedConnection(
                    host = hostPart,
                    protocolMode = when (portPart) {
                        5443 -> ProtocolMode.HTTPS
                        5000 -> ProtocolMode.HTTP
                        else -> defaultMode
                    },
                    customPort = portPart
                )
            }
        }
    }
}

data class SavedPcProfile(
    val id: String,
    val name: String,
    val host: String,
    val useHttps: Boolean = true,
    val customPort: Int? = null,
    val rememberedPin: String? = null,
    val lastConnectedAt: Long = 0L
) {
    fun toConnectionConfig(): ConnectionConfig = ConnectionConfig(
        host = host,
        useHttps = useHttps,
        customPort = customPort
    )

    val subtitle: String
        get() {
            val proto = if (useHttps) "HTTPS" else "HTTP"
            val port = customPort ?: if (useHttps) 5443 else 5000
            return "$host • $proto :$port"
        }
}

data class DiscoveredPc(
    val host: String,
    val httpsAvailable: Boolean,
    val httpAvailable: Boolean,
    val latencyMs: Long,
    val label: String = "Windrigo PC"
) {
    val preferredUseHttps: Boolean
        get() = httpsAvailable

    val transportLabel: String
        get() = when {
            httpsAvailable && httpAvailable -> "HTTPS :5443 & HTTP :5000"
            httpsAvailable -> "HTTPS :5443"
            else -> "HTTP :5000"
        }
}

data class PcNotification(
    val id: String,
    val app: String,
    val title: String,
    val body: String,
    val time: String
)

data class CallInfo(
    val status: String = "idle",
    val caller: String = "No Active Call",
    val app: String = "Hands-Free Ready",
    val muted: Boolean = false
)

data class SyncState(
    val clipboard: String = "",
    val cpu: Int = 0,
    val ram: Int = 0,
    val battery: Int? = null,
    val plugged: Boolean = false,
    val call: CallInfo = CallInfo(),
    val notifications: List<PcNotification> = emptyList()
)

data class LoginResult(
    val ok: Boolean,
    val token: String? = null,
    val resolvedConfig: ConnectionConfig? = null,
    val error: String? = null
)

data class PowerResult(
    val ok: Boolean,
    val message: String = ""
)

data class AiCommandResult(
    val ok: Boolean,
    val intent: String = "",
    val reply: String = ""
)

data class VoiceListenResult(
    val ok: Boolean,
    val heard: String = "",
    val intent: String = "",
    val reply: String = "",
    val error: String? = null
)

data class VoiceDictateResult(
    val ok: Boolean,
    val text: String = "",
    val error: String? = null
)

data class CallControlResult(
    val ok: Boolean,
    val message: String = "",
    val call: CallInfo? = null
)
