package app.wakeupjh

import org.junit.Assert.*
import org.junit.Test

class MotionDetectorTest {
    @Test fun firstFrameIsWarmup() { assertNull(MotionDetector().score(byteArrayOf(0, 0))) }
    @Test fun identicalFramesAreStill() {
        val d = MotionDetector(); d.score(ByteArray(768) { 100 }); assertEquals(0.0, d.score(ByteArray(768) { 100 })!!, 0.0)
    }
    @Test fun unsignedLumaIsComparedCorrectly() {
        val d = MotionDetector(); d.score(byteArrayOf(250.toByte(), 0)); assertEquals(0.5, d.score(byteArrayOf(5, 0))!!, 0.0)
    }
    @Test fun noiseBelowPixelThresholdIsIgnored() {
        val d = MotionDetector(); d.score(byteArrayOf(50, 50)); assertEquals(0.0, d.score(byteArrayOf(69, 31))!!, 0.0)
    }
    @Test fun exactThresholdCountsAndScoreIsFraction() {
        val d = MotionDetector(); d.score(byteArrayOf(50, 50, 50, 50)); assertEquals(0.5, d.score(byteArrayOf(70, 30, 50, 50))!!, 0.0)
    }
    @Test fun inputIsCopied() {
        val d = MotionDetector(); val frame = byteArrayOf(0, 0); d.score(frame); frame.fill(100); assertEquals(1.0, d.score(frame)!!, 0.0)
    }
    @Test fun resolutionChangeWarmsUpAgain() { val d = MotionDetector(); d.score(ByteArray(1)); assertNull(d.score(ByteArray(2))) }
    @Test(expected = IllegalArgumentException::class) fun emptyFramesRejected() { MotionDetector().score(byteArrayOf()) }
}
