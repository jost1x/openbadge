package com.openbadge.core.media

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ArgbImageTest {

    private val red = ArgbImage.rgb(255, 0, 0)
    private val green = ArgbImage.rgb(0, 255, 0)

    @Test
    fun `centerCropToAspect keeps target aspect and center content`() {
        // 8x4 source, target square: crop the middle 4 columns (2..5).
        val image = ArgbImage.of(8, 4) { x, _ -> if (x < 4) red else green }
        val cropped = image.centerCropToAspect(1, 1)
        assertEquals(4, cropped.width)
        assertEquals(4, cropped.height)
        assertEquals(red, cropped[0, 0]) // column 2 -> red half
        assertEquals(green, cropped[3, 0]) // column 5 -> green half
    }

    @Test
    fun `resize averages downscale`() {
        val image = ArgbImage(2, 1, intArrayOf(red, green))
        val scaled = image.resize(1, 1)
        val px = scaled[0, 0]
        // Both R and G are the mean of (255,0) -> 127.5, rounded the same way.
        val channel = (px shr 16) and 0xFF
        assertEquals(channel, (px shr 8) and 0xFF)
        assertTrue(channel in 127..128)
        assertEquals(0, px and 0xFF)
    }

    @Test
    fun `resize upscale duplicates source pixels`() {
        val image = ArgbImage(2, 1, intArrayOf(red, green))
        val scaled = image.resize(4, 1)
        assertEquals(red, scaled[0, 0])
        assertEquals(red, scaled[1, 0])
        assertEquals(green, scaled[2, 0])
        assertEquals(green, scaled[3, 0])
    }

    @Test
    fun `rotate90 swaps dimensions and maps correctly`() {
        val image = ArgbImage(2, 1, intArrayOf(red, green))
        val rotated = image.rotate(90)
        assertEquals(1, rotated.width)
        assertEquals(2, rotated.height)
        // Clockwise: source (0,0) -> dest (h-1-y, x) = (0,0); source (1,0) -> (0,1)
        assertEquals(red, rotated[0, 0])
        assertEquals(green, rotated[0, 1])
    }

    @Test
    fun `rotate180 reverses`() {
        val image = ArgbImage(2, 1, intArrayOf(red, green))
        val rotated = image.rotate(180)
        assertEquals(green, rotated[0, 0])
        assertEquals(red, rotated[1, 0])
    }

    @Test
    fun `crop bounds are enforced`() {
        val image = ArgbImage.solid(4, 4, red)
        kotlin.test.assertFailsWith(IllegalArgumentException::class) {
            image.crop(3, 3, 2, 2)
        }
    }
}
