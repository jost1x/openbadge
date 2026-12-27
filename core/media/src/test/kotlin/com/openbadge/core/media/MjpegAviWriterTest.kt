package com.openbadge.core.media

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * Structural verification of the MJPEG/AVI writer: the tests re-parse the
 * emitted RIFF tree and assert every field a strict parser needs, so the
 * writer is checked against the container spec rather than itself.
 */
class MjpegAviWriterTest {

    private fun fakeJpeg(seed: Int, size: Int): ByteArray {
        val body = ByteArray(size) { ((it * 31 + seed) and 0xFF).toByte() }
        // Avoid accidental FFD9 before the real EOI for clean marker checks.
        for (i in 1 until body.size) if (body[i - 1] == 0xFF.toByte() && body[i] == 0xD9.toByte()) {
            body[i] = 1
        }
        return byteArrayOf(0xFF.toByte(), 0xD8.toByte()) + body +
            byteArrayOf(0xFF.toByte(), 0xD9.toByte())
    }

    private fun u32(b: ByteArray, at: Int): Long =
        ((b[at].toLong() and 0xFF)) or
            ((b[at + 1].toLong() and 0xFF) shl 8) or
            ((b[at + 2].toLong() and 0xFF) shl 16) or
            ((b[at + 3].toLong() and 0xFF) shl 24)

    private fun u16(b: ByteArray, at: Int): Int =
        (b[at].toInt() and 0xFF) or ((b[at + 1].toLong() and 0xFF) shl 8).toInt()

    private fun fourcc(b: ByteArray, at: Int): String =
        String(b, at, 4, Charsets.ISO_8859_1)

    private class Chunk(val id: String, val payload: ByteArray, val fileOffset: Int)

    /** Parses top-level chunks and LIST children by walking the RIFF tree. */
    private fun walk(bytes: ByteArray): List<Chunk> {
        val result = mutableListOf<Chunk>()
        var i = 0
        while (i + 8 <= bytes.size) {
            val id = fourcc(bytes, i)
            val size = u32(bytes, i + 4).toInt()
            val payloadStart = i + 8
            require(payloadStart + size <= bytes.size) { "truncated chunk $id at $i" }
            result += Chunk(id, bytes.copyOfRange(payloadStart, payloadStart + size), i)
            i = payloadStart + size + (size and 1)
        }
        return result
    }

    private val frames = listOf(fakeJpeg(1, 100), fakeJpeg(2, 101), fakeJpeg(3, 99))
    private val avi = MjpegAviWriter.build(frames, width = 240, height = 240, fps = 12)

    @Test
    fun `riff envelope is correct`() {
        assertEquals("RIFF", fourcc(avi, 0))
        assertEquals("AVI ", fourcc(avi, 8))
        assertEquals(avi.size - 8, u32(avi, 4).toInt())
    }

    @Test
    fun `top-level structure is hdrl then movi then idx1`() {
        val top = walk(avi.copyOfRange(12, avi.size))
        assertEquals(listOf("LIST", "LIST", "idx1"), top.map { it.id })
        assertEquals("hdrl", fourcc(top[0].payload, 0))
        assertEquals("movi", fourcc(top[1].payload, 0))
    }

    @Test
    fun `avih main header fields`() {
        val hdrl = walk(avi.copyOfRange(12, avi.size))[0]
        val children = walk(hdrl.payload.copyOfRange(4, hdrl.payload.size))
        val avih = children.first { it.id == "avih" }.payload
        assertEquals(56, avih.size)
        assertEquals(1_000_000 / 12, u32(avih, 0).toInt()) // microsec per frame
        assertEquals(0x0110, u32(avih, 12).toInt()) // flags
        assertEquals(3, u32(avih, 16).toInt()) // total frames
        assertEquals(1, u32(avih, 24).toInt()) // streams
        assertEquals(240, u32(avih, 32).toInt()) // width
        assertEquals(240, u32(avih, 36).toInt()) // height
    }

