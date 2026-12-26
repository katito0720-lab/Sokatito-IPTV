package com.streamvault.data.sports.scoreboard

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.streamvault.data.sports.provider.SportsProviderHttpClient
import com.streamvault.domain.sports.provider.*
import java.time.Instant
import java.time.OffsetDateTime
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

const val SCOREBOARD_ID = "espn-scoreboard"

private val competitions = linkedMapOf(
    "basketball/nba" to "NBA", "soccer/eng.1" to "Premier League", "football/nfl" to "NFL",
    "soccer/esp.1" to "La Liga", "baseball/mlb" to "MLB", "hockey/nhl" to "NHL",
    "basketball/wnba" to "WNBA", "soccer/uefa.champions" to "UEFA Champions League",
    "soccer/uefa.europa" to "UEFA Europa League", "soccer/ger.1" to "Bundesliga",
    "soccer/ita.1" to "Serie A", "soccer/fra.1" to "Ligue 1", "soccer/eng.2" to "EFL Championship",
    "soccer/usa.1" to "Major League Soccer", "soccer/eng.fa" to "FA Cup",
    "soccer/fifa.world" to "FIFA World Cup", "football/college-football" to "College Football",
    "basketball/mens-college-basketball" to "College Basketball", "mma/ufc" to "UFC",
    "tennis/atp" to "ATP Tour", "tennis/wta" to "WTA Tour", "racing/f1" to "Formula 1",
    "golf/pga" to "PGA Tour", "rugby/164205" to "Rugby World Cup",
)

internal data class LiveContest(val event: ProviderEvent, val score: ProviderScore)

private fun JsonObject.text(key: String): String? =
    get(key)?.takeIf { it.isJsonPrimitive }?.asString?.trim()?.takeIf { it.isNotEmpty() }

private fun JsonObject.child(key: String) = get(key)?.takeIf { it.isJsonObject }?.asJsonObject
private fun JsonObject.rows(key: String) = get(key)?.takeIf { it.isJsonArray }?.asJsonArray
    ?.mapNotNull { it.takeIf { it.isJsonObject }?.asJsonObject }.orEmpty()

// Only the competition's in-progress state is evidence. Tournament dates and channel names are not.
internal fun liveContests(body: String, path: String, now: Instant): List<LiveContest> {
    val league = competitions.getValue(path)
    val sport = path.substringBefore('/')
    val events = JsonParser.parseString(body).asJsonObject.rows("events")
    return events.flatMap { event ->
        val matches = event.rows("competitions") + event.rows("groupings").flatMap { it.rows("competitions") }
        matches.mapNotNull match@{ match ->
            val status = match.child("status")?.child("type") ?: return@match null
            if (status.text("state") != "in" || status.text("completed") == "true") return@match null
            val phase = status.text("name").orEmpty()
            if (listOf("DELAY", "SUSPEND", "CANCEL", "POSTPON", "ABANDON", "FINAL", "FULL_TIME", "INTERRUPT")
                    .any(phase::contains)) return@match null
            val date = match.text("date") ?: event.text("date") ?: return@match null
            val start = runCatching { OffsetDateTime.parse(date).toInstant() }.getOrNull() ?: return@match null
            if (start > now || start < now.minusSeconds(if (sport == "golf") 5 * 86400L else 18 * 3600L)) return@match null
            val id = path + ":" + (match.text("id") ?: return@match null)
            val rows = match.rows("competitors")
            val participants = if (rows.size == 2) rows.mapNotNull { row ->
                val team = row.child("team") ?: row.child("athlete") ?: return@mapNotNull null
                val name = team.text("displayName") ?: team.text("name") ?: return@mapNotNull null
                ProviderCompetitorScore(ProviderCompetitor(name, team.text("id")), row.text("score"))
            } else emptyList()
            if (participants.size != 2 && sport !in setOf("racing", "golf")) return@match null
            val title = if (participants.size == 2) participants.joinToString(" vs ") { it.competitor.name }
                else event.text("name") ?: return@match null
            val networks = match.rows("broadcasts").filter { it.text("market") != "local" }.flatMap { broadcast ->
                broadcast.get("names")?.takeIf { it.isJsonArray }?.asJsonArray?.mapNotNull {
                    it.takeIf { it.isJsonPrimitive }?.asString?.trim()?.takeIf(String::isNotBlank)
                }.orEmpty()
            }.distinct()
            val state = ProviderGameStatus(ProviderGameState.LIVE,
                detail = status.text("shortDetail") ?: status.text("detail"), updatedAt = now)
            LiveContest(
                ProviderEvent(id, sport, ProviderLeague(league, path, sport), title,
                    participants.map { it.competitor }, eventStart = start, status = state,
                    broadcasters = networks.map { ProviderBroadcaster(it, country = "US") }),
                ProviderScore(id, participants, state, now),
            )
        }
    }
}

