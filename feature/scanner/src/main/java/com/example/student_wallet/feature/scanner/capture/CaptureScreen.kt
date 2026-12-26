package com.example.student_wallet.feature.scanner.capture

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.result.PickVisualMediaRequest
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.filled.FlashAuto
import androidx.compose.material.icons.filled.FlashlightOn
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.Icons
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.Lifecycle
import com.example.student_wallet.feature.scanner.R
import com.example.student_wallet.feature.scanner.common.camera.CameraPermissionGate
import com.example.student_wallet.feature.scanner.common.camera.CameraPreview
import com.example.student_wallet.feature.scanner.common.camera.ScanFrame
import com.example.student_wallet.feature.scanner.common.ui.ScannerScaffold
import java.io.File
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import kotlinx.coroutines.launch
import org.koin.compose.viewmodel.koinViewModel

/**
 * Takes or picks a receipt picture. [onCaptured] receives the path of a temporary file, once per
 * visit to the screen.
 */
@Composable
fun ReceiptCaptureRoute(
    onCaptured: (imagePath: String) -> Unit,
    onBack: () -> Unit,
) {
    val viewModel: CaptureViewModel = koinViewModel()
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val mainExecutor = remember(context) { ContextCompat.getMainExecutor(context) }
    val snackbarHostState = remember { SnackbarHostState() }
    val currentOnCaptured by rememberUpdatedState(onCaptured)
    val controller = remember(context) {
        LifecycleCameraController(context).apply {
            setEnabledUseCases(CameraController.IMAGE_CAPTURE or CameraController.IMAGE_ANALYSIS)
            isTapToFocusEnabled = true
        }
    }

    val galleryLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        val result = if (uri == null) {
            CaptureIntent.GalleryResult(loader = null)
        } else {
            CaptureIntent.GalleryResult(loader = { importFromUri(uri) })
        }
        viewModel.onIntent(result)
    }

    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { viewModel.onIntent(CaptureIntent.ScreenPaused) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.onIntent(CaptureIntent.ScreenShown) }
    DisposableEffect(viewModel) {
        onDispose { viewModel.onIntent(CaptureIntent.ScreenHidden) }
    }

    CameraSetupEffect(controller, mainExecutor, viewModel::onIntent)
    FlashEffects(state, controller, viewModel::onIntent)

    LaunchedEffect(viewModel, controller) {
        viewModel.effects.collect { effect ->
            when (effect) {
                is CaptureEffect.TakePicture ->
                    controller.takePictureInto(effect.target, mainExecutor, viewModel::onIntent)
                is CaptureEffect.Captured -> currentOnCaptured(effect.path)
                CaptureEffect.OpenGallery -> try {
                    galleryLauncher.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                    )
                } catch (e: ActivityNotFoundException) {
                    viewModel.onIntent(CaptureIntent.GalleryUnavailable)
                }
                // Launched separately so a visible snackbar does not delay the next effect.
                is CaptureEffect.ShowError -> launch {
                    snackbarHostState.showSnackbar(effect.message)
                }
            }
        }
    }

    ScannerScaffold(
        title = stringResource(R.string.scanner_capture_title),
        onBack = onBack,
        snackbarHostState = snackbarHostState,
    ) { padding ->
        CameraPermissionGate(
            rationale = stringResource(R.string.scanner_capture_camera_rationale),
            modifier = Modifier.padding(padding),
            fallback = {
                GalleryButton(
                    state = state,
                    onIntent = viewModel::onIntent,
                    label = stringResource(R.string.scanner_action_pick_existing_image),
                )
                if (state.phase == CapturePhase.IMPORTING) CircularProgressIndicator()
            },
        ) {
            CaptureContent(
                state = state,
                onIntent = viewModel::onIntent,
                viewfinder = { modifier -> Viewfinder(state, controller, viewModel::onIntent, modifier) },
                modifier = Modifier.padding(padding),
            )
        }
    }
}

/** Picks an existing camera and runs the sharpness analyzer on it. */
@Composable
private fun CameraSetupEffect(
    controller: LifecycleCameraController,
    mainExecutor: Executor,
    onIntent: (CaptureIntent) -> Unit,
) {
    val currentOnIntent by rememberUpdatedState(onIntent)

    DisposableEffect(controller) {
        var active = true
        val initialization = controller.initializationFuture
        initialization.addListener(
            {
                if (active) {
                    val available = try {
                        initialization.get()
                        controller.selectAvailableCamera()
                    } catch (e: Exception) {
                        // CameraX reports a broken or missing camera with various exception types.
                        false
                    }
                    currentOnIntent(CaptureIntent.CameraInitialized(available))
                }
            },
            mainExecutor,
        )

        val analysisExecutor = Executors.newSingleThreadExecutor()
        controller.setImageAnalysisAnalyzer(
            analysisExecutor,
            SharpnessAnalyzer { sharpness, receiptVisible ->
                mainExecutor.execute {
                    if (active) currentOnIntent(CaptureIntent.FrameAnalyzed(sharpness, receiptVisible))
                }
            },
        )

        onDispose {
            active = false
            controller.clearImageAnalysisAnalyzer()
            analysisExecutor.shutdown()
        }
    }
}

