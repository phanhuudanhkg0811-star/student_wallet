package com.example.student_wallet.feature.scanner.qr

import androidx.camera.core.CameraInfo
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraState
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.TorchState
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Observer
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.student_wallet.feature.scanner.R
import com.example.student_wallet.feature.scanner.common.camera.CameraPreview
import com.example.student_wallet.feature.scanner.common.camera.ScanFrame
import com.google.common.util.concurrent.ListenableFuture
import com.google.mlkit.vision.barcode.BarcodeScanner
import com.google.mlkit.vision.common.InputImage
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

private enum class CameraStatus { STARTING, READY, UNAVAILABLE }

/** Live viewfinder that reports the QR codes of every analysed frame on the main thread. */
@Composable
internal fun QrCameraScanner(
    onFrameScanned: (List<String>) -> Unit,
    onFrameFailed: (QrDecodeFailure) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentOnScanned by rememberUpdatedState(onFrameScanned)
    val currentOnFailed by rememberUpdatedState(onFrameFailed)
    val controller = remember(context) { LifecycleCameraController(context) }
    var status by remember(controller) { mutableStateOf(CameraStatus.STARTING) }

    DisposableEffect(controller) {
        var disposed = false
        val mainExecutor = ContextCompat.getMainExecutor(context)
        val analysisExecutor = Executors.newSingleThreadExecutor()
        val scanner = newQrScanner()
        val analyzer = QrFrameAnalyzer(
            scanner = scanner,
            mainExecutor = mainExecutor,
            onScanned = { currentOnScanned(it) },
            onFailed = { currentOnFailed(it) },
        )
        controller.setEnabledUseCases(CameraController.IMAGE_ANALYSIS)
        controller.setImageAnalysisAnalyzer(analysisExecutor, analyzer)
        val initialization = controller.initializationFuture
        initialization.addListener(
            {
                if (!disposed) {
                    status = selectCamera(controller, initialization)
                }
            },
            mainExecutor,
        )
        onDispose {
            disposed = true
            analyzer.close()
            controller.clearImageAnalysisAnalyzer()
            runCatching { controller.enableTorch(false) }
            analysisExecutor.execute { runCatching { scanner.close() } }
            analysisExecutor.shutdown()
        }
    }

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        when (status) {
            CameraStatus.STARTING -> CircularProgressIndicator()
            CameraStatus.UNAVAILABLE -> Text(
                text = stringResource(R.string.scanner_qr_camera_unavailable),
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(24.dp),
            )
            CameraStatus.READY -> {
                var torchOn by remember { mutableStateOf(false) }
                var hasTorch by remember { mutableStateOf(false) }
                var hasCameraError by remember { mutableStateOf(false) }
                var observedCameraInfo by remember { mutableStateOf<CameraInfo?>(null) }

                CameraPreview(controller = controller, modifier = Modifier.matchParentSize())

                ScanFrame(qr = true)

                // Declared after the preview so the camera is already bound when this runs.
                DisposableEffect(controller, lifecycleOwner) {
                    var disposed = false
                    val mainExecutor = ContextCompat.getMainExecutor(context)
                    fun refreshCameraInfo() {
                        val info = controller.cameraInfo
                        if (info != null) {
                            observedCameraInfo = info
                            hasTorch = info.hasFlashUnit()
                        }
                    }
                    refreshCameraInfo()
                    controller.initializationFuture.addListener(
                        { if (!disposed) refreshCameraInfo() },
                        mainExecutor,
                    )
                    val torchObserver = Observer<Int> {
                        torchOn = it == TorchState.ON
                        refreshCameraInfo()
                    }
                    controller.torchState.observe(lifecycleOwner, torchObserver)
                    onDispose {
                        disposed = true
                        controller.torchState.removeObserver(torchObserver)
                    }
                }

                DisposableEffect(observedCameraInfo, lifecycleOwner) {
                    val cameraInfo = observedCameraInfo
                    val stateObserver = Observer<CameraState> { hasCameraError = it.error != null }
                    cameraInfo?.cameraState?.observe(lifecycleOwner, stateObserver)
                    onDispose {
                        cameraInfo?.cameraState?.removeObserver(stateObserver)
                    }
                }

                if (hasCameraError) {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(12.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.scanner_qr_camera_error),
                            modifier = Modifier.padding(12.dp),
                        )
                    }
                }

                if (hasTorch) {
                    FilledTonalIconButton(
                        onClick = { runCatching { controller.enableTorch(!torchOn) } },
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(16.dp),
                    ) {
                        Icon(
                            imageVector = if (torchOn) Icons.Filled.FlashOn else Icons.Filled.FlashOff,
                            contentDescription = stringResource(
                                if (torchOn) R.string.scanner_qr_cd_torch_off else R.string.scanner_qr_cd_torch_on,
                            ),
                        )
                    }
                }
            }
        }
    }
}

private fun selectCamera(
    controller: LifecycleCameraController,
    initialization: ListenableFuture<Void>,
): CameraStatus = try {
    initialization.get()
    val selector = listOf(CameraSelector.DEFAULT_BACK_CAMERA, CameraSelector.DEFAULT_FRONT_CAMERA)
        .firstOrNull { controller.hasCamera(it) }
    if (selector == null) {
        CameraStatus.UNAVAILABLE
    } else {
        controller.cameraSelector = selector
        CameraStatus.READY
    }
} catch (e: Exception) {
    // Camera start-up failures arrive wrapped in several unrelated exception types.
    CameraStatus.UNAVAILABLE
}

private class QrFrameAnalyzer(
    private val scanner: BarcodeScanner,
    private val mainExecutor: Executor,
    private val onScanned: (List<String>) -> Unit,
    private val onFailed: (QrDecodeFailure) -> Unit,
) : ImageAnalysis.Analyzer {

    private val closed = AtomicBoolean(false)

    fun close() {
        closed.set(true)
    }

    @androidx.annotation.OptIn(ExperimentalGetImage::class)
    override fun analyze(image: ImageProxy) {
        if (closed.get()) {
            image.close()
            return
        }
        val mediaImage = image.image
        if (mediaImage == null) {
            image.close()
            return
        }
        try {
            val input = InputImage.fromMediaImage(mediaImage, image.imageInfo.rotationDegrees)
            // The frame buffer must stay open until the scanner has finished reading it.
            scanner.process(input)
                .addOnSuccessListener(mainExecutor) { if (!closed.get()) onScanned(it.rawValues()) }
                .addOnFailureListener(mainExecutor) { if (!closed.get()) onFailed(it.toQrDecodeFailure()) }
                .addOnCompleteListener { image.close() }
        } catch (e: Exception) {
            image.close()
            if (!closed.get()) {
                mainExecutor.execute { if (!closed.get()) onFailed(e.toQrDecodeFailure()) }
            }
        }
    }
}
