package com.example.student_wallet.feature.scanner.capture

import com.example.student_wallet.feature.scanner.common.image.ReceiptImageStore
import java.io.File

enum class CameraStatus { STARTING, READY, UNAVAILABLE }

enum class CapturePhase {
    IDLE,
    CAPTURING,
    PICKING,
    IMPORTING,

    /** A picture has been handed over; nothing else may be captured until the screen is shown again. */
    DELIVERED,
}

enum class FlashSetting {
    OFF,
    AUTO,
    ON;

    fun next(): FlashSetting = entries[(ordinal + 1) % entries.size]
}

data class CaptureUiState(
    val cameraStatus: CameraStatus = CameraStatus.STARTING,
    val phase: CapturePhase = CapturePhase.IDLE,
    val autoCaptureEnabled: Boolean = true,
    /** Latest measured value, null until the first frame arrives. */
    val sharpness: Double? = null,
    val receiptVisible: Boolean = false,
    val isSharp: Boolean = false,
    val autoPhase: AutoCapturePhase = AutoCapturePhase.WARMING_UP,
    val autoProgress: Float = 0f,
    val hasFlashUnit: Boolean = false,
    val flash: FlashSetting = FlashSetting.OFF,
    val torchOn: Boolean = false,
) {
    val canShoot: Boolean get() = cameraStatus == CameraStatus.READY && phase == CapturePhase.IDLE
    val canPickFromGallery: Boolean get() = phase == CapturePhase.IDLE
}

sealed interface CaptureIntent {
    data object ScreenShown : CaptureIntent
    data object ScreenHidden : CaptureIntent
    data class CameraInitialized(val available: Boolean) : CaptureIntent
    data class FlashUnitDetected(val available: Boolean) : CaptureIntent
    data object ScreenPaused : CaptureIntent
    data class FrameAnalyzed(val sharpness: Double, val receiptVisible: Boolean) : CaptureIntent
    data object ShutterClicked : CaptureIntent
    data class AutoCaptureToggled(val enabled: Boolean) : CaptureIntent
    data object RearmClicked : CaptureIntent
    data object FlashClicked : CaptureIntent
    data class TorchToggled(val enabled: Boolean) : CaptureIntent
    data class CaptureSaved(val path: String) : CaptureIntent
    data class CaptureFailed(val path: String) : CaptureIntent
    data object GalleryClicked : CaptureIntent
    data object GalleryUnavailable : CaptureIntent

    /** [loader] is null when the picker was closed without choosing a picture. */
    class GalleryResult(val loader: (suspend ReceiptImageStore.() -> File?)?) : CaptureIntent
}

sealed interface CaptureEffect {
    data class TakePicture(val target: File) : CaptureEffect
    data class Captured(val path: String) : CaptureEffect
    data object OpenGallery : CaptureEffect
    data class ShowError(val message: String) : CaptureEffect
}