/** Detects the flash unit and mirrors the flash and torch settings onto the camera. */
@Composable
private fun FlashEffects(
    state: CaptureUiState,
    controller: LifecycleCameraController,
    onIntent: (CaptureIntent) -> Unit,
) {
    // Camera details are only available once it is bound, which the first frame proves.
    val isStreaming = state.sharpness != null
    LaunchedEffect(controller, isStreaming) {
        if (isStreaming) {
            val hasFlash = controller.cameraInfo?.hasFlashUnit() == true
            onIntent(CaptureIntent.FlashUnitDetected(hasFlash))
        }
    }
    LaunchedEffect(controller, state.flash, state.hasFlashUnit) {
        controller.imageCaptureFlashMode = if (state.hasFlashUnit) {
            state.flash.toImageCaptureMode()
        } else {
            ImageCapture.FLASH_MODE_OFF
        }
    }
    LaunchedEffect(controller, state.torchOn, state.hasFlashUnit) {
        if (state.hasFlashUnit) runCatching { controller.enableTorch(state.torchOn) }
    }
    DisposableEffect(controller) {
        onDispose { runCatching { controller.enableTorch(false) } }
    }
}

private fun FlashSetting.toImageCaptureMode(): Int = when (this) {
    FlashSetting.OFF -> ImageCapture.FLASH_MODE_OFF
    FlashSetting.AUTO -> ImageCapture.FLASH_MODE_AUTO
    FlashSetting.ON -> ImageCapture.FLASH_MODE_ON
}

/** Prefers the back camera. Returns false when the device offers no usable camera. */
private fun LifecycleCameraController.selectAvailableCamera(): Boolean {
    val selector = listOf(CameraSelector.DEFAULT_BACK_CAMERA, CameraSelector.DEFAULT_FRONT_CAMERA)
        .firstOrNull { hasCamera(it) }
        ?: return false
    cameraSelector = selector
    return true
}

private fun LifecycleCameraController.takePictureInto(
    target: File,
    executor: Executor,
    onIntent: (CaptureIntent) -> Unit,
) {
    val path = target.absolutePath
    try {
        takePicture(
            ImageCapture.OutputFileOptions.Builder(target).build(),
            executor,
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                    onIntent(CaptureIntent.CaptureSaved(path))
                }

                override fun onError(exception: ImageCaptureException) {
                    onIntent(CaptureIntent.CaptureFailed(path))
                }
            },
        )
    } catch (e: IllegalStateException) {
        // Thrown when the camera is not initialized yet.
        onIntent(CaptureIntent.CaptureFailed(path))
    }
}

@Composable
private fun Viewfinder(
    state: CaptureUiState,
    controller: LifecycleCameraController,
    onIntent: (CaptureIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier.background(Color.Black), contentAlignment = Alignment.Center) {
        when (state.cameraStatus) {
            CameraStatus.STARTING -> CircularProgressIndicator()
            CameraStatus.READY -> {
                CameraPreview(controller, Modifier.fillMaxSize())
                val ready = state.sharpness != null &&
                    (!state.autoCaptureEnabled || state.autoPhase != AutoCapturePhase.WARMING_UP)
                ScanFrame(qr = false, sharp = ready && state.isSharp && (!state.autoCaptureEnabled || state.receiptVisible), blurry = ready && !state.isSharp)
                if (state.hasFlashUnit) {
                    Box(Modifier.align(Alignment.TopCenter).padding(8.dp)) {
                        FlashControls(state, onIntent)
                    }
                }
            }
            CameraStatus.UNAVAILABLE -> Text(
                text = stringResource(R.string.scanner_capture_camera_unavailable),
                color = Color.White,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(24.dp),
            )
        }
        val busyLabel = when (state.phase) {
            CapturePhase.CAPTURING -> stringResource(R.string.scanner_capture_capturing)
            CapturePhase.IMPORTING -> stringResource(R.string.scanner_capture_importing)
            else -> null
        }
        if (busyLabel != null) {
            Surface(shape = MaterialTheme.shapes.medium, tonalElevation = 3.dp) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp))
                    Text(busyLabel)
                }
            }
        }
    }
}

