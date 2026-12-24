package com.example.student_wallet.feature.scanner.library

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Rotate90DegreesCw
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import coil3.size.Size
import com.example.student_wallet.feature.scanner.R
import com.example.student_wallet.feature.scanner.common.form.DraftDates
import com.example.student_wallet.feature.scanner.common.ui.ScannerScaffold
import java.io.File
import kotlin.math.abs

@Composable
internal fun ReceiptViewer(
    item: ReceiptItem,
    modifier: Modifier,
    position: Int,
    count: Int,
    isDeleting: Boolean,
    snackbarHostState: SnackbarHostState,
    onIntent: (ReceiptLibraryIntent) -> Unit,
) {
    // Rotation only affects the view and starts over for every picture.
    var rotation by rememberSaveable(item.path) { mutableIntStateOf(0) }

    ScannerScaffold(
        title = if (count == 1) {
            item.localizedImageLabel()
        } else {
            stringResource(R.string.scanner_library_viewer_title, position + 1, count)
        },
        onBack = { onIntent(ReceiptLibraryIntent.CloseViewer) },
        snackbarHostState = snackbarHostState,
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize(),
        ) {
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .then(modifier)
                    .background(Color.Black),
            ) {
                key(item.path) {
                    ZoomableReceiptImage(
                        path = item.path,
                        rotationDegrees = rotation,
                        contentDescription = stringResource(
                            R.string.scanner_library_cd_image_date,
                            item.localizedImageLabel(),
                            DraftDates.format(item.displayDate),
                        ),
                        onSwipe = { next ->
                            onIntent(if (next) ReceiptLibraryIntent.ShowNext else ReceiptLibraryIntent.ShowPrevious)
                        },
                    )
                }
            }
            ReceiptDetails(item)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = if (count == 1) Arrangement.SpaceEvenly else Arrangement.SpaceBetween,
            ) {
                if (count > 1) IconButton(
                    onClick = { onIntent(ReceiptLibraryIntent.ShowPrevious) },
                    enabled = position > 0,
                ) {
                    Icon(Icons.Filled.ChevronLeft, contentDescription = stringResource(R.string.scanner_library_cd_prev))
                }
                IconButton(
                    onClick = { rotation = ZoomMath.normalizeRotation(rotation + 90) },
                ) {
                    Icon(
                        Icons.Filled.Rotate90DegreesCw,
                        contentDescription = stringResource(R.string.scanner_library_cd_rotate),
                    )
                }
                IconButton(
                    onClick = { onIntent(ReceiptLibraryIntent.RequestDelete(item.path)) },
                    enabled = !isDeleting,
                ) {
                    Icon(
                        Icons.Filled.Delete,
                        contentDescription = stringResource(R.string.scanner_library_cd_delete_image),
                        tint = MaterialTheme.colorScheme.error,
                    )
                }
                if (count > 1) IconButton(
                    onClick = { onIntent(ReceiptLibraryIntent.ShowNext) },
                    enabled = position < count - 1,
                ) {
                    Icon(Icons.Filled.ChevronRight, contentDescription = stringResource(R.string.scanner_library_cd_next))
                }
            }
        }
    }
}

@Composable
private fun ReceiptDetails(item: ReceiptItem) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val amountLabel = item.localizedAmountLabel()
        Text(
            text = if (item.transactions.isNotEmpty()) {
                stringResource(R.string.scanner_library_recorded_amount, amountLabel)
            } else {
                amountLabel
            },
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center,
        )
        val description = item.localizedDescription()
        val title = item.repayments.singleOrNull()?.takeIf { item.transactions.isEmpty() }
            ?.let { "$description · ${it.name}" } ?: description
        Text(
            text = "${DraftDates.format(item.displayDate)} · $title",
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
        )
        Text(
            text = StorageSizeFormatter.format(item.sizeBytes),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * Picture with pinch zoom, bounded pan and double tap. Callers wrap it in `key(path)` so that all
 * of its state is dropped when the picture changes.
 */
@Composable
private fun ZoomableReceiptImage(
    path: String,
    rotationDegrees: Int,
    contentDescription: String,
    onSwipe: (Boolean) -> Unit,
) {
    var imageSize by remember { mutableStateOf<Dimensions?>(null) }
    var viewportSize by remember { mutableStateOf(IntSize.Zero) }
    var failed by remember { mutableStateOf(false) }
    // A rotation starts again from the fitted view. The gesture handlers below are keyed on the
    // angle as well, so they never write into a discarded state.
    var zoom by remember(rotationDegrees) { mutableStateOf(ZoomState()) }

    val viewport = Dimensions(viewportSize.width.toFloat(), viewportSize.height.toFloat())
    val fitted = ZoomMath.fit(imageSize, viewport, rotationDegrees)

    val context = LocalPlatformContext.current
    // Full resolution, otherwise zooming would only enlarge a viewport sized bitmap.
    val request = remember(context, path) {
        ImageRequest.Builder(context)
            .data(File(path))
            .size(Size.ORIGINAL)
            .build()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .clipToBounds()
            .onSizeChanged { viewportSize = it }
            .pointerInput(rotationDegrees, fitted.content, viewport) {
                // Observe without consuming so pinch, double tap and zoomed pan keep priority.
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    var eligible = zoom.scale <= ZoomMath.MIN_SCALE
                    var dx = 0f
                    do {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val change = event.changes.singleOrNull()
                        if (change == null || change.id != down.id || zoom.scale > ZoomMath.MIN_SCALE) {
                            eligible = false
                        } else {
                            val delta = change.position - down.position
                            dx = delta.x
                            if (abs(delta.y) > 48.dp.toPx()) eligible = false
                        }
                    } while (event.changes.any { it.pressed })
                    if (eligible && abs(dx) > 64.dp.toPx()) onSwipe(dx < 0f)
                }
            }
            .pointerInput(rotationDegrees, fitted.content, viewport) {
                detectTapGestures(
                    onDoubleTap = { tap ->
                        zoom = ZoomMath.toggleZoom(
                            state = zoom,
                            tapX = tap.x - viewport.width / 2f,
                            tapY = tap.y - viewport.height / 2f,
                            content = fitted.content,
                            container = viewport,
                        )
                    },
                )
            }
            .pointerInput(rotationDegrees, fitted.content, viewport) {
                detectTransformGestures { centroid, pan, zoomChange, _ ->
                    zoom = ZoomMath.transform(
                        state = zoom,
                        centroidX = centroid.x - viewport.width / 2f,
                        centroidY = centroid.y - viewport.height / 2f,
                        panX = pan.x,
                        panY = pan.y,
                        zoomChange = zoomChange,
                        content = fitted.content,
                        container = viewport,
                    )
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        AsyncImage(
            model = request,
            contentDescription = contentDescription,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    // Clamped again here because the viewport may have changed since the gesture.
                    val shown = ZoomMath.clamp(zoom, fitted.content, viewport)
                    scaleX = shown.scale * fitted.layerScale
                    scaleY = shown.scale * fitted.layerScale
                    translationX = shown.offsetX
                    translationY = shown.offsetY
                    rotationZ = rotationDegrees.toFloat()
                },
            contentScale = ContentScale.Fit,
            onSuccess = { state ->
                failed = false
                imageSize = Dimensions(
                    state.result.image.width.toFloat(),
                    state.result.image.height.toFloat(),
                )
            },
            onError = { failed = true },
        )
        if (failed) {
            Text(stringResource(R.string.scanner_library_image_load_error), color = Color.White)
        }
    }
}
