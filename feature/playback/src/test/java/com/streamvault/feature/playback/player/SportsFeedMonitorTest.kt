package com.streamvault.feature.playback.player

import com.streamvault.player.PlaybackState.*
import org.junit.Assert.*
import org.junit.Test

class SportsFeedMonitorTest {
    @Test fun waitsForRecoveryAndIgnoresPauses() {
        val monitor = SportsFeedMonitor()
        assertFalse(monitor.failed(0, ERROR, false, null, false))
        assertFalse(monitor.failed(2000, BUFFERING, false, null, false))
        assertFalse(monitor.failed(10_000, READY, true, null, false))
        assertFalse(monitor.failed(30_000, READY, false, null, true))
        assertFalse(monitor.failed(31_000, IDLE, false, null, false))
        assertTrue(monitor.failed(43_000, BUFFERING, false, null, false))
    }

    @Test fun sustainedErrorsEndsAndVideoStallsMoveOn() {
        for (state in listOf(ERROR, ENDED)) {
            val monitor = SportsFeedMonitor()
            assertFalse(monitor.failed(0, state, false, null, false))
            assertTrue(monitor.failed(2500, state, false, null, false))
        }
        val monitor = SportsFeedMonitor()
        assertFalse(monitor.failed(0, READY, true, null, false))
        assertTrue(monitor.failed(12_000, READY, true, null, true))
    }

    @Test fun requiresTwoSeparatedPositiveSamples() {
        val monitor = SportsFeedMonitor()
        assertFalse(monitor.failed(0, READY, true, null, false))
        assertFalse(monitor.shouldSample(2000))
        assertTrue(monitor.shouldSample(2500))
        assertFalse(monitor.failed(2500, READY, true, true, false))
        assertFalse(monitor.failed(4000, READY, true, false, false))
        assertFalse(monitor.shouldSample(5500))
        assertFalse(monitor.failed(16_000, READY, true, true, false))
        assertTrue(monitor.failed(17_500, READY, true, true, false))
    }

    @Test fun rejectsPlainDarkFramesAndUnrelatedText() {
        val pixels = IntArray(160 * 90) { 0x000d28 }
        assertFalse(NoBroadcastCard.matches(pixels))
        fun band(start: Int, width: Int, height: Int) {
            for (y in start until start + height) for (x in 10 until 10 + width step 2) pixels[y * 160 + x] = 0xffffff
        }
        band(36, 115, 7)
        band(47, 86, 7)
        assertFalse(NoBroadcastCard.matches(pixels))
        band(59, 99, 3)
        assertTrue(NoBroadcastCard.matches(pixels))
        band(7, 55, 3)
        assertFalse(NoBroadcastCard.matches(pixels))
    }
}
