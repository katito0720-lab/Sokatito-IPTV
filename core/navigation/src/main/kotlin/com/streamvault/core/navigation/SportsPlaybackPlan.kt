package com.streamvault.core.navigation

import java.io.Serializable

/** Only pass identities. The player looks up each feed again under current parental controls. */
data class SportsFeed(val id: Long, val name: String, val untilMillis: Long) : Serializable

/** Broadcast abbreviations are only meaningful within the current competition. */
data class SportsScoreboard(
    val teams: Set<String>,
    val aliases: Map<String, String>,
) : Serializable

data class SportsPlaybackPlan(
    val eventId: String,
    val providerId: Long,
    val profileId: Long?,
    val first: SportsFeed,
    val backups: List<SportsFeed>,
    val matchTitle: String,
    val scoreboard: SportsScoreboard? = null,
) : Serializable {
    val firstId: Long get() = first.id
}

/** A failure is local to one match. A temporary outage must not spoil the next fixture. */
object SportsFeedCooldown {
    private data class Key(val event: String, val provider: Long, val profile: Long?, val channel: Long)
    private val failures = linkedMapOf<Key, Long>()

    @Synchronized
    fun failed(event: String, provider: Long, profile: Long?, channel: Long, now: Long) {
        val key = Key(event, provider, profile, channel)
        failures.remove(key)
        failures[key] = now
        if (failures.size > 128) failures.remove(failures.keys.first())
    }

    @Synchronized
    fun recent(event: String, provider: Long, profile: Long?, channel: Long, now: Long): Boolean {
        val at = failures[Key(event, provider, profile, channel)] ?: return false
        return now - at in 0 until 120_000L
    }
}
