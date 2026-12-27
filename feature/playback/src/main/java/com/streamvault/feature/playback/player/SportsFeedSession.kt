package com.streamvault.feature.playback.player

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.streamvault.core.navigation.SportsFeed
import com.streamvault.core.navigation.SportsPlaybackPlan
import kotlinx.coroutines.channels.Channel

/** Manual choices and automatic recovery share one owner of player.prepare(). */
internal class SportsFeedSession(val plan: SportsPlaybackPlan) {
    val feeds = (listOf(plan.first) + plan.backups).distinctBy { it.id }
    var activeId by mutableStateOf<Long?>(null)
    val requests = Channel<Long>(Channel.CONFLATED)

    fun choices(now: Long): List<SportsFeed> =
        feeds.filter { it.id == activeId || it.untilMillis > now }

    fun afterSelection(selected: Long, previous: Long): List<SportsFeed> =
        feeds.filterNot { it.id == selected }.sortedBy { it.id == previous }
}
