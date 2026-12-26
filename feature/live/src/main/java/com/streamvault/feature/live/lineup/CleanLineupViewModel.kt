package com.streamvault.feature.live.lineup

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.streamvault.domain.model.ActiveLiveSource
import com.streamvault.domain.model.Channel
import com.streamvault.domain.model.GuideSourcePolicy
import com.streamvault.domain.model.Program
import com.streamvault.domain.model.ProviderType
import com.streamvault.domain.repository.ChannelRepository
import com.streamvault.domain.repository.CombinedM3uRepository
import com.streamvault.domain.repository.EpgRepository
import com.streamvault.domain.repository.LiveStreamProgramRequest
import com.streamvault.domain.repository.ProviderRepository
import com.streamvault.domain.util.CleanTvLineup
import com.streamvault.domain.util.CleanTvSection
import com.streamvault.feature.live.presentation.components.LiveChannelProgressTicker
import com.streamvault.feature.live.presentation.model.GuideCachePolicy
import com.streamvault.feature.live.presentation.model.guideLookupKey
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Instant
import java.time.ZoneId
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update

internal data class CleanLineupUiState(
    val sections: Map<CleanTvSection, List<Channel>> = emptyMap(),
    val combinedProfileId: Long? = null,
    val sourceCount: Int = 0,
    val isLoading: Boolean = true,
    val hasError: Boolean = false,
    val nowMillis: Long = System.currentTimeMillis(),
    val programs: Map<Long, Program> = emptyMap(),
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
internal class CleanLineupViewModel @Inject constructor(
    private val channels: ChannelRepository,
    private val providers: ProviderRepository,
    private val combined: CombinedM3uRepository,
    private val epg: EpgRepository,
) : ViewModel() {
    private data class Sources(val ids: List<Long>, val profileId: Long? = null)

    private val retries = MutableStateFlow(0)
    private val visibleChannels = MutableStateFlow<List<Channel>>(emptyList())
    private val clock = LiveChannelProgressTicker.nowMs
    private val day = clock.map { Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).toLocalDate() }
        .distinctUntilChanged()

    private fun activeSources(): Flow<Sources> = combined.getActiveLiveSource().flatMapLatest { source ->
        when (source) {
            is ActiveLiveSource.ProviderSource -> flowOf(Sources(listOf(source.providerId)))
            is ActiveLiveSource.CombinedM3uSource -> combined.getProfiles().map { profiles ->
                val profile = profiles.firstOrNull { it.id == source.profileId && it.enabled }
                val ids = profile?.members.orEmpty().filter { it.enabled }
                    .sortedBy { it.priority }.map { it.providerId }.distinct()
                Sources(ids, source.profileId)
            }
            null -> providers.getActiveProvider().map { Sources(listOfNotNull(it?.id)) }
        }
    }.distinctUntilChanged()

    private fun observeLineup(sources: Sources): Flow<CleanLineupUiState> {
        if (sources.ids.isEmpty()) return flowOf(CleanLineupUiState(isLoading = false))

        // Use the same visible rows for the whole day, including when the remote scrolls.
        val rows = combine(sources.ids.map(channels::getLineupChannels)) { batches ->
            batches.singleOrNull() ?: batches.flatMap { it }
        }.distinctUntilChanged()
        return combine(rows, day) { available, _ ->
            CleanLineupUiState(
                sections = CleanTvLineup.build(available, System.currentTimeMillis()),
                combinedProfileId = sources.profileId,
                sourceCount = available.size,
                isLoading = false,
            )
        }.onStart { emit(CleanLineupUiState()) }
    }

    private val lineup = retries.flatMapLatest {
        activeSources().flatMapLatest(::observeLineup)
            .catch { emit(CleanLineupUiState(isLoading = false, hasError = true)) }
    }.flowOn(Dispatchers.Default).stateIn(
        viewModelScope,
        // Keep the observed rows warm for quick trips to the player or provider guide.
        SharingStarted.WhileSubscribed(stopTimeoutMillis = 60_000, replayExpirationMillis = 0),
        CleanLineupUiState(),
    )

    private val guidePolicies = retries.flatMapLatest {
        providers.getProviders().map { rows -> rows.associate { it.id to (it.guideSourcePolicy to it.type) } }
            .catch { emit(emptyMap()) }
    }.distinctUntilChanged()

    private val shortGuide = ShortLineupGuide(providers)
    private val nowPlaying = combine(visibleChannels, clock, guidePolicies) { visible, _, policies ->
        visible to policies
    }.transformLatest { (visible, policies) ->
        if (visible.isEmpty()) {
            emit(emptyMap<Long, Program>())
            return@transformLatest
        }
        // Let rapid D-pad movement settle before querying the visible rows as a single batch.
        delay(120)
        val now = System.currentTimeMillis()
        val groups = visible.groupBy(Channel::providerId)
        val local = buildMap<Long, Program> {
            for ((providerId, group) in groups) {
                val policy = policies[providerId]?.first ?: continue
                putAll(epg.currentLineupPrograms(providerId, group, policy, now))
            }
        }
        emit(local)
        if (local.size < visible.size) {
            delay(500)
            val updated = local.toMutableMap()
            for ((providerId, group) in groups) {
                val (policy, type) = policies[providerId] ?: continue
                if (type != ProviderType.XTREAM_CODES && type != ProviderType.STALKER_PORTAL) continue
                updated.putAll(shortGuide.current(providerId, group.filterNot { it.id in local }, policy, now))
            }
            if (updated.size > local.size) emit(updated)
        }
    }.onStart { emit(emptyMap()) }

    val uiState = combine(lineup, nowPlaying, clock) { state, programs, now ->
        state.copy(nowMillis = now, programs = programs.filterValues { now < it.endTime })
    }.flowOn(Dispatchers.Default).stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(stopTimeoutMillis = 5_000, replayExpirationMillis = 0),
        CleanLineupUiState(),
    )

    fun setVisibleChannels(channels: List<Channel>) {
        visibleChannels.value = channels
    }

    fun retry() {
        retries.update { it + 1 }
    }
}

