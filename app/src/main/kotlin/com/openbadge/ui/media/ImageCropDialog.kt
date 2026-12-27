package com.openbadge.ui.media

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.openbadge.R
import com.openbadge.transfer.CropRegion
import kotlin.math.hypot

@Composable
fun ImageCropDialog(
    preview: Bitmap,
    dialAspectRatio: Float,
    initialCrop: CropRegion?,
    onDismiss: () -> Unit,
    onApply: (CropRegion) -> Unit,
) {
    val defaultCrop = remember(preview.width, preview.height, dialAspectRatio) {
        centeredCrop(preview.width.toFloat() / preview.height, dialAspectRatio)
    }
    var crop by remember(preview, initialCrop) { mutableStateOf(initialCrop ?: defaultCrop) }
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.crop_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.crop_instructions), style = MaterialTheme.typography.bodySmall)
                Canvas(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 140.dp, max = 280.dp)
                        .onSizeChanged { canvasSize = it }
                        .pointerInput(preview, dialAspectRatio, canvasSize) {
                            var resizing = false
                            detectDragGestures(
                                onDragStart = { point ->
                                    val image = imageBounds(canvasSize, preview.width, preview.height)
                                    val box = displayCrop(crop, image)
                                    resizing = hypot(point.x - box.right, point.y - box.bottom) < 36.dp.toPx()
                                },
                                onDrag = { change, amount ->
                                    change.consume()
                                    val image = imageBounds(canvasSize, preview.width, preview.height)
                                    crop = if (resizing) resizeCrop(crop, amount, image, preview, dialAspectRatio)
                                    else moveCrop(crop, amount, image)
                                },
                            )
                        },
                ) {
                    if (canvasSize.width <= 0 || canvasSize.height <= 0) return@Canvas
                    val image = imageBounds(canvasSize, preview.width, preview.height)
                    drawImage(
                        image = preview.asImageBitmap(),
                        dstOffset = IntOffset(image.left.toInt(), image.top.toInt()),
                        dstSize = IntSize(image.width.toInt(), image.height.toInt()),
                    )
                    val box = displayCrop(crop, image)
                    val shade = Color.Black.copy(alpha = 0.62f)
                    drawRect(shade, Offset(image.left, image.top), androidx.compose.ui.geometry.Size(image.width, box.top - image.top))
                    drawRect(shade, Offset(image.left, box.bottom), androidx.compose.ui.geometry.Size(image.width, image.bottom - box.bottom))
                    drawRect(shade, Offset(image.left, box.top), androidx.compose.ui.geometry.Size(box.left - image.left, box.height))
                    drawRect(shade, Offset(box.right, box.top), androidx.compose.ui.geometry.Size(image.right - box.right, box.height))
                    drawRect(Color.White, Offset(box.left, box.top), androidx.compose.ui.geometry.Size(box.width, box.height), style = Stroke(2.dp.toPx()))
                    drawCircle(Color.White, 7.dp.toPx(), Offset(box.right, box.bottom))
                    drawCircle(Color.DarkGray, 4.dp.toPx(), Offset(box.right, box.bottom))
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    OutlinedButton(onClick = { crop = defaultCrop }) { Text(stringResource(R.string.crop_reset)) }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onApply(crop) }) { Text(stringResource(R.string.crop_apply)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
        modifier = Modifier.widthIn(max = 560.dp),
    )
}

private fun centeredCrop(sourceAspect: Float, targetAspect: Float): CropRegion =
    if (sourceAspect > targetAspect) {
        val width = targetAspect / sourceAspect
        CropRegion((1f - width) / 2f, 0f, (1f + width) / 2f, 1f)
    } else {
        val height = sourceAspect / targetAspect
        CropRegion(0f, (1f - height) / 2f, 1f, (1f + height) / 2f)
    }

private fun imageBounds(size: IntSize, bitmapWidth: Int, bitmapHeight: Int): Rect {
    val scale = minOf(size.width.toFloat() / bitmapWidth, size.height.toFloat() / bitmapHeight)
    val width = bitmapWidth * scale
    val height = bitmapHeight * scale
    val left = (size.width - width) / 2f
    val top = (size.height - height) / 2f
    return Rect(left, top, left + width, top + height)
}

private fun displayCrop(crop: CropRegion, image: Rect) = Rect(
    image.left + crop.left * image.width,
    image.top + crop.top * image.height,
    image.left + crop.right * image.width,
    image.top + crop.bottom * image.height,
)

private fun moveCrop(crop: CropRegion, delta: Offset, image: Rect): CropRegion {
    val dx = delta.x / image.width
    val dy = delta.y / image.height
    val width = crop.right - crop.left
    val height = crop.bottom - crop.top
    val left = (crop.left + dx).coerceIn(0f, 1f - width)
    val top = (crop.top + dy).coerceIn(0f, 1f - height)
    return CropRegion(left, top, left + width, top + height)
}

private fun resizeCrop(crop: CropRegion, delta: Offset, image: Rect, bitmap: Bitmap, targetAspect: Float): CropRegion {
    val sourceAspect = bitmap.width.toFloat() / bitmap.height
    val maxWidth = minOf(1f - crop.left, (1f - crop.top) * targetAspect / sourceAspect)
    val minWidth = minOf(maxWidth, 48f / image.width)
    val widthFromX = crop.right - crop.left + delta.x / image.width
    val widthFromY = crop.right - crop.left + delta.y / image.height * targetAspect / sourceAspect
    val requestedWidth = if (kotlin.math.abs(delta.x) >= kotlin.math.abs(delta.y)) widthFromX else widthFromY
    val newWidth = requestedWidth.coerceIn(minWidth, maxWidth)
    val newHeight = newWidth * sourceAspect / targetAspect
    return CropRegion(crop.left, crop.top, crop.left + newWidth, crop.top + newHeight)
}
