package com.example.student_wallet.feature.scanner.capture

import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy

/** Measures every analysis frame. [onSharpness] is called on the analyzer executor. */
class SharpnessAnalyzer(
    private val onSharpness: (Double, Boolean) -> Unit,
) : ImageAnalysis.Analyzer {

    private val detector = ReceiptFrameDetector()

    override fun analyze(image: ImageProxy) {
        // An unclosed frame stalls the whole analysis stream.
        try {
            val luma = image.planes[0]
            onSharpness(
                LaplacianSharpness.variance(
                    luma = luma.buffer,
                    width = image.width,
                    height = image.height,
                    rowStride = luma.rowStride,
                    pixelStride = luma.pixelStride,
                ),
                detector.accepts(
                    luma.buffer, image.width, image.height, luma.rowStride, luma.pixelStride,
                    image.imageInfo.rotationDegrees,
                ),
            )
        } finally {
            image.close()
        }
    }
}
