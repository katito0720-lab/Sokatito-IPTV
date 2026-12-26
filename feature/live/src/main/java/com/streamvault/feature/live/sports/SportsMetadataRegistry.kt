package com.streamvault.feature.live.sports

import java.text.Normalizer
import java.util.Locale

internal object SportsTextNormalizer {
    private val combiningMarkPattern = Regex("\\p{Mn}+")
    private val nonLetterOrNumberPattern = Regex("[^\\p{L}\\p{N}]+")
    private val whitespacePattern = Regex("\\s+")

    fun normalize(value: String): String {
        // Most playlist labels are ASCII. Avoid three Android regex matchers per channel.
        if (value.all { it.code < 128 }) return buildString(value.length) {
            var space = false
            for (c in value) {
                if (c.isLetterOrDigit()) {
                    if (space && isNotEmpty()) append(' ')
                    append(c.lowercaseChar())
                    space = false
                } else space = true
            }
        }
        return Normalizer.normalize(value, Normalizer.Form.NFD)
            .replace(combiningMarkPattern, "")
            .lowercase(Locale.ROOT)
            .replace(nonLetterOrNumberPattern, " ")
            .replace(whitespacePattern, " ")
            .trim()
    }
}

internal object SportsAliasRegistry {
    private val clubPrefixPattern = Regex("\\b(?:fc|cf|sc|ac|club)\\b")
    private val nonNameWordPattern = Regex("\\b(?:football|basketball|the)\\b")
    private val whitespacePattern = Regex("\\s+")
    private val aliases = mapOf(
        "barca" to "barcelona",
        "athletic club" to "athletic bilbao",
        "villareal" to "villarreal",
        "deportivo alaves" to "alaves",
        "ud almeria" to "almeria",
        "ud las palmas" to "las palmas",
        "rcd mallorca" to "mallorca",
        "ca osasuna" to "osasuna",
        "athletic club bilbao" to "athletic bilbao",
        "real betis balompie" to "real betis",
        "rc celta" to "celta vigo",
        "celta de vigo" to "celta vigo",
        "la clippers" to "los angeles clippers",
        "ipswich" to "ipswich town",
        "coventry" to "coventry city",
        "leeds" to "leeds united",
        "newcastle utd" to "newcastle united",
        "nottm forest" to "nottingham forest",
        "nott m forest" to "nottingham forest",
        "brighton" to "brighton hove albion",
        "brighton and hove albion" to "brighton hove albion",
        "bournemouth afc" to "bournemouth",
        "afc bournemouth" to "bournemouth",
        "tottenham" to "tottenham hotspur",
        "spurs" to "tottenham hotspur",
        "newcastle" to "newcastle united",
        "barca fc" to "barcelona",
        "man utd" to "manchester united",
        "man united" to "manchester united",
        "manchester utd" to "manchester united",
        "man u" to "manchester united",
        "mufc" to "manchester united",
        "manchester united" to "manchester united",
        "man city" to "manchester city",
        "manchester city" to "manchester city",
        "atleti" to "atletico madrid",
        "atletico de madrid" to "atletico madrid",
        "atletico madrid" to "atletico madrid",
        "psg" to "paris saint germain",
        "paris sg" to "paris saint germain",
        "paris saint germain" to "paris saint germain",
        "bayern" to "bayern munich",
        "bayern munchen" to "bayern munich",
        "bayern munich" to "bayern munich",
        "borussia dortmund" to "borussia dortmund",
        "bvb" to "borussia dortmund",
        "juve" to "juventus",
        "juventus" to "juventus",
        "inter milan" to "inter milan",
        "la lakers" to "los angeles lakers",
        "los angeles lakers" to "los angeles lakers",
        "gs warriors" to "golden state warriors",
        "golden state" to "golden state warriors",
        "golden state warriors" to "golden state warriors",
    )

    fun normalizeTeamName(value: String): String {
        val fullName = SportsTextNormalizer.normalize(value)
        // Some registered names, such as Athletic Club, include a meaningful club word.
        aliases[fullName]?.let { return it }
        val normalized = fullName.replace(clubPrefixPattern, " ")
            .replace(nonNameWordPattern, " ")
            .replace(whitespacePattern, " ")
            .trim()
        return aliases[normalized] ?: normalized
    }

    fun aliasesForCanonical(value: String): Set<String> {
        val canonical = normalizeTeamName(value)
        return buildSet {
            add(canonical)
            aliases.forEach { (alias, target) -> if (target == canonical) add(alias) }
        }
    }
}

internal data class SportsLeague(
    val id: String,
    val displayName: String,
    val sport: SportType,
    val aliases: Set<String>,
    val labelResource: Int? = null,
)

internal object SportsLeagueRegistry {
    private data class Definition(
        val displayName: String,
        val sport: SportType,
        val aliases: List<String>,
    )

