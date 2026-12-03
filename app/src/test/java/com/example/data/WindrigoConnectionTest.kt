package com.example.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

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
}
