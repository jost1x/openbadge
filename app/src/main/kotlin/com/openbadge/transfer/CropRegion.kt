package com.openbadge.transfer

/** Normalized crop rectangle within an oriented source image. */
data class CropRegion(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    init {
        require(left >= 0f && top >= 0f && right <= 1f && bottom <= 1f)
        require(right > left && bottom > top)
    }

    companion object {
        val Full = CropRegion(0f, 0f, 1f, 1f)
    }
}
