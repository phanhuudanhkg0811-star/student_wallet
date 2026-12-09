package com.example.student_wallet.feature.scanner.capture

data class AutoCaptureConfig(
    /** Below this Laplacian variance a frame is always considered blurry. */
    val minSharpness: Double = 90.0,
    /** A frame counts as steady when it reaches this share of the best value in the window. */
    val nearBestRatio: Double = 0.85,
    /** Frames ignored for triggering while focus and exposure settle. */
    val warmUpFrames: Int = 20,
    /** Number of recent frames the best value is taken from. */
    val windowSize: Int = 30,
    /** Consecutive steady frames needed to trigger. */
    val stableFrames: Int = 6,
) {
    init {
        require(stableFrames in 1..windowSize) { "stableFrames must fit inside the window" }
    }
}

enum class AutoCapturePhase {
    WARMING_UP,
    TOO_BLURRY,
    STABILIZING,

    /** Triggered or disarmed; nothing happens until [AutoCaptureDecider.rearm]. */
    FIRED,
}

data class AutoCaptureDecision(
    val phase: AutoCapturePhase,
    /** Share of the required steady frames collected so far, from 0 to 1. */
    val progress: Float,
    /** True for exactly one frame per arming. */
    val shouldCapture: Boolean = false,
)

/** Chooses the moment to take a picture from a stream of sharpness values. Not thread safe. */
class AutoCaptureDecider(val config: AutoCaptureConfig = AutoCaptureConfig()) {

    private val window = ArrayDeque<Double>()
    private var frameCount = 0
    private var fired = false

    fun onFrame(sharpness: Double): AutoCaptureDecision {
        if (fired) return AutoCaptureDecision(AutoCapturePhase.FIRED, progress = 0f)

        window.addLast(sharpness)
        while (window.size > config.windowSize) window.removeFirst()
        if (frameCount <= config.warmUpFrames) frameCount++

        if (frameCount <= config.warmUpFrames) {
            return AutoCaptureDecision(AutoCapturePhase.WARMING_UP, progress = 0f)
        }
        if (sharpness < config.minSharpness) {
            return AutoCaptureDecision(AutoCapturePhase.TOO_BLURRY, progress = 0f)
        }

        val floor = maxOf(config.minSharpness, window.max() * config.nearBestRatio)
        var streak = 0
        while (streak < config.stableFrames &&
            streak < window.size &&
            window[window.lastIndex - streak] >= floor
        ) {
            streak++
        }
        if (streak < config.stableFrames) {
            return AutoCaptureDecision(
                phase = AutoCapturePhase.STABILIZING,
                progress = streak.toFloat() / config.stableFrames,
            )
        }
        fired = true
        return AutoCaptureDecision(AutoCapturePhase.FIRED, progress = 1f, shouldCapture = true)
    }

    /** Starts over, including the warm-up. */
    fun rearm() {
        window.clear()
        frameCount = 0
        fired = false
    }

    /** Stops triggering until [rearm]. */
    fun disarm() {
        window.clear()
        fired = true
    }
}
