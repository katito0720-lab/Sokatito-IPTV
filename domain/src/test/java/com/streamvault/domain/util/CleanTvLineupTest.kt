package com.streamvault.domain.util

import com.google.common.truth.Truth.assertThat
import com.streamvault.domain.model.Channel
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Test

class CleanTvLineupTest {
    private val now = LocalDate.of(2026, 11, 25).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

    private fun feed(id: Long, name: String, group: String? = null) = Channel(
        id = id,
        name = name,
        providerId = 7,
        groupTitle = group,
        streamUrl = "https://example.test/live/$id",
        streamId = 1000 + id,
    )

    @Test
    fun duplicateStationUsesWorkingGuideAndLogoAndRetainsTheOtherStreams() {
        val original = listOf(
            feed(1, "|US| ABC New York ᴿᴬᵂ").copy(logoUrl = "https://example.test/abc.png"),
            feed(2, "[USA] ABC New York [FHD]").copy(epgChannelId = "WABC.us"),
            feed(3, "US: ABC New York 4K HEVC").copy(errorCount = 2),
            feed(4, "ABC New York (HD)").copy(streamUrl = "https://example.test/live/1"),
        )
        val group = CleanTvLineup.build(original, now).getValue(CleanTvSection.BROADCAST).single()
        assertThat(group.name).isEqualTo("ABC New York")
        assertThat(group.id).isEqualTo(2L)
        assertThat(group.streamId).isEqualTo(1002L)
        assertThat(group.epgChannelId).isEqualTo("WABC.us")
        assertThat(group.logoUrl).isEqualTo(original.first().logoUrl)
        assertThat(group.alternativeStreams).containsExactly(original[0].streamUrl, original[2].streamUrl)
        assertThat(group.allVariantRawIds()).containsExactly(1L, 2L, 3L, 4L)
        assertThat(group.withSelectedVariant(3L)?.streamId).isEqualTo(1003L)
        assertThat(original[0].name).isEqualTo("|US| ABC New York ᴿᴬᵂ")
    }

    @Test
    fun distinctLocalStationsProvidersRegionsLanguagesAndTimeshiftsSurvive() {
        val feeds = listOf(
            feed(1, "ABC [WABC] HD"), feed(2, "ABC [KABC] HD"),
            feed(3, "ABC (East)"), feed(4, "ABC (West)"),
            feed(5, "ABC [ES]"), feed(6, "ABC [EN]"), feed(7, "ABC +1"),
            feed(8, "ABC").copy(epgChannelId = "Philadelphia.us"),
            feed(9, "ABC").copy(epgChannelId = "Boston.us"),
            feed(10, "ABC").copy(providerId = 8),
        )
        assertThat(CleanTvLineup.build(feeds, now).values.flatten().map { it.id })
            .containsExactlyElementsIn(feeds.map { it.id })
    }

    @Test
    fun networksPrecedeGenreSectionsAndSpecialStreamsStaySeparate() {
        val channels = listOf(
            feed(1, "PBS"), feed(2, "NBC"), feed(3, "CBS"), feed(4, "FOX"), feed(5, "ABC"),
            feed(6, "FOX News"), feed(7, "US | ESPN HD"), feed(8, "PBS Kids"),
            feed(9, "HBO"), feed(10, "CNN 24/7"), feed(11, "CBS Sports", "PPV"),
            feed(12, "Family One", "Kids"), feed(13, "Home & Garden"),
            feed(14, "Always Movies", "24x7"), feed(15, "PPV 02 - Match 2"),
        )
        val sections = CleanTvLineup.build(channels, now)
        assertThat(sections.keys).containsExactlyElementsIn(CleanTvSection.entries).inOrder()
        assertThat(sections.getValue(CleanTvSection.BROADCAST).map { it.name })
            .containsExactly("ABC", "CBS", "FOX", "PBS", "NBC").inOrder()
        assertThat(sections.getValue(CleanTvSection.KIDS).map { it.id }).containsExactly(8L, 12L)
        assertThat(sections.getValue(CleanTvSection.EVENTS).map { it.id }).containsExactly(11L, 15L)
        assertThat(sections.getValue(CleanTvSection.ALWAYS_ON).map { it.id }).containsExactly(10L, 14L)
    }

    @Test
    fun matchingPreservesNamesAndRecognizesWordBoundariesAndCompoundTags() {
        val sections = CleanTvLineup.build(listOf(
            feed(1, "US | ABC7 North [Full HD] H.265 60 FPS"),
            feed(2, "ABC7 North Ultra HD 50fps"),
            feed(3, "WWE RAW"), feed(4, "HDSportsworld"), feed(5, "ABCentral"),
            feed(6, "BBC World"), feed(7, "FOX Sports 2"),
            feed(8, "C-SPAN"), feed(9, "NBC NEWS ᴿᴬᵂ"), feed(10, "La Liga"),
            feed(11, "HBO2"), feed(12, "24/7 Movies"),
        ), now)
        val station = sections.getValue(CleanTvSection.BROADCAST).single()
        assertThat(station.name).isEqualTo("ABC7 North")
        assertThat(station.id).isEqualTo(2L)
        assertThat(sections.getValue(CleanTvSection.NEWS).map { it.id }).containsExactly(6L, 8L, 9L)
        assertThat(sections.getValue(CleanTvSection.SPORTS).map { it.id }).containsExactly(7L, 10L)
        assertThat(sections.getValue(CleanTvSection.OTHER).map { it.name })
            .containsExactly("WWE RAW", "HDSportsworld", "ABCentral")
        assertThat(sections.getValue(CleanTvSection.MOVIES).single().id).isEqualTo(11L)
        assertThat(sections.getValue(CleanTvSection.ALWAYS_ON).single().id).isEqualTo(12L)
    }

    @Test
    fun dropsClearStaleAndInactiveSlotsButKeepsAmbiguousDatesAndOvernightEvents() {
        val channels = listOf(
            feed(1, "LIVE EVENT 03 - No Event"), feed(2, "End | Matchday"),
            feed(3, "LIVE | Blue vs Green | Fri 20 Nov 19:00 EST (US) | US: NBA PASS"),
            feed(4, "PPV 01 | 2026-11-18 | Match"), feed(5, "Next | 2026-11-24 | Night game"),
            feed(6, "PPV 02 | 11/17/2026 | Match"), feed(7, "LIVE EVENT 06 - 19:00"),
            feed(8, "Next | 2026-11-27 | Game"), feed(9, "PPV 07 - Nov 21 8:00 PM"),
            feed(10, "### SPORTS ###"), feed(11, "Blank").copy(streamUrl = ""),
        )
        val sections = CleanTvLineup.build(channels, now)
        assertThat(sections.keys).containsExactly(CleanTvSection.EVENTS)
        assertThat(sections.getValue(CleanTvSection.EVENTS).map { it.id }).containsExactly(5L, 7L, 8L)
    }
}
