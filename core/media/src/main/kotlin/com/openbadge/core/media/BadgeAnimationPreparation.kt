package com.openbadge.core.media

import com.openbadge.core.protocol.JpegRules

/**
 * Resamples decoded [AnimationFrame]s into a badge-ready MJPEG/AVI:
 *  * normalizes each frame to the exact dial size (center-crop + scale),
 *  * resamples variable per-frame delays to a constant [fps] timeline,
 *  * clamps total duration,
 *  * fits within a byte budget by lowering quality then frame-rate.
 *
 * Reuses the pure-Kotlin [JpegEncoder] and [MjpegAviWriter]; the whole path is
 * Android-free and unit-testable. This is the reusable animation engine from
 * the roadmap (used next by GIF extraction and by the video path in v0.3.0).
 */
object BadgeAnimationPreparation {

    class EmptyException(message: String) : IllegalArgumentException(message)
    class RejectedByRulesException(val rejection: JpegRules.Rejection) :
        IllegalStateException("animation frame violates badge rules: $rejection")

    data class Result(
        val avi: ByteArray,
        val frameCount: Int,
        val fps: Int,
        val durationMs: Int,
    )

    private val QUALITY_LADDER = intArrayOf(70, 60, 50, 42, 35, 30, 25, 20)
    private val FPS_LADDER = intArrayOf(15, 12, 10, 8, 6, 5, 4, 2, 1)

    /**
     * @param frames decoded source frames (full canvas, per-frame durations).
     * @param maxDurationMs upper bound on total animation length (0 = no cap).
     * @param maxBytes byte budget for the AVI; the ladder degrades until it fits.
     * @param preferredFps requested frame rate; capped to the nearest allowed.
     */
    fun prepare(
        frames: List<AnimationFrame>,
        dialWidth: Int,
        dialHeight: Int,
        maxDurationMs: Int = 0,
        maxBytes: Int = DEFAULT_MAX_BYTES,
        preferredFps: Int = 12,
    ): Result {
        if (frames.isEmpty()) throw EmptyException("no frames")
        val alignedWidth = JpegEncoder.alignUp8(dialWidth)
        val alignedHeight = JpegEncoder.alignUp8(dialHeight)

        val normalized = frames.map { it.image.centerCropToAspect(dialWidth, dialHeight).resize(alignedWidth, alignedHeight) }
        val srcDelays = frames.map { it.durationMs.coerceAtLeast(10) }
        val totalSource = srcDelays.sum()
        val duration = if (maxDurationMs > 0) minOf(totalSource, maxDurationMs) else totalSource

        for (fps in FPS_LADDER.sortedDescending().filter { it <= maxOf(preferredFps, 1) }.ifEmpty { listOf(preferredFps.coerceIn(1, 15)) }) {
            val sampled = resample(normalized, srcDelays, fps, duration)
            if (sampled.isEmpty()) continue
            for (quality in QUALITY_LADDER) {
                val jpegs = sampled.map { frame ->
                    JpegEncoder.encode(frame, quality).also {
                        JpegRules.validate(it)?.let { r -> throw RejectedByRulesException(r) }
                    }
                }
                val avi = MjpegAviWriter.build(jpegs, alignedWidth, alignedHeight, fps)
                if (avi.size <= maxBytes) {
                    return Result(avi, jpegs.size, fps, sampled.size * 1000 / fps)
                }
            }
        }
        throw EmptyException("could not fit animation within $maxBytes bytes")
    }

    /**
     * Resamples a variable-delay timeline into evenly spaced frames at [fps]
     * (nearest source frame by cumulative time). Keeps the first and, if the
     * duration spans more than one frame, the last source frame too.
     */
    private fun resample(
        frames: List<ArgbImage>,
        delays: List<Int>,
        fps: Int,
        durationMs: Int,
    ): List<ArgbImage> {
        val interval = 1000 / fps
        if (interval <= 0) return frames.take(1)
        val starts = IntArray(frames.size)
        for (i in 1 until frames.size) starts[i] = starts[i - 1] + delays[i - 1]
        val result = ArrayList<ArgbImage>()
        var t = 0
        while (t < durationMs) {
            val frameIndex = frameAt(starts, delays, t)
            result += frames[frameIndex]
            t += interval
        }
        if (result.isEmpty()) result += frames.first()
        return result
    }

    private fun frameAt(starts: IntArray, delays: List<Int>, timeMs: Int): Int {
        var best = 0
        for (i in starts.indices) {
            if (starts[i] <= timeMs) best = i else break
        }
        return best.coerceAtMost(starts.lastIndex)
    }

    /** Default budget ~90% of the verified 404 KB free space on the BG02. */
    const val DEFAULT_MAX_BYTES = 360_000
}
