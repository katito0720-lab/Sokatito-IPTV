package com.streamvault.data.sports.scoreboard

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.streamvault.data.sports.provider.SportsProviderHttpClient
import com.streamvault.domain.sports.provider.*
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl

const val SCOREBOARD_ID = "sportscore"
const val SPORT_SCORE_URL = "https://sportscore.com/"
private val sports = listOf("basketball", "football", "cricket", "tennis")
private val inactive = Regex("(?i)delay|postpon|abandon|cancel|interrupt|suspend|abnormal|finished|ended|walkover|end of day|retired|full time")
private val schedules = mapOf("english-premier-league" to "football",
    "national-basketball-association" to "basketball", "spanish-la-liga" to "football")
private val competitions = mapOf(
    "national-basketball-association" to "NBA",
    "women-s-national-basketball-association" to "WNBA",
    "english-premier-league" to "Premier League",
    "spanish-la-liga" to "La Liga",
)

internal data class Contest(val event: ProviderEvent, val score: ProviderScore?)

private fun JsonObject.text(key: String): String? = get(key)?.takeIf { it.isJsonPrimitive }
    ?.asString?.trim()?.takeIf { it.isNotEmpty() && it.length <= 140 }

internal fun contests(body: String, sport: String, now: Instant): List<Contest> {
    val root = JsonParser.parseString(body).asJsonObject
    if (root.text("sport") != sport || sport !in sports) return emptyList()
    val matches = root.get("matches")?.takeIf { it.isJsonArray }?.asJsonArray ?: return emptyList()
    return matches.take(100).mapNotNull { element ->
        val row = element.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
        val time = row.text("time") ?: return@mapNotNull null
        val start = runCatching { OffsetDateTime.parse(time).toInstant() }.getOrNull() ?: return@mapNotNull null
        val phase = row.text("status_text")
        if (inactive.containsMatchIn(phase.orEmpty())) return@mapNotNull null
        val state = when (row.text("status")) {
            "live" -> if (!phase.equals("Not started", true) && start <= now && start > now.minusSeconds(if (sport == "cricket") 432000 else 43200))
                ProviderGameState.LIVE else return@mapNotNull null
            "upcoming" -> if (start > now) ProviderGameState.SCHEDULED else return@mapNotNull null
            else -> return@mapNotNull null
        }
        val home = row.text("home") ?: return@mapNotNull null
        val away = row.text("away") ?: return@mapNotNull null
        if (home.equals(away, true)) return@mapNotNull null
        val slug = row.text("competition_slug")
        val league = competitions[slug] ?: row.text("competition") ?: return@mapNotNull null
        val identity = listOf(slug ?: league, home, away).joinToString("|")
        val id = "$sport:${start.epochSecond}:${java.util.UUID.nameUUIDFromBytes(identity.toByteArray())}"
        val teams = listOf(ProviderCompetitor(home), ProviderCompetitor(away))
        val live = state == ProviderGameState.LIVE
        val status = ProviderGameStatus(state, detail = if (live) row.text("live_minute") ?: phase else null, updatedAt = now)
        val event = ProviderEvent(id, sport, ProviderLeague(league, slug, sport), "$home vs $away",
            teams, eventStart = start, status = status)
        val score = if (live) ProviderScore(id, listOf(
            ProviderCompetitorScore(teams[0], row.text("home_score")),
            ProviderCompetitorScore(teams[1], row.text("away_score")),
        ), status, now) else null
        Contest(event, score)
    }
}

internal data class ScoreQuery(val sport: String, val day: LocalDate? = null, val league: String? = null) {
    val route get() = if (day == null) "$sport/live/" else "fixtures/?sport=$sport&date=$day&competition=$league"
}

