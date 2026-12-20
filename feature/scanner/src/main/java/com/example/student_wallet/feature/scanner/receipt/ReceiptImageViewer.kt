package com.example.student_wallet.feature.scanner.receipt

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.Icons
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.example.student_wallet.feature.scanner.R
import java.io.File

private const val MIN_SCALE = 1f
private const val MAX_SCALE = 6f
private const val DOUBLE_TAP_SCALE = 2.5f

/** Large enough to stay legible when zoomed without exhausting memory. */
private const val VIEWER_DECODE_PX = 2560

/** Full screen picture with pinch to zoom, drag to pan and double tap to toggle zoom. */
@Composable
internal fun ReceiptImageViewer(
    imagePath: String,
    region: ReceiptRegion? = null,
    contentDescription: String = stringResource(R.string.scanner_receipt_cd_enlarged),
    onDismiss: () -> Unit,
) {
    var scale by remember { mutableFloatStateOf(MIN_SCALE) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var viewport by remember { mutableStateOf(IntSize.Zero) }
    var image by remember { mutableStateOf(IntSize.Zero) }
    var highlight by remember { mutableStateOf(region) }
    val progress = remember { Animatable(0f) }
    LaunchedEffect(viewport, image, highlight) {
        val source = highlight ?: return@LaunchedEffect
        if (viewport == IntSize.Zero || image == IntSize.Zero) return@LaunchedEffect
        val row = source.fit(viewport, image)
        val endScale = (viewport.width * .86f / row.width).coerceIn(1f, MAX_SCALE)
        val endOffset = (Offset(viewport.width / 2f, viewport.height / 2f) - row.center) * endScale
        val start = offset
        val initial = scale
        progress.snapTo(0f)
        progress.animateTo(1f, tween(420)) {
            scale = initial + (endScale - initial) * value
            offset = start + (endOffset - start) * value
        }
    }
    val context = LocalContext.current
    val request = remember(imagePath) {
        ImageRequest.Builder(context)
            .data(File(imagePath))
            .size(VIEWER_DECODE_PX, VIEWER_DECODE_PX)
            .build()
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .clipToBounds()
                .onSizeChanged { viewport = it }
                .pointerInput(Unit) {
                    detectTransformGestures { centroid, pan, zoom, _ ->
                        highlight = null
                        val newScale = (scale * zoom).coerceIn(MIN_SCALE, MAX_SCALE)
                        val fromCenter = centroid - Offset(size.width / 2f, size.height / 2f)
                        // Keeps the point between the fingers in place while zooming.
                        val moved = fromCenter - (fromCenter - offset) * (newScale / scale) + pan
                        val maxX = size.width * (newScale - 1f) / 2f
                        val maxY = size.height * (newScale - 1f) / 2f
                        scale = newScale
                        offset = Offset(
                            moved.x.coerceIn(-maxX, maxX),
                            moved.y.coerceIn(-maxY, maxY),
                        )
                    }
                }
                .pointerInput(Unit) {
                    detectTapGestures(
                        onDoubleTap = {
                            highlight = null
                            scale = if (scale > MIN_SCALE) MIN_SCALE else DOUBLE_TAP_SCALE
                            offset = Offset.Zero
                        },
                    )
                },
        ) {
            AsyncImage(
                model = request,
                onSuccess = { state ->
                    val decoded = state.result.image
                    image = IntSize(decoded.width, decoded.height)
                },
                contentDescription = contentDescription,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        translationX = offset.x
                        translationY = offset.y
                    }
                    .drawWithContent {
                        drawContent()
                        val source = highlight ?: return@drawWithContent
                        if (image == IntSize.Zero || viewport == IntSize.Zero) return@drawWithContent
                        val row = source.fit(viewport, image).inflate(5.dp.toPx() / scale)
                        clipRect(row.left, row.top, row.right, row.bottom, ClipOp.Difference) {
                            drawRect(Color.Black.copy(alpha = .52f * progress.value))
                        }
                        drawRoundRect(
                            Color(0xFF00BA82), row.topLeft, row.size,
                            CornerRadius(4.dp.toPx() / scale), style = Stroke(2.dp.toPx() / scale),
                        )
                    },
            )
            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .safeDrawingPadding()
                    .padding(8.dp).background(Color.Black.copy(alpha = .65f), CircleShape),
            ) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = stringResource(R.string.scanner_action_close),
                    tint = Color.White,
                )
            }
        }
    }
}

private fun ReceiptRegion.fit(viewport: IntSize, image: IntSize): Rect {
    val ratio = minOf(viewport.width.toFloat() / image.width, viewport.height.toFloat() / image.height)
    val w = image.width * ratio
    val h = image.height * ratio
    val x = (viewport.width - w) / 2
    val y = (viewport.height - h) / 2
    return Rect(x + left * w, y + top * h, x + right * w, y + bottom * h)
}
