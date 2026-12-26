package com.streamvault.feature.live.sports

import com.streamvault.core.navigation.AppDestination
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

internal fun SportsEvent.preferredLiveBroadcast(nowMillis: Long): SportsBroadcast? {
    val confirmed = isLiveAt(nowMillis)
    if (!confirmed && (provenance.status != null || nowMillis !in startTime until endTime ||
        eventType !in setOf(SportsEventType.LIVE_EVENT, SportsEventType.SCHEDULED_EVENT))) return null
    return broadcastsForPresentation().firstOrNull { broadcast ->
        val channel = broadcast.channel
        if (channel.isAdult || channel.isUserProtected || channel.streamUrl.isBlank()) return@firstOrNull false
        val program = broadcast.guideProgram
        if (!confirmed && (program == null || broadcast.fallbackMatch != null)) return@firstOrNull false
        if (program != null) return@firstOrNull nowMillis >= program.startTime && nowMillis < program.endTime
        if (guideDestinationFor(broadcast, nowMillis) != null) return@firstOrNull false
        broadcast.channelIdentityKey() == rememberedChannelKey || broadcast.fallbackMatch?.reasons?.any {
            it == SportsChannelMatchReason.TEAM_FEED || it == SportsChannelMatchReason.BROADCASTER || it == SportsChannelMatchReason.TEAM_PAIR ||
                it == SportsChannelMatchReason.FIGHTER_PAIR || it == SportsChannelMatchReason.EVENT_NAME
        } == true
    }
}

private val sportsNetworks = Regex("""(?i)\b(?:ESPN\d*|FS[12]|TNT SPORTS|BEIN SPORTS|SKY SPORTS|CBS SPORTS|NFL NETWORK|NBA TV)\b""")

/** A national network may carry regional games. A programme naming both teams resolves that ambiguity. */
internal fun SportsEvent.rankLiveChoices(guide: Map<Long, Program>, shared: Set<String>): SportsEvent {
    val leagueWords = leagueInfo?.aliases.orEmpty() + listOfNotNull(league?.let(SportsTextNormalizer::normalize))
    val teamNames = competitors.map { SportsAliasRegistry.aliasesForCanonical(it.canonicalName) }
    val ranked = broadcasts.mapNotNull { broadcast ->
        val team = SportsChannelFallbackMatcher.dedicatedTeamIndex(this, broadcast.channel)
        val match = broadcast.fallbackMatch ?: return@mapNotNull (if (team == null) 0 else -4 + team) to broadcast
        val program = guide[broadcast.channel.id]
        val title = program?.title.orEmpty()
        val heading = " ${SportsTextNormalizer.normalize(title)} "
        val text = heading + SportsTextNormalizer.normalize(program?.description.orEmpty()) + " "
        fun namesBothTeams(value: String) = teamNames.size == 2 &&
            teamNames.all { names -> names.any { " $it " in value } }
        val teams = namesBothTeams(text)
        val pair = SportsChannelMatchReason.TEAM_PAIR in match.reasons ||
            SportsChannelMatchReason.FIGHTER_PAIR in match.reasons
        if (broadcast.channelIdentityKey() in shared && !teams && !pair) return@mapNotNull null
        if (listOf("replay", "highlights", "postgame", "pregame").any { title.contains(it, ignoreCase = true) }) {
            return@mapNotNull null
        }
        // Listed sports networks outrank generic affiliate schedules and recycled event slots.
        val network = SportsChannelMatchReason.BROADCASTER in match.reasons
        val dedicated = network && sportsNetworks.containsMatchIn(broadcast.channel.name)
        val leagueCoverage = leagueWords.any { it.isNotBlank() && " $it " in text }
        val rank = when {
            team != null && (teams || program == null || (leagueCoverage && SportsEventParser.extractMatchup(title) == null)) -> -4 + team
            team != null -> return@mapNotNull null
            dedicated && teams -> -1
            namesBothTeams(heading) -> 0
            !teams && program != null && SportsEventParser.extractMatchup(title) != null -> return@mapNotNull null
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
