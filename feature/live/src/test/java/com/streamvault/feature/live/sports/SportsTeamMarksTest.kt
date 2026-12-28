package com.streamvault.feature.live.sports

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class SportsTeamMarksTest {
    @Test fun scoreboardsUseOnlyUnambiguousTeamsAndAliases() {
        fun board(sport: SportType, a: String, b: String) = SportsTeamMarks.scoreboard(sport,
            listOf(SportsCompetitor(a), SportsCompetitor(b)))
        val nba = checkNotNull(board(SportType.BASKETBALL, "Golden State Warriors", "Minnesota Timberwolves"))
        assertThat(nba.teams).containsExactly(nba.aliases["GSW"], nba.aliases["MIN"])
        val epl = checkNotNull(board(SportType.FOOTBALL, "Arsenal", "Chelsea"))
        assertThat(epl.teams).containsExactly(epl.aliases["ARS"], epl.aliases["CHE"])
        val liga = checkNotNull(board(SportType.FOOTBALL, "Real Madrid", "Barcelona"))
        assertThat(liga.teams).containsExactly(liga.aliases["RMA"], liga.aliases["BAR"])
        assertThat(board(SportType.BASKETBALL, "Suns", "Unknown")).isNull()
        assertThat(board(SportType.BASKETBALL, "LA Lakers", "Lakers")).isNull()
    }

    @Test fun spursAreDifferentTeamsAcrossSports() {
        assertThat(SportsTeamMarks.find(SportType.BASKETBALL, "Spurs")?.url).endsWith("/nba/500/sa.png")
        assertThat(SportsTeamMarks.find(SportType.FOOTBALL, "Spurs")?.url).endsWith("/soccer/500/367.png")
        assertThat(SportsTeamMarks.find(SportType.HOCKEY, "Spurs")).isNull()
    }

    @Test fun handlesGuideAliasesAndAccents() {
        val sport = SportType.FOOTBALL
        assertThat(SportsTeamMarks.find(sport, "Athletic Bilbao")?.url).endsWith("/soccer/500/93.png")
        assertThat(SportsTeamMarks.find(sport, "Atletico de Madrid")?.url).endsWith("/soccer/500/1068.png")
        assertThat(SportsTeamMarks.find(sport, "Man Utd")?.url).endsWith("/soccer/500/360.png")
        assertThat(SportsTeamMarks.find(sport, "RCD Espanyol de Barcelona")?.url).endsWith("/soccer/500/88.png")
        assertThat(SportsTeamMarks.find(SportType.BASKETBALL, "LA Lakers")?.url).endsWith("/nba/500/lal.png")
    }

    @Test fun noGuessingFromPartialNamesOrChannels() {
        assertThat(SportsTeamMarks.find(SportType.FOOTBALL, "Manchester")).isNull()
        assertThat(SportsTeamMarks.find(SportType.BASKETBALL, "NBA 01 | Atlanta Hawks")).isNull()
        assertThat(SportsTeamMarks.find(SportType.UNKNOWN, "Arsenal")).isNull()
    }
}
