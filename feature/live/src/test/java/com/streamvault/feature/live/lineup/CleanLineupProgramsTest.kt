package com.streamvault.feature.live.lineup

import com.google.common.truth.Truth.assertThat
import com.streamvault.domain.model.Channel
import com.streamvault.domain.model.GuideSourcePolicy
import com.streamvault.domain.model.LiveChannelVariant
import com.streamvault.domain.model.Program
import com.streamvault.domain.model.Result
import com.streamvault.domain.repository.EpgRepository
import com.streamvault.domain.repository.LiveStreamProgramRequest
import com.streamvault.domain.repository.ProviderRepository
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.mockito.kotlin.mock
import org.mockito.kotlin.verifyNoMoreInteractions
import org.mockito.kotlin.whenever

class CleanLineupProgramsTest {
    private val guide = mock<EpgRepository>()
    private val station = Channel(id = 5, name = "WABC", providerId = 1, streamId = 31, epgChannelId = "wabc.us")
    private val current = Program(channelId = "wabc.us", title = "News", startTime = 10L, endTime = 20L)

    @Test
    fun shortGuideSkipsRestrictedSourcesAndBacksOffForMissingListings() = runTest {
        val provider = mock<ProviderRepository>()
        val fallback = ShortLineupGuide(provider)
        val request = LiveStreamProgramRequest(31L, "wabc.us")
        val other = LiveStreamProgramRequest(32L, null)
        val rows = listOf(station, station.copy(id = 6, streamId = 32, epgChannelId = null))
        fallback.current(1L, rows, GuideSourcePolicy.DISABLED, 10L)
        fallback.current(1L, rows, GuideSourcePolicy.EXTERNAL_ONLY, 10L)
        verifyNoMoreInteractions(provider)
        whenever(provider.getProgramsForLiveStreams(1L, listOf(request, other), 6)).thenReturn(
            mapOf(request to Result.Success(listOf(current)), other to Result.Success(listOf(current.copy(startTime = 15L))))
        )
        assertThat(fallback.current(1L, rows, GuideSourcePolicy.AUTO, 10L)).containsExactly(5L, current)
        assertThat(fallback.current(1L, rows.takeLast(1), GuideSourcePolicy.AUTO, 11L)).isEmpty()
        org.mockito.kotlin.verify(provider).getProgramsForLiveStreams(1L, listOf(request, other), 6)
        verifyNoMoreInteractions(provider)
    }

    @Test
    fun variantWithGuideDataSuppliesTheCurrentShowForTheCleanedStation() = runTest {
        val feed = LiveChannelVariant(
            rawChannelId = 9L, logicalGroupId = "wabc", providerId = 1L, originalName = "WABC HD",
            canonicalName = "WABC", streamUrl = "https://example.test/feed", streamId = 45L,
        )
        val grouped = station.copy(variants = listOf(feed))
        whenever(guide.getResolvedProgramsForChannels(1L, listOf(5L, 9L), 10L, 11L))
            .thenReturn(mapOf("31" to listOf(current.copy(endTime = 10L)), "45" to listOf(current)))

        val result = guide.currentLineupPrograms(1L, listOf(grouped), GuideSourcePolicy.AUTO, 10L)

        assertThat(result).containsExactly(station.id, current)
    }

    @Test
    fun missingExternalMappingFallsBackToNativeXmltvOnlyWhenAllowed() = runTest {
        whenever(guide.getResolvedProgramsForChannels(1L, listOf(5L), 10L, 11L)).thenReturn(emptyMap())
        whenever(guide.getProgramsForChannelsSnapshot(1L, listOf("wabc.us", "31"), 10L, 11L))
            .thenReturn(mapOf("wabc.us" to listOf(current)))

        assertThat(guide.currentLineupPrograms(1L, listOf(station), GuideSourcePolicy.AUTO, 10L))
            .containsExactly(station.id, current)
        assertThat(guide.currentLineupPrograms(1L, listOf(station), GuideSourcePolicy.EXTERNAL_ONLY, 10L))
            .isEmpty()
    }

    @Test
    fun disabledGuideAndSentinelChannelsSkipTheLookup() = runTest {
        assertThat(guide.currentLineupPrograms(1L, listOf(station), GuideSourcePolicy.DISABLED, 10L)).isEmpty()
        val placeholder = station.copy(epgChannelId = "GLOTV")
        assertThat(guide.currentLineupPrograms(1L, listOf(placeholder), GuideSourcePolicy.AUTO, 10L)).isEmpty()
        verifyNoMoreInteractions(guide)
    }
}
