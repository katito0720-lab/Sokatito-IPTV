package com.streamvault.feature.playback.player

import com.streamvault.player.PlaybackState

/** One monitor per feed. Ignore brief network retries, channel start-up and pauses. */
internal class SportsFeedMonitor {
    private var waitingSince: Long? = null
    private var errorSince: Long? = null
    private var firstSlate: Long? = null
    private var nextSample = 0L
    private var playingSince: Long? = null

    fun shouldSample(now: Long) = playingSince?.let { now - it >= 2500 && now >= nextSample } == true

    fun failed(now: Long, state: PlaybackState, playing: Boolean, slate: Boolean?, stalled: Boolean): Boolean {
        if (state != PlaybackState.READY) {
            playingSince = null
            firstSlate = null
            waitingSince = waitingSince ?: now
            errorSince = if (state == PlaybackState.ERROR || state == PlaybackState.ENDED) errorSince ?: now else null
            return now - (waitingSince ?: now) >= 12_000 || now - (errorSince ?: now) >= 2_500
        }
        waitingSince = null
        errorSince = null
        if (!playing) {
            playingSince = null
            firstSlate = null
            return false
        }
        playingSince = playingSince ?: now
        if (stalled && now - (playingSince ?: now) >= 12_000) return true
        if (slate != null) {
            // The first decoded frame can still be a startup animation.
            nextSample = now + when {
                slate -> 1_500
                now - (playingSince ?: now) < 12_000 -> 3_000
                else -> 12_000
            }
            firstSlate = if (slate) firstSlate ?: now else null
            return slate && now - (firstSlate ?: now) >= 1500
        }
        return false
    }
}

/** Recognise specific provider intermissions only. A static image,
 * scoreboard, dark frame or unavailable frame is not evidence of a dead channel. */
internal object NoBroadcastCard {
    const val WIDTH = 160
    const val HEIGHT = 90

    fun matches(pixels: IntArray): Boolean {
        if (pixels.size != WIDTH * HEIGHT) return false
        return leaguePassTimeout(pixels) || blueNoBroadcast(pixels) || studioShowEnded(pixels)
    }

    // NBA "STUDIO SHOW HAS ENDED". A logo alone is common during breaks.
    // Require the tall centre mark, four separate words and a near-black background.
    private fun studioShowEnded(pixels: IntArray): Boolean {
        var black = 0
        var blue = 0
        var red = 0
        var white = 0
        var studio = 0
        var show = 0
        var has = 0
        var ended = 0
        var stray = 0
        for (i in pixels.indices) {
            val pixel = pixels[i]
            val r = pixel shr 16 and 255
            val g = pixel shr 8 and 255
            val b = pixel and 255
            if (r < 38 && g < 38 && b < 45) {
                black++
                continue
            }
            val x = i % WIDTH
            val y = i / WIDTH
            val bright = r >= 110 && g >= 110 && b >= 110
            if (x in 72..87 && y in 17..52) {
                when {
                    bright -> white++
                    x < 81 && r < 75 && b > 90 && b > g + 30 -> blue++
                    x >= 79 && r > 145 && g < 95 && b < 115 -> red++
                }
            } else if (bright) {
                when {
                    y !in 61..72 -> stray++
                    x in 34..59 -> studio++
                    x in 63..82 -> show++
                    x in 86..99 -> has++
                    x in 103..125 -> ended++
                    else -> stray++
                }
                if (stray > 20) return false
            }
        }
        return black >= 11_900 && blue >= 65 && red >= 35 && white in 95..310 &&
            studio in 85..210 && show in 66..170 && has in 44..120 && ended in 80..195
    }

    // League Pass "Consider this a timeout for TV" / "No live games are on at this time".
    // Ignore the rotating player portrait on the left. On the right require both title lines,
    // the smaller message, the isolated League Pass mark and the dark space between them.
    // Coordinates refer to the video itself, downsampled to 160x90, without player controls.
    private fun leaguePassTimeout(pixels: IntArray): Boolean {
        var first = 0
        var second = 0
        var message = 0
        var logo = 0
        var stray = 0
        var darkNeutral = 0
        for (y in 14..84) for (x in 83 until WIDTH) {
            val pixel = pixels[y * WIDTH + x]
            val r = pixel shr 16 and 255
            val g = pixel shr 8 and 255
            val b = pixel and 255
            val light = (r + g + b) / 3
            if (light < 88 && maxOf(r, g, b) - minOf(r, g, b) < 26) darkNeutral++
            if (light < 108) {
                if (y in 38..42 && x in 87..138 && light >= 71) message++
                continue
            }
            when {
                x in 86..148 && y in 19..26 -> first++
                x in 86..151 && y in 28..35 -> second++
                x in 87..138 && y in 38..42 -> message++
                x in 86..106 && y in 63..79 -> logo++
                x in 86..120 && y in 53..60 -> Unit // schedule link
                else -> stray++
            }
        }
        return darkNeutral >= 4400 && first in 86..245 && second in 86..245 &&
            message in 6..115 && logo in 85..262 && stray < 36
    }

    private fun blueNoBroadcast(pixels: IntArray): Boolean {
        var darkBlue = 0
        var first = 0
        var second = 0
        var subheading = 0
        var stray = 0
        for (i in pixels.indices) {
            val pixel = pixels[i]
            val r = pixel shr 16 and 255
            val g = pixel shr 8 and 255
            val b = pixel and 255
            val x = i % WIDTH
            val y = i / WIDTH
            if (r < 35 && g < 80 && b < 125 && b > g + 3 && g >= r) darkBlue++
            if (y in 58..63 && x in 7..121 && r >= 75 && g >= 75 && b >= 75) {
                subheading++
                continue
            }
            if (r < 115 || g < 115 || b < 115) continue
            when {
                y in 35..43 && x in 7..137 -> first++
                y in 46..54 && x in 7..101 -> second++
                else -> stray++
            }
        }
        return darkBlue > 11_700 && first in 240..720 && second in 160..520 &&
            first > second && subheading in 12..340 && stray < 45
    }
}
