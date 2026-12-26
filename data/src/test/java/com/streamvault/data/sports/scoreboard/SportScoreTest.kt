package com.streamvault.data.sports.scoreboard

import com.google.common.truth.Truth.assertThat
import com.streamvault.data.sports.provider.SportsProviderHttpClient
import com.streamvault.domain.sports.provider.*
import java.time.Instant
import org.junit.Test

class SportScoreTest {
    private val now = Instant.parse("2026-12-26T04:00:00Z")
    private val game = """{"sport":"basketball","matches":[{},{"home":"Golden State Warriors","away":"Denver Nuggets",
        "time":"2026-12-25T22:30:00-05:00","status":"live","status_text":"3rd quarter","home_score":"71","away_score":"81",
        "competition":"National Basketball Association","competition_slug":"national-basketball-association"}]}"""
    private fun parse(body: String) = contests(body, "basketball", now)

    @Test fun liveScoresRespectOffsetsAndCompetitionIdentity() {
        val row = parse(game).single()
        assertThat(row.event.eventStart).isEqualTo(Instant.parse("2026-12-26T03:30:00Z"))
        assertThat(row.event.league?.name).isEqualTo("NBA")
        assertThat(row.event.status?.state).isEqualTo(ProviderGameState.LIVE)
        assertThat(row.score?.scores?.map { it.value }).containsExactly("71", "81").inOrder()
        assertThat(row.event.providerEventId).isEqualTo(parse(game.replace("71", "74")).single().event.providerEventId)
        assertThat(row.event.broadcasters).isEmpty()
    }

    @Test fun scheduledGamesHaveNoScoresAndExpiredGamesDisappear() {
        val future = game.replace("22:30", "23:30")
        assertThat(parse(future)).isEmpty()
        val scheduled = parse(future.replace("live", "upcoming").replace("3rd quarter", "Not started")).single()
        assertThat(scheduled.event.status?.state).isEqualTo(ProviderGameState.SCHEDULED)
        assertThat(scheduled.score).isNull()
        for (state in listOf("finished", "upcoming", "unknown")) assertThat(parse(game.replace("live", state))).isEmpty()
        for (phase in listOf("Interrupted", "Abnormal", "Delayed", "Suspended", "Postponed", "Full time", "End of day", "Not started")) {
            assertThat(parse(game.replace("3rd quarter", phase))).isEmpty()
        }
        assertThat(parse(game.replace("2026-12-25", "2026-12-01"))).isEmpty()
    }

    @Test fun futureWeekQueriesEachLeagueByUtcDateAndSkipsLiveRequests() {
        val from = Instant.parse("2026-12-27T05:00:00Z")
        val week = scoreQueries(ProviderEventRequest(from, from.plusSeconds(7 * 86400)), now)
        assertThat(week).hasSize(24)
        assertThat(week.first().route).isEqualTo("fixtures/?sport=football&date=2026-12-27&competition=english-premier-league")
        assertThat(week.last().route).contains("date=2027-01-03")
        val current = scoreQueries(ProviderEventRequest(now.minusSeconds(3600), now.plusSeconds(1)), now)
        assertThat(current.map { it.route }).contains("basketball/live/")
        assertThat(current).hasSize(7)
    }

    @Test fun productionRequiresVisibleLinkSupport() {
        val factory = SportScoreFactory(SportsProviderHttpClient("Test"))
        assertThat(SportsProviderRegistry(listOf(factory)).descriptor(SCOREBOARD_ID)).isNull()
        val registry = SportsProviderRegistry(listOf(factory),
            SportsProviderReleasePolicy(attributionSupportedTypes = setOf(SCOREBOARD_ID)))
        val account = registry.create(SportsProviderConfig(SCOREBOARD_ID, SCOREBOARD_ID))
        assertThat(account).isInstanceOf(EventProvider::class.java)
        assertThat(account).isInstanceOf(LiveScoreProvider::class.java)
        assertThat(account.descriptor.compliance?.attribution?.sourceUrl).isEqualTo("https://sportscore.com/")
    }
}
