package com.streamvault.feature.playback.player

import android.graphics.Bitmap
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.PixelCopy
import android.view.SurfaceView
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import androidx.lifecycle.Lifecycle
import com.streamvault.core.navigation.SportsFeedCooldown
import com.streamvault.core.navigation.SportsPlaybackPlan
import com.streamvault.domain.model.ContentType
import com.streamvault.feature.playback.R
import com.streamvault.player.PlaybackState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/** Bound to the player composition. Never opens a second stream to probe a channel. */
internal suspend fun PlayerViewModel.monitorSportsFeeds(
    plan: SportsPlaybackPlan,
    lifecycle: Lifecycle,
    renderView: () -> View?,
) {
    var expectedId = plan.firstId
    val remaining = plan.backups.iterator()
    val triedUrls = mutableSetOf(currentStreamUrl)
    fun onMatch() = currentContentType == ContentType.LIVE && currentContentId == expectedId &&
        currentProviderId == plan.providerId && currentCombinedProfileId == plan.profileId && !isCatchUpPlayback.value
    fun active() = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) && playerEngine.playbackQualityGate.value == null
    var monitor = SportsFeedMonitor()
    while (onMatch()) {
        delay(500)
        if (!onMatch()) return
        if (!active()) {
            monitor = SportsFeedMonitor()
            continue
        }
        val engine = playerEngine
        val version = prepareRequestVersion
        val now = SystemClock.elapsedRealtime()
        val state = engine.playbackState.value
        val playing = engine.isPlaying.value
        val slate = if (state == PlaybackState.READY && playing && monitor.shouldSample(now)) {
            renderView()?.let { withTimeoutOrNull(900) { it.hasNoBroadcastCard() } } ?: false
        } else null
        if (!onMatch() || !active() || version != prepareRequestVersion || engine != playerEngine ||
            state != engine.playbackState.value || playing != engine.isPlaying.value) continue
        if (!monitor.failed(now, state, playing, slate, engine.playerStats.value.lastVideoFrameAgoMs >= 12_000)) continue

        if (!onMatch() || !active()) return
        var switched = false
        while (remaining.hasNext()) {
            val feed = remaining.next()
            if (feed.untilMillis <= System.currentTimeMillis()) continue
            val channel = try {
                withTimeoutOrNull(3000) {
                    val candidate = playerChannelCoordinator.getChannelsByIds(listOf(feed.id)).first()
                        .firstOrNull { it.id == feed.id && it.providerId == plan.providerId && it.name == feed.name }
                        ?: return@withTimeoutOrNull null
                    val hidden = playerPreferencesCoordinator.getHiddenChannelIds(plan.providerId).first()
                    val groups = playerPreferencesCoordinator.getHiddenCategoryIds(plan.providerId, ContentType.LIVE).first()
                    candidate.takeUnless { it.id in hidden || it.categoryId in groups }
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                null
            } ?: continue
            if (!onMatch() || !active() || version != prepareRequestVersion) return
            if (state == PlaybackState.READY && !engine.isPlaying.value) return
            if (channel.isAdult || channel.isUserProtected || channel.streamUrl.isBlank() ||
                !triedUrls.add(channel.streamUrl) || feed.untilMillis <= System.currentTimeMillis()) continue
            if (state != PlaybackState.READY && engine.playbackState.value == PlaybackState.READY) break
            SportsFeedCooldown.failed(plan.eventId, plan.providerId, plan.profileId, expectedId, System.currentTimeMillis())
            engine.stopLiveTimeshift()
            engine.stop()
            currentChannelFlow.value = channel.sanitizedForPlayer()
            currentChannelIndex = channelList.indexOfFirst { it.id == channel.id }
            displayChannelNumberFlow.value = resolveChannelNumber(channel, currentChannelIndex)
            previousChannelIndex = -1
            expectedId = channel.id
            prepare(streamUrl = channel.streamUrl, epgChannelId = channel.epgChannelId,
                internalChannelId = channel.id, categoryId = channel.categoryId ?: -1,
                providerId = channel.providerId, combinedProfileId = plan.profileId,
                combinedSourceFilterProviderId = plan.profileId?.let { channel.providerId },
                title = channel.name, contentType = "LIVE")
            showPlayerNotice(appContext.getString(R.string.player_sports_switch, channel.name))
            monitor = SportsFeedMonitor()
            switched = true
            break
        }
        if (!switched) {
            if (!onMatch() || !active() || version != prepareRequestVersion) return
            if (state != PlaybackState.READY && engine.playbackState.value == PlaybackState.READY) continue
            SportsFeedCooldown.failed(plan.eventId, plan.providerId, plan.profileId, expectedId, System.currentTimeMillis())
            showPlayerNotice(appContext.getString(R.string.player_sports_exhausted), durationMs = 7000L)
            return
        }
    }
}

private fun View.videoOutput(): View? {
    if (this is TextureView || this is SurfaceView) return this
    if (this is ViewGroup) for (index in 0 until childCount) {
        getChildAt(index).videoOutput()?.let { return it }
    }
    return null
}

// Sample only the app's video surface in memory. Never persist frames or request screen access.
private suspend fun View.hasNoBroadcastCard(): Boolean {
    val output = videoOutput()?.takeIf { it.isAttachedToWindow } ?: return false
    val w = NoBroadcastCard.WIDTH
    val h = NoBroadcastCard.HEIGHT
    val bitmap = try {
        when {
            output is TextureView && output.isAvailable -> output.getBitmap(w, h)
            output is SurfaceView && Build.VERSION.SDK_INT >= 24 && output.holder.surface.isValid ->
                suspendCancellableCoroutine<Bitmap?> { result ->
                    val target = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    PixelCopy.request(output, target, { code ->
                        if (code == PixelCopy.SUCCESS && result.isActive) result.resume(target)
                        else {
                            target.recycle()
                            if (result.isActive) result.resume(null)
                        }
                    }, Handler(Looper.getMainLooper()))
                }
            else -> null
        }
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (_: RuntimeException) {
        null
    } ?: return false
    val pixels = IntArray(w * h)
    bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
    bitmap.recycle()
    return NoBroadcastCard.matches(pixels)
}
