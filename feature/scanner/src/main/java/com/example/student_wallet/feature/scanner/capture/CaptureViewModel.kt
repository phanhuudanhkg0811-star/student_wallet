package com.example.student_wallet.feature.scanner.capture

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.student_wallet.feature.scanner.common.image.ReceiptImageStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException

/** All intents must be sent from the main thread. */
class CaptureViewModel(
    private val imageStore: ReceiptImageStore,
    autoCaptureConfig: AutoCaptureConfig = AutoCaptureConfig(),
) : ViewModel() {

    private val decider = AutoCaptureDecider(autoCaptureConfig)

    private val _uiState = MutableStateFlow(CaptureUiState())
    val uiState: StateFlow<CaptureUiState> = _uiState.asStateFlow()

    private val _effects = Channel<CaptureEffect>(Channel.BUFFERED)
    val effects = _effects.receiveAsFlow()

    private var isShown = false
    private var pendingPath: String? = null
    private var deliveredPath: String? = null

    fun onIntent(intent: CaptureIntent) {
        when (intent) {
            CaptureIntent.ScreenPaused -> {
                isShown = false
                rearm()
            }
            CaptureIntent.ScreenShown -> onScreenShown()
            CaptureIntent.ScreenHidden -> onScreenHidden()
            is CaptureIntent.CameraInitialized -> _uiState.update {
                it.copy(
                    cameraStatus = if (intent.available) CameraStatus.READY else CameraStatus.UNAVAILABLE,
                )
            }
            is CaptureIntent.FlashUnitDetected -> _uiState.update {
                it.copy(hasFlashUnit = intent.available, torchOn = it.torchOn && intent.available)
            }
            is CaptureIntent.FrameAnalyzed -> onFrame(intent.sharpness, intent.receiptVisible)
            CaptureIntent.ShutterClicked -> requestCapture()
            is CaptureIntent.AutoCaptureToggled -> {
                _uiState.update { it.copy(autoCaptureEnabled = intent.enabled) }
                rearm()
            }
            CaptureIntent.RearmClicked -> rearm()
            CaptureIntent.FlashClicked -> _uiState.update { it.copy(flash = it.flash.next()) }
            is CaptureIntent.TorchToggled -> _uiState.update {
                it.copy(torchOn = intent.enabled && it.hasFlashUnit)
            }
            is CaptureIntent.CaptureSaved -> onCaptureSaved(intent.path)
            is CaptureIntent.CaptureFailed -> onCaptureFailed(intent.path)
            CaptureIntent.GalleryClicked -> openGallery()
            CaptureIntent.GalleryUnavailable -> {
                setPhase(CapturePhase.IDLE)
                showError("Thiết bị không mở được thư viện ảnh.")
            }
            is CaptureIntent.GalleryResult -> onGalleryResult(intent)
        }
    }

    private fun onScreenShown() {
        isShown = true
        val phase = _uiState.value.phase
        if (phase == CapturePhase.CAPTURING || phase == CapturePhase.IMPORTING) return
        setPhase(CapturePhase.IDLE)
        _uiState.update { it.copy(sharpness = null, isSharp = false, torchOn = false) }
        // Coming back from the review screen the same receipt is usually still in view, so
        // auto capture waits for the user instead of firing again straight away.
        if (deliveredPath == null) rearm() else stopAutoCapture()
    }

    private fun onScreenHidden() {
        isShown = false
        // A shot still in flight is abandoned; its file is removed when the camera reports back.
        if (_uiState.value.phase == CapturePhase.CAPTURING) {
            pendingPath = null
            setPhase(CapturePhase.IDLE)
        }
        _uiState.update {
            it.copy(
                cameraStatus = CameraStatus.STARTING,
                sharpness = null,
                isSharp = false,
                hasFlashUnit = false,
                torchOn = false,
            )
        }
    }

    private fun onFrame(sharpness: Double, receiptVisible: Boolean) {
        if (!isShown) return
        _uiState.update {
            it.copy(receiptVisible = receiptVisible, sharpness = sharpness, isSharp = sharpness >= decider.config.minSharpness)
        }
        val state = _uiState.value
        if (!state.autoCaptureEnabled || !state.canShoot) return

        val decision = decider.onFrame(if (receiptVisible) sharpness else 0.0)
        _uiState.update { it.copy(autoPhase = decision.phase, autoProgress = decision.progress) }
        if (decision.shouldCapture) requestCapture()
    }

    private fun rearm() {
        decider.rearm()
        _uiState.update { it.copy(receiptVisible = false, autoPhase = AutoCapturePhase.WARMING_UP, autoProgress = 0f) }
    }

    private fun requestCapture() {
        if (!_uiState.value.canShoot) return
        val target = try {
            imageStore.newCaptureFile()
        } catch (e: IOException) {
            stopAutoCapture()
            showError(CAPTURE_ERROR)
            return
        } catch (e: SecurityException) {
            stopAutoCapture()
            showError(CAPTURE_ERROR)
            return
        }
        pendingPath = target.absolutePath
        setPhase(CapturePhase.CAPTURING)
        _effects.trySend(CaptureEffect.TakePicture(target))
    }

    private fun onCaptureSaved(path: String) {
        if (path != pendingPath) {
            discardStale(path)
            return
        }
        pendingPath = null
        deliver(path)
    }

    private fun onCaptureFailed(path: String) {
        if (path != pendingPath) {
            discardStale(path)
            return
        }
        pendingPath = null
        delete(path)
        // Without this the next steady frames would retry at once and could fail in a loop.
        stopAutoCapture()
        setPhase(CapturePhase.IDLE)
        showError(CAPTURE_ERROR)
    }

    private fun stopAutoCapture() {
        decider.disarm()
        _uiState.update { it.copy(autoPhase = AutoCapturePhase.FIRED, autoProgress = 0f) }
    }

    private fun openGallery() {
        if (!_uiState.value.canPickFromGallery) return
        setPhase(CapturePhase.PICKING)
        _effects.trySend(CaptureEffect.OpenGallery)
    }

    private fun onGalleryResult(result: CaptureIntent.GalleryResult) {
        // IDLE is accepted because the screen may have been recreated while the picker was open.
        val phase = _uiState.value.phase
        if (phase != CapturePhase.PICKING && phase != CapturePhase.IDLE) return
        val load = result.loader
        if (load == null) {
            setPhase(CapturePhase.IDLE)
            return
        }
        setPhase(CapturePhase.IMPORTING)
        viewModelScope.launch {
            val file: File? = try {
                load(imageStore)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            if (file != null) {
                deliver(file.absolutePath)
            } else {
                setPhase(CapturePhase.IDLE)
                showError("Không đọc được ảnh đã chọn. Hãy thử ảnh khác.")
            }
        }
    }

    private fun deliver(path: String) {
        deliveredPath = path
        setPhase(CapturePhase.DELIVERED)
        _effects.trySend(CaptureEffect.Captured(path))
    }

    private fun discardStale(path: String) {
        // A repeated callback must never remove the picture that was already handed over.
        if (path != deliveredPath) delete(path)
    }

    private fun delete(path: String) {
        viewModelScope.launch { imageStore.delete(path) }
    }

    private fun setPhase(phase: CapturePhase) {
        _uiState.update { it.copy(phase = phase) }
    }

    private fun showError(message: String) {
        _effects.trySend(CaptureEffect.ShowError(message))
    }

    private companion object {
        const val CAPTURE_ERROR = "Không chụp được ảnh. Hãy thử lại."
    }
}
