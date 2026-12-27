package com.streamvault.feature.live.sports

import com.google.common.truth.Truth.assertThat
import com.streamvault.domain.model.Channel
import com.streamvault.domain.model.Program
import com.streamvault.domain.sports.provider.*
import java.time.Instant
import org.junit.Test

class SportsLiveStatusTest {
    private val now = 1_800_000_000_000L
    private val channel = Channel(1, "NBA 01", providerId = 7, streamUrl = "https://example.test/stream")
    private val broadcast = SportsBroadcast(channel, null)
    private val tile = SportsFeedTile(broadcast, SportsFeedLabel("Atlanta Hawks", "Charlotte Hornets", "7:00 PM", null))
    private val event = SportsEvent(
        id = "game", title = "Atlanta Hawks vs Charlotte Hornets", league = "NBA", categoryLabel = null,
        description = "", sport = SportType.BASKETBALL, startTime = now - 3600000, endTime = now + 3600000,
        broadcasts = listOf(broadcast), confidence = 1f,
        competitors = listOf(SportsCompetitor("Atlanta Hawks"), SportsCompetitor("Charlotte Hornets")),
        session = null, eventType = SportsEventType.LIVE_EVENT, rawProgrammeRefs = emptyList()
    )
    private fun withStatus(state: ProviderGameState, time: Long) = event.copy(provenance = event.provenance.copy(
        status = SourcedValue(ProviderGameStatus(state, updatedAt = Instant.ofEpochMilli(time)),
            SportsSourceRef.Provider("provider", "custom-json", "game"))
    ))

    @Test fun backupsAreUniqueCurrentFeedsForThisProviderAndProfileOnly() {
        val programme = Program(channelId = "nba", title = event.title, startTime = now - 500, endTime = now + 500)
        val first = broadcast.copy(guideProgram = programme)
        fun other(id: Long) = first.copy(channel = channel.copy(id = id, streamUrl = "https://example.test/$id"))
        val live = withStatus(ProviderGameState.LIVE, now).copy(broadcasts = listOf(
            first, first.copy(channel = channel.copy(id = 42)), other(2), other(2),
            other(3).copy(combinedProfileId = 4L), other(4).copy(channel = other(4).channel.copy(providerId = 99)),
            other(5).copy(guideProgram = programme.copy(endTime = now)),
            other(6).copy(channel = other(6).channel.copy(isUserProtected = true)), other(7)
        ))
        val plan = checkNotNull(live.withBackups(first, now).playbackPlan)
        assertThat(plan.backups.map { it.id }).containsExactly(2L, 7L).inOrder()
        assertThat(plan.backups.first().untilMillis).isEqualTo(programme.endTime)
        assertThat(live.withBackups(other(8), now).playbackPlan).isNull()
        assertThat(live.withBackups(first, now + 500).playbackPlan).isNull()
    }

    @Test fun aFailedFeedLosesPriorityOnlyForThisGameForTwoMinutes() {
        val first = broadcast.copy(guideProgram = Program(channelId = "a", title = event.title, startTime = now - 1000, endTime = now + 500000))
        val second = first.copy(channel = channel.copy(id = 2, streamUrl = "https://example.test/other"))
        val live = event.copy(id = "cooldown", broadcasts = listOf(first, second))
        com.streamvault.core.navigation.SportsFeedCooldown.failed(live.id, 7, null, 1, now)
        assertThat(live.preferredLiveBroadcast(now)).isEqualTo(second)
        assertThat(live.copy(id = "other").preferredLiveBroadcast(now)).isEqualTo(first)
        assertThat(live.preferredLiveBroadcast(now + 120000)).isEqualTo(first)
    }

    @Test fun wrongProgrammesAndReplaysCannotBeAutomaticBackups() {
        val programme = Program(channelId = "nba", title = event.title, startTime = now - 500, endTime = now + 500)
        val live = withStatus(ProviderGameState.LIVE, now).copy(broadcasts = listOf(
            broadcast.copy(guideProgram = programme),
            broadcast.copy(channel = channel.copy(id = 2), guideProgram = programme.copy(title = "Utah Jazz vs Indiana Pacers")),
            broadcast.copy(channel = channel.copy(id = 3), guideProgram = programme.copy(title = "Replay: " + event.title))
        ))
        assertThat(live.rankLiveChoices(emptyMap(), emptySet()).broadcasts.map { it.channel.id }).containsExactly(1L)
    }

    @Test fun onlyCurrentMatchingFixturesMarkTheFeedLive() {
        val confirmed = withStatus(ProviderGameState.LIVE, now)
        assertThat(tile.isLiveAt(listOf(confirmed), now)).isTrue()
        assertThat(tile.isLiveAt(listOf(event), event.endTime)).isFalse()
        assertThat(tile.isLiveAt(listOf(event), event.startTime - 1)).isFalse()
        assertThat(tile.isLiveAt(listOf(confirmed.copy(broadcasts = listOf(SportsBroadcast(channel.copy(providerId = 8), null)))), now)).isFalse()
        assertThat(tile.isLiveAt(listOf(confirmed.copy(competitors = listOf(SportsCompetitor("Other team")))), now)).isFalse()
    }

    @Test fun aLiveGameDoesNotProveThatItsDedicatedTeamChannelIsBroadcasting() {
        val feed = channel.copy(name = "NBA TEAM| ATLANTA HAWKS")
        val match = SportsChannelMatch(SportsChannelIndexEntry(feed, null), 180, setOf(SportsChannelMatchReason.TEAM_FEED))
        val choice = SportsBroadcast(feed, null, match)
        val live = withStatus(ProviderGameState.LIVE, now).copy(broadcasts = listOf(choice))
        assertThat(live.isLiveAt(now)).isTrue()
        assertThat(live.preferredLiveBroadcast(now)).isEqualTo(choice)
        assertThat(tile.copy(fixture = null, broadcast = choice).isLiveAt(listOf(live), now)).isFalse()
    }