internal fun scoreQueries(request: ProviderEventRequest, now: Instant): List<ScoreQuery> = buildList {
    val today = now.atZone(ZoneOffset.UTC).toLocalDate()
    val first = maxOf(request.from.atZone(ZoneOffset.UTC).toLocalDate(), today)
    val last = minOf(request.until.minusNanos(1).atZone(ZoneOffset.UTC).toLocalDate(), today.plusDays(8))
    // A daily list can fill up before the top leagues kick off. Query these separately.
    var date = first
    while (date <= last) {
        schedules.forEach { (league, sport) ->
            if (request.leagueId == null || request.leagueId == league) add(ScoreQuery(sport, date, league))
        }
        date = date.plusDays(1)
    }
    if (request.from <= now) sports.forEach { add(ScoreQuery(it)) }
}

/** Only public sport, date and competition identifiers leave the device. */
@Singleton
class SportScoreFactory @Inject constructor(private val client: SportsProviderHttpClient) : SportsProviderFactory {
    override val descriptor = SportsProviderDescriptor(
        typeId = SCOREBOARD_ID, displayName = "SportScore", auth = SportsProviderAuth.None,
        capabilities = setOf(SportsCapability.EVENTS, SportsCapability.LIVE_SCORES),
        compliance = ProviderComplianceInfo(
            termsUrl = "https://sportscore.com/developers/terms/",
            documentationUrl = "https://sportscore.com/developers/",
            reviewedAt = LocalDate.of(2026, 12, 26),
            attribution = ProviderAttribution("SportScore", SPORT_SCORE_URL),
            appStoreAllowed = true,
            commercialUseStatus = CommercialUseStatus.PERMITTED,
            releaseGate = ProviderReleaseGate.REQUIRES_ATTRIBUTION,
        ),
    )
    private data class Snapshot(val rows: List<Contest>, val expires: Instant)
    private val snapshots = ConcurrentHashMap<String, Snapshot>()
    private val slots = Semaphore(4)

    private suspend fun games(query: ScoreQuery, now: Instant): List<Contest> = slots.withPermit {
        val future = query.day?.isAfter(now.atZone(ZoneOffset.UTC).toLocalDate()) == true
        val key = query.route + if (future) "#future" else ""
        snapshots[key]?.takeIf { now < it.expires }?.let { return@withPermit it.rows }
        val result = withTimeoutOrNull(4500L) {
            client.get("${SPORT_SCORE_URL}api/v1/${query.route}".toHttpUrl(),
                SportsProviderAuth.None, null) { body -> contests(body, query.sport, now) }
        }
        val rows = (result as? SportsProviderResult.Success)?.value.orEmpty().filter {
            query.league == null || it.event.league?.id == query.league
        }
        val expiry = if (result is SportsProviderResult.Success) now.plusSeconds(if (future) 3600 else 75)
            else maxOf(now.plusSeconds(120), (result as? SportsProviderResult.Failure)?.retryAt ?: now)
        snapshots[key] = Snapshot(rows, expiry)
        rows
    }

    override fun create(config: SportsProviderConfig): SportsProvider = object : EventProvider, LiveScoreProvider {
        override val instanceId = config.instanceId
        override val descriptor = this@SportScoreFactory.descriptor

        override suspend fun events(request: ProviderEventRequest): SportsProviderResult<ProviderBatch<ProviderEvent>> {
            val now = Instant.now()
            snapshots.entries.forEach { if (it.value.expires < now) snapshots.remove(it.key, it.value) }
            val events = coroutineScope { scoreQueries(request, now).map { async { games(it, now) } }.awaitAll() }
                .flatten().map { it.event }.distinctBy { it.providerEventId }.filter {
                    (request.leagueId == null || it.league?.id == request.leagueId) &&
                        it.eventStart?.let { date -> date >= request.from && date < request.until } == true
                }
            return SportsProviderResult.Success(ProviderBatch(events))
        }

        override suspend fun liveScores(request: ProviderScoreRequest): SportsProviderResult<ProviderBatch<ProviderScore>> {
            val now = Instant.now()
            val scores = snapshots.values.filter { now < it.expires.plusSeconds(30) }
                .flatMap { it.rows }.mapNotNull { it.score }.filter { it.providerEventId in request.eventIds }
                .distinctBy { it.providerEventId }
            return SportsProviderResult.Success(ProviderBatch(scores))
        }
    }
}
