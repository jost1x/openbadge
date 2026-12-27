package com.openbadge.transfer

import com.openbadge.core.media.ArgbImage
import com.openbadge.core.media.JpegEncoder
import com.openbadge.core.media.MjpegAviWriter
import com.openbadge.core.protocol.JpegRules

/**
 * Deterministic test payloads for the animation probe: a two-frame MJPEG/AVI
 * (red → blue) sized for the queried dial. Not user-facing content — used to
 * verify whether the badge firmware plays `dialType` 1 dials at all.
 */
object TestAnimations {

    fun twoFrame(dialWidth: Int, dialHeight: Int): ByteArray {
        val width = JpegEncoder.alignUp8(dialWidth)
        val height = JpegEncoder.alignUp8(dialHeight)
        val frames = listOf(
            encodeSolid(width, height, ArgbImage.rgb(220, 40, 40)),
            encodeSolid(width, height, ArgbImage.rgb(40, 80, 220)),
        )
        return MjpegAviWriter.build(frames, width, height, fps = 2)
    }

    private fun encodeSolid(width: Int, height: Int, argb: Int): ByteArray {
        val jpeg = JpegEncoder.encode(ArgbImage.solid(width, height, argb), quality = 70)
        JpegRules.validate(jpeg)?.let {
            error("test frame violates badge rules: $it")
        }
        return jpeg
    }
}
