package com.openbadge.transfer

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import com.openbadge.core.media.ArgbImage
import com.openbadge.core.media.BadgeImagePreparation
import com.openbadge.core.protocol.JpegRules
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.FileNotFoundException
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt

/**
 * Android-side bridge from a content URI to the badge-ready JPEG: decodes with
 * a memory ceiling, applies EXIF orientation, converts to the pure-Kotlin
 * [ArgbImage] model, and runs [BadgeImagePreparation]. Kept off the main
 * thread by callers (view model dispatcher).
 */
@Singleton
class BadgeImageLoader @Inject constructor(
    @ApplicationContext private val context: Context,
) {

    /** Prepared payload plus a small preview bitmap for the UI. */
    class Prepared(
        val jpeg: ByteArray,
        val preview: Bitmap,
        val dialWidth: Int,
        val dialHeight: Int,
    )

    class ImageRejectedException(reason: JpegRules.Rejection) :
        IOException("encoded image rejected by badge rules: $reason")

    companion object {
        /** Decode ceiling; badge targets are tiny so 2048 px is ample. */
        private const val MAX_SOURCE_DIMENSION = 2048
        private const val PREVIEW_DIMENSION = 240
    }

    /**
     * @throws IOException on unreadable/undecodable media.
     * @throws ImageRejectedException if the pipeline output would violate
     *   firmware JPEG rules (should not happen; defense in depth).
     */
    fun prepare(uri: Uri, dialWidth: Int, dialHeight: Int): Prepared {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        openStream(uri).use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            throw IOException("Unsupported or corrupt image")
        }

        val options = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.ARGB_8888
            inSampleSize = sampleSizeFor(bounds.outWidth, bounds.outHeight)
        }
        val decoded = openStream(uri).use { BitmapFactory.decodeStream(it, null, options) }
            ?: throw IOException("Could not decode image")

        val oriented = applyExifOrientation(uri, decoded)
        val image = oriented.toArgbImage()
        if (image.width < 8 || image.height < 8) {
            throw IOException("Image too small for the badge dial")
        }

        val jpeg = try {
            BadgeImagePreparation.prepare(image, dialWidth, dialHeight)
        } catch (e: BadgeImagePreparation.RejectedByRulesException) {
            throw ImageRejectedException(e.rejection)
        }

        val preview = makePreview(oriented)
        if (preview !== oriented) oriented.recycle()
        if (decoded !== oriented) decoded.recycle()

        return Prepared(jpeg, preview, dialWidth, dialHeight)
    }

    private fun openStream(uri: Uri) =
        context.contentResolver.openInputStream(uri)
            ?: throw FileNotFoundException("Cannot open $uri")

    private fun sampleSizeFor(width: Int, height: Int): Int {
        var sample = 1
        while (width / (sample * 2) >= MAX_SOURCE_DIMENSION ||
            height / (sample * 2) >= MAX_SOURCE_DIMENSION
        ) {
            sample *= 2
        }
        return sample
    }

    /** Rotates/mirrors the decoded bitmap according to the JPEG EXIF tag. */
    private fun applyExifOrientation(uri: Uri, bitmap: Bitmap): Bitmap {
        val orientation = try {
            openStream(uri).use {
                ExifInterface(it).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL,
                )
            }
        } catch (_: IOException) {
            ExifInterface.ORIENTATION_NORMAL
        }
        val matrix = android.graphics.Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f); matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(-90f); matrix.postScale(-1f, 1f)
            }
            else -> return bitmap
        }
        val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        if (rotated !== bitmap) bitmap.recycle()
        return rotated
    }

    private fun Bitmap.toArgbImage(): ArgbImage {
        val pixels = IntArray(width * height)
        getPixels(pixels, 0, width, 0, 0, width, height)
        // ArgbImage expects opaque ARGB; strip any alpha from the decoder.
        for (i in pixels.indices) pixels[i] = pixels[i] or (0xFF shl 24)
        return ArgbImage(width, height, pixels)
    }

    private fun makePreview(source: Bitmap): Bitmap {
        val scale = PREVIEW_DIMENSION.toFloat() / maxOf(source.width, source.height)
        if (scale >= 1f) return source
        val w = (source.width * scale).roundToInt().coerceAtLeast(1)
        val h = (source.height * scale).roundToInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(source, w, h, true)
    }
}
