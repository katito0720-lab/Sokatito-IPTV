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
            nextSample = now + if (slate) 1500 else 12_000
            firstSlate = if (slate) firstSlate ?: now else null
            return slate && now - (firstSlate ?: now) >= 1500
        }
        return false
    }
}

/** Recognise the provider's blue "no broadcast airing" card only. A static image,
 * scoreboard, dark frame or unavailable frame is not evidence of a dead channel. */
internal object NoBroadcastCard {
    const val WIDTH = 160
    const val HEIGHT = 90

    fun matches(pixels: IntArray): Boolean {
        if (pixels.size != WIDTH * HEIGHT) return false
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
