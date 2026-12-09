package com.example.student_wallet.feature.scanner.library

import kotlin.math.min

/** A width and height in screen or image pixels. */
data class Dimensions(val width: Float, val height: Float) {
    val isEmpty: Boolean get() = width <= 0f || height <= 0f
}

/** Zoom factor and pan offset of the picture, measured from the centre of the viewport. */
data class ZoomState(
    val scale: Float = 1f,
    val offsetX: Float = 0f,
    val offsetY: Float = 0f,
)

/**
 * How a rotated picture sits in the viewport before any zoom.
 *
 * @property layerScale extra scale to apply on top of an aspect-fit of the unrotated picture.
 * @property content on screen size of the picture after rotation.
 */
data class FittedPicture(
    val layerScale: Float,
    val content: Dimensions,
)

object ZoomMath {

    const val MIN_SCALE = 1f
    const val MAX_SCALE = 5f
    const val DOUBLE_TAP_SCALE = 2.5f
    private const val ZOOMED_THRESHOLD = 1.01f

    /** Maps any angle onto 0 until 360. */
    fun normalizeRotation(degrees: Int): Int = ((degrees % 360) + 360) % 360

    /**
     * Fits [image], rotated by a multiple of 90 degrees, inside [container]. While the image size
     * is still unknown the whole viewport is treated as the picture.
     */
    fun fit(image: Dimensions?, container: Dimensions, rotationDegrees: Int): FittedPicture {
        if (image == null || image.isEmpty || container.isEmpty) {
            return FittedPicture(layerScale = 1f, content = container)
        }
        val sideways = normalizeRotation(rotationDegrees) % 180 != 0
        val rotatedWidth = if (sideways) image.height else image.width
        val rotatedHeight = if (sideways) image.width else image.height
        val uprightScale = min(container.width / image.width, container.height / image.height)
        val rotatedScale = min(container.width / rotatedWidth, container.height / rotatedHeight)
        return FittedPicture(
            layerScale = rotatedScale / uprightScale,
            content = Dimensions(rotatedWidth * rotatedScale, rotatedHeight * rotatedScale),
        )
    }

    /**
     * Keeps the scale in range and the pan inside the picture: an edge can never be dragged past
     * the viewport edge, and an axis on which the picture is smaller than the viewport stays centred.
     */
    fun clamp(state: ZoomState, content: Dimensions, container: Dimensions): ZoomState {
        val scale = state.scale.coerceIn(MIN_SCALE, MAX_SCALE)
        return ZoomState(
            scale = scale,
            offsetX = clampOffset(state.offsetX, content.width * scale, container.width),
            offsetY = clampOffset(state.offsetY, content.height * scale, container.height),
        )
    }

    /**
     * Applies one gesture step. The point of the picture under the centroid stays under it while
     * zooming, then follows the pan. Centroid coordinates are relative to the viewport centre.
     */
    fun transform(
        state: ZoomState,
        centroidX: Float,
        centroidY: Float,
        panX: Float,
        panY: Float,
        zoomChange: Float,
        content: Dimensions,
        container: Dimensions,
    ): ZoomState {
        val current = clamp(state, content, container)
        val scale = (current.scale * zoomChange).coerceIn(MIN_SCALE, MAX_SCALE)
        val ratio = scale / current.scale
        return clamp(
            ZoomState(
                scale = scale,
                offsetX = centroidX + panX - (centroidX - current.offsetX) * ratio,
                offsetY = centroidY + panY - (centroidY - current.offsetY) * ratio,
            ),
            content,
            container,
        )
    }

    /** Zooms in around the tapped point, or goes back to the fitted view when already zoomed. */
    fun toggleZoom(
        state: ZoomState,
        tapX: Float,
        tapY: Float,
        content: Dimensions,
        container: Dimensions,
    ): ZoomState =
        if (state.scale > ZOOMED_THRESHOLD) {
            ZoomState()
        } else {
            transform(ZoomState(), tapX, tapY, 0f, 0f, DOUBLE_TAP_SCALE, content, container)
        }

    private fun clampOffset(offset: Float, scaledContent: Float, viewport: Float): Float {
        val limit = (scaledContent - viewport) / 2f
        return if (limit > 0f) offset.coerceIn(-limit, limit) else 0f
    }
}
