package com.streamvault.feature.live.sports

import com.streamvault.domain.model.Channel
import com.streamvault.domain.sports.provider.ProviderBroadcaster
import com.streamvault.domain.sports.provider.SourcedValue
import com.streamvault.domain.sports.provider.SportsEventProvenance
import com.streamvault.domain.sports.provider.SportsSourceRef
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class SportsChannelFallbackMatcherTest {
    private val utc = ZoneId.of("UTC")

    @Test fun providerBroadcasterOutranksDatedTeamNameFallbackAndRadioIsIgnored() {
        val source = SportsSourceRef.Provider("account", "thesportsdb", "2070217")
        val event = teamEvent().copy(provenance = SportsEventProvenance(
            broadcasters = SourcedValue(listOf(ProviderBroadcaster("ESPN"), ProviderBroadcaster("Radio Sport",
                type = com.streamvault.domain.sports.provider.ProviderBroadcastType.RADIO)), source),
        ))
        val index = SportsChannelIndex.build(listOf(channel(1, "EPL | 18 Oct | Man Utd vs Barcelona"),
            channel(2, "ESPN HD"), channel(3, "Radio Sport")).map(::entry))
        val matches = SportsChannelFallbackMatcher.findMatches(event, index, zoneId = utc)
        assertEquals(listOf(2L, 1L), matches.map { it.entry.channel.id })
    }

    @Test
    fun teamMatchRequiresBothCompetitorsAndSupportsAliases() {
        val event = teamEvent()
        val matching = channel(1, "EPL | Man Utd @ Barça FHD")
        val oneTeamOnly = channel(2, "EPL | Man Utd FHD")
        val index = SportsChannelIndex.build(listOf(matching, oneTeamOnly).map(::entry))

        val matches = SportsChannelFallbackMatcher.findMatches(event, index, zoneId = utc)

        assertEquals(listOf(matching.channel.id), matches.map { it.entry.channel.id })
        assertTrue(SportsChannelMatchReason.TEAM_PAIR in matches.single().reasons)
        assertEquals(115, matches.single().score)
    }

    @Test
    fun explicitWrongDatesAreRejectedAndUnambiguousDatesScore() {
        val event = teamEvent(start = LocalDateTime.of(2026, 10, 18, 20, 0))
        val matching = channel(1, "EPL | 18/10 | Man Utd vs Barcelona")
        val stale = channel(2, "EPL | 17 Oct | Man Utd vs Barcelona")
        val wrongYear = channel(3, "EPL | 2025-10-18 | Man Utd vs Barcelona")
        val index = SportsChannelIndex.build(listOf(matching, stale, wrongYear).map(::entry))

        val matches = SportsChannelFallbackMatcher.findMatches(event, index, zoneId = utc)

        assertEquals(listOf(matching.channel.id), matches.map { it.entry.channel.id })
        assertEquals(135, matches.single().score)
        assertTrue(SportsChannelMatchReason.MATCHING_DATE in matches.single().reasons)
    }

    @Test
    fun dateOnlyOneDayAwayIsAllowedNearLocalMidnight() {
        val event = teamEvent(start = LocalDateTime.of(2026, 10, 18, 1, 0))
        val previousLocalDate = channel(1, "EPL | 17 Oct | Man Utd vs Barcelona")
        val unrelatedDay = channel(2, "EPL | 16 Oct | Man Utd vs Barcelona")
        val index = SportsChannelIndex.build(listOf(previousLocalDate, unrelatedDay).map(::entry))

        val matches = SportsChannelFallbackMatcher.findMatches(event, index, zoneId = utc)

        assertEquals(listOf(previousLocalDate.channel.id), matches.map { it.entry.channel.id })
        assertTrue(SportsChannelMatchReason.MATCHING_DATE in matches.single().reasons)
    }

    @Test
    fun ambiguousNumericDateIsIgnoredRatherThanAssumed() {
        val event = teamEvent(start = LocalDateTime.of(2026, 10, 18, 20, 0))
        val ambiguous = channel(1, "EPL | 09/10 | Man Utd vs Barcelona")
        val index = SportsChannelIndex.build(listOf(entry(ambiguous)))

        val match = SportsChannelFallbackMatcher.findMatches(event, index, zoneId = utc).single()

        assertEquals(115, match.score)
        assertFalse(SportsChannelMatchReason.MATCHING_DATE in match.reasons)
    }

    @Test
    fun nonTeamEventPhraseOutranksGenericSeriesOnlyChannel() {
        val event = event(
            title = "Buick LPGA Shanghai Day 2",
            league = "LPGA Tour",
            sport = SportType.GOLF,
        )
        val specific = channel(1, "LPGA Tour | Buick | Shanghai | 18 Oct")
        val generic = channel(2, "LPGA Tour HD")
        val index = SportsChannelIndex.build(listOf(specific, generic).map(::entry))

        val matches = SportsChannelFallbackMatcher.findMatches(event, index, zoneId = utc)

        assertEquals(listOf(specific.channel.id), matches.map { it.entry.channel.id })
        assertEquals(125, matches.single().score)
        assertTrue(SportsChannelMatchReason.EVENT_NAME in matches.single().reasons)
        assertTrue(SportsChannelMatchReason.SERIES in matches.single().reasons)
        assertTrue(SportsChannelMatchReason.MATCHING_DATE in matches.single().reasons)
    }

    @Test
    fun eventSpecificMotorsportTitleMatchesSeriesAlias() {
        val event = event(
            title = "Japanese Grand Prix",
            league = "Formula 1",
            sport = SportType.MOTORSPORT,
        )
        val channel = channel(1, "F1 Japanese Grand Prix | Oct 18")
        val index = SportsChannelIndex.build(listOf(entry(channel)))

        val matches = SportsChannelFallbackMatcher.findMatches(event, index, zoneId = utc)

        assertEquals(listOf(channel.channel.id), matches.map { it.entry.channel.id })
        assertEquals(125, matches.single().score)
    }

    @Test
    fun fightMatcherAcceptsFullNamesOrDistinctiveSurnamesButNotCommonSurnames() {
        val event = event(
            title = "UFC Main Event",
            league = "UFC",
            sport = SportType.MMA,
            competitors = listOf("Dustin Poirier", "Justin Gaethje"),
        )
        val fullNames = channel(1, "UFC | Dustin Poirier vs Justin Gaethje")
        val distinctiveSurnames = channel(2, "UFC | Poirier vs Gaethje")
        val commonSurnames = channel(3, "UFC | Smith vs Jones")
        val index = SportsChannelIndex.build(listOf(fullNames, distinctiveSurnames, commonSurnames).map(::entry))

        val matches = SportsChannelFallbackMatcher.findMatches(event, index, zoneId = utc)

        assertEquals(listOf(fullNames.channel.id, distinctiveSurnames.channel.id), matches.map { it.entry.channel.id })
        assertTrue(matches.all { SportsChannelMatchReason.FIGHTER_PAIR in it.reasons })

        val commonNameEvent = event(
            title = "UFC Main Event",
            league = "UFC",
            sport = SportType.MMA,
            competitors = listOf("Muhammad Ali", "Zhang Li"),
        )
        val commonNameIndex = SportsChannelIndex.build(listOf(entry(channel(4, "UFC | Ali vs Li"))))
        assertTrue(SportsChannelFallbackMatcher.findMatches(commonNameEvent, commonNameIndex, zoneId = utc).isEmpty())
    }

    @Test
    fun configuredPlaybackChoicesAreExcludedFromFallbackResults() {
        val direct = channel(1, "EPL | Manchester United vs Barcelona")
        val fallback = channel(2, "EPL | Man Utd vs Barça FHD")
        val event = teamEvent(broadcasts = listOf(SportsBroadcast(direct.channel, null)))
        val index = SportsChannelIndex.build(listOf(direct, fallback).map(::entry))

        val matches = SportsChannelFallbackMatcher.findMatches(event, index, zoneId = utc)

        assertEquals(listOf(fallback.channel.id), matches.map { it.entry.channel.id })
    }

    @Test
    fun resolverKeepsExistingPlayableDirectMappingAheadOfFallback() {
        val direct = channel(1, "Sports Direct Channel")
        val fallback = channel(2, "EPL | Manchester United vs Barcelona")
        val event = teamEvent(broadcasts = listOf(SportsBroadcast(direct.channel, null)))
        val index = SportsChannelIndex.build(listOf(direct, fallback).map(::entry))

        val resolved = SportsEventFallbackResolver.addFallbacksWhenDirectChoicesAreUnavailable(event, index)

        assertSame(event, resolved)
    }

    @Test
    fun liveBackupsKeepExactSimulcastsAndRejectUnrelatedMatches() {
        val direct = channel(1, "Sports Guide")
        val same = channel(2, "EPL | Manchester United vs Barcelona")
        val other = channel(3, "EPL | Manchester United vs Chelsea")
        val event = teamEvent(broadcasts = listOf(SportsBroadcast(direct.channel, null)))
        val index = SportsChannelIndex.build(listOf(direct, same, other).map(::entry))
        val resolved = SportsEventFallbackResolver.addFallbacksWhenDirectChoicesAreUnavailable(event, index, true)
        assertEquals(listOf(1L, 2L), resolved.broadcasts.map { it.channel.id })
    }

    @Test
    fun resolverAddsOnlyConfiguredPlayableFallbackWhenDirectUrlIsMissing() {
        val unavailable = channel(1, "Unavailable Guide Channel", streamUrl = "")
        val fallback = channel(2, "EPL | Man Utd vs Barcelona")
        val event = teamEvent(broadcasts = listOf(SportsBroadcast(unavailable.channel, null)))
        val index = SportsChannelIndex.build(listOf(unavailable, fallback).map(::entry))

        val resolved = SportsEventFallbackResolver.addFallbacksWhenDirectChoicesAreUnavailable(event, index)

        assertEquals(listOf(fallback.channel.id), resolved.broadcasts.map { it.channel.id })
        assertEquals(fallback.channel.streamUrl, resolved.broadcasts.single().channel.streamUrl)
        assertTrue(SportsChannelMatchReason.TEAM_PAIR in checkNotNull(resolved.broadcasts.single().fallbackMatch).reasons)
    }

    @Test
    fun providerBroadcasterMapsProviderOnlyEventToExactPlayableLocalChannel() {
        val source = SportsSourceRef.Provider("event-account", "test-provider", "provider-event-1")
        val event = teamEvent().copy(
            id = "provider:event-account:provider-event-1",
            provenance = SportsEventProvenance(
                sources = setOf(source),
                broadcasters = SourcedValue(listOf(ProviderBroadcaster("ESPN")), source),
            ),
        )
        val espn = channel(1, "US: ESPN HD", canonicalName = "ESPN")
        val espnTwo = channel(2, "ESPN 2", canonicalName = "ESPN 2")
        val index = SportsChannelIndex.build(listOf(espn, espnTwo).map(::entry))

        val matches = SportsChannelFallbackMatcher.findMatches(event, index, zoneId = utc)
        val resolved = SportsEventFallbackResolver.addFallbacksWhenDirectChoicesAreUnavailable(event, index)
        val manualSuggestions = SportsChannelFallbackMatcher.searchChannels(event, index, "")

        assertEquals(listOf(espn.channel.id), matches.map { it.entry.channel.id })
        assertEquals(110, matches.single().score)
        assertTrue(SportsChannelMatchReason.BROADCASTER in matches.single().reasons)
        assertEquals(listOf(espn.channel.id), resolved.broadcasts.map { it.channel.id })
        assertEquals(listOf(espn.channel.id), manualSuggestions.map { it.entry.channel.id })
    }

    @Test
    fun providerBroadcasterDoesNotOverridePlayableEpgMapping() {
        val source = SportsSourceRef.Provider("event-account", "test-provider", "provider-event-1")
        val direct = channel(1, "Local Sports Guide Channel")
        val broadcaster = channel(2, "ESPN HD", canonicalName = "ESPN")
        val event = teamEvent(broadcasts = listOf(SportsBroadcast(direct.channel, null))).copy(
            provenance = SportsEventProvenance(
                sources = setOf(source),
                broadcasters = SourcedValue(listOf(ProviderBroadcaster("ESPN")), source),
            ),
        )
        val index = SportsChannelIndex.build(listOf(direct, broadcaster).map(::entry))

        val resolved = SportsEventFallbackResolver.addFallbacksWhenDirectChoicesAreUnavailable(event, index)

        assertSame(event, resolved)
        assertEquals(listOf(direct.channel.id), resolved.broadcasts.map { it.channel.id })
    }

    @Test
    fun indexKeepsVariantsButExcludesProtectedAdultAndUnplayableChannels() {
        val fhd = channel(1, "beIN Sports 1 FHD", canonicalName = "beIN Sports 1")
        val uhd = channel(2, "beIN Sports 1 UHD", canonicalName = "beIN Sports 1")
        val protected = channel(3, "EPL Arsenal vs Liverpool", protected = true)
        val adult = channel(4, "EPL Arsenal vs Liverpool", adult = true)
        val unplayable = channel(5, "EPL Arsenal vs Liverpool", streamUrl = "")

        val index = SportsChannelIndex.build(listOf(fhd, uhd, protected, adult, unplayable).map(::entry))

        assertEquals(2, index.entries.size)
        assertEquals(setOf(1L, 2L), index.entries.map { it.channel.id }.toSet())
        assertEquals(setOf(0, 1), index.byCanonicalName.getValue("bein sports 1").toSet())
    }

    @Test
    fun manualSearchFindsConfiguredChannelsOutsideAutomaticEventMatches() {
        val unrelated = channel(1, "Local Sports Network 2")
        val protected = channel(2, "Local Sports Network 2 VIP", protected = true)
        val unplayable = channel(3, "Local Sports Network 2 Backup", streamUrl = "")
        val index = SportsChannelIndex.build(listOf(unrelated, protected, unplayable).map(::entry))

        val results = SportsChannelFallbackMatcher.searchChannels(teamEvent(), index, "local sports network")

        assertEquals(listOf(unrelated.channel.id), results.map { it.entry.channel.id })
        assertTrue(SportsChannelMatchReason.MANUAL_SEARCH in results.single().reasons)
    }

    @Test
    fun manualSearchBoundsBroadAndPrefixQueriesToTheTopResults() {
        val channels = (1L..80L).map { id -> channel(id, "Local Network Channel $id") }
        val index = SportsChannelIndex.build(channels.map(::entry))

        val results = SportsChannelFallbackMatcher.searchChannels(teamEvent(), index, "netw")

        assertEquals(40, results.size)
        assertTrue(results.all { SportsChannelMatchReason.MANUAL_SEARCH in it.reasons })
        assertTrue(results.zipWithNext().all { (first, second) -> first.score >= second.score })
    }

    @Test
    fun manualSuggestionsRankEventNamedChannelsAheadOfUnrelatedDirectMappings() {
        val direct = channel(1, "Sports Network")
        val eventNamed = channel(2, "EPL | Man Utd vs Barcelona FHD")
        val event = teamEvent(broadcasts = listOf(SportsBroadcast(direct.channel, null)))
        val index = SportsChannelIndex.build(listOf(direct, eventNamed).map(::entry))

        val results = SportsChannelFallbackMatcher.searchChannels(event, index, "")

        assertEquals(listOf(eventNamed.channel.id, direct.channel.id), results.map { it.entry.channel.id })
        assertTrue(SportsChannelMatchReason.DIRECT_MAPPING in results.last().reasons)
        assertTrue(SportsChannelMatchReason.TEAM_PAIR in results.first().reasons)
    }

    @Test fun onePressUsesTheActualUsNetworkAndRejectsStaleFixturesAndOtherRegions() {
        val source = SportsSourceRef.Provider("us-network", "custom-json", "nba:42")
        val base = event("Denver Nuggets vs Golden State Warriors", "NBA", SportType.BASKETBALL,
            listOf("Denver Nuggets", "Golden State Warriors"))
        val now = base.startTime + 1000L
        val status = com.streamvault.domain.sports.provider.ProviderGameStatus(
            com.streamvault.domain.sports.provider.ProviderGameState.LIVE, updatedAt = java.time.Instant.ofEpochMilli(now))
        val game = base.copy(provenance = SportsEventProvenance(
            status = SourcedValue(status, source),
            broadcasters = SourcedValue(listOf(ProviderBroadcaster("ESPN", country = "US")), source),
        ))
        val index = SportsChannelIndex.build(listOf(
            channel(1, "US| ESPN HD"), channel(2, "US| ESPN+"), channel(3, "CL| ESPN 1"),
            channel(4, "NBA REPLAY Warriors vs Nuggets"), channel(5, "NBA 2"),
            channel(6, "LIVE EVENTS 03 - Warriors vs Nuggets"),
            channel(7, "NBA | 2026-10-06 | Denver Nuggets vs Golden State Warriors"),
            channel(8, "US| ESPN FHD", protected = true),
        ).map(::entry))
        val matched = SportsEventFallbackResolver.addFallbacksWhenDirectChoicesAreUnavailable(game, index)
        assertEquals(listOf(1L, 6L), matched.broadcasts.map { it.channel.id })
        assertEquals(1L, matched.preferredLiveBroadcast(now)?.channel?.id)
        assertEquals(6L, matched.copy(rememberedChannelKey = "1:6").preferredLiveBroadcast(now)?.channel?.id)
        assertEquals(null, matched.preferredLiveBroadcast(now + 600001L))
        val coverage = com.streamvault.domain.model.Program(channelId = "1", title = "Live: NBA Basketball",
            startTime = now - 1000, endTime = now + 90000)
        val simulcast = game.copy(provenance = game.provenance.copy(broadcasters = SourcedValue(
            listOf(ProviderBroadcaster("ABC", country = "US"), ProviderBroadcaster("ESPN", country = "US")), source)))
        val alternatives = SportsChannelIndex.build(listOf(
            channel(10, "US| ABC HD"), channel(11, "US| ESPN HD"), channel(12, "4K| ESPN UHD"),
            channel(13, "US (ESPN+ 035) | Nuggets vs. Warriors (2026-10-18 20:00:00)"),
        ).map(::entry))
        val choices = SportsEventFallbackResolver.addFallbacksWhenDirectChoicesAreUnavailable(simulcast, alternatives)
        assertEquals(11L, choices.rankLiveChoices(mapOf(10L to coverage), emptySet()).preferredLiveBroadcast(now)?.channel?.id)
        val affiliate = coverage.copy(description = game.title)
        assertEquals(11L, choices.rankLiveChoices(mapOf(10L to affiliate), emptySet()).preferredLiveBroadcast(now)?.channel?.id)
        assertEquals(11L, choices.rankLiveChoices(mapOf(10L to affiliate, 11L to affiliate), emptySet())
            .preferredLiveBroadcast(now)?.channel?.id)
        assertEquals(10L, choices.rankLiveChoices(mapOf(10L to coverage.copy(title = game.title)), emptySet())
            .preferredLiveBroadcast(now)?.channel?.id)
        assertEquals(1L, matched.rankLiveChoices(mapOf(1L to coverage), emptySet()).preferredLiveBroadcast(now)?.channel?.id)
        assertEquals(6L, matched.rankLiveChoices(mapOf(1L to coverage), setOf("1:1")).preferredLiveBroadcast(now)?.channel?.id)
        val exact = coverage.copy(title = "Denver Nuggets vs Golden State Warriors")
        assertEquals(1L, matched.rankLiveChoices(mapOf(1L to exact), setOf("1:1")).preferredLiveBroadcast(now)?.channel?.id)
        val replay = exact.copy(title = "Replay: Denver Nuggets vs Golden State Warriors")
        assertEquals(6L, matched.rankLiveChoices(mapOf(1L to replay), emptySet()).preferredLiveBroadcast(now)?.channel?.id)
    }

    @Test fun dedicatedFeedsComeFirstAndAustralianSlotsUseTheLocalBroadcastDate() {
        val game = event("Tottenham Hotspur vs Bournemouth AFC", "Premier League", SportType.FOOTBALL,
            listOf("Tottenham Hotspur", "Bournemouth AFC"), LocalDateTime.of(2026, 12, 26, 15, 0))
        val index = SportsChannelIndex.build(listOf(
            channel(1, "AU (STAN 06) | Tottenham Hotspur v Bournemouth Premier League (2026-12-27 01:50:50)"),
            channel(2, "UK| EPL AFC BOURNEMOUTH"),
            channel(3, "UK| EPL TOTTENHAM"),
            channel(4, "UK| EPL 1 4K/UHD"),
            channel(5, "AU (STAN 09) | Goal Rush: Spurs v Bournemouth (2026-12-27 01:50:50)"),
            channel(6, "UK| EPL TOTTENHAM vs Chelsea"),
            channel(7, "UK| EPL TOTTENHAM", protected = true),
            channel(8, "US (Peacock 007) | Spurs v Bournemouth (2026-12-27 01:50:50)"),
        ).map(::entry))
        val matches = SportsChannelFallbackMatcher.findMatches(game, index, zoneId = ZoneId.of("America/New_York"))
        assertEquals(listOf(3L, 2L, 1L), matches.map { it.entry.channel.id })
        val withChannels = game.copy(broadcasts = matches.reversed().map { SportsBroadcast(it.entry.channel, null, it) })
        assertEquals(listOf(3L, 2L, 1L), withChannels.rankLiveChoices(emptyMap(), emptySet()).broadcasts.map { it.channel.id })
        val wrong = com.streamvault.domain.model.Program(channelId = "3", title = "Replay: Tottenham vs Chelsea",
            startTime = game.startTime, endTime = game.endTime)
        assertEquals(listOf(2L, 1L), withChannels.rankLiveChoices(mapOf(3L to wrong), emptySet()).broadcasts.map { it.channel.id })
        assertTrue(SportsChannelFallbackMatcher.findMatches(game.copy(league = "Bahrain Premier League"),
            SportsChannelIndex.build(listOf(entry(channel(9, "UK| EPL TOTTENHAM"))))).isEmpty())
    }

    @Test fun nbaAndLaLigaDedicatedFeedsRequireTheCorrectLeagueAndTeam() {
        val index = SportsChannelIndex.build(listOf(
            channel(1, "NBA TEAM| LOS ANGELES LAKERS"), channel(2, "NBA TEAM| BOSTON CELTICS"),
            channel(3, "NBA TEAM| SAN ANTONIO SPURS"), channel(4, "NBA TV"),
            channel(5, "LA LIGA| BARCELONA"), channel(6, "LA LIGA| REAL MADRID"),
            channel(7, "UK| EPL BARCELONA"), channel(8, "LA LIGA| BARCELONA Highlights"),
        ).map(::entry))
        val nba = event("Lakers vs Celtics", "NBA", SportType.BASKETBALL, listOf("LA Lakers", "Boston Celtics"))
        val liga = event("Barcelona vs Madrid", "La Liga", SportType.FOOTBALL, listOf("FC Barcelona", "Real Madrid CF"))
        assertEquals(listOf(1L, 2L), SportsChannelFallbackMatcher.findMatches(nba, index).map { it.entry.channel.id })
        assertEquals(listOf(5L, 6L), SportsChannelFallbackMatcher.findMatches(liga, index).map { it.entry.channel.id })
        val suggestions = SportsChannelFallbackMatcher.searchChannels(nba, index, "")
        assertEquals(listOf(1L, 2L, 4L), suggestions.map { it.entry.channel.id })
        assertTrue(SportsChannelMatchReason.SUGGESTION in suggestions.last().reasons)
    }

    @Test fun athleticClubMatchesItsBilbaoStationAlongsideAlaves() {
        val game = event("Athletic Club vs Deportivo Alavés", "La Liga", SportType.FOOTBALL,
            listOf("Athletic Club", "Deportivo Alavés"))
        val index = SportsChannelIndex.build(listOf(channel(1, "LA LIGA| ALAVES"),
            channel(2, "LA LIGA| ATHLETIC BILBAO"), channel(3, "LA LIGA| ATLETICO MADRID")).map(::entry))
        assertEquals(listOf(2L, 1L), SportsChannelFallbackMatcher.findMatches(game, index).map { it.entry.channel.id })
    }

    private fun teamEvent(
        start: LocalDateTime = LocalDateTime.of(2026, 10, 18, 20, 0),
        broadcasts: List<SportsBroadcast> = emptyList(),
    ): SportsEvent = event(
        title = "Manchester United vs Barcelona",
        league = "Premier League",
        sport = SportType.FOOTBALL,
        competitors = listOf("Manchester United", "Barcelona"),
        start = start,
        broadcasts = broadcasts,
    )

    private fun event(
        title: String,
        league: String?,
        sport: SportType,
        competitors: List<String> = emptyList(),
        start: LocalDateTime = LocalDateTime.of(2026, 10, 18, 20, 0),
        broadcasts: List<SportsBroadcast> = emptyList(),
    ) = SportsEvent(
        id = "event-1",
        title = title,
        league = league,
        categoryLabel = null,
        description = "",
        sport = sport,
        startTime = start.toInstant(ZoneOffset.UTC).toEpochMilli(),
        endTime = start.plusHours(2).toInstant(ZoneOffset.UTC).toEpochMilli(),
        broadcasts = broadcasts,
        confidence = 0.95f,
        competitors = competitors.map(::SportsCompetitor),
        session = null,
        eventType = SportsEventType.SCHEDULED_EVENT,
        rawProgrammeRefs = emptyList(),
    )

    private fun entry(candidate: TestChannel): SportsChannelIndexEntry =
        SportsChannelIndexEntry(candidate.channel, candidate.combinedProfileId)

    private fun channel(
        id: Long,
        name: String,
        canonicalName: String = name,
        streamUrl: String = "https://example.invalid/live/$id.m3u8",
        protected: Boolean = false,
        adult: Boolean = false,
    ) = TestChannel(
        channel = Channel(
            id = id,
            name = name,
            canonicalName = canonicalName,
            streamUrl = streamUrl,
            epgChannelId = "epg-$id",
            providerId = 1,
            isAdult = adult,
            isUserProtected = protected,
        ),
        combinedProfileId = null,
    )

    private data class TestChannel(
        val channel: Channel,
        val combinedProfileId: Long?,
    )
}
