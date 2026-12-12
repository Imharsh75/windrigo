package com.example.ui.components

import com.example.data.GamepadOverlayOpacity
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class AnnexBNalSplitterTest {

    @Test
    fun splitsFourByteAndThreeByteStartCodesAcrossChunks() {
        val splitter = AnnexBNalSplitter(initialCapacity = 32)
        val received = mutableListOf<ByteArray>()

        // Leading garbage + 4-byte SPS (0x67 -> type 7) + 3-byte PPS (0x68 -> type 8)
        // + 4-byte IDR (0x65 -> type 5) + trailing 4-byte start code to flush IDR
        val sps = byteArrayOf(0x00, 0x00, 0x00, 0x01, 0x67, 0x42, 0x00, 0x1E)
        val pps = byteArrayOf(0x00, 0x00, 0x01, 0x68, 0xCE.toByte(), 0x38, 0x80.toByte())
        val idr = byteArrayOf(0x00, 0x00, 0x00, 0x01, 0x65, 0x88.toByte(), 0x84.toByte(), 0x21)
        val nextFrame = byteArrayOf(0x00, 0x00, 0x00, 0x01, 0x41, 0x9A.toByte())
        val stream = byteArrayOf(0x11, 0x22) + sps + pps + idr + nextFrame

        // Feed in tiny 3-byte chunks so start codes intentionally split across chunk boundaries
        var offset = 0
        while (offset < stream.size) {
            val len = minOf(3, stream.size - offset)
            val chunk = stream.copyOfRange(offset, offset + len)
            splitter.feed(chunk, len) { nal -> received.add(nal) }
            offset += len
        }

        assertEquals(3, received.size)
        assertArrayEquals(sps, received[0])
        assertArrayEquals(pps, received[1])
        assertArrayEquals(idr, received[2])

        assertEquals(7, AnnexBNalSplitter.extractNalType(received[0]))
        assertEquals(8, AnnexBNalSplitter.extractNalType(received[1]))
        assertEquals(5, AnnexBNalSplitter.extractNalType(received[2]))
    }

    @Test
    fun extractNalTypeReturnsMinusOneForMalformedData() {
        assertEquals(-1, AnnexBNalSplitter.extractNalType(byteArrayOf()))
        assertEquals(-1, AnnexBNalSplitter.extractNalType(byteArrayOf(0x00, 0x00, 0x01)))
        assertEquals(-1, AnnexBNalSplitter.extractNalType(byteArrayOf(0x12, 0x34, 0x56, 0x78)))
    }

    @Test
    fun gamepadOverlayOpacityCyclesCleanly() {
        assertEquals(GamepadOverlayOpacity.BALANCED, GamepadOverlayOpacity.LIGHT.next())
        assertEquals(GamepadOverlayOpacity.BOLD, GamepadOverlayOpacity.BALANCED.next())
        assertEquals(GamepadOverlayOpacity.LIGHT, GamepadOverlayOpacity.BOLD.next())
    }
}
