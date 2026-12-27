package com.openbadge.core.media

import com.openbadge.core.protocol.JpegRules

/**
 * Builds the still-image payload a FitPro algorithm-4 badge accepts:
 * crop-to-aspect, resize to the device's exact dial dimensions, encode as
 * baseline JFIF JPEG with 4:4:4 sampling, then re-validate the bytes against
 * the firmware rules (`JpegRules`) before returning. Invalid output never
 * leaves this function: the encoder is expected to satisfy the rules by
 * construction, so a rejection is treated as an engine bug, not a warning.
 */
object BadgeImagePreparation {

    /** Default quality for 240x240 badges, matching the reference app (~50). */
    const val DEFAULT_QUALITY = 50

    class RejectedByRulesException(val rejection: JpegRules.Rejection) :
        IllegalStateException("encoded JPEG violates badge rules: $rejection")

    /**
     * @param source arbitrary-sized source image.
     * @param targetWidth badge dial width from the queried device profile.
     * @param targetHeight badge dial height from the queried device profile.
     * @throws IllegalArgumentException if target dimensions are not positive
     *   or the JPEG cannot be made MCU-aligned within limits.
     */
    fun prepare(
        source: ArgbImage,
        targetWidth: Int,
        targetHeight: Int,
        quality: Int = DEFAULT_QUALITY,
    ): ByteArray {
        require(targetWidth > 0 && targetHeight <= 65_535)
        require(targetHeight > 0 && targetHeight <= 65_535)

        val aspect = source.centerCropToAspect(targetWidth, targetHeight)
        // Encode at an MCU-aligned canvas: the badge declares multiples of 8
        // under 4:4:4. Grow the target down-to-up as needed and let the
        // encoder replicate edges (for panels like 240x240 nothing changes).
        val alignedWidth = JpegEncoder.alignUp8(targetWidth)
        val alignedHeight = JpegEncoder.alignUp8(targetHeight)
        val scaled = aspect.resize(alignedWidth, alignedHeight)
        val jpeg = JpegEncoder.encode(scaled, quality)

        JpegRules.validate(jpeg)?.let { throw RejectedByRulesException(it) }
        return jpeg
    }
}