@Composable
private fun CaptureContent(
    state: CaptureUiState,
    onIntent: (CaptureIntent) -> Unit,
    viewfinder: @Composable (Modifier) -> Unit,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        if (maxWidth > maxHeight) {
            Row(modifier = Modifier.fillMaxSize()) {
                viewfinder(Modifier.weight(1f).fillMaxHeight())
                CaptureControls(
                    state = state,
                    onIntent = onIntent,
                    modifier = Modifier
                        .width(320.dp)
                        .fillMaxHeight()
                        .verticalScroll(rememberScrollState()),
                )
            }
        } else {
            Column(modifier = Modifier.fillMaxSize()) {
                viewfinder(Modifier.weight(1f).fillMaxWidth())
                CaptureControls(
                    state = state,
                    onIntent = onIntent,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun CaptureControls(
    state: CaptureUiState,
    onIntent: (CaptureIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (state.cameraStatus == CameraStatus.READY) {
            SharpnessPanel(state = state, onIntent = onIntent)
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                IconButton(
                    onClick = { onIntent(CaptureIntent.GalleryClicked) },
                    enabled = state.canPickFromGallery,
                ) { Icon(Icons.Filled.PhotoLibrary, stringResource(R.string.scanner_capture_cd_gallery)) }
                Text(stringResource(R.string.scanner_capture_gallery_short), style = MaterialTheme.typography.labelMedium)
            }
            Box(contentAlignment = Alignment.Center) {
                FilledIconButton(
                    onClick = { onIntent(CaptureIntent.ShutterClicked) },
                    enabled = state.canShoot,
                    modifier = Modifier.size(78.dp)
                        .border(2.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape).padding(6.dp),
                ) {
                    Icon(
                        Icons.Filled.PhotoCamera,
                        stringResource(R.string.scanner_capture_cd_shutter),
                        modifier = Modifier.size(30.dp),
                    )
                }
                if (state.autoCaptureEnabled && state.canShoot) {
                    CircularProgressIndicator(
                        progress = { state.autoProgress },
                        modifier = Modifier.size(78.dp),
                        strokeWidth = 4.dp,
                    )
                }
            }
            val autoCaptureDesc = stringResource(R.string.scanner_capture_cd_auto_capture)
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Switch(
                    checked = state.autoCaptureEnabled,
                    enabled = state.canShoot,
                    modifier = Modifier.semantics { contentDescription = autoCaptureDesc },
                    onCheckedChange = { onIntent(CaptureIntent.AutoCaptureToggled(it)) },
                )
                Text(stringResource(R.string.scanner_capture_auto_short), style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

@Composable
private fun SharpnessPanel(
    state: CaptureUiState,
    onIntent: (CaptureIntent) -> Unit,
) {
    val sharpness = state.sharpness
    val isPaused = state.autoCaptureEnabled &&
        state.autoPhase == AutoCapturePhase.FIRED &&
        state.phase == CapturePhase.IDLE
    val message = when {
        sharpness == null -> stringResource(R.string.scanner_capture_guide_frame)
        !state.autoCaptureEnabled -> if (state.isSharp) {
            stringResource(R.string.scanner_capture_guide_sharp)
        } else {
            stringResource(R.string.scanner_capture_guide_tap_focus)
        }
        isPaused -> stringResource(R.string.scanner_capture_guide_paused)
        !state.receiptVisible && state.isSharp -> stringResource(R.string.scanner_capture_guide_show_text)
        else -> when (state.autoPhase) {
            AutoCapturePhase.WARMING_UP -> stringResource(R.string.scanner_capture_guide_frame)
            AutoCapturePhase.TOO_BLURRY -> stringResource(R.string.scanner_capture_guide_blurry)
            AutoCapturePhase.STABILIZING -> stringResource(R.string.scanner_capture_guide_stabilizing)
            AutoCapturePhase.FIRED -> stringResource(R.string.scanner_capture_guide_ready)
        }
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.titleSmall,
            color = if (state.isSharp) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        if (isPaused) {
            TextButton(onClick = { onIntent(CaptureIntent.RearmClicked) }) {
                Text(stringResource(R.string.scanner_capture_rearm_auto))
            }
        }
    }
}

@Composable
private fun FlashControls(
    state: CaptureUiState,
    onIntent: (CaptureIntent) -> Unit,
) {
    val (label, icon) = when (state.flash) {
        FlashSetting.OFF -> stringResource(R.string.scanner_capture_flash_off) to Icons.Filled.FlashOff
        FlashSetting.AUTO -> stringResource(R.string.scanner_capture_flash_auto) to Icons.Filled.FlashAuto
        FlashSetting.ON -> stringResource(R.string.scanner_capture_flash_on) to Icons.Filled.FlashOn
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        AssistChip(
            modifier = Modifier.background(MaterialTheme.colorScheme.surface, MaterialTheme.shapes.small),
            onClick = { onIntent(CaptureIntent.FlashClicked) },
            label = { Text(label) },
            leadingIcon = { Icon(icon, contentDescription = null) },
        )
        FilterChip(
            modifier = Modifier.background(MaterialTheme.colorScheme.surface, MaterialTheme.shapes.small),
            selected = state.torchOn,
            onClick = { onIntent(CaptureIntent.TorchToggled(!state.torchOn)) },
            label = { Text(stringResource(R.string.scanner_capture_torch)) },
            leadingIcon = { Icon(Icons.Filled.FlashlightOn, contentDescription = null) },
        )
    }
}

@Composable
private fun GalleryButton(
    state: CaptureUiState,
    onIntent: (CaptureIntent) -> Unit,
    modifier: Modifier = Modifier,
    label: String = stringResource(R.string.scanner_action_pick_image),
) {
    OutlinedButton(
        onClick = { onIntent(CaptureIntent.GalleryClicked) },
        enabled = state.canPickFromGallery,
        modifier = modifier,
    ) {
        Icon(Icons.Filled.PhotoLibrary, contentDescription = null)
        Spacer(Modifier.width(8.dp))
        Text(label)
    }
}
