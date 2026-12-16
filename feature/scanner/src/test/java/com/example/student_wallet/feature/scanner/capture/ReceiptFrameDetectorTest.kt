package com.example.student_wallet.feature.scanner.capture

import java.nio.ByteBuffer
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReceiptFrameDetectorTest {
    @Test fun waitsForSteadyPaperWithTextBands() {
        val frame = ByteBuffer.wrap(ByteArray(192 * 256) { 220.toByte() })
        val detector = ReceiptFrameDetector()
        fun check() = detector.accepts(frame, 192, 256, 192, 1, 0)
        assertFalse(check())
        assertFalse(check())
        for (y in 48..203) for (x in 34..157) {
            if (y % 20 < 8 && x % 6 < 3) frame.put(y * 192 + x, 40)
        }
        assertFalse(check())
        assertTrue(check())
        assertFalse(detector.accepts(frame, 192, 256, 192, 1, 90))
    }
}
