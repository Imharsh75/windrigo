package com.example.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.Request
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.util.concurrent.atomic.AtomicInteger

data class DiscoverySnapshot(
    val localIp: String?,
    val isScanning: Boolean,
    val progress: Float,
    val discovered: List<DiscoveredPc>,
    val statusMessage: String
)

/**
 * Zero-config LAN discovery engine compatible with unmodified final_windrigo.py servers.
 * Detects the active local Wi-Fi IPv4 /24 subnet, performs ultra-fast TCP pre-checks on
 * ports 5443 & 5000 with bounded concurrency, and verifies the /welcome Windrigo signature.
 */
class LanDiscoveryEngine {

    private val probeClient = WindrigoClient.buildPinnedOkHttpClient(
        connectTimeoutMs = 450L,
        readTimeoutMs = 650L
    )

    fun detectUsbTetheringIpv4(): String? {
        return try {
            val interfaces = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            for (ni in interfaces) {
                if (!ni.isUp || ni.isLoopback || ni.isVirtual) continue
                val name = ni.name.orEmpty().lowercase()
                val isUsbIface = name.startsWith("rndis") ||
                    name.startsWith("usb") ||
                    name.startsWith("ncm")
                if (!isUsbIface) continue
                for (addr in ni.inetAddresses.toList()) {
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        val ip = addr.hostAddress ?: continue
                        if (WindrigoClient.isPrivateLanHost(ip)) {
                            return ip
                        }
                    }
                }
            }
            null
        } catch (_: Exception) {
            null
        }
    }

    fun isHostOnUsbSubnet(host: String): Boolean {
        val cleanHost = host.trim()
        if (!WindrigoClient.isPrivateLanHost(cleanHost)) return false
        val usbIp = detectUsbTetheringIpv4() ?: return false
        val usbPrefix = usbIp.substringBeforeLast(".")
        val hostPrefix = cleanHost.substringBeforeLast(".")
        return usbPrefix.isNotBlank() && usbPrefix == hostPrefix
    }

    fun detectLocalWifiIpv4(): String? {
        return try {
            val interfaces = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            val candidates = mutableListOf<Pair<Int, String>>()
            for (ni in interfaces) {
                if (!ni.isUp || ni.isLoopback || ni.isVirtual) continue
                val name = ni.name.orEmpty().lowercase()
                if (name.startsWith("rndis") || name.startsWith("usb") || name.startsWith("ncm")) {
                    continue
                }
                val priority = when {
                    name.startsWith("wlan") || name.startsWith("wifi") -> 0
                    name.startsWith("eth") || name.startsWith("en") -> 1
                    name.startsWith("ap") || name.startsWith("swlan") -> 2
                    else -> 3
                }
                for (addr in ni.inetAddresses.toList()) {
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        val ip = addr.hostAddress ?: continue
                        if (WindrigoClient.isPrivateLanHost(ip)) {
                            candidates.add(priority to ip)
                        }
                    }
                }
            }
            candidates.minByOrNull { it.first }?.second
        } catch (_: Exception) {
            null
        }
    }

    fun scanSubnet(priorityHosts: List<String> = emptyList()): Flow<DiscoverySnapshot> = channelFlow {
        val usbIp = detectUsbTetheringIpv4()
        val wifiIp = detectLocalWifiIpv4()
        val primaryLocalIp = usbIp ?: wifiIp
        if (primaryLocalIp == null) {
            send(
                DiscoverySnapshot(
                    localIp = null,
                    isScanning = false,
                    progress = 1f,
                    discovered = emptyList(),
                    statusMessage = "Connect to Wi-Fi or USB Tethering to auto-discover your PC."
                )
            )
            return@channelFlow
        }

        val usbPrefix = usbIp?.substringBeforeLast(".")
        val usbSelfOctet = usbIp?.substringAfterLast(".")?.toIntOrNull() ?: -1
        val wifiPrefix = wifiIp?.substringBeforeLast(".")
        val wifiSelfOctet = wifiIp?.substringAfterLast(".")?.toIntOrNull() ?: -1

        val orderedIps = LinkedHashSet<String>()
        // 1. Check saved/priority hosts first for near-instant detection
        priorityHosts.map { it.trim() }
            .filter { it.isNotBlank() && it != usbIp && it != wifiIp }
            .forEach { orderedIps.add(it) }

        // 2. Prioritize USB Tethering /24 subnet first when active
        if (usbPrefix != null) {
            for (octet in 1..254) {
                if (octet != usbSelfOctet) {
                    orderedIps.add("$usbPrefix.$octet")
                }
            }
        }

        // 3. Scan Wi-Fi /24 subnet (skipping duplicate prefix if identical)
        if (wifiPrefix != null && wifiPrefix != usbPrefix) {
            for (octet in 1..254) {
                if (octet != wifiSelfOctet) {
                    orderedIps.add("$wifiPrefix.$octet")
                }
            }
        }

        val scanLabel = when {
            usbPrefix != null && wifiPrefix != null && usbPrefix != wifiPrefix ->
                "USB ($usbPrefix.*) & Wi-Fi ($wifiPrefix.*)"
            usbPrefix != null -> "USB ($usbPrefix.*)"
            else -> "$wifiPrefix.*"
        }

        val targets = orderedIps.toList()
        val total = targets.size.coerceAtLeast(1)
        val completed = AtomicInteger(0)
        val foundLock = Any()
        val foundList = mutableListOf<DiscoveredPc>()

        send(
            DiscoverySnapshot(
                localIp = primaryLocalIp,
                isScanning = true,
                progress = 0.02f,
                discovered = emptyList(),
                statusMessage = "Scanning $scanLabel for Windrigo PCs..."
            )
        )

        val semaphore = Semaphore(42)
        coroutineScope {
            targets.map { ip ->
                async(Dispatchers.IO) {
                    semaphore.withPermit {
                        val isUsbTarget = usbPrefix != null && ip.substringBeforeLast(".") == usbPrefix
                        val discoveredPc = probeWindrigoHost(ip, isUsbTarget)
                        val done = completed.incrementAndGet()
                        val shouldEmit = if (discoveredPc != null) {
                            synchronized(foundLock) {
                                foundList.removeAll { it.host == discoveredPc.host }
                                foundList.add(discoveredPc)
                                foundList.sortWith(
                                    compareBy<DiscoveredPc>({ !it.isUsbTethering }, { it.latencyMs })
                                )
                            }
                            true
                        } else {
                            done % 18 == 0 || done == total
                        }
                        if (shouldEmit) {
                            val snapshotList = synchronized(foundLock) { foundList.toList() }
                            send(
                                DiscoverySnapshot(
                                    localIp = primaryLocalIp,
                                    isScanning = done < total,
                                    progress = (done.toFloat() / total.toFloat()).coerceIn(0f, 1f),
                                    discovered = snapshotList,
                                    statusMessage = if (snapshotList.isEmpty()) {
                                        "Scanning $scanLabel (${(done * 100) / total}%)..."
                                    } else {
                                        "Found ${snapshotList.size} Windrigo PC${if (snapshotList.size > 1) "s" else ""}"
                                    }
                                )
                            )
                        }
                    }
                }
            }.awaitAll()
        }

        val finalList = synchronized(foundLock) { foundList.toList() }
        send(
            DiscoverySnapshot(
                localIp = primaryLocalIp,
                isScanning = false,
                progress = 1f,
                discovered = finalList,
                statusMessage = if (finalList.isEmpty()) {
                    "No Windrigo PC found on $scanLabel. Tap Scan or Scan QR."
                } else {
                    val hasUsb = finalList.any { it.isUsbTethering }
                    if (hasUsb) {
                        "Found ${finalList.size} Windrigo PC${if (finalList.size > 1) "s" else ""} (Wired USB Ready)"
                    } else {
                        "Found ${finalList.size} Windrigo PC${if (finalList.size > 1) "s" else ""} on Wi-Fi"
                    }
                }
            )
        )
    }.flowOn(Dispatchers.IO)

    private fun probeWindrigoHost(ip: String, isUsbTethering: Boolean): DiscoveredPc? {
        val startMs = System.currentTimeMillis()
        val httpsOpen = isTcpPortOpen(ip, 5443, timeoutMs = 240)
        val httpOpen = isTcpPortOpen(ip, 5000, timeoutMs = 240)
        if (!httpsOpen && !httpOpen) return null

        val verifiedHttps = if (httpsOpen) verifyWindrigoWelcome("https://$ip:5443/welcome") else false
        val verifiedHttp = if (httpOpen) verifyWindrigoWelcome("http://$ip:5000/welcome") else false
        if (!verifiedHttps && !verifiedHttp) return null

        val latency = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
        return DiscoveredPc(
            host = ip,
            httpsAvailable = verifiedHttps,
            httpAvailable = verifiedHttp,
            latencyMs = latency,
            label = if (isUsbTethering) "Windrigo PC • USB ($ip)" else "Windrigo PC ($ip)",
            isUsbTethering = isUsbTethering
        )
    }

    private fun isTcpPortOpen(ip: String, port: Int, timeoutMs: Int): Boolean {
        return try {
            Socket().use { socket ->
                socket.connect(InetSocketAddress(ip, port), timeoutMs)
                true
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun verifyWindrigoWelcome(url: String): Boolean {
        return try {
            val req = Request.Builder().url(url).get().build()
            probeClient.newCall(req).execute().use { res ->
                if (!res.isSuccessful) return false
                val body = res.body?.string().orEmpty()
                body.contains("WINDRIGO", ignoreCase = true)
            }
        } catch (_: Exception) {
            false
        }
    }
}
