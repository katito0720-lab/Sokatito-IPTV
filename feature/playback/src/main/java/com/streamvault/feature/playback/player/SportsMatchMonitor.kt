package com.streamvault.feature.playback.player

import com.streamvault.core.navigation.SportsScoreboard
import kotlin.math.abs

/** One instance per feed. Only a persistent, running scoreboard can disqualify a playing feed. */
internal class SportsMatchMonitor(private val expected: SportsScoreboard) {
    private data class Reading(val teams: Set<String>, val band: Int, val seconds: Int)
    private var previous: Reading? = null
    private var lastAt = 0L
    private var startedAt = 0L
    private var samples = 0
    private var progress = 0
    private var protectedUntil = 0L

    fun observe(now: Long, bands: List<String>): Boolean {
        val readings = bands.mapIndexedNotNull { index, text -> read(index, text.uppercase()) }
        if (readings.any { it.teams == expected.teams }) {
            // Do not abandon a confirmed game during a cutaway or a highlights package.
            protectedUntil = now + 90_000L
        }
        val reading = readings.singleOrNull()
        if (now < protectedUntil || reading == null || reading.teams.any { it in expected.teams }) {
            previous = null
            return false
        }
        val last = previous
        val elapsed = now - lastAt
        if (last != null && elapsed < 4500L) return false
        val delta = if (last == null) 0 else reading.seconds - last.seconds
        if (last == null || last.teams != reading.teams || last.band != reading.band ||
            elapsed > 15_000 || abs(delta) > elapsed / 1000 + 4 || delta * progress < 0) {
            samples = 0
            progress = 0
            startedAt = now
        } else {
            progress += delta
        }
        samples++
        previous = reading
        lastAt = now
        return samples >= 3 && now - startedAt >= 12_000 && abs(progress) >= 4
    }

    private fun read(band: Int, text: String): Reading? {
        val teams = letters.findAll(text).mapNotNull { expected.aliases[it.value] }.toSet()
        if (teams.size != 2) return null
        val timer = clock.findAll(text).singleOrNull() ?: return null
        val rest = text.removeRange(timer.range)
        if (number.findAll(rest).count() < 2) return null
        return Reading(teams, band, timer.groupValues[1].toInt() * 60 + timer.groupValues[2].toInt())
    }

    private companion object {
        val letters = Regex("[A-Z]+")
        val clock = Regex("""(?<!\d)(\d{1,3})\s*:\s*([0-5]\d)(?!\d)""")
        val number = Regex("""(?<![A-Z0-9])\d{1,3}(?![A-Z0-9])""")
    }
}
