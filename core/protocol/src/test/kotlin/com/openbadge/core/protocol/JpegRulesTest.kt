package com.openbadge.core.protocol

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class JpegRulesTest {

    private fun u16(v: Int) = byteArrayOf(((v shr 8) and 0xFF).toByte(), (v and 0xFF).toByte())

    private fun sof(segmentMarker: Int, width: Int, height: Int, sampling: IntArray): ByteArray {
        val body = java.io.ByteArrayOutputStream()
        body.write(8) // precision
        body.write(u16(height))
        body.write(u16(width))
        body.write(sampling.size)
        sampling.forEachIndexed { i, s -> body.write(byteArrayOf((i + 1).toByte(), s.toByte(), 0)) }
        val seg = body.toByteArray()
        return byteArrayOf(0xFF.toByte(), segmentMarker.toByte()) + u16(seg.size + 2) + seg
    }

    private fun withJfif(width: Int, height: Int, sampling: IntArray, sofMarker: Int = 0xC0): ByteArray {
        val jfifPayload = "JFIF\u0000".toByteArray() + byteArrayOf(1, 1, 0, 0, 1, 0, 1, 0, 0)
        val app0 = byteArrayOf(0xFF.toByte(), 0xE0.toByte()) + u16(jfifPayload.size + 2) + jfifPayload
        return byteArrayOf(0xFF.toByte(), 0xD8.toByte()) + app0 +
            sof(sofMarker, width, height, sampling) +
            byteArrayOf(0xFF.toByte(), 0xDA.toByte()) + u16(8) + byteArrayOf(3, 1, 0, 2, 1, 3, 1, 0)
    }

    @Test
    fun `baseline jfif 444 with MCU-aligned dimensions passes`() {
        val jpeg = withJfif(width = 240, height = 240, sampling = intArrayOf(0x11, 0x11, 0x11))
        assertNull(JpegRules.validate(jpeg))
    }

    @Test
    fun `rejects non jpeg`() {
        assertEquals(JpegRules.Rejection.NotJpeg, JpegRules.validate(byteArrayOf(1, 2, 3, 4)))
    }

    @Test
    fun `rejects progressive SOF2`() {
        val jpeg = withJfif(240, 240, intArrayOf(0x11, 0x11, 0x11), sofMarker = 0xC2)
        assertEquals(JpegRules.Rejection.UnsupportedSof(0xC2), JpegRules.validate(jpeg))
    }

    @Test
    fun `rejects non 444 chroma`() {
        // 4:2:0 => Y sampling 0x22, Cb/Cr 0x11.
        val jpeg = withJfif(240, 240, intArrayOf(0x22, 0x11, 0x11))
        assertEquals(JpegRules.Rejection.ChromaNot444, JpegRules.validate(jpeg))
    }

    @Test
    fun `rejects MCU mismatch when not multiple of 8`() {
        val jpeg = withJfif(width = 360, height = 360, sampling = intArrayOf(0x11, 0x11, 0x11))
        // 360 is a multiple of 8, so this must pass. Use 358 which is not.
        assertNull(JpegRules.validate(jpeg))
        val bad = withJfif(width = 358, height = 358, sampling = intArrayOf(0x11, 0x11, 0x11))
        assertEquals(JpegRules.Rejection.McuMismatch(358, 358), JpegRules.validate(bad))
    }

    @Test
    fun `rejects missing JFIF`() {
        val noApp0 = byteArrayOf(0xFF.toByte(), 0xD8.toByte()) +
            sof(0xC0, 240, 240, intArrayOf(0x11, 0x11, 0x11)) +
            byteArrayOf(0xFF.toByte(), 0xDA.toByte()) + u16(8) + byteArrayOf(3, 1, 0, 2, 1, 3, 1, 0)
        assertEquals(JpegRules.Rejection.MissingJfif, JpegRules.validate(noApp0))
    }

    @Test
    fun `rejects absence of SOF`() {
        val onlySos = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xDA.toByte(), 0, 8) +
            ByteArray(8)
        assertNotNull(JpegRules.validate(onlySos))
    }
}