/** The repository caches successful short guides. Back off when a station has no data. */
internal class ShortLineupGuide(private val providers: ProviderRepository) {
    private val retryAt = linkedMapOf<Pair<Long, Long>, Long>()

    suspend fun current(
        providerId: Long,
        missing: List<Channel>,
        policy: GuideSourcePolicy,
        now: Long,
    ): Map<Long, Program> {
        if (policy != GuideSourcePolicy.AUTO && policy != GuideSourcePolicy.PROVIDER_ONLY) return emptyMap()
        val channels = missing.filter {
            it.streamId > 0 && !GuideCachePolicy.isSentinelChannel(it) &&
                now >= (retryAt[providerId to it.streamId] ?: 0L)
        }.take(10)
        if (channels.isEmpty()) return emptyMap()
        val requests = channels.associateWith { LiveStreamProgramRequest(it.streamId, it.epgChannelId) }
        val results = try {
            providers.getProgramsForLiveStreams(providerId, requests.values.distinct(), limit = 6)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            emptyMap()
        }
        return buildMap {
            for ((channel, request) in requests) {
                val entries = results[request]?.getOrNull()
                val current = entries?.firstOrNull { it.startTime <= now && now < it.endTime }
                if (current != null) {
                    put(channel.id, current)
                } else {
                    retryAt[providerId to request.streamId] = now + if (entries == null) 60_000L else 300_000L
                    if (retryAt.size > 256) retryAt.remove(retryAt.keys.first())
                }
            }
        }
    }
}

/** Resolve per provider to keep identical XMLTV IDs in different playlists independent. */
internal suspend fun EpgRepository.currentLineupPrograms(
    providerId: Long,
    channels: List<Channel>,
    policy: GuideSourcePolicy,
    now: Long,
): Map<Long, Program> {
    if (policy == GuideSourcePolicy.DISABLED) return emptyMap()
    val candidates = channels.associate { channel ->
        val rows = buildList {
            add(channel)
            channel.variants.forEach { variant ->
                if (variant.rawChannelId != channel.id && variant.providerId == providerId) {
                    add(channel.copy(id = variant.rawChannelId, streamId = variant.streamId, epgChannelId = variant.epgChannelId))
                }
            }
        }
        channel.id to rows.filterNot(GuideCachePolicy::isSentinelChannel)
    }
    val ids = candidates.values.flatten().map(Channel::id).distinct()
    if (ids.isEmpty()) return emptyMap()
    val resolved = lookupCurrentPrograms(now) {
        getResolvedProgramsForChannels(providerId, ids, now, now + 1L)
    }
    val programs = mutableMapOf<Long, Program>()
    for ((id, rows) in candidates) {
        rows.firstNotNullOfOrNull { resolved[it.guideLookupKey()] }?.let { programs[id] = it }
    }
    if (policy == GuideSourcePolicy.EXTERNAL_ONLY) return programs

    val missing = candidates.filterKeys { it !in programs }.mapValues { (_, rows) ->
        rows.flatMap { row -> listOfNotNull(row.epgChannelId?.trim()?.takeIf(String::isNotEmpty), row.guideLookupKey()) }
    }
    val keys = missing.values.flatten().distinct()
    if (keys.isNotEmpty()) {
        val native = lookupCurrentPrograms(now) { getProgramsForChannelsSnapshot(providerId, keys, now, now + 1L) }
        for ((id, lookups) in missing) {
            lookups.firstNotNullOfOrNull(native::get)?.let { programs[id] = it }
        }
    }
    return programs
}

private suspend fun lookupCurrentPrograms(
    now: Long,
    query: suspend () -> Map<String, List<Program>>,
): Map<String, Program> = try {
    query().mapNotNull { (key, entries) ->
        entries.firstOrNull { it.startTime <= now && now < it.endTime }?.let { key to it }
    }.toMap()
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (_: Exception) {
    // Keep tuning available even when the programme database is temporarily unavailable.
    emptyMap()
}
