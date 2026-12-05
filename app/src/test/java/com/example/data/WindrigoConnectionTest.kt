package com.example.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

class WindrigoConnectionTest {

    @Test
    fun parseWelcomeHttpsQrCode() {
        val parsed = ConnectionConfig.parseUserInput("https://192.168.1.42:5443")
        assertNotNull(parsed)
        assertEquals("192.168.1.42", parsed!!.host)
        assertEquals(ProtocolMode.HTTPS, parsed.protocolMode)
        assertEquals(5443, parsed.customPort)
        assertNull(parsed.pinFromQr)

        val cfg = ConnectionConfig(parsed.host, useHttps = true, customPort = parsed.customPort)
        assertEquals("https://192.168.1.42:5443", cfg.baseUrl)
        assertEquals("wss://192.168.1.42:5443/ws?token=abc123", cfg.wsUrl("abc123"))
        assertEquals("https://192.168.1.42:5443/video_feed?token=abc123", cfg.videoFeedUrl("abc123"))
    }

    @Test
    fun parseHttpQrCodeWithPinQuery() {
        val parsed = ConnectionConfig.parseUserInput("http://192.168.0.15:5000/?pin=4321")
        assertNotNull(parsed)
        assertEquals("192.168.0.15", parsed!!.host)
        assertEquals(ProtocolMode.HTTP, parsed.protocolMode)
        assertEquals(5000, parsed.customPort)
        assertEquals("4321", parsed.pinFromQr)
    }

    @Test
    fun parseWindrigoSchemeQrWithSixDigitPin() {
        val parsed = ConnectionConfig.parseUserInput("windrigo://192.168.1.88:5443/?pin=654321")
        assertNotNull(parsed)
        assertEquals("192.168.1.88", parsed!!.host)
        assertEquals(ProtocolMode.HTTPS, parsed.protocolMode)
        assertEquals(5443, parsed.customPort)
        assertEquals("654321", parsed.pinFromQr)
    }

    @Test
    fun parseBareIpDefaultsToAutoMode() {
        val parsed = ConnectionConfig.parseUserInput("10.0.0.8")
        assertNotNull(parsed)
        assertEquals("10.0.0.8", parsed!!.host)
        assertEquals(ProtocolMode.AUTO, parsed.protocolMode)
        assertNull(parsed.customPort)
    }

    @Test
    fun validatesPrivateLanHosts() {
        assertTrue(WindrigoClient.isPrivateLanHost("192.168.1.5"))
        assertTrue(WindrigoClient.isPrivateLanHost("10.0.0.12"))
        assertTrue(WindrigoClient.isPrivateLanHost("172.16.4.9"))
        assertTrue(WindrigoClient.isPrivateLanHost("desktop.local"))
        assertFalse(WindrigoClient.isPrivateLanHost("8.8.8.8"))
        assertFalse(WindrigoClient.isPrivateLanHost("example.com"))
    }

    @Test
    fun binaryUdpPacketFramingAndHmacTamperDetection() {
        val keyHex = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"
        val keyBytes = UdpTrackpadClient.hexToBytes(keyHex)
        assertEquals(32, keyBytes.size)

        val packet = UdpTrackpadClient.encodePacket(
            type = UdpTrackpadClient.TYPE_MOVE,
            flags = 0,
            sessionId = 424242,
            seq = 7,
            dx = 12.5f,
            dy = -6.25f,
            scroll = 0,
            keyBytes = keyBytes
        )
        assertEquals(32, packet.size)
        assertEquals('W'.code.toByte(), packet[0])
        assertEquals('G'.code.toByte(), packet[1])
        assertEquals(UdpTrackpadClient.TYPE_MOVE, packet[2])

        val bb = ByteBuffer.wrap(packet, 4, 16).order(ByteOrder.BIG_ENDIAN)
        assertEquals(424242, bb.int)
        assertEquals(7, bb.int)
        assertEquals(12.5f, bb.float, 0.0001f)
        assertEquals(-6.25f, bb.float, 0.0001f)

        val verifier = Mac.getInstance("HmacSHA256").apply {
            init(SecretKeySpec(keyBytes, "HmacSHA256"))
        }
        assertTrue(UdpTrackpadClient.verifyHmac(packet, verifier))

        // Tampering with a single payload byte must immediately fail HMAC verification
        val tampered = packet.copyOf()
        tampered[15] = (tampered[15].toInt() xor 0x01).toByte()
        assertFalse(UdpTrackpadClient.verifyHmac(tampered, verifier))
    }

    @Test
    fun formatsFileTransferByteSizes() {
        assertEquals("512 B", FileTransferManager.formatBytes(512L))
        assertEquals("1.5 KB", FileTransferManager.formatBytes(1536L))
        assertEquals("2.5 MB", FileTransferManager.formatBytes((2.5 * 1024 * 1024).toLong()))
    }
}