    private val definitions = listOf(
        Definition("UEFA Champions League", SportType.FOOTBALL, listOf("UEFA Champions League", "Champions League", "UCL")),
        Definition("UEFA Europa League", SportType.FOOTBALL, listOf("UEFA Europa League", "Europa League", "UEL")),
        Definition(
            "UEFA Conference League",
            SportType.FOOTBALL,
            listOf("UEFA Conference League", "UEFA Europa Conference League", "Conference League", "UECL"),
        ),
        Definition(
            "EFL Championship",
            SportType.FOOTBALL,
            listOf(
                "EFL Championship", "English Football League Championship",
                "Sky Bet Championship", "SkyBet Championship",
                "EFL English Football League SkyBet Championship",
            ),
        ),
        Definition("Premier League", SportType.FOOTBALL, listOf("Premier League", "English Premier League", "EPL", "E.P.L.")),
        Definition("La Liga", SportType.FOOTBALL, listOf("La Liga", "LaLiga")),
        Definition("Serie A", SportType.FOOTBALL, listOf("Serie A")),
        Definition("Bundesliga", SportType.FOOTBALL, listOf("Bundesliga", "1 Bundesliga")),
        Definition("Ligue 1", SportType.FOOTBALL, listOf("Ligue 1")),
        Definition("FA Cup", SportType.FOOTBALL, listOf("FA Cup")),
        Definition("Eredivisie", SportType.FOOTBALL, listOf("Eredivisie")),
        Definition("Primeira Liga", SportType.FOOTBALL, listOf("Primeira Liga")),
        Definition("Major League Soccer", SportType.FOOTBALL, listOf("Major League Soccer", "MLS")),
        Definition("Liga MX", SportType.FOOTBALL, listOf("Liga MX")),
        Definition("Copa Libertadores", SportType.FOOTBALL, listOf("Copa Libertadores")),
        Definition("NBA", SportType.BASKETBALL, listOf("NBA")),
        Definition("WNBA", SportType.BASKETBALL, listOf("WNBA")),
        Definition("EuroLeague", SportType.BASKETBALL, listOf("EuroLeague", "Euro League")),
        Definition("LNB Pro A", SportType.BASKETBALL, listOf("LNB Pro A")),
        Definition("NFL", SportType.AMERICAN_FOOTBALL, listOf("NFL")),
        Definition("MLB", SportType.BASEBALL, listOf("MLB")),
        Definition("NHL", SportType.HOCKEY, listOf("NHL")),
        Definition("ATP Tour", SportType.TENNIS, listOf("ATP Tour", "ATP Masters")),
        Definition("WTA Tour", SportType.TENNIS, listOf("WTA Tour")),
        Definition("Wimbledon", SportType.TENNIS, listOf("Wimbledon")),
        Definition("Formula 1", SportType.MOTORSPORT, listOf("Formula 1", "Formula One", "F1")),
        Definition("NASCAR", SportType.MOTORSPORT, listOf("NASCAR")),
        Definition("MotoGP", SportType.MOTORSPORT, listOf("MotoGP")),
        Definition("UFC", SportType.MMA, listOf("UFC")),
        Definition("PGA Tour", SportType.GOLF, listOf("PGA Tour")),
        Definition("LPGA Tour", SportType.GOLF, listOf("LPGA Tour")),
        Definition("Indian Premier League", SportType.CRICKET, listOf("Indian Premier League", "IPL")),
        Definition("Six Nations", SportType.RUGBY, listOf("Six Nations", "Six Nations Championship")),
        Definition("World Surf League", SportType.OTHER, listOf("World Surf League", "WSL")),
    ).map { definition ->
        definition to definition.aliases.map(SportsTextNormalizer::normalize)
    }.sortedByDescending { (_, aliases) -> aliases.maxOf(String::length) }

    // Prefer the longest alias actually present, e.g. Indian Premier League over Premier League.
    private val leagueAliases = definitions.flatMap { definition ->
        val league = definition.toLeague()
        definition.second.map { alias -> " $alias " to league }
    }.sortedByDescending { it.first.length }

    fun detectChannelTag(text: String): SportsLeague? {
        val normalized = " ${SportsTextNormalizer.normalize(text)} "
        return leagueAliases.firstOrNull { (alias, _) -> alias in normalized }?.second
    }

    fun detect(text: String): SportsLeague? = detectNormalized(SportsTextNormalizer.normalize(text))

    fun detectNormalized(normalizedText: String): SportsLeague? {
        val searchableText = " " + normalizedText + " "
        return definitions.firstOrNull { (_, aliases) ->
            aliases.any { alias -> searchableText.contains(" $alias ") }
        }?.toLeague()
    }

    fun aliasesFor(displayName: String?): Set<String> {
        val normalized = displayName?.let(SportsTextNormalizer::normalize).orEmpty()
        if (normalized.isBlank()) return emptySet()
        return definitions.firstOrNull { (definition, aliases) ->
            SportsTextNormalizer.normalize(definition.displayName) == normalized ||
                aliases.any { alias -> alias == normalized }
        }?.toLeague()?.aliases.orEmpty()
    }

    private fun Pair<Definition, List<String>>.toLeague(): SportsLeague {
        val definition = first
        return SportsLeague(
            id = SportsTextNormalizer.normalize(definition.displayName).replace(' ', '-'),
            displayName = definition.displayName,
            sport = definition.sport,
            aliases = second.toSet(),
        )
    }
}
