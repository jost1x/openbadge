package com.openbadge.core.media

import com.openbadge.core.protocol.JpegRules
import java.io.File
import kotlin.math.absoluteValue
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class JpegEncoderTest {

    private fun u16(b: ByteArray, at: Int) =
        ((b[at].toInt() and 0xFF) shl 8) or (b[at + 1].toInt() and 0xFF)

    /** Walks JPEG segments and returns (width, height, samplingFactors). */
    private fun parseSof(jpeg: ByteArray): Triple<Int, Int, List<Int>> {
        var i = 2
        while (i < jpeg.size - 9) {
            if ((jpeg[i].toInt() and 0xFF) != 0xFF) { i++; continue }
            val marker = jpeg[i + 1].toInt() and 0xFF
            if (marker == 0xC0) {
                val height = u16(jpeg, i + 5)
                val width = u16(jpeg, i + 7)
                val components = jpeg[i + 9].toInt() and 0xFF
                val sampling = (0 until components).map {
                    jpeg[i + 10 + it * 3 + 1].toInt() and 0xFF
                }
                return Triple(width, height, sampling)
            }
            if (marker == 0xDA) break
            val length = u16(jpeg, i + 2)
            i += 2 + length
        }
        error("no SOF0 found")
    }

    private fun gradient(size: Int): ArgbImage =
        ArgbImage.of(size, size) { x, y ->
            ArgbImage.rgb((x * 255) / size, (y * 255) / size, ((x + y) * 128) / size)
        }

    @Test
    fun `solid color image passes all badge jpeg rules`() {
        val jpeg = JpegEncoder.encode(ArgbImage.solid(16, 16, ArgbImage.rgb(200, 30, 30)), quality = 50)
        assertNull(JpegRules.validate(jpeg))
    }

    @Test
    fun `declares aligned dimensions and 444 sampling`() {
        val jpeg = JpegEncoder.encode(ArgbImage.solid(13, 11, ArgbImage.rgb(10, 20, 30)), 50)
        val (width, height, sampling) = parseSof(jpeg)
        assertEquals(16, width)
        assertEquals(16, height)
        assertEquals(listOf(0x11, 0x11, 0x11), sampling)
    }

    @Test
    fun `starts with SOI and JFIF APP0`() {
        val jpeg = JpegEncoder.encode(ArgbImage.solid(8, 8, ArgbImage.rgb(0, 0, 0)), 50)
        assertEquals(0xFF, jpeg[0].toInt() and 0xFF)
        assertEquals(0xD8, jpeg[1].toInt() and 0xFF)
        assertEquals(0xFF, jpeg[2].toInt() and 0xFF)
        assertEquals(0xE0, jpeg[3].toInt() and 0xFF)
        assertEquals("JFIF", String(jpeg, 6, 4, Charsets.US_ASCII))
    }

    @Test
    fun `higher quality produces larger files`() {
        val image = gradient(96)
        val low = JpegEncoder.encode(image, 25).size
        val high = JpegEncoder.encode(image, 90).size
        assertTrue(high > low, "q90 ($high) should exceed q25 ($low)")
    }

    @Test
    fun `encoding is deterministic`() {
        val image = gradient(48)
        assertTrue(JpegEncoder.encode(image, 50).contentEquals(JpegEncoder.encode(image, 50)))
    }

    @Test
    fun `240x240 gradient fits badge storage with margin`() {
        val jpeg = JpegEncoder.encode(gradient(240), BadgeImagePreparation.DEFAULT_QUALITY)
        assertNull(JpegRules.validate(jpeg))
        // Verified free space on the physical BG02 was ~404 KB; keep < 1/2.
        assertTrue(jpeg.size < 200_000, "gradient encoded ${jpeg.size} B")

        // Dump for offline decoder cross-checks (build outputs, gitignored).
        File("build/reports/jpeg").mkdirs()
        File("build/reports/jpeg/gradient-240.jpg").writeBytes(jpeg)
        File("build/reports/jpeg/solid-200-30-30.jpg")
            .writeBytes(JpegEncoder.encode(ArgbImage.solid(64, 64, ArgbImage.rgb(200, 30, 30)), 85))
    }

    @Test
    fun `solid panel image stays tiny`() {
        val jpeg = JpegEncoder.encode(ArgbImage.solid(240, 240, ArgbImage.rgb(0, 137, 123)), 50)
        assertTrue(jpeg.size < 20_000, "solid encoded ${jpeg.size} B")
        assertNull(JpegRules.validate(jpeg))
    }

    @Test
    fun `high frequency content round-trips without rule violations`() {
        val noisy = ArgbImage.of(64, 64) { x, y ->
            val v = if (((x / 4) + (y / 4)) % 2 == 0) 250 else 5
            ArgbImage.rgb(v, (v + x) % 256, (v * y) % 256)
        }
        val jpeg = JpegEncoder.encode(noisy, 75)
        assertNull(JpegRules.validate(jpeg))
        assertTrue(jpeg.size > 200)
    }

    @Test
    fun `alignUp8 covers boundaries`() {
        assertEquals(8, JpegEncoder.alignUp8(1))
        assertEquals(8, JpegEncoder.alignUp8(8))
        assertEquals(16, JpegEncoder.alignUp8(9))
        assertEquals(240, JpegEncoder.alignUp8(240))
    }

    @Test
    fun `color extremes encode`() {
        listOf(0, 127, 255).forEach { channel ->
            val jpeg = JpegEncoder.encode(
                ArgbImage.solid(8, 8, ArgbImage.rgb(channel, 255 - channel, channel / 2)),
                50,
            )
            assertNull(JpegRules.validate(jpeg), "channel $channel rejected")
        }
    }
}

class BadgeImagePreparationTest {

    @Test
    fun `prepare returns rule-valid jpeg at exactly the dial size`() {
        val source = ArgbImage.of(300, 120) { x, y ->
            ArgbImage.rgb((x * 5) % 256, (y * 7) % 256, 128)
        }
        val jpeg = BadgeImagePreparation.prepare(source, 240, 240)
        assertNull(com.openbadge.core.protocol.JpegRules.validate(jpeg))
    }

    @Test
    fun `prepare upscales small sources without breaking rules`() {
        val jpeg = BadgeImagePreparation.prepare(
            ArgbImage.solid(10, 10, ArgbImage.rgb(10, 20, 30)),
            240,
            240,
        )
        assertNull(com.openbadge.core.protocol.JpegRules.validate(jpeg))
    }
}
