package com.openbadge.core.media

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class GifDecoderTest {

    private fun resource(name: String): ByteArray =
        requireNotNull(javaClass.getResourceAsStream("/gif/$name")).readBytes()

    @Test
    fun `decodes two solid-color frames with correct delays`() {
        val frames = GifDecoder.decode(resource("basic-2frames.gif"))
        assertEquals(2, frames.size)
        assertEquals(200, frames[0].durationMs)
        assertEquals(500, frames[1].durationMs)

        // Frame 0 is red everywhere; frame 1 blue everywhere (red channel).
        val f0 = frames[0].image
        assertEquals(16, f0.width)
        assertEquals(8, f0.height)
        val center0 = f0[8, 4]
        assertTrue((center0 shr 16 and 0xFF) > 200, "frame0 red: ${Integer.toHexString(center0)}")
        assertTrue((center0 shr 8 and 0xFF) < 40)
        val center1 = frames[1].image[8, 4]
        assertTrue((center1 and 0xFF) > 200, "frame1 blue: ${Integer.toHexString(center1)}")
    }

    @Test
    fun `decodes interlaced gif to correct solid color`() {
        val frames = GifDecoder.decode(resource("interlaced-1frame.gif"))
        assertEquals(1, frames.size)
        assertEquals(400, frames[0].durationMs)
        val px = frames[0].image[8, 4]
        // Green 0,128,0
        assertTrue((px shr 16 and 0xFF) < 40)
        val g = (px shr 8) and 0xFF
        assertTrue(g in 110..145, "green channel $g")
        assertTrue((px and 0xFF) < 40)
    }

    @Test
    fun `rejects non-gif bytes`() {
        assertFailsWith<GifDecoder.GifFormatException> {
            GifDecoder.decode(byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13))
        }
    }

    @Test
    fun `frame pixels are opaque`() {
        val frames = GifDecoder.decode(resource("basic-2frames.gif"))
        frames.forEach { f ->
            f.image.pixels.forEach { assertEquals(0xFF, it shr 24 and 0xFF) }
        }
    }
}
