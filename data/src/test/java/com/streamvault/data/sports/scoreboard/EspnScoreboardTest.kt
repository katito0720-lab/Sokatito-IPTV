package com.streamvault.data.sports.scoreboard

import com.google.common.truth.Truth.assertThat
import com.streamvault.data.sports.provider.SportsProviderHttpClient
import com.streamvault.domain.sports.provider.*
import java.time.Instant
import org.junit.Test

class EspnScoreboardTest {
    private val now = Instant.parse("2026-12-26T04:00:00Z")
    private val game = """{"id":"42","date":"2026-12-26T03:30Z","status":{"type":{"state":"in","name":"STATUS_HALFTIME","shortDetail":"HT","completed":false}},
        "competitors":[{"team":{"displayName":"Denver Nuggets"},"score":"43"},{"team":{"displayName":"Golden State Warriors"},"score":"47"}],
        "broadcasts":[{"market":"national","names":["ABC","ESPN"]},{"market":"local","names":["Other"]}]}"""

    private fun board(match: String) =
        liveContests("""{"events":[{"competitions":[{},$match]}]}""", "basketball/nba", now)

    @Test fun parsesOnlyInProgressGamesWithScoresAndNationalNetworks() {
        val live = board(game).single()
        assertThat(live.event.status?.state).isEqualTo(ProviderGameState.LIVE)
        assertThat(live.event.status?.updatedAt).isEqualTo(now)
        assertThat(live.event.broadcasters.map { it.name }).containsExactly("ABC", "ESPN")
        assertThat(live.score.scores.map { it.value }).containsExactly("43", "47").inOrder()
        assertThat(live.event.league?.name).isEqualTo("NBA")
        assertThat(live.event.providerEventId).isEqualTo(live.score.providerEventId)
    }

    @Test fun noRedBadgeForScheduledFinalDelayedAbandonedOrOldGames() {
        for (state in listOf("post", "pre")) assertThat(board(game.replace("\"in\"", "\"$state\""))).isEmpty()
        for (phase in listOf("DELAYED", "SUSPENDED", "POSTPONED", "FINAL", "ABANDONED")) {
            assertThat(board(game.replace("HALFTIME", phase))).isEmpty()
        }
        assertThat(board(game.replace("false", "true"))).isEmpty()
        assertThat(board(game.replace("03:30", "05:30"))).isEmpty()
        assertThat(board(game.replace("2026-12-26", "2026-12-20"))).isEmpty()
    }

    @Test fun footballAndBasketballEventsWithIdenticalIdsCannotCollide() {
        fun parse(path: String) = liveContests("""{"events":[{"competitions":[$game]}]}""", path, now).single().event
        assertThat(parse("soccer/eng.1").league?.name).isEqualTo("Premier League")
        assertThat(parse("football/nfl").league?.name).isEqualTo("NFL")
        assertThat(parse("basketball/nba").providerEventId).isNotEqualTo(parse("football/nfl").providerEventId)
    }

    @Test fun onlyDevelopmentRegistryEnablesUnreviewedService() {
        val factory = EspnScoreboardFactory(SportsProviderHttpClient("Test"))
        assertThat(SportsProviderRegistry(listOf(factory)).descriptor(SCOREBOARD_ID)).isNull()
        val registry = SportsProviderRegistry(listOf(factory), SportsProviderReleasePolicy(development = true))
        val provider = registry.create(SportsProviderConfig(SCOREBOARD_ID, SCOREBOARD_ID))
        assertThat(provider).isInstanceOf(LiveScoreProvider::class.java)
        assertThat(provider).isInstanceOf(EventProvider::class.java)
    }
}
