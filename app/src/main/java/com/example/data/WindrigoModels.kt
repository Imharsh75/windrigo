package com.example.data

import java.net.URI

enum class RemoteTab {
    REMOTE_HUB,
    FILES,
    CALLS_ALERTS,
    AI_APPS
}

enum class ProtocolMode {
    AUTO,
    HTTPS,
    HTTP
}

enum class AuthInputMode {
    CUSTOM_KEY,
    PIN
}

sealed class TrackpadTransport {
    data class UdpActive(val latencyMs: Int) : TrackpadTransport()
    data object WebSocketFallback : TrackpadTransport()
    data object Disconnected : TrackpadTransport()
}

data class DeviceIdentity(
    val deviceId: String,
    val deviceSecret: String,
    val deviceName: String
)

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
         * Parses manual IP entries or QR code payloads from Windrigo PC:
         * - "https://192.168.1.42:5443/?pin=482913"
         * - "https://192.168.1.42:5443"
         * - "http://192.168.1.42:5000"
         * - "windrigo://192.168.1.42:5443?pin=482913"
         * - "192.168.1.42"
         */
        fun parseUserInput(raw: String, defaultMode: ProtocolMode = ProtocolMode.AUTO): ParsedConnection? {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return null

            val normalizedScheme = when {
                trimmed.startsWith("windrigo://", ignoreCase = true) ->
                    "https://" + trimmed.substringAfter("://")
                trimmed.startsWith("http://", ignoreCase = true) ||
                    trimmed.startsWith("https://", ignoreCase = true) -> trimmed
                else -> "https://$trimmed"
            }

            return try {
                val uri = URI(normalizedScheme)
                val host = uri.host?.takeIf { it.isNotBlank() }
                    ?: trimmed.substringAfter("://", trimmed)
                        .substringBefore("/").substringBefore("?").substringBefore(":").trim()
                if (host.isBlank()) return null

                val port = uri.port.takeIf { it in 1..65535 }
                val mode = when {
                    trimmed.startsWith("https://", ignoreCase = true) ||
                        trimmed.startsWith("windrigo://", ignoreCase = true) -> ProtocolMode.HTTPS
                    trimmed.startsWith("http://", ignoreCase = true) -> ProtocolMode.HTTP
                    port == 5443 -> ProtocolMode.HTTPS
                    port == 5000 -> ProtocolMode.HTTP
                    else -> defaultMode
                }

                val pin = uri.rawQuery
                    ?.split("&")
                    ?.mapNotNull { pair ->
                        val parts = pair.split("=", limit = 2)
                        if (parts.size == 2 && (parts[0].equals("pin", ignoreCase = true) ||
                                parts[0].equals("code", ignoreCase = true))
                        ) {
                            parts[1].filter { it.isDigit() }.take(8).ifBlank { null }
                        } else {
                            null
                        }
                    }
                    ?.firstOrNull()

                ParsedConnection(
                    host = host,
                    protocolMode = mode,
                    customPort = port,
                    pinFromQr = pin
                )
            } catch (_: Exception) {
                val clean = trimmed.substringAfter("://", trimmed)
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
    val rememberedKey: String? = null,
    val preferredAuthMode: AuthInputMode = AuthInputMode.CUSTOM_KEY,
    val isTrustedDevice: Boolean = false,
    val deviceToken: String? = null,
    val lastConnectedAt: Long = 0L
) {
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
    val label: String = "Windrigo PC",
    val isUsbTethering: Boolean = false
) {
    val transportLabel: String
        get() {
            val base = when {
                httpsAvailable && httpAvailable -> "HTTPS :5443 & HTTP :5000"
                httpsAvailable -> "HTTPS :5443"
                else -> "HTTP :5000"
            }
            return if (isUsbTethering) "Wired USB • $base" else base
        }
}

data class UdpSessionParams(
    val port: Int,
    val sessionId: Int,
    val keyHex: String
)

data class LoginResult(
    val ok: Boolean,
    val pendingApproval: Boolean = false,
    val requestId: String? = null,
    val denied: Boolean = false,
    val revoked: Boolean = false,
    val noCustomKey: Boolean = false,
    val lockedOut: Boolean = false,
    val retryAfterSec: Int = 0,
    val token: String? = null,
    val deviceToken: String? = null,
    val authMethod: String? = null,
    val udpParams: UdpSessionParams? = null,
    val resolvedConfig: ConnectionConfig? = null,
    val error: String? = null
)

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
    val notifications: List<PcNotification> = emptyList(),
    val usbIp: String = "",
    val wifiIp: String = "",
    val gamepadDriver: String = "idle",
    val streamStatus: String = "idle",
    val streamEncoder: String = "auto",
    val ffmpegReady: Boolean = false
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

// --- Local Wi-Fi File Transfer & Directory Browsing Models ---

enum class PcEntryType {
    STANDARD_FOLDER,
    DRIVE,
    FOLDER,
    FILE
}

data class PcFileEntry(
    val name: String,
    val path: String = "",
    val entryType: PcEntryType = PcEntryType.FILE,
    val sizeBytes: Long = 0L,
    val freeBytes: Long = 0L,
    val modifiedEpochSec: Long = 0L,
    val extension: String = ""
) {
    val isDirectory: Boolean
        get() = entryType != PcEntryType.FILE
}

data class PcDirectoryListing(
    val path: String,
    val parentPath: String?,
    val label: String,
    val entries: List<PcFileEntry>
)

enum class TransferDirection {
    PHONE_TO_PC,
    PC_TO_PHONE
}

enum class TransferStatus {
    IN_PROGRESS,
    COMPLETED,
    FAILED,
    CANCELLED
}

data class FileTransferItem(
    val id: String,
    val fileName: String,
    val direction: TransferDirection,
    val bytesTransferred: Long = 0L,
    val totalBytes: Long = 0L,
    val speedBytesPerSec: Long = 0L,
    val status: TransferStatus = TransferStatus.IN_PROGRESS,
    val message: String = ""
) {
    val progress: Float
        get() = if (totalBytes > 0L) {
            (bytesTransferred.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
        } else {
            if (status == TransferStatus.COMPLETED) 1f else 0f
        }
}