    @Test
    fun `strh declares MJPG vids at requested rate`() {
        val hdrl = walk(avi.copyOfRange(12, avi.size))[0]
        val strl = walk(hdrl.payload.copyOfRange(4, hdrl.payload.size))
            .first { it.id == "LIST" }
        val streams = walk(strl.payload.copyOfRange(4, strl.payload.size))
        val strh = streams.first { it.id == "strh" }.payload
        assertEquals(56, strh.size)
        assertEquals("vids", fourcc(strh, 0))
        assertEquals("MJPG", fourcc(strh, 4))
        assertEquals(1, u32(strh, 20).toInt()) // scale
        assertEquals(12, u32(strh, 24).toInt()) // rate = fps
        assertEquals(3, u32(strh, 32).toInt()) // length
        val strf = streams.first { it.id == "strf" }.payload
        assertEquals(40, strf.size)
        assertEquals(1, u16(strf, 12)) // biPlanes
        assertEquals(24, u16(strf, 14)) // biBitCount
        assertEquals("MJPG", fourcc(strf, 16)) // biCompression
    }

    @Test
    fun `movi carries every frame and idx1 offsets match`() {
        val top = walk(avi.copyOfRange(12, avi.size))
        val movi = top[1]
        val moviData = movi.payload.copyOfRange(4, movi.payload.size)
        val chunks = walk(moviData)
        assertEquals(3, chunks.size)
        chunks.forEach { assertEquals("00dc", it.id) }
        // Frame payloads equal inputs (JPEG markers + original body).
        frames.forEachIndexed { i, frame ->
            assertEquals(frame.size, chunks[i].payload.size)
            assertTrue(chunks[i].payload.contentEquals(frame))
        }

        val idx1 = walk(avi.copyOfRange(12, avi.size)).last().payload
        assertEquals(16 * 3, idx1.size)
        var offset = 4
        for (i in 0 until 3) {
            val entry = idx1.copyOfRange(i * 16, i * 16 + 16)
            assertEquals("00dc", fourcc(entry, 0))
            assertEquals(0x10, u32(entry, 4).toInt()) // keyframe
            assertEquals(offset, u32(entry, 8).toInt())
            assertEquals(frames[i].size, u32(entry, 12).toInt())
            offset += 8 + frames[i].size + (frames[i].size and 1)
        }
    }

    @Test
    fun `odd-size frames are even-padded without breaking the index`() {
        val odd = listOf(fakeJpeg(9, 51)) // 51 body + 4 markers = 55 (odd)
        val out = MjpegAviWriter.build(odd, 240, 240)
        val top = walk(out.copyOfRange(12, out.size))
        val moviData = top[1].payload.copyOfRange(4, top[1].payload.size)
        val chunk = walk(moviData).single()
        assertEquals(55, chunk.payload.size) // chunk size field = data length
        // chunk occupies 8 + 55 + 1 pad; RIFF length must match total file
        assertEquals(out.size - 8, u32(out, 4).toInt())
    }

    @Test
    fun `rejects empty frames non-jpeg and too many frames`() {
        assertFailsWith<MjpegAviWriter.InvalidFrameException> {
            MjpegAviWriter.build(emptyList(), 240, 240)
        }
        assertFailsWith<MjpegAviWriter.InvalidFrameException> {
            MjpegAviWriter.build(listOf(byteArrayOf(1, 2, 3, 4)), 240, 240)
        }
        assertFailsWith<MjpegAviWriter.InvalidFrameException> {
            MjpegAviWriter.build(List(MjpegAviWriter.MAX_FRAMES + 1) { fakeJpeg(it, 4) }, 240, 240)
        }
    }

    @Test
    fun `single frame animation is valid`() {
        val out = MjpegAviWriter.build(listOf(fakeJpeg(7, 64)), 240, 240, fps = 5)
        assertEquals("RIFF", fourcc(out, 0))
        val top = walk(out.copyOfRange(12, out.size))
        val moviData = top[1].payload.copyOfRange(4, top[1].payload.size)
        assertEquals(1, walk(moviData).size)
    }
}
