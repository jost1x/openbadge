package com.openbadge.core.media

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class BadgeAnimationPreparationTest {

    private fun solidFrames(count: Int, w: Int = 64, h: Int = 64, dur: Int = 100) =
        List(count) { i ->
            AnimationFrame(
                ArgbImage.solid(w, h, ArgbImage.rgb((i * 40) % 256, 60, 200 - (i * 30).coerceAtLeast(0))),
                dur,
            )
        }

    @Test
    fun `prepare produces a valid AVI for constant-delay frames`() {
        val result = BadgeAnimationPreparation.prepare(
            frames = solidFrames(6),
            dialWidth = 240,
            dialHeight = 240,
            preferredFps = 12,
        )
        assertTrue(result.avi.isNotEmpty())
        assertEquals("RIFF", String(result.avi, 0, 4, Charsets.ISO_8859_1))
        assertTrue(result.frameCount in 1..200)
        assertTrue(result.durationMs > 0)
    }

    @Test
    fun `resamples variable durations to a constant fps timeline`() {
        val frames = listOf(
            AnimationFrame(ArgbImage.solid(32, 32, ArgbImage.rgb(255, 0, 0)), 500),
            AnimationFrame(ArgbImage.solid(32, 32, ArgbImage.rgb(0, 255, 0)), 500),
            AnimationFrame(ArgbImage.solid(32, 32, ArgbImage.rgb(0, 0, 255)), 500),
        )
        val result = BadgeAnimationPreparation.prepare(
            frames = frames,
            dialWidth = 240,
            dialHeight = 240,
            preferredFps = 10,
        )
        // 1.5s at 10fps -> up to 15 samples, within budget.
        assertTrue(result.frameCount >= 5, "frameCount=${result.frameCount}")
        assertTrue(result.avi.size < BadgeAnimationPreparation.DEFAULT_MAX_BYTES)
    }

    @Test
    fun `respects max duration cap`() {
        val result = BadgeAnimationPreparation.prepare(
            frames = solidFrames(50, dur = 100), // 5s source
            dialWidth = 240,
            dialHeight = 240,
            maxDurationMs = 1000, // clamp to 1s
            preferredFps = 10,
        )
        assertTrue(result.durationMs <= 1100, "duration=${result.durationMs}")
    }

    @Test
    fun `degrades quality or fps to fit a tiny budget`() {
        val noisy = List(20) { i ->
            AnimationFrame(
                ArgbImage.of(160, 160) { x, y ->
                    ArgbImage.rgb((x * 7 + i * 13) % 256, (y * 5) % 256, (x * y + i) % 256)
                },
                100,
            )
        }
        val tight = 40_000
        val result = BadgeAnimationPreparation.prepare(noisy, 240, 240, maxBytes = tight, preferredFps = 12)
        assertTrue(result.avi.size <= tight, "size=${result.avi.size}")
    }

    @Test
    fun `empty input throws`() {
        assertTrue(
            runCatching { BadgeAnimationPreparation.prepare(emptyList(), 240, 240) }
                .exceptionOrNull() is BadgeAnimationPreparation.EmptyException,
        )
    }
}