    @Test fun replayAndFinalStatusesNeverAppearLive() {
        val replay = withStatus(ProviderGameState.LIVE, now).copy(eventType = SportsEventType.REPLAY)
        assertThat(tile.isLiveAt(listOf(replay), now)).isFalse()
        for (status in listOf(ProviderGameState.FINAL, ProviderGameState.CANCELLED, ProviderGameState.POSTPONED, ProviderGameState.SCHEDULED)) {
            assertThat(tile.isLiveAt(listOf(withStatus(status, now)), now)).isFalse()
        }
    }

    @Test fun staleLiveScoresExpireButFreshOvertimeRemainsLive() {
        assertThat(withStatus(ProviderGameState.LIVE, now - 600001).isLiveAt(now)).isFalse()
        assertThat(withStatus(ProviderGameState.LIVE, event.endTime).isLiveAt(event.endTime + 60000)).isTrue()
        val cached = withStatus(ProviderGameState.LIVE, now)
        val status = checkNotNull(cached.provenance.status)
        assertThat(cached.copy(provenance = cached.provenance.copy(status = status.copy(isStale = true))).isLiveAt(now)).isFalse()
        assertThat(cached.copy(provenance = cached.provenance.copy(
            status = status.copy(value = status.value.copy(updatedAt = null), updatedAt = null)
        )).isLiveAt(now)).isFalse()
    }

    @Test fun currentGuideCannotConfirmThatTheMatchIsLive() {
        assertThat(event.isLiveAt(now)).isFalse()
        assertThat(withStatus(ProviderGameState.UNKNOWN, now).isLiveAt(now)).isFalse()
        assertThat(tile.isLiveAt(emptyList(), now)).isFalse()
        val program = Program(channelId = "1", title = "Live: Atlanta Hawks vs Charlotte Hornets",
            startTime = now - 1000, endTime = now + 1000)
        val guideTile = tile.copy(broadcast = broadcast.copy(channel = channel.copy(currentProgram = program)))
        assertThat(guideTile.isLiveAt(emptyList(), now)).isFalse()
        val airing = event.copy(broadcasts = listOf(broadcast.copy(guideProgram = program)))
        assertThat(airing.isLiveAt(now)).isFalse()
        assertThat(airing.preferredLiveBroadcast(now)?.channel).isEqualTo(channel)
        assertThat(airing.preferredLiveBroadcast(program.endTime)).isNull()
        assertThat(airing.preferredLiveBroadcast(program.startTime - 1)).isNull()
        assertThat(airing.copy(eventType = SportsEventType.REPLAY).preferredLiveBroadcast(now)).isNull()
        assertThat(airing.copy(provenance = withStatus(ProviderGameState.FINAL, now).provenance)
            .preferredLiveBroadcast(now)).isNull()
    }

    @Test fun preferredChannelOnlyTunesWhileItsOwnProgrammeIsAiring() {
        val replayEndingAtKickoff = Program(
            channelId = "1", title = event.title, startTime = now - 2000, endTime = now,
        )
        val preferred = broadcast.copy(guideProgram = replayEndingAtKickoff)
        val live = withStatus(ProviderGameState.LIVE, now - 1000).copy(
            broadcasts = listOf(preferred),
            rememberedChannelKey = preferred.channelIdentityKey(),
        )

        assertThat(live.preferredLiveBroadcast(now - 1)).isEqualTo(preferred)
        assertThat(live.preferredLiveBroadcast(now)).isNull()
        assertThat(event.preferredLiveBroadcast(now)).isNull()
    }

    @Test fun onePressSkipsBlankAndProtectedStreamsEvenWhenRemembered() {
        val program = Program(channelId = "1", title = event.title, startTime = now - 1000, endTime = now + 60000)
        val live = withStatus(ProviderGameState.LIVE, now)
        val unavailable = broadcast.copy(channel = channel.copy(streamUrl = ""), guideProgram = program)
        val locked = broadcast.copy(channel = channel.copy(id = 2L, isUserProtected = true), guideProgram = program)
        val playable = broadcast.copy(channel = channel.copy(id = 3L), guideProgram = program)
        val game = live.copy(broadcasts = listOf(unavailable, locked, playable), rememberedChannelKey = "7:1")
        assertThat(game.preferredLiveBroadcast(now)).isEqualTo(playable)
        assertThat(game.copy(broadcasts = listOf(unavailable, locked)).preferredLiveBroadcast(now)).isNull()
    }

    @Test fun aDatedLiveLabelInThePlaylistDoesNotConfirmTheMatch() {
        val label = "LIVE | Atlanta Hawks vs Charlotte Hornets | Fri 20 Nov 18:00 EST (US) | US: NBA PASS PPV 1"
        val listing = parsePlaylistSportsEvent(label)
        val listed = tile.copy(listing = listing)
        val airTime = Instant.parse("2026-11-20T23:30:00Z").toEpochMilli()
        assertThat(listed.isLiveAt(emptyList(), airTime)).isFalse()
        assertThat(listed.isLiveAt(emptyList(), airTime + 86_400_000L)).isFalse()
        assertThat(tile.copy(listing = parsePlaylistSportsEvent("LIVE | Atlanta Hawks vs Charlotte Hornets | all"))
            .isLiveAt(emptyList(), airTime)).isFalse()
    }
}
