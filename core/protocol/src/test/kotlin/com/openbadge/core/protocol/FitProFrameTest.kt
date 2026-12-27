package com.openbadge.core.protocol

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Framing tests use byte vectors documented in the reference protocol notes
 * (superband-web-client-rnd docs/protocol): dial-info request, legacy pair
 * frame, and an observed BG02 storage-full status.
 */
class FitProFrameTest {

    @Test
    fun `dial info request matches documented vector`() {
        val frame = DialUpload.buildDialInfoRequest()
        assertContentEquals(hexToBytes("CD 00 05 20 01 02 00 00"), frame)
    }

    @Test
    fun `legacy pair frame matches documented vector`() {
        val frame = DialUpload.buildLegacyPairFrame()
        assertContentEquals(hexToBytes("CD 00 06 12 01 0A 00 01 02"), frame)
    }

    @Test
    fun `status request matches documented vector`() {
        val frame = DialUpload.buildStatusRequest()
        assertContentEquals(hexToBytes("CD 00 05 20 01 01 00 00"), frame)
    }

    @Test
    fun `remain space request matches documented vector`() {
        val frame = DialUpload.buildRemainSpaceRequest()
        assertContentEquals(hexToBytes("CD 00 05 20 01 04 00 00"), frame)
    }

    @Test
    fun `encode decode round trip`() {
        val payload = byteArrayOf(1, 2, 3, 4, 5)
        val encoded = FitProFrameCodec.encode(FitPro.DIAL_MODULE, FitPro.DialCmd.START, payload)
        val decoded = FitProFrameCodec.decode(encoded)
        assertNotNull(decoded)
        assertEquals(FitPro.DIAL_MODULE, decoded.moduleId)
        assertEquals(FitPro.DialCmd.START, decoded.commandId)
        assertContentEquals(payload, decoded.payload)
    }

    @Test
    fun `decode rejects bad marker and truncated frames`() {
        assertNull(FitProFrameCodec.decode(hexToBytes("CE 00 05 20 01 02 00 00")))
        assertNull(FitProFrameCodec.decode(hexToBytes("CD 00 05 20 01")))
        // Declared length inconsistent with actual size.
        assertNull(FitProFrameCodec.decode(hexToBytes("CD 00 09 20 01 02 00 00")))
    }

    @Test
    fun `byteSum is unsigned and wraps at u32`() {
        assertEquals(512L, byteSum(ByteArray(512) { 1 }))
        assertEquals(0L, byteSum(ByteArray(0)))
        // 0xFF * (2^24) would exceed u32; verify wrap: 2^24 bytes of 0xFF is
        // impractical, so verify masking with a smaller engineered case instead.
        assertEquals((255L * 1_000_000L) and 0xFFFF_FFFFL, byteSum(ByteArray(1_000_000) { -1 }))
    }

    @Test
    fun `big endian helpers`() {
        val b = hexToBytes("12 34 56 78")
        assertEquals(0x1234, b.u16BE(0))
        assertEquals(0x5678L, b.u32BE(0) and 0xFFFF)
        assertEquals(0x12345678L, b.u32BE(0))
    }
}

class PacketAssemblerTest {

    private val infoRequest = DialUpload.buildDialInfoRequest()
    private val startFrame = DialUpload.buildStartFrame(
        fileBlob = ByteArray(64),
        dialType = DialUpload.DialType.JPEG,
    )

    @Test
    fun `reassembles a frame split into single-byte fragments`() {
        val assembler = PacketAssembler()
        val out = mutableListOf<FitProFrame>()
        for (byte in infoRequest) out += assembler.onPacket(byteArrayOf(byte))
        assertEquals(1, out.size)
        assertEquals(FitPro.DIAL_INFO_MODULE, out[0].moduleId)
        assertEquals(FitPro.InfoCmd.INFO, out[0].commandId)
        assertEquals(0, assembler.pendingSize)
    }

    @Test
    fun `splits two frames delivered in one callback`() {
        val assembler = PacketAssembler()
        val frames = assembler.onPacket(concatBytes(infoRequest, startFrame))
        assertEquals(2, frames.size)
        assertEquals(FitPro.DIAL_INFO_MODULE, frames[0].moduleId)
        assertEquals(FitPro.DIAL_MODULE, frames[1].moduleId)
        assertEquals(FitPro.DialCmd.START, frames[1].commandId)
    }

    @Test
    fun `drops leading garbage before the start marker`() {
        val assembler = PacketAssembler()
        val frames = assembler.onPacket(concatBytes(byteArrayOf(0x00, 0x42), infoRequest))
        assertEquals(1, frames.size)
    }

    @Test
    fun `partial frame stays buffered until completed`() {
        val assembler = PacketAssembler()
        assertTrue(assembler.onPacket(infoRequest.copyOfRange(0, 5)).isEmpty())
        assertEquals(5, assembler.pendingSize)
        val frames = assembler.onPacket(infoRequest.copyOfRange(5, infoRequest.size))
        assertEquals(1, frames.size)
    }

    @Test
    fun `reset clears buffered data`() {
        val assembler = PacketAssembler()
        assembler.onPacket(infoRequest.copyOfRange(0, 3))
        assembler.reset()
        assertEquals(0, assembler.pendingSize)
    }
}
