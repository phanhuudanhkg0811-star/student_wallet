package com.example.student_wallet.feature.scanner.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoCaptureDeciderTest {

    private val config = AutoCaptureConfig(
        minSharpness = 100.0,
        nearBestRatio = 0.85,
        warmUpFrames = 3,
        windowSize = 8,
        stableFrames = 3,
    )
    private val decider = AutoCaptureDecider(config)

    private fun feed(vararg values: Double): List<AutoCaptureDecision> =
        values.map { decider.onFrame(it) }

    private fun feedSame(value: Double, times: Int): List<AutoCaptureDecision> =
        List(times) { decider.onFrame(value) }

    @Test
    fun doesNotFireDuringWarmUp() {
        val decisions = feedSame(500.0, config.warmUpFrames)

        assertTrue(decisions.all { it.phase == AutoCapturePhase.WARMING_UP && !it.shouldCapture })
    }

    @Test
    fun firesOnTheFirstSteadyFrameAfterWarmUp() {
        feedSame(500.0, config.warmUpFrames)

        val decision = decider.onFrame(500.0)

        assertTrue(decision.shouldCapture)
        assertEquals(AutoCapturePhase.FIRED, decision.phase)
        assertEquals(1f, decision.progress)
    }

    @Test
    fun firesOnlyOnce() {
        val decisions = feedSame(500.0, 30)

        assertEquals(1, decisions.count { it.shouldCapture })
        assertEquals(AutoCapturePhase.FIRED, decisions.last().phase)
    }

    @Test
    fun neverFiresOnBlurryFrames() {
        val decisions = feedSame(99.0, 30)

        assertFalse(decisions.any { it.shouldCapture })
        assertEquals(AutoCapturePhase.TOO_BLURRY, decisions.last().phase)
    }

    @Test
    fun needsSeveralSteadyFramesAfterBlur() {
        feedSame(20.0, 5)

        val decisions = feed(500.0, 500.0, 500.0)

        assertEquals(listOf(false, false, true), decisions.map { it.shouldCapture })
        assertEquals(AutoCapturePhase.STABILIZING, decisions.first().phase)
        assertEquals(1f / 3f, decisions.first().progress, 1e-6f)
    }

    @Test
    fun waitsWhileSharpnessKeepsRising() {
        val rising = feed(110.0, 150.0, 200.0, 270.0, 360.0, 480.0, 640.0, 850.0)
        assertFalse(rising.any { it.shouldCapture })

        val plateau = feed(870.0, 860.0)
        assertTrue(plateau.last().shouldCapture)
    }

    @Test
    fun doesNotFireOnUnstableFrames() {
        val decisions = (0 until 30).map { decider.onFrame(if (it % 2 == 0) 600.0 else 300.0) }

        assertFalse(decisions.any { it.shouldCapture })
    }

    @Test
    fun waitsUntilAMuchSharperValueLeavesTheWindow() {
        feed(1000.0)

        // The peak stays in the window of 8 for these seven frames.
        val whilePeakIsRecent = feedSame(500.0, config.windowSize - 1)
        assertFalse(whilePeakIsRecent.any { it.shouldCapture })

        assertTrue(decider.onFrame(500.0).shouldCapture)
    }

    @Test
    fun rearmAllowsAnotherShotAfterANewWarmUp() {
        feedSame(500.0, 10)
        decider.rearm()

        val decisions = feedSame(500.0, config.warmUpFrames + 1)

        assertEquals(
            listOf(false, false, false, true),
            decisions.map { it.shouldCapture },
        )
    }

    @Test
    fun disarmBlocksCaptureUntilRearmed() {
        decider.disarm()
        assertFalse(feedSame(500.0, 20).any { it.shouldCapture })

        decider.rearm()
        assertTrue(feedSame(500.0, 20).any { it.shouldCapture })
    }
}
