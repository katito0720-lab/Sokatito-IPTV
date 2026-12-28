package com.streamvault.feature.live.sports

import com.streamvault.core.navigation.AppDestination
import com.streamvault.core.navigation.SportsFeed
import com.streamvault.core.navigation.SportsFeedCooldown
import com.streamvault.core.navigation.SportsPlaybackPlan
import com.streamvault.domain.model.Program

internal fun SportsEvent.guideDestinationFor(
    broadcast: SportsBroadcast,
    nowMillis: Long,
): AppDestination.Guide? {
    val programmeStart = broadcast.guideProgram?.startTime ?: provenance.timing.eventStart?.toEpochMilli() ?: startTime
    if (programmeStart <= nowMillis) return null
    return AppDestination.Guide(
        categoryId = broadcast.channel.categoryId.takeIf { broadcast.combinedProfileId == null },
        anchorTimeMs = programmeStart,
        channelId = broadcast.channel.id.takeIf { broadcast.guideProgram != null },
    )
}

internal fun SportsEvent.preferredLiveBroadcast(nowMillis: Long): SportsBroadcast? =
    liveChoices(nowMillis).firstOrNull()

private fun SportsEvent.liveChoices(nowMillis: Long): List<SportsBroadcast> {
    val confirmed = isLiveAt(nowMillis)
    if (!confirmed && (provenance.status != null || nowMillis !in startTime until endTime ||
        eventType !in setOf(SportsEventType.LIVE_EVENT, SportsEventType.SCHEDULED_EVENT))) return emptyList()
    return broadcastsForPresentation().filter { broadcast ->
        val channel = broadcast.channel
        if (channel.isAdult || channel.isUserProtected || channel.streamUrl.isBlank()) return@filter false
        val program = broadcast.guideProgram
        if (program != null && nonLiveShow.containsMatchIn(program.title)) return@filter false
        if (!confirmed && (program == null || broadcast.fallbackMatch != null)) return@filter false
        if (program != null) return@filter nowMillis >= program.startTime && nowMillis < program.endTime
        if (guideDestinationFor(broadcast, nowMillis) != null) return@filter false
        broadcast.channelIdentityKey() == rememberedChannelKey || broadcast.fallbackMatch?.reasons?.any {
            it == SportsChannelMatchReason.TEAM_FEED || it == SportsChannelMatchReason.BROADCASTER || it == SportsChannelMatchReason.TEAM_PAIR ||
                it == SportsChannelMatchReason.FIGHTER_PAIR || it == SportsChannelMatchReason.EVENT_NAME
        } == true
    }.sortedBy { SportsFeedCooldown.recent(id, it.channel.providerId, it.combinedProfileId, it.channel.id, nowMillis) }
}

internal fun SportsEvent.withBackups(first: SportsBroadcast, now: Long): SportsBroadcast {
    val choices = liveChoices(now)
    if (choices.none { it.channelIdentityKey() == first.channelIdentityKey() }) return first
    fun SportsBroadcast.feed() = SportsFeed(channel.id, channel.name,
        guideProgram?.endTime ?: endTime.coerceAtLeast(now + 60_000L))
    val seen = mutableSetOf(first.channel.streamUrl)
    val backups = choices.asSequence().filter { choice ->
        choice.channel.providerId == first.channel.providerId && choice.combinedProfileId == first.combinedProfileId &&
            choice.channel.id != first.channel.id && seen.add(choice.channel.streamUrl)
    }.distinctBy { it.channel.id }.map { it.feed() }.take(7).toList()
    if (backups.isEmpty()) return first
    return first.copy(playbackPlan = SportsPlaybackPlan(id, first.channel.providerId, first.combinedProfileId,
        first.feed(), backups, title, SportsTeamMarks.scoreboard(sport, competitors)))
}

private val nonLiveShow = Regex("""(?i)\b(replays?|highlights?|post[ -]?game|pre[ -]?game|encore|repeat|rerun)\b""")
private val sportsNetworks = Regex("""(?i)\b(?:ESPN\d*|FS[12]|TNT SPORTS|BEIN SPORTS|SKY SPORTS|CBS SPORTS|NFL NETWORK|NBA TV)\b""")

/** A national network may carry regional games. A programme naming both teams resolves that ambiguity. */
internal fun SportsEvent.rankLiveChoices(guide: Map<Long, Program>, shared: Set<String>): SportsEvent {
    val leagueWords = leagueInfo?.aliases.orEmpty() + listOfNotNull(league?.let(SportsTextNormalizer::normalize))
    val teamNames = competitors.map { SportsAliasRegistry.aliasesForCanonical(it.canonicalName) }
    val ranked = broadcasts.mapNotNull { broadcast ->
        val team = SportsChannelFallbackMatcher.dedicatedTeamIndex(this, broadcast.channel)
        val match = broadcast.fallbackMatch
        val program = broadcast.guideProgram ?: guide[broadcast.channel.id]
        val title = program?.title.orEmpty()
        val heading = " ${SportsTextNormalizer.normalize(title)} "
        val text = heading + SportsTextNormalizer.normalize(program?.description.orEmpty()) + " "
        fun namesBothTeams(value: String) = teamNames.size == 2 &&
            teamNames.all { names -> names.any { " $it " in value } }
        val teams = namesBothTeams(text)
        if (nonLiveShow.containsMatchIn(title)) return@mapNotNull null
        if (teamNames.size == 2 && !teams && SportsEventParser.extractMatchup(title) != null) return@mapNotNull null
        if (match == null) return@mapNotNull (if (team == null) 0 else -4 + team) to broadcast
        val pair = SportsChannelMatchReason.TEAM_PAIR in match.reasons ||
            SportsChannelMatchReason.FIGHTER_PAIR in match.reasons
        if (broadcast.channelIdentityKey() in shared && !teams && !pair) return@mapNotNull null
        // Listed sports networks outrank generic affiliate schedules and recycled event slots.
        val network = SportsChannelMatchReason.BROADCASTER in match.reasons
        val dedicated = network && sportsNetworks.containsMatchIn(broadcast.channel.name)
        val leagueCoverage = leagueWords.any { it.isNotBlank() && " $it " in text }
        val rank = when {
            team != null && (teams || program == null || (leagueCoverage && SportsEventParser.extractMatchup(title) == null)) -> -4 + team
            team != null -> return@mapNotNull null
            dedicated && teams -> -1
            namesBothTeams(heading) -> 0
            dedicated && (program == null || leagueCoverage) -> 1
            teams -> 2
            pair && broadcast.channel.name.trimStart().startsWith("NEXT |", ignoreCase = true) -> 6
            pair && SportsChannelMatchReason.MATCHING_DATE in match.reasons -> 2
            pair -> 3
            leagueCoverage -> 4
            program == null -> 5
            else -> return@mapNotNull null
        }
        rank to broadcast.copy(guideProgram = program)
    }.sortedWith(compareBy<Pair<Int, SportsBroadcast>> { it.first }
        .thenBy { it.second.channel.errorCount }
        .thenByDescending { it.second.channel.name.startsWith("US|", ignoreCase = true) })
    return copy(broadcasts = ranked.map { it.second })
}

internal data class SportsReminderTarget(
    val providerId: Long,
    val channelName: String,
    val program: Program,
)

internal fun SportsBroadcast.reminderTarget(nowMillis: Long): SportsReminderTarget? {
    val program = guideProgram ?: return null
    val providerId = program.providerId.takeIf { it > 0L } ?: channel.providerId
    return if (providerId > 0L && program.channelId.isNotBlank() && program.startTime > nowMillis) {
        SportsReminderTarget(providerId, channel.name, program)
    } else null
}
