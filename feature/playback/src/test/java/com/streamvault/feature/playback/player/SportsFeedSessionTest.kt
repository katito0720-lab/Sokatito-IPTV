package com.streamvault.feature.playback.player

import com.streamvault.core.navigation.SportsFeed
import com.streamvault.core.navigation.SportsPlaybackPlan
import org.junit.Assert.assertEquals
import org.junit.Test

class SportsFeedSessionTest {
    private val home = SportsFeed(1, "Home HD", 4000)
    private val away = SportsFeed(2, "Away HD", 2000)
    private val local = SportsFeed(3, "Local", 3000)
    private val session = SportsFeedSession(
        SportsPlaybackPlan("game", 1, null, home, listOf(away, local, home), "Home vs Away"),
    )

    @Test fun canReturnToTheFirstFeedAfterSwitching() {
        session.activeId = away.id
        assertEquals(listOf(home, away, local), session.choices(1000))
        assertEquals(listOf(home, local), session.afterSelection(away.id, local.id))
    }

    @Test fun manualChoiceRearmsOtherFeedsAndPutsPreviousLast() {
        assertEquals(listOf(local, home), session.afterSelection(away.id, home.id))
        assertEquals(listOf(local, away), session.afterSelection(home.id, away.id))
    }

    @Test fun expiredAlternativesAreExcludedButCurrentChannelStaysVisible() {
        session.activeId = away.id
        assertEquals(listOf(home, away), session.choices(3000))
        session.activeId = home.id
        assertEquals(listOf(home), session.choices(3000))
    }

    @Test fun rapidChangesOnlyQueueTheLatestRequest() {
        session.requests.trySend(away.id)
        session.requests.trySend(local.id)
        assertEquals(local.id, session.requests.tryReceive().getOrNull())
        assertEquals(null, session.requests.tryReceive().getOrNull())
    }
}
