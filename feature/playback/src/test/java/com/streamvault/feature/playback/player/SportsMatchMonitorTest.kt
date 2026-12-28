package com.streamvault.feature.playback.player

import com.streamvault.core.navigation.SportsScoreboard
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SportsMatchMonitorTest {
    private val monitor = SportsMatchMonitor(SportsScoreboard(
        setOf("LAL", "MEM"),
        listOf("LAL", "MEM", "PHI", "LAC", "SAC", "UTA").associateWith { it } + ("UTAH" to "UTA")
    ))

    private fun sample(t: Long, text: String) = monitor.observe(t, listOf("", text))

    @Test fun onlyRepeatedDifferentTeamsWithRunningClockTriggerRecovery() {
        assertFalse(sample(0, "PHI 77 3RD 4:31 71 LAC"))
        assertFalse(sample(6000, "PHI 77 3RD 4:25 71 LAC"))
        assertTrue(sample(12000, "PHI 77 3RD 4:19 73 LAC"))
    }

    @Test fun alternatingClockMisreadsDoNotCountAsProgress() {
        for (i in 0..8) {
            assertFalse(sample(i * 6000L, "PHI 77 LAC 66 4:${31 + i % 2 * 6}"))
        }
    }

    @Test fun runningFootballClockAlsoWorksInTopBand() {
        val football = SportsMatchMonitor(SportsScoreboard(setOf("ARS", "CHE"),
            listOf("ARS", "CHE", "MCI", "LIV").associateWith { it }))
        assertFalse(football.observe(0, listOf("MCI 2 - 1 LIV 59:58", "")))
        assertFalse(football.observe(6000, listOf("MCI 2 - 1 LIV 60:04", "")))
        assertTrue(football.observe(12000, listOf("MCI 2 - 1 LIV 60:10", "")))
    }

    @Test fun staticOrPartialGraphicsAndSharedTeamsAreInconclusive() {
        for (i in 0..5) {
            val clock = "10:${55-i*6}"
            assertFalse(sample(i*6000L, "PHI 77 LAC 66 2:23"))
            assertFalse(sample(i*6000L, "PHI 77 LAL 66 $clock"))
            assertFalse(sample(i*6000L, "PHI LAC $clock"))
            assertFalse(sample(i*6000L, "PHI 77 BOS 66 $clock"))
            assertFalse(sample(i*6000L, "PHI 77 LAC 66 $clock SAC 5 UTA 6"))
        }
    }

    @Test fun competingBoardsAndBreaksResetEvidence() {
        assertFalse(sample(0, "PHI 77 LAC 66 4:31"))
        assertFalse(sample(6000, "PHI 77 LAC 66 4:25"))
        assertFalse(monitor.observe(12000, listOf("SAC 10 UTAH 9 5:00", "PHI 77 LAC 66 4:19")))
        assertFalse(sample(18000, "PHI 77 LAC 66 4:13"))
        assertFalse(sample(24000, "PHI 77 LAC 66 4:07"))
        assertFalse(sample(30000, ""))
        assertFalse(sample(36000, "PHI 77 LAC 66 3:55"))
    }

    @Test fun confirmedMatchSurvivesCutawaysInEitherOrder() {
        assertFalse(sample(0, "MEM 71 LAL 92 3:10"))
        assertFalse(sample(6000, "PHI 77 LAC 66 4:31"))
        assertFalse(sample(12000, "PHI 77 LAC 66 4:25"))
        assertFalse(sample(18000, "PHI 77 LAC 66 4:19"))
    }
}