/** Public status data only. No channel names, TV service URLs or account data leave the device. */
@Singleton
class EspnScoreboardFactory @Inject constructor(private val client: SportsProviderHttpClient) : SportsProviderFactory {
    override val descriptor = SportsProviderDescriptor(
        typeId = SCOREBOARD_ID, displayName = "ESPN", auth = SportsProviderAuth.None,
        capabilities = setOf(SportsCapability.EVENTS, SportsCapability.LIVE_SCORES), isBeta = true,
    )
    private data class Snapshot(val games: List<LiveContest>, val expires: Instant)
    private val snapshots = ConcurrentHashMap<String, Snapshot>()
    private val slots = Semaphore(4)

    private suspend fun games(path: String, now: Instant): List<LiveContest> {
        snapshots[path]?.takeIf { now < it.expires }?.let { return it.games }
        return slots.withPermit {
            val response = withTimeoutOrNull(3500L) {
                client.get("https://site.api.espn.com/apis/site/v2/sports/$path/scoreboard".toHttpUrl(),
                    SportsProviderAuth.None, null) { body -> liveContests(body, path, now) }
            }
            val games = (response as? SportsProviderResult.Success)?.value.orEmpty()
            val expiry = when {
                response is SportsProviderResult.Failure -> response.retryAt ?: now.plusSeconds(120)
                games.isEmpty() -> now.plusSeconds(180)
                else -> now.plusSeconds(35)
            }
            snapshots[path] = Snapshot(games, expiry)
            games
        }
    }

    override fun create(config: SportsProviderConfig): SportsProvider = object : EventProvider, LiveScoreProvider {
        override val instanceId = config.instanceId
        override val descriptor = this@EspnScoreboardFactory.descriptor

        override suspend fun events(request: ProviderEventRequest): SportsProviderResult<ProviderBatch<ProviderEvent>> {
            val now = Instant.now()
            if (request.from > now) return SportsProviderResult.Success(ProviderBatch(emptyList()))
            val paths = competitions.keys.filter { request.leagueId == null || request.leagueId == it }
            val live = coroutineScope {
                val calls = paths.map { path -> async { games(path, now) } }
                withTimeoutOrNull(8000L) { calls.awaitAll() } ?: run {
                    calls.forEach { it.cancel() }
                    paths.map { path -> snapshots[path]?.takeIf { now < it.expires }?.games.orEmpty() }
                }
            }.flatten().map { it.event }.filter { it.eventStart?.let { date -> date >= request.from && date < request.until } == true }
            return SportsProviderResult.Success(ProviderBatch(live))
        }

        override suspend fun liveScores(request: ProviderScoreRequest): SportsProviderResult<ProviderBatch<ProviderScore>> {
            val scores = snapshots.values.flatMap { it.games }.map { it.score }
                .filter { it.providerEventId in request.eventIds }
            return SportsProviderResult.Success(ProviderBatch(scores))
        }
    }
}
