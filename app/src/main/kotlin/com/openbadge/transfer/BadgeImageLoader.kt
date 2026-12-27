package com.openbadge.transfer

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import com.openbadge.R
import com.openbadge.core.media.ArgbImage
import com.openbadge.core.media.AnimationFrame
import com.openbadge.core.media.BadgeAnimationPreparation
import com.openbadge.core.media.BadgeImagePreparation
import com.openbadge.core.media.GifDecoder
import com.openbadge.core.protocol.JpegRules
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.FileNotFoundException
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt

/**
 * Android-side bridge from a content URI to badge-ready JPEG or MJPEG/AVI
 * media. Image and video processing is kept off the main thread by callers.
 */
@Singleton
class BadgeImageLoader @Inject constructor(
    @ApplicationContext private val context: Context,
) {

    /** Prepared payload plus a small preview bitmap for the UI. */
    class Prepared(
        val bytes: ByteArray,
        val preview: Bitmap,
        val dialWidth: Int,
        val dialHeight: Int,
        val isAnimation: Boolean,
        val frameCount: Int,
        val previewFrames: List<Bitmap> = listOf(preview),
    )

    class ImageRejectedException(reason: JpegRules.Rejection) :
        IOException("encoded image rejected by badge rules: $reason")

    companion object {
        /** Decode ceiling; badge targets are tiny so 2048 px is ample. */
        private const val MAX_SOURCE_DIMENSION = 2048
        private const val PREVIEW_DIMENSION = 240

        /** Hard cap on GIF source bytes to avoid unbounded memory use. */
        private const val MAX_GIF_BYTES = 16 * 1024 * 1024
        private const val VIDEO_FPS = 6
        const val MAX_VIDEO_CLIP_MS = 8_000
        private const val MAX_VIDEO_FRAME_DIMENSION = 320
        private const val MAX_PREVIEW_FRAMES = 24
    }

    /**
     * @throws IOException on unreadable/undecodable media.
     * @throws ImageRejectedException if the pipeline output would violate
     *   firmware JPEG rules (should not happen; defense in depth).
     */
    fun prepare(
        uri: Uri,
        dialWidth: Int,
        dialHeight: Int,
        maxBytes: Int,
        cropRegion: CropRegion? = null,
    ): Prepared {
        // GIF sources go through the pure-Kotlin decoder + animation engine.
        val head = ByteArray(6)
        openStream(uri).use { input ->
            var off = 0
            while (off < 6) {
                val n = input.read(head, off, 6 - off)
                if (n <= 0) break
                off += n
            }
        }
        val magic = String(head, 0, 6, Charsets.ISO_8859_1)
        if (magic == "GIF87a" || magic == "GIF89a") {
            return prepareGif(uri, dialWidth, dialHeight, maxBytes)
        }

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
        val cropped = cropRegion?.let { cropBitmap(oriented, it) } ?: oriented
        val image = cropped.toArgbImage()
        if (image.width < 8 || image.height < 8) {
            throw IOException("Image too small for the badge dial")
        }

        val jpeg = try {
            BadgeImagePreparation.prepare(image, dialWidth, dialHeight)
        } catch (e: BadgeImagePreparation.RejectedByRulesException) {
            throw ImageRejectedException(e.rejection)
        }

        val preview = makePreview(oriented)
        if (cropped !== oriented) cropped.recycle()
        if (preview !== oriented) oriented.recycle()
        if (decoded !== oriented) decoded.recycle()

        return Prepared(jpeg, preview, dialWidth, dialHeight, isAnimation = false, frameCount = 1)
    }

    /** Loads a bounded, oriented source preview for the crop editor. */
    fun loadSourcePreview(uri: Uri): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        openStream(uri).use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw IOException("Unsupported or corrupt image")
        val decoded = openStream(uri).use {
            BitmapFactory.decodeStream(
                it,
                null,
                BitmapFactory.Options().apply {
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                    inSampleSize = sampleSizeFor(bounds.outWidth, bounds.outHeight)
                },
            )
        } ?: throw IOException("Could not decode image")
        val oriented = applyExifOrientation(uri, decoded)
        val preview = makePreview(oriented)
        if (preview !== oriented) oriented.recycle()
        return preview
    }

    private fun cropBitmap(source: Bitmap, region: CropRegion): Bitmap {
        val left = (region.left * source.width).toInt().coerceIn(0, source.width - 1)
        val top = (region.top * source.height).toInt().coerceIn(0, source.height - 1)
        val right = (region.right * source.width).toInt().coerceIn(left + 1, source.width)
        val bottom = (region.bottom * source.height).toInt().coerceIn(top + 1, source.height)
        return Bitmap.createBitmap(source, left, top, right - left, bottom - top)
    }

    /** Reads the duration of a local video selected through the system picker. */
    fun videoDurationMs(uri: Uri): Int = withRetriever(uri) { retriever ->
        retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
            ?.toLongOrNull()
            ?.toInt()
            ?.takeIf { it > 0 }
            ?: throw IOException(context.getString(R.string.video_error_duration))
    }

    /** Extracts a bounded set of frames directly from the selected video. */
    fun prepareVideo(
        uri: Uri,
        dialWidth: Int,
        dialHeight: Int,
        maxBytes: Int,
        startMs: Int,
        endMs: Int,
    ): Prepared {
        val clipDuration = endMs - startMs
        if (startMs < 0 || clipDuration !in 1_000..MAX_VIDEO_CLIP_MS) {
            throw IOException(context.getString(R.string.video_error_segment))
        }

        val frames = withRetriever(uri) { retriever ->
            val extracted = ArrayList<AnimationFrame>()
            val frameIntervalMs = 1_000 / VIDEO_FPS
            var timeMs = startMs
            while (timeMs < endMs && extracted.size < MAX_VIDEO_CLIP_MS / frameIntervalMs) {
                val source = retriever.getFrameAtTime(
                    timeMs.toLong() * 1_000,
                    MediaMetadataRetriever.OPTION_CLOSEST,
                ) ?: throw IOException(
                    context.getString(R.string.video_error_frame, timeMs),
                )
                val bounded = downscale(source, MAX_VIDEO_FRAME_DIMENSION)
                try {
                    extracted += AnimationFrame(bounded.toArgbImage(), frameIntervalMs)
                } finally {
                    if (bounded !== source) bounded.recycle()
                    source.recycle()
                }
                timeMs += frameIntervalMs
            }
            extracted
        }
        if (frames.isEmpty()) throw IOException(context.getString(R.string.video_error_empty))

        val planned = try {
            BadgeAnimationPreparation.prepare(
                frames = frames,
                dialWidth = dialWidth,
                dialHeight = dialHeight,
                maxDurationMs = clipDuration,
                maxBytes = maxBytes,
                preferredFps = VIDEO_FPS,
            )
        } catch (e: IllegalStateException) {
            throw IOException(e.message ?: context.getString(R.string.video_error_too_large))
        }

        val previews = frames.sampleForPreview().map { frame ->
            val bitmap = bitmapFrom(frame.image)
            makePreview(bitmap).also { if (it !== bitmap) bitmap.recycle() }
        }
        return Prepared(
            bytes = planned.avi,
            preview = previews.first(),
            dialWidth = dialWidth,
            dialHeight = dialHeight,
            isAnimation = true,
            frameCount = planned.frameCount,
            previewFrames = previews,
        )
    }

    private inline fun <T> withRetriever(uri: Uri, action: (MediaMetadataRetriever) -> T): T {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            return action(retriever)
        } finally {
            retriever.release()
        }
    }

    private fun downscale(source: Bitmap, maxDimension: Int): Bitmap {
        val largest = maxOf(source.width, source.height)
        if (largest <= maxDimension) return source
        val scale = maxDimension.toFloat() / largest
        val width = (source.width * scale).roundToInt().coerceAtLeast(1)
        val height = (source.height * scale).roundToInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(source, width, height, true)
    }

    private fun bitmapFrom(image: ArgbImage): Bitmap = Bitmap.createBitmap(
        image.pixels,
        image.width,
        image.height,
        Bitmap.Config.ARGB_8888,
    )

    /** Decodes a GIF with the pure-Kotlin engine and plans a badge AVI. */
    private fun prepareGif(uri: Uri, dialWidth: Int, dialHeight: Int, maxBytes: Int): Prepared {
        val raw = openStream(uri).use { readCapped(it, MAX_GIF_BYTES) }
        if (raw == null) throw IOException("GIF too large")
        val frames = try {
            GifDecoder.decode(raw)
        } catch (e: IllegalArgumentException) {
            throw IOException("Could not decode GIF: ${e.message}")
        }

        val planned = try {
            BadgeAnimationPreparation.prepare(frames, dialWidth, dialHeight, maxBytes = maxBytes)
        } catch (e: IllegalStateException) {
            throw IOException(e.message ?: "Animation too large for the badge")
        }

        val previews = frames.sampleForPreview().map { frame ->
            val bitmap = bitmapFrom(frame.image)
            makePreview(bitmap).also { if (it !== bitmap) bitmap.recycle() }
        }

        return Prepared(
            bytes = planned.avi,
            preview = previews.first(),
            dialWidth = dialWidth,
            dialHeight = dialHeight,
            isAnimation = true,
            frameCount = planned.frameCount,
            previewFrames = previews,
        )
    }

    /** Stores preview frames in one vertical PNG sprite sheet for cache persistence. */
    fun previewSheetPng(frames: List<Bitmap>): ByteArray {
        val size = PREVIEW_DIMENSION
        val sheet = Bitmap.createBitmap(size, size * frames.size.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(sheet).apply { drawColor(Color.BLACK) }
        frames.forEachIndexed { index, frame ->
            val scale = minOf(size.toFloat() / frame.width, size.toFloat() / frame.height)
            val width = (frame.width * scale).toInt().coerceAtLeast(1)
            val height = (frame.height * scale).toInt().coerceAtLeast(1)
            val left = (size - width) / 2f
            val top = index * size + (size - height) / 2f
            canvas.drawBitmap(
                frame,
                android.graphics.Rect(0, 0, frame.width, frame.height),
                android.graphics.RectF(left, top, left + width, top + height),
                null,
            )
        }
        return try {
            java.io.ByteArrayOutputStream().use { output ->
                check(sheet.compress(Bitmap.CompressFormat.PNG, 100, output))
                output.toByteArray()
            }
        } finally {
            sheet.recycle()
        }
    }

    /** Decodes a cached vertical PNG sprite sheet into 240 px frames. */
    fun decodePreviewSheet(bytes: ByteArray): List<Bitmap> {
        val sheet = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            ?: throw IOException("Cached preview is corrupt")
        if (sheet.width != PREVIEW_DIMENSION || sheet.height < PREVIEW_DIMENSION ||
            sheet.height % PREVIEW_DIMENSION != 0
        ) {
            return listOf(sheet)
        }
        val count = (sheet.height / PREVIEW_DIMENSION).coerceIn(1, MAX_PREVIEW_FRAMES)
        val frames = (0 until count).map { index ->
            Bitmap.createBitmap(sheet, 0, index * PREVIEW_DIMENSION, PREVIEW_DIMENSION, PREVIEW_DIMENSION)
        }
        sheet.recycle()
        return frames
    }

    private fun List<AnimationFrame>.sampleForPreview(): List<AnimationFrame> {
        if (size <= MAX_PREVIEW_FRAMES) return this
        return List(MAX_PREVIEW_FRAMES) { index -> this[index * lastIndex / (MAX_PREVIEW_FRAMES - 1)] }
    }

    private fun openStream(uri: Uri) =
        if (uri.scheme == "file") {
            java.io.File(uri.path ?: throw FileNotFoundException("Cannot open $uri")).inputStream()
        } else context.contentResolver.openInputStream(uri)
            ?: throw FileNotFoundException("Cannot open $uri")

    /** Reads at most [limit] bytes; returns null when the stream exceeds it. */
    private fun readCapped(input: java.io.InputStream, limit: Int): ByteArray? {
        val buffer = java.io.ByteArrayOutputStream(limit.coerceAtMost(1 shl 20))
        val chunk = ByteArray(8192)
        var total = 0
        while (true) {
            val read = input.read(chunk)
            if (read == -1) break
            total += read
            if (total > limit) return null
            buffer.write(chunk, 0, read)
        }
        return buffer.toByteArray()
    }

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
