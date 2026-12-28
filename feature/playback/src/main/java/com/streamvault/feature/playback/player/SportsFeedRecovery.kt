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
import com.streamvault.domain.model.ContentType
import com.streamvault.feature.playback.R
import com.streamvault.player.PlaybackState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/** Bound to the player composition. Never opens a second stream to probe a channel. */
internal suspend fun PlayerViewModel.monitorSportsFeeds(
    session: SportsFeedSession,
    lifecycle: Lifecycle,
    renderView: () -> View?,
) = coroutineScope {
    val reader = session.plan.scoreboard?.let { SportsScoreReader(this, it) }
    try {
        recoverSportsFeeds(session, lifecycle, renderView, reader)
    } finally {
        reader?.close()
    }
}

private suspend fun PlayerViewModel.recoverSportsFeeds(
    session: SportsFeedSession,
    lifecycle: Lifecycle,
    renderView: () -> View?,
    reader: SportsScoreReader?,
) {
    val plan = session.plan
    var expectedId = plan.firstId
    var remaining = plan.backups.iterator()
    var exhausted = false
    var manualOverride = false
    val triedUrls = mutableSetOf(currentStreamUrl)
    fun onMatch() = currentContentType == ContentType.LIVE && currentContentId == expectedId &&
        currentProviderId == plan.providerId && currentCombinedProfileId == plan.profileId && !isCatchUpPlayback.value
    fun active() = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) && playerEngine.playbackQualityGate.value == null
    var monitor = SportsFeedMonitor()
    while (onMatch()) {
        session.activeId = expectedId
        val requested = withTimeoutOrNull(500) { session.requests.receive() }
        if (!onMatch()) return
        if (!active()) {
            monitor = SportsFeedMonitor()
            reader?.reset()
            continue
        }
        val manual = requested != null
        if (requested == expectedId || (!manual && exhausted)) continue
        val engine = playerEngine
        val version = prepareRequestVersion
        val now = SystemClock.elapsedRealtime()
        val state = engine.playbackState.value
        val playing = engine.isPlaying.value
        val canVerify = !manual && !manualOverride && state == PlaybackState.READY && playing &&
            !engine.timeshiftState.value.canSeekToLive
        if (!canVerify) reader?.reset()
        val wrongGame = canVerify && reader?.poll(now, version, renderView) == true
        val slate = if (!manual && state == PlaybackState.READY && playing && monitor.shouldSample(now)) {
            renderView()?.let { withTimeoutOrNull(900) { it.hasNoBroadcastCard() } } ?: false
        } else null
        if (!onMatch() || !active() || version != prepareRequestVersion || engine != playerEngine) continue
        if (!manual && (state != engine.playbackState.value || playing != engine.isPlaying.value ||
            (!wrongGame && !monitor.failed(now, state, playing, slate, engine.playerStats.value.lastVideoFrameAgoMs >= 12_000)))) continue

        if (!onMatch() || !active()) return
        if (slate == true) android.util.Log.d("SportsRecovery", "Confirmed no-broadcast screen")
        if (wrongGame) android.util.Log.d("SportsRecovery", "Confirmed different matchup")
        var switched = false
        val candidates = if (manual) session.feeds.filter { it.id == requested }.iterator() else remaining
        while (candidates.hasNext()) {
            val feed = candidates.next()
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
            if (!manual && state == PlaybackState.READY && !engine.isPlaying.value) break
            if (channel.isAdult || channel.isUserProtected || channel.streamUrl.isBlank() ||
                channel.streamUrl == currentStreamUrl || feed.untilMillis <= System.currentTimeMillis()) continue
            if (manual) {
                // Manual retries may revisit a feed. Never loop during unattended failover.
                remaining = session.afterSelection(feed.id, expectedId).iterator()
                triedUrls.clear()
                triedUrls.add(channel.streamUrl)
            } else {
                if (state != PlaybackState.READY && engine.playbackState.value == PlaybackState.READY) break
                if (!triedUrls.add(channel.streamUrl)) continue
                SportsFeedCooldown.failed(plan.eventId, plan.providerId, plan.profileId, expectedId, System.currentTimeMillis())
            }
            // An explicit in-player choice can override an incorrect scoreboard reading.
            manualOverride = manual
            reader?.reset()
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
            exhausted = false
            session.activeId = expectedId
            showPlayerNotice(appContext.getString(R.string.player_sports_switch, channel.name))
            android.util.Log.d("SportsRecovery", "Trying next matched feed")
            monitor = SportsFeedMonitor()
            switched = true
            break
        }
        if (!switched) {
            if (!onMatch() || !active() || version != prepareRequestVersion) return
            if (manual) {
                showPlayerNotice(appContext.getString(R.string.player_error_source))
                continue
            }
            if (state == PlaybackState.READY && !engine.isPlaying.value) continue
            if (state != PlaybackState.READY && engine.playbackState.value == PlaybackState.READY) continue
            SportsFeedCooldown.failed(plan.eventId, plan.providerId, plan.profileId, expectedId, System.currentTimeMillis())
            showPlayerNotice(appContext.getString(R.string.player_sports_exhausted), durationMs = 7000L)
            android.util.Log.d("SportsRecovery", "No matched feeds remaining")
            exhausted = true
        }
    }
}

internal fun View.videoOutput(): View? {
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
    val bitmap = output.copySportsFrame(w, h) ?: return false
    val pixels = IntArray(w * h)
    bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
    bitmap.recycle()
    return NoBroadcastCard.matches(pixels)
}

internal suspend fun View.copySportsFrame(w: Int, h: Int): Bitmap? {
    val output = this
    return try {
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
    }
}
