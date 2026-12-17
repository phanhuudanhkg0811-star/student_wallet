package com.example.student_wallet.feature.scanner.capture

import android.net.Uri
import com.example.student_wallet.feature.scanner.common.image.ReceiptImageStore
import com.example.student_wallet.feature.scanner.common.image.StoredReceipt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class CaptureViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val store = CaptureFakeImageStore()
    private val effects = mutableListOf<CaptureEffect>()
    private lateinit var viewModel: CaptureViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        viewModel = CaptureViewModel(
            imageStore = store,
            autoCaptureConfig = AutoCaptureConfig(
                minSharpness = 100.0,
                warmUpFrames = 2,
                windowSize = 5,
                stableFrames = 2,
            ),
        )
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun captureTest(block: suspend TestScope.() -> Unit) = runTest(dispatcher) {
        backgroundScope.launch { viewModel.effects.collect { effects += it } }
        send(CaptureIntent.ScreenShown)
        send(CaptureIntent.CameraInitialized(available = true))
        block()
    }

    private fun TestScope.send(intent: CaptureIntent) {
        viewModel.onIntent(intent)
        runCurrent()
    }

    private fun TestScope.sendFrames(count: Int, sharpness: Double = 500.0) {
        repeat(count) { send(CaptureIntent.FrameAnalyzed(sharpness, receiptVisible = true)) }
    }

    private val state get() = viewModel.uiState.value
    private val shots get() = effects.filterIsInstance<CaptureEffect.TakePicture>()
    private val delivered get() = effects.filterIsInstance<CaptureEffect.Captured>()
    private val errors get() = effects.filterIsInstance<CaptureEffect.ShowError>()
    private val lastShotPath get() = shots.last().target.absolutePath

    @Test
    fun shutterIsIgnoredWithoutACamera() = captureTest {
        send(CaptureIntent.CameraInitialized(available = false))

        send(CaptureIntent.ShutterClicked)

        assertEquals(CameraStatus.UNAVAILABLE, state.cameraStatus)
        assertFalse(state.canShoot)
        assertTrue(shots.isEmpty())
    }

    @Test
    fun repeatedShutterTakesOnePicture() = captureTest {
        send(CaptureIntent.ShutterClicked)
        send(CaptureIntent.ShutterClicked)
        send(CaptureIntent.GalleryClicked)

        assertEquals(CapturePhase.CAPTURING, state.phase)
        assertEquals(1, shots.size)
        assertFalse(effects.contains(CaptureEffect.OpenGallery))
    }

    @Test
    fun savedPictureIsDeliveredExactlyOnceAndKept() = captureTest {
        send(CaptureIntent.ShutterClicked)
        val path = lastShotPath

        send(CaptureIntent.CaptureSaved(path))
        send(CaptureIntent.CaptureSaved(path))

        assertEquals(listOf(CaptureEffect.Captured(path)), delivered)
        assertEquals(CapturePhase.DELIVERED, state.phase)
        assertTrue(store.deleted.isEmpty())
    }

    @Test
    fun returningToTheScreenAllowsAnotherCapture() = captureTest {
        send(CaptureIntent.ShutterClicked)
        send(CaptureIntent.CaptureSaved(lastShotPath))
        send(CaptureIntent.ShutterClicked)
        assertEquals(1, shots.size)

        send(CaptureIntent.ScreenHidden)
        send(CaptureIntent.ScreenShown)
        send(CaptureIntent.CameraInitialized(available = true))
        send(CaptureIntent.ShutterClicked)

        assertEquals(2, shots.size)
        assertTrue(store.deleted.isEmpty())
    }

    @Test
    fun failedCaptureDeletesTheFileAndReportsAnError() = captureTest {
        send(CaptureIntent.ShutterClicked)
        val path = lastShotPath

        send(CaptureIntent.CaptureFailed(path))

        assertEquals(listOf(path), store.deleted)
        assertEquals(CapturePhase.IDLE, state.phase)
        assertEquals(1, errors.size)
        assertTrue(delivered.isEmpty())
    }

    @Test
    fun unavailableStorageReportsAnError() = captureTest {
        store.failNewFile = true

        send(CaptureIntent.ShutterClicked)

        assertEquals(CapturePhase.IDLE, state.phase)
        assertEquals(1, errors.size)
        assertTrue(shots.isEmpty())
    }

    @Test
    fun pictureArrivingAfterTheScreenLeftIsDiscarded() = captureTest {
        send(CaptureIntent.ShutterClicked)
        val path = lastShotPath

        send(CaptureIntent.ScreenHidden)
        send(CaptureIntent.CaptureSaved(path))

        assertEquals(listOf(path), store.deleted)
        assertTrue(delivered.isEmpty())
        assertEquals(CapturePhase.IDLE, state.phase)
    }

    @Test
    fun steadySharpFramesCaptureAutomaticallyOnce() = captureTest {
        sendFrames(10)

        assertEquals(1, shots.size)
        assertEquals(CapturePhase.CAPTURING, state.phase)
        assertTrue(state.isSharp)
    }

    @Test
    fun blurryFramesAreReportedAndNotCaptured() = captureTest {
        sendFrames(10, sharpness = 10.0)

        assertEquals(10.0, state.sharpness!!, 0.0)
        assertFalse(state.isSharp)
        assertEquals(AutoCapturePhase.TOO_BLURRY, state.autoPhase)
        assertTrue(shots.isEmpty())
    }

    @Test
    fun autoCaptureCanBeSwitchedOffAndOnAgain() = captureTest {
        send(CaptureIntent.AutoCaptureToggled(enabled = false))
        sendFrames(10)
        assertTrue(shots.isEmpty())
        assertTrue(state.isSharp)

        send(CaptureIntent.AutoCaptureToggled(enabled = true))
        sendFrames(10)
        assertEquals(1, shots.size)
    }

    @Test
    fun autoCaptureWaitsForTheUserAfterReturningFromReview() = captureTest {
        sendFrames(10)
        send(CaptureIntent.CaptureSaved(lastShotPath))
        send(CaptureIntent.ScreenHidden)
        send(CaptureIntent.ScreenShown)
        send(CaptureIntent.CameraInitialized(available = true))

        sendFrames(10)
        assertEquals(1, shots.size)
        assertEquals(AutoCapturePhase.FIRED, state.autoPhase)

        send(CaptureIntent.RearmClicked)
        sendFrames(10)
        assertEquals(2, shots.size)
    }

    @Test
    fun failureStopsAutoCaptureUntilRearmed() = captureTest {
        sendFrames(10)
        send(CaptureIntent.CaptureFailed(lastShotPath))

        sendFrames(10)
        assertEquals(1, shots.size)
        assertEquals(AutoCapturePhase.FIRED, state.autoPhase)

        send(CaptureIntent.RearmClicked)
        sendFrames(10)
        assertEquals(2, shots.size)
    }

    @Test
    fun framesAreIgnoredWhileTheScreenIsHidden() = captureTest {
        send(CaptureIntent.ScreenHidden)

        sendFrames(10)

        assertEquals(null, state.sharpness)
        assertTrue(shots.isEmpty())
    }

    @Test
    fun openGalleryPausesAutoCapture() = captureTest {
        send(CaptureIntent.GalleryClicked)
        sendFrames(10)

        assertEquals(CapturePhase.PICKING, state.phase)
        assertTrue(effects.contains(CaptureEffect.OpenGallery))
        assertTrue(shots.isEmpty())
    }

    @Test
    fun closingThePickerReturnsToIdle() = captureTest {
        send(CaptureIntent.GalleryClicked)

        send(CaptureIntent.GalleryResult(loader = null))

        assertEquals(CapturePhase.IDLE, state.phase)
        assertTrue(delivered.isEmpty())
        assertTrue(errors.isEmpty())
    }

    @Test
    fun pickedPictureIsDelivered() = captureTest {
        val picked = File("gallery.jpg")
        send(CaptureIntent.GalleryClicked)

        send(CaptureIntent.GalleryResult(loader = { picked }))

        assertEquals(listOf(CaptureEffect.Captured(picked.absolutePath)), delivered)
        assertEquals(CapturePhase.DELIVERED, state.phase)
    }

    @Test
    fun unreadablePictureReportsAnError() = captureTest {
        send(CaptureIntent.GalleryClicked)

        send(CaptureIntent.GalleryResult(loader = { null }))

        assertEquals(CapturePhase.IDLE, state.phase)
        assertEquals(1, errors.size)
        assertTrue(delivered.isEmpty())
    }

    @Test
    fun flashModeCyclesThroughAllSettings() = captureTest {
        val seen = List(3) {
            send(CaptureIntent.FlashClicked)
            state.flash
        }

        assertEquals(listOf(FlashSetting.AUTO, FlashSetting.ON, FlashSetting.OFF), seen)
    }

    @Test
    fun torchNeedsAFlashUnit() = captureTest {
        send(CaptureIntent.TorchToggled(enabled = true))
        assertFalse(state.torchOn)

        send(CaptureIntent.FlashUnitDetected(available = true))
        send(CaptureIntent.TorchToggled(enabled = true))
        assertTrue(state.torchOn)
    }
}

private class CaptureFakeImageStore : ReceiptImageStore {

    val deleted = mutableListOf<String>()
    var failNewFile = false
    private var counter = 0

    override fun newCaptureFile(): File {
        if (failNewFile) throw IOException("no space")
        return File("capture_${counter++}.jpg")
    }

    override suspend fun importFromUri(uri: Uri): File? = null

    override suspend fun saveAsReceipt(source: File): String = source.absolutePath

    override suspend fun listReceipts(): List<StoredReceipt> = emptyList()

    override suspend fun delete(path: String): Boolean {
        deleted += path
        return true
    }
}
