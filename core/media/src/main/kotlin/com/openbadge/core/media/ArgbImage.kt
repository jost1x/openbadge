package com.openbadge.core.media

import kotlin.math.max
import kotlin.math.min

/**
 * Immutable ARGB image (premultiplied alpha ignored; badge content is opaque).
 * The pure-Kotlin replacement for android.graphics.Bitmap in the pipeline so
 * transforms and encoding are unit-testable on the JVM.
 */
class ArgbImage(
    val width: Int,
    val height: Int,
    val pixels: IntArray,
) {
    init {
        require(width > 0 && height > 0) { "image dimensions must be positive" }
        require(pixels.size == width * height) { "pixel array size mismatch" }
    }

    operator fun get(x: Int, y: Int): Int = pixels[y * width + x]

    fun redAt(x: Int, y: Int): Int = (get(x, y) shr 16) and 0xFF
    fun greenAt(x: Int, y: Int): Int = (get(x, y) shr 8) and 0xFF
    fun blueAt(x: Int, y: Int): Int = get(x, y) and 0xFF

    /** Center-crops to match the [targetWidth]:[targetHeight] aspect, no resize. */
    fun centerCropToAspect(targetWidth: Int, targetHeight: Int): ArgbImage {
        require(targetWidth > 0 && targetHeight > 0)
        val srcAspect = width.toFloat() / height
        val dstAspect = targetWidth.toFloat() / targetHeight
        val cropW: Int
        val cropH: Int
        if (srcAspect > dstAspect) {
            cropH = height
            cropW = max(1, (height * dstAspect).toInt())
        } else {
            cropW = width
            cropH = max(1, (width / dstAspect).toInt())
        }
        val left = (width - cropW) / 2
        val top = (height - cropH) / 2
        return crop(left, top, cropW, cropH)
    }

    /** Axis-aligned crop. */
    fun crop(x: Int, y: Int, w: Int, h: Int): ArgbImage {
        require(x >= 0 && y >= 0 && w > 0 && h > 0)
        require(x + w <= width && y + h <= height) { "crop out of bounds" }
        val out = IntArray(w * h)
        for (row in 0 until h) {
            pixels.copyInto(out, row * w, (y + row) * width + x, (y + row) * width + x + w)
        }
        return ArgbImage(w, h, out)
    }

    /**
     * Resamples with a per-pixel box (area) filter over the source footprint.
     * Correct downscaling (averages all covered pixels) and acceptable
     * upscaling (nearest-region average) for badge content.
     */
    fun resize(newWidth: Int, newHeight: Int): ArgbImage {
        require(newWidth > 0 && newHeight > 0)
        if (newWidth == width && newHeight == height) return this
        val out = IntArray(newWidth * newHeight)
        val xRatio = width.toDouble() / newWidth
        val yRatio = height.toDouble() / newHeight
        for (oy in 0 until newHeight) {
            val srcTop = (oy * yRatio).toInt()
            val srcBottom = min(((oy + 1) * yRatio).ceilToInt(), height)
            for (ox in 0 until newWidth) {
                val srcLeft = (ox * xRatio).toInt()
                val srcRight = min(((ox + 1) * xRatio).ceilToInt(), width)
                var r = 0.0
                var g = 0.0
                var b = 0.0
                var weight = 0.0
                for (sy in srcTop until max(srcBottom, srcTop + 1)) {
                    val wy = coverage(oy * yRatio, (oy + 1) * yRatio, sy)
                    if (wy <= 0.0) continue
                    for (sx in srcLeft until max(srcRight, srcLeft + 1)) {
                        val wx = coverage(ox * xRatio, (ox + 1) * xRatio, sx)
                        if (wx <= 0.0) continue
                        val w = wx * wy
                        val px = pixels[sy * width + sx]
                        r += ((px shr 16) and 0xFF) * w
                        g += ((px shr 8) and 0xFF) * w
                        b += (px and 0xFF) * w
                        weight += w
                    }
                }
                if (weight <= 0.0) {
                    out[oy * newWidth + ox] = pixels[srcTop * width + srcLeft]
                } else {
                    val ri = clampTo255(r / weight)
                    val gi = clampTo255(g / weight)
                    val bi = clampTo255(b / weight)
                    out[oy * newWidth + ox] = (0xFF shl 24) or (ri shl 16) or (gi shl 8) or bi
                }
            }
        }
        return ArgbImage(newWidth, newHeight, out)
    }

    /** Rotates by a multiple of 90 degrees (clockwise). */
    fun rotate(degrees: Int): ArgbImage {
        val normalized = ((degrees % 360) + 360) % 360
        require(normalized % 90 == 0) { "only 90-degree multiples supported" }
        if (normalized == 0) return this
        val (newW, newH) = if (normalized == 180) width to height else height to width
        val out = IntArray(newW * newH)
        for (y in 0 until height) {
            for (x in 0 until width) {
                val (dx, dy) = when (normalized) {
                    90 -> (height - 1 - y) to x
                    180 -> (width - 1 - x) to (height - 1 - y)
                    else -> y to (width - 1 - x) // 270
                }
                out[dy * newW + dx] = pixels[y * width + x]
            }
        }
        return ArgbImage(newW, newH, out)
    }

    private fun coverage(rangeStart: Double, rangeEnd: Double, cell: Int): Double {
        val overlapStart = max(rangeStart, cell.toDouble())
        val overlapEnd = min(rangeEnd, (cell + 1).toDouble())
        return (overlapEnd - overlapStart).coerceAtLeast(0.0)
    }

    companion object {
        /** Solid or procedurally generated image. */
        fun of(width: Int, height: Int, argb: (x: Int, y: Int) -> Int): ArgbImage {
            val pixels = IntArray(width * height) { argb(it % width, it / width) }
            return ArgbImage(width, height, pixels)
        }

        fun solid(width: Int, height: Int, argb: Int): ArgbImage =
            ArgbImage(width, height, IntArray(width * height) { argb })

        private const val OPAQUE = 0xFF shl 24

        /** Packs RGB components (0..255) into an opaque ARGB int. */
        fun rgb(r: Int, g: Int, b: Int): Int = OPAQUE or (r shl 16) or (g shl 8) or b
    }
}

private fun Double.ceilToInt(): Int = kotlin.math.ceil(this).toInt()

private fun clampTo255(value: Double): Int =
    Math.round(value).coerceIn(0, 255).toInt()
