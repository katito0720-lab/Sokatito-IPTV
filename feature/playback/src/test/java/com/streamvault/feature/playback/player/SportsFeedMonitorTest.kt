package com.streamvault.feature.playback.player

import com.streamvault.player.PlaybackState.*
import org.junit.Assert.*
import org.junit.Test

class SportsFeedMonitorTest {
    @Test fun studioShowEndedRequiresFullCaptionAndLogoAgainstBlack() {
        val pixels = IntArray(160 * 90)
        fun block(xs: IntRange, ys: IntRange, color: Int) {
            for (y in ys) for (x in xs) pixels[y * 160 + x] = color
        }
        block(74..78, 20..50, 0x154284)
        block(79..82, 20..50, 0xfafafa)
        block(83..85, 20..50, 0xc8102e)
        assertFalse(NoBroadcastCard.matches(pixels))
        for (xs in listOf(35..59, 63..82, 86..99, 103..124)) {
            for (x in xs step 2) block(x..x, 62..71, 0xffffff)
        }
        assertTrue(NoBroadcastCard.matches(pixels))
        block(60..62, 62..71, 0xffffff)
        assertFalse(NoBroadcastCard.matches(pixels))
        block(60..62, 62..71, 0)
        block(0..60, 0..45, 0x375d89)
        assertFalse(NoBroadcastCard.matches(pixels))
        block(0..60, 0..45, 0)
        block(83..85, 20..50, 0)
        assertFalse(NoBroadcastCard.matches(pixels))
    }

    @Test fun leaguePassTimeoutNeedsMessageAndMarkButAllowsChangingPortrait() {
        val pixels = IntArray(160 * 90) { if (it % 160 < 82) 0x5887b0 else 0x202024 }
        fun band(x: Int, y: Int, width: Int, height: Int, ink: Int) {
            for (r in y until y + height) for (c in x until x + width step 2) pixels[r * 160 + c] = ink
        }
        band(88, 20, 58, 5, 0xeeeeee)
        band(88, 29, 61, 5, 0xeeeeee)
        assertFalse(NoBroadcastCard.matches(pixels))
        band(88, 64, 17, 14, 0xeeeeee)
        assertFalse(NoBroadcastCard.matches(pixels))
        band(88, 40, 44, 2, 0x606060)
        assertTrue(NoBroadcastCard.matches(pixels))
        band(0, 0, 81, 90, 0xffffff)
        assertTrue(NoBroadcastCard.matches(pixels))
        band(122, 64, 30, 7, 0xffffff)
        assertFalse(NoBroadcastCard.matches(pixels))
    }

    @Test fun newFeedRequiresItsOwnTwoChecksEvenAfterStartupAnimation() {
        repeat(2) {
            val monitor = SportsFeedMonitor()
            assertFalse(monitor.failed(0, READY, true, null, false))
            assertFalse(monitor.failed(2500, READY, true, false, false))
            assertTrue(monitor.shouldSample(5500))
            assertFalse(monitor.failed(5500, READY, true, true, false))
            assertFalse(monitor.shouldSample(6500))
            assertTrue(monitor.failed(7000, READY, true, true, false))
        }
    }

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
