package com.streamvault.feature.live.sports

import com.streamvault.core.navigation.SportsScoreboard

internal data class TeamMark(val url: String, val rgb: Int, val league: String, val id: String)

// Local lookup only. Never send provider names, programme titles or search terms to a logo service.
// ESPN team directory fields: logo path, primary colour, display name and optional short name.
// https://site.api.espn.com/apis/site/v2/sports/{sport}/{league}/teams
internal object SportsTeamMarks {
    private val identities = buildMap<Pair<SportType, String>, TeamMark?> {
        directory().lineSequence().filter { it.isNotBlank() }.forEach { line ->
            val fields = line.split('|')
            val sport = when (fields[0]) {
                "nba", "wnba" -> SportType.BASKETBALL
                "soccer" -> SportType.FOOTBALL
                "nhl" -> SportType.HOCKEY
                "mlb" -> SportType.BASEBALL
                "nfl" -> SportType.AMERICAN_FOOTBALL
                else -> return@forEach
            }
            val mark = TeamMark("https://a.espncdn.com/i/teamlogos/${fields[0]}/500/${fields[1]}.png",
                fields[2].toInt(16), fields[0], fields[1].uppercase())
            for (name in fields.drop(3)) {
                val key = sport to keyFor(sport, name)
                if (key.second.isNotBlank()) {
                    // A shared nickname is insufficient to identify one club.
                    put(key, if (containsKey(key) && get(key) != mark) null else mark)
                }
            }
        }
    }

    private fun keyFor(sport: SportType, name: String): String {
        val plain = SportsTextNormalizer.normalize(name)
        return when (sport) {
            SportType.FOOTBALL -> SportsAliasRegistry.normalizeTeamName(name)
            SportType.BASKETBALL -> when (plain) {
                "la clippers", "la lakers", "gs warriors", "golden state" -> SportsAliasRegistry.normalizeTeamName(name)
                else -> plain
            }
            else -> plain
        }
    }

    fun find(sport: SportType, name: String): TeamMark? = identities[sport to keyFor(sport, name)]

    private val footballCodes = mapOf(
        "349" to "BOU", "359" to "ARS", "362" to "AVL", "337" to "BRE", "331" to "BHA",
        "363" to "CHE", "388" to "COV", "384" to "CRY", "368" to "EVE", "370" to "FUL",
        "306" to "HUL", "373" to "IPS", "357" to "LEE", "364" to "LIV", "382" to "MCI",
        "360" to "MUN", "361" to "NEW", "393" to "NFO", "366" to "SUN", "367" to "TOT",
        "379" to "BUR", "376" to "SOU", "371" to "WHU", "380" to "WOL", "3751" to "ELC",
        "96" to "ALA", "93" to "ATH", "1068" to "ATM", "83" to "BAR", "85" to "CEL",
        "90" to "DEP", "88" to "ESP", "2922" to "GET", "1538" to "LEV", "99" to "MAL",
        "97" to "OSA", "87" to "RAC", "101" to "RAY", "244" to "BET", "86" to "RMA",
        "89" to "RSO", "243" to "SEV", "94" to "VAL", "102" to "VIL",
    )

    private val broadcastCodes by lazy {
        identities.values.filterNotNull().distinct().groupBy { it.league }.mapValues { (league, clubs) ->
            buildMap<String, String> {
                for (club in clubs) {
                    val code = if (league == "soccer") footballCodes[club.id] ?: continue else club.id
                    put(code, club.id)
                }
                if (league == "nba") putAll(mapOf("GSW" to "GS", "NYK" to "NY", "NOP" to "NO",
                    "SAS" to "SA", "UTA" to "UTAH", "WAS" to "WSH", "BRK" to "BKN", "PHO" to "PHX"))
                if (league == "nhl") putAll(mapOf("LAK" to "LA", "NJD" to "NJ", "TBL" to "TB", "SJS" to "SJ"))
                if (league == "nfl") put("WAS", "WSH")
            }
        }
    }

    fun scoreboard(sport: SportType, competitors: List<SportsCompetitor>): SportsScoreboard? {
        if (competitors.size != 2) return null
        val teams = competitors.map { find(sport, it.displayName) ?: find(sport, it.canonicalName) ?: return null }
        val league = teams.first().league
        if (teams.last().league != league || teams.first() == teams.last()) return null
        val codes = broadcastCodes[league] ?: return null
        if (teams.any { it.id !in codes.values }) return null
        return SportsScoreboard(teams.map { it.id }.toSet(), codes)
    }

    private fun directory() = """
mlb|ari|aa182c|Arizona Diamondbacks|Diamondbacks
mlb|ath|003831|Athletics
mlb|atl|0c2340|Atlanta Braves|Braves
mlb|bal|df4601|Baltimore Orioles|Orioles
mlb|bos|0d2b56|Boston Red Sox|Red Sox
mlb|chc|0e3386|Chicago Cubs|Cubs
mlb|chw|000000|Chicago White Sox|White Sox
mlb|cin|c6011f|Cincinnati Reds|Reds
mlb|cle|002b5c|Cleveland Guardians|Guardians
mlb|col|33006f|Colorado Rockies|Rockies
mlb|det|0a2240|Detroit Tigers|Tigers
mlb|hou|002d62|Houston Astros|Astros
mlb|kc|004687|Kansas City Royals|Royals
mlb|laa|ba0021|Los Angeles Angels|Angels
mlb|lad|005a9c|Los Angeles Dodgers|Dodgers
mlb|mia|00a3e0|Miami Marlins|Marlins
mlb|mil|13294b|Milwaukee Brewers|Brewers
mlb|min|031f40|Minnesota Twins|Twins
mlb|nym|002d72|New York Mets|Mets
mlb|nyy|132448|New York Yankees|Yankees
mlb|phi|e81828|Philadelphia Phillies|Phillies
mlb|pit|000000|Pittsburgh Pirates|Pirates
mlb|sd|2f241d|San Diego Padres|Padres
mlb|sf|000000|San Francisco Giants|Giants
mlb|sea|005c5c|Seattle Mariners|Mariners
mlb|stl|be0a14|St. Louis Cardinals|Cardinals
mlb|tb|092c5c|Tampa Bay Rays|Rays
mlb|tex|003278|Texas Rangers|Rangers
mlb|tor|134a8e|Toronto Blue Jays|Blue Jays
mlb|wsh|ab0003|Washington Nationals|Nationals
nba|atl|c8102e|Atlanta Hawks|Hawks
nba|bos|008348|Boston Celtics|Celtics
nba|bkn|000000|Brooklyn Nets|Nets
nba|cha|008ca8|Charlotte Hornets|Hornets
nba|chi|ce1141|Chicago Bulls|Bulls
nba|cle|860038|Cleveland Cavaliers|Cavaliers
nba|dal|0064b1|Dallas Mavericks|Mavericks
nba|den|0e2240|Denver Nuggets|Nuggets
nba|det|1d428a|Detroit Pistons|Pistons
nba|gs|fdb927|Golden State Warriors|Warriors
nba|hou|ce0e2d|Houston Rockets|Rockets
nba|ind|0c2340|Indiana Pacers|Pacers
nba|lac|12173f|LA Clippers|Clippers
nba|lal|552583|Los Angeles Lakers|Lakers
nba|mem|5d76a9|Memphis Grizzlies|Grizzlies
nba|mia|98002e|Miami Heat|Heat
nba|mil|00471b|Milwaukee Bucks|Bucks
nba|min|266092|Minnesota Timberwolves|Timberwolves
nba|no|0a2240|New Orleans Pelicans|Pelicans
nba|ny|1d428a|New York Knicks|Knicks
nba|okc|007ac1|Oklahoma City Thunder|Thunder
nba|orl|0150b5|Orlando Magic|Magic
nba|phi|1d428a|Philadelphia 76ers|76ers
nba|phx|29127a|Phoenix Suns|Suns
nba|por|e03a3e|Portland Trail Blazers|Trail Blazers
nba|sac|5a2d81|Sacramento Kings|Kings
nba|sa|000000|San Antonio Spurs|Spurs
nba|tor|d91244|Toronto Raptors|Raptors
nba|utah|4e008e|Utah Jazz|Jazz
nba|wsh|e31837|Washington Wizards|Wizards
wnba|atl|e31837|Atlanta Dream|Dream
wnba|chi|5091cd|Chicago Sky|Sky
wnba|dal|002b5c|Dallas Wings|Wings
wnba|gs|b38fcf|Golden State Valkyries|Valkyries
wnba|hou|ce0e2d|Houston Comets|Comets
wnba|ind|002d62|Indiana Fever|Fever
wnba|lv|a7a8aa|Las Vegas Aces|Aces
wnba|la|552583|Los Angeles Sparks|Sparks
wnba|min|266092|Minnesota Lynx|Lynx
wnba|ny|86cebc|New York Liberty|Liberty
wnba|phx|3c286e|Phoenix Mercury|Mercury
wnba|por|cee5eb|Portland Fire|Fire
wnba|sea|2c5235|Seattle Storm|Storm
wnba|tor|33476D|Toronto Tempo|Tempo
wnba|wsh|e03a3e|Washington Mystics|Mystics
nfl|ari|a40227|Arizona Cardinals|Cardinals
nfl|atl|a71930|Atlanta Falcons|Falcons
nfl|bal|29126f|Baltimore Ravens|Ravens
nfl|buf|00338d|Buffalo Bills|Bills
nfl|car|0085ca|Carolina Panthers|Panthers
nfl|chi|0b1c3a|Chicago Bears|Bears
nfl|cin|fb4f14|Cincinnati Bengals|Bengals
nfl|cle|472a08|Cleveland Browns|Browns
nfl|dal|002a5c|Dallas Cowboys|Cowboys
nfl|den|0a2343|Denver Broncos|Broncos
nfl|det|0076b6|Detroit Lions|Lions
nfl|gb|204e32|Green Bay Packers|Packers
nfl|hou|021018|Houston Texans|Texans
nfl|ind|003b75|Indianapolis Colts|Colts
nfl|jax|007487|Jacksonville Jaguars|Jaguars
nfl|kc|e31837|Kansas City Chiefs|Chiefs
nfl|lv|000000|Las Vegas Raiders|Raiders
nfl|lac|0080c6|Los Angeles Chargers|Chargers
nfl|lar|003594|Los Angeles Rams|Rams
nfl|mia|008e97|Miami Dolphins|Dolphins
nfl|min|4f2683|Minnesota Vikings|Vikings
nfl|ne|002a5c|New England Patriots|Patriots
nfl|no|d3bc8d|New Orleans Saints|Saints
nfl|nyg|003c7f|New York Giants|Giants
nfl|nyj|115740|New York Jets|Jets
nfl|phi|06424d|Philadelphia Eagles|Eagles
nfl|pit|000000|Pittsburgh Steelers|Steelers
nfl|sf|aa0000|San Francisco 49ers|49ers
nfl|sea|002a5c|Seattle Seahawks|Seahawks
nfl|tb|bd1c36|Tampa Bay Buccaneers|Buccaneers
nfl|ten|4495d2|Tennessee Titans|Titans
nfl|wsh|5a1414|Washington Commanders|Commanders
nhl|ana|fc4c02|Anaheim Ducks|Ducks
nhl|bos|231f20|Boston Bruins|Bruins
nhl|buf|00468b|Buffalo Sabres|Sabres
nhl|cgy|dd1a32|Calgary Flames|Flames
nhl|car|e30426|Carolina Hurricanes|Hurricanes
nhl|chi|e31937|Chicago Blackhawks|Blackhawks
nhl|col|860038|Colorado Avalanche|Avalanche
nhl|cbj|002d62|Columbus Blue Jackets|Blue Jackets
nhl|dal|20864c|Dallas Stars|Stars
nhl|det|e30526|Detroit Red Wings|Red Wings
nhl|edm|00205b|Edmonton Oilers|Oilers
nhl|fla|e51937|Florida Panthers|Panthers
nhl|la|121212|Los Angeles Kings|Kings
nhl|min|124734|Minnesota Wild|Wild
nhl|mtl|c41230|Montreal Canadiens|Canadiens
nhl|nsh|fdba31|Nashville Predators|Predators
nhl|nj|e30b2b|New Jersey Devils|Devils
nhl|nyi|00529b|New York Islanders|Islanders
nhl|nyr|0056ae|New York Rangers|Rangers
nhl|ott|dd1a32|Ottawa Senators|Senators
nhl|phi|fe5823|Philadelphia Flyers|Flyers
nhl|pit|000000|Pittsburgh Penguins|Penguins
nhl|sj|00788a|San Jose Sharks|Sharks
nhl|sea|000d33|Seattle Kraken|Kraken
nhl|stl|0070b9|St. Louis Blues|Blues
nhl|tb|003e7e|Tampa Bay Lightning|Lightning
nhl|tor|003e7e|Toronto Maple Leafs|Maple Leafs
nhl|utah|000000|Utah Mammoth|Mammoth
nhl|van|003e7e|Vancouver Canucks|Canucks
nhl|vgk|344043|Vegas Golden Knights|Golden Knights
nhl|wsh|d71830|Washington Capitals|Capitals
nhl|wpg|002d62|Winnipeg Jets|Jets
soccer|349|f42727|AFC Bournemouth|Bournemouth
soccer|359|e20520|Arsenal
soccer|362|660e36|Aston Villa
soccer|337|f42727|Brentford
soccer|331|0606fa|Brighton & Hove Albion|Brighton
soccer|363|144992|Chelsea
soccer|388|87cced|Coventry City|Coventry
soccer|384|0202fb|Crystal Palace|C Palace
soccer|368|0606fa|Everton
soccer|370|ffffff|Fulham
soccer|306|f28800|Hull City|Hull
soccer|373|0000fa|Ipswich Town|Ipswich
soccer|357|ffffff|Leeds United|Leeds
soccer|364|d11317|Liverpool
soccer|382|99c5ea|Manchester City|Man City
soccer|360|da020e|Manchester United|Man Utd
soccer|361|000000|Newcastle United|Newcastle
soccer|393|c8102e|Nottingham Forest|Nottm Forest
soccer|366|EB172B|Sunderland
soccer|367|ffffff|Tottenham Hotspur|Spurs
soccer|392|0000fa|Birmingham City|Birmingham
soccer|365|0000fa|Blackburn Rovers|Blackburn
soccer|358|ffffff|Bolton Wanderers|Bolton
soccer|333|f42727|Bristol City
soccer|379|6C1D45|Burnley
soccer|347|0000fa|Cardiff City|Cardiff
soccer|372|C8142F|Charlton Athletic|Charlton
soccer|374|ffffff|Derby County|Derby
soccer|314|C8142F|Lincoln City
soccer|369|f42727|Middlesbrough|Boro
soccer|391|091453|Millwall
soccer|381|ffff00|Norwich City
soccer|385|0000fa|Portsmouth
soccer|394|ffffff|Preston North End|Preston
soccer|334|0000d4|Queens Park Rangers|QPR
soccer|398|f42727|Sheffield United|Sheffield Utd
soccer|376|ED1A3B|Southampton
soccer|336|f42727|Stoke City|Stoke
soccer|318|ffffff|Swansea City|Swansea
soccer|395|ffff00|Watford
soccer|383|091453|West Bromwich Albion|West Brom
soccer|371|7c2c3b|West Ham United|West Ham
soccer|380|fdb913|Wolverhampton Wanderers|Wolves
soccer|352|C8142F|Wrexham
soccer|96|0000ff|Alavés
soccer|93|C8142F|Athletic Club|Athletic
soccer|1068|ca3624|Atlético Madrid|Atlético
soccer|83|990000|Barcelona
soccer|85|6cace4|Celta Vigo|RC Celta de Vigo
soccer|90|3366CC|Deportivo|Deportivo La Coruña|Deportivo de La Coruña|RC Deportivo
soccer|3751|288A00|Elche
soccer|88|3366CC|Espanyol|RCD Espanyol|RCD Espanyol de Barcelona|Espanyol Barcelona
soccer|2922|0000ff|Getafe
soccer|1538|C8142F|Levante|Levante UD
soccer|99|b9e8f0|Málaga
soccer|97|cd0000|Osasuna
soccer|87|ffffff|Racing Santander|Racing de Santander|Real Racing Club de Santander
soccer|101|ffffff|Rayo Vallecano|Rayo
soccer|244|288A00|Real Betis|Betis
soccer|86|ffffff|Real Madrid
soccer|89|3366CC|Real Sociedad
soccer|243|ffffff|Sevilla
soccer|94|ffffff|Valencia
soccer|102|ffff00|Villarreal
soccer|172|ffffff|AJ Auxerre|Auxerre
soccer|174|E91514|AS Monaco|Monaco
soccer|7868|1a1a1a|Angers
soccer|6997|ef2f24|Brest
soccer|3236|011F68|Le Havre AC
soccer|2697|d62b11|Le Mans
soccer|175|E91514|Lens
soccer|166|c2051b|Lille
soccer|273|f46100|Lorient
soccer|167|ffffff|Lyon
soccer|176|ffffff|Marseille
soccer|2502|ef2f24|Nice
soccer|6851|000000|Paris FC
soccer|160|011F68|Paris Saint-Germain|PSG
soccer|169|ef2f24|Stade Rennais|Rennes
soccer|180|0000bf|Strasbourg
soccer|179|560080|Toulouse
soccer|170|0000bf|Troyes
soccer|598|DA0308|1. FC Union Berlin|Union Berlin
soccer|131|DA0308|Bayer Leverkusen|Leverkusen
soccer|132|dc052d|Bayern Munich|Bayern
soccer|124|ffee00|Borussia Dortmund|Dortmund
soccer|268|ffffff|Borussia Mönchengladbach|Gladbach
soccer|125|ffffff|Eintracht Frankfurt|Frankfurt
soccer|3841|ffffff|FC Augsburg|Augsburg
soccer|122|ffffff|FC Cologne|Cologne
soccer|127|1a26af|Hamburg SV|Hamburg
soccer|2950|DA0308|Mainz
soccer|11420|ffffff|RB Leipzig
soccer|126|DA0308|SC Freiburg|Freiburg
soccer|3307|0000dd|SC Paderborn 07|Paderborn
soccer|10388|000000|SV Elversberg|Elversberg
soccer|133|0000dd|Schalke 04|Schalke
soccer|7911|003399|TSG Hoffenheim|Hoffenheim
soccer|134|ffffff|VfB Stuttgart|Stuttgart
soccer|137|03915c|Werder Bremen|Bremen
soccer|103|e4002b|AC Milan|Milan
soccer|104|990a2c|AS Roma
soccer|105|1157bf|Atalanta
soccer|107|04043d|Bologna
soccer|2925|282846|Cagliari
soccer|2572|4169E1|Como
soccer|109|4c1d84|Fiorentina
soccer|4057|FACF08|Frosinone
soccer|3263|08305d|Genoa
soccer|110|00239c|Internazionale|Inter Milan
soccer|111|000000|Juventus
soccer|112|74bde7|Lazio
soccer|113|FCED0B|Lecce
soccer|4007|C8142F|Monza
soccer|114|0677d2|Napoli
soccer|115|19161D|Parma
soccer|3997|0fa653|Sassuolo
soccer|239|9f0000|Torino
soccer|118|19161D|Udinese
soccer|17530|000000|Venezia
soccer|18418|9d2235|Atlanta United FC|Atlanta
soccer|20906|00b140|Austin FC|Austin
soccer|9720|003da6|CF Montréal
soccer|21300|0085ca|Charlotte FC|Charlotte
soccer|182|7ccdef|Chicago Fire FC|Chicago
soccer|184|8a2432|Colorado Rapids|Colorado
soccer|183|000000|Columbus Crew|Columbus
soccer|193|000000|D.C. United
soccer|18267|003087|FC Cincinnati|Cincinnati
soccer|185|c6093b|FC Dallas|Dallas
soccer|6077|ff6b00|Houston Dynamo FC|Houston
soccer|20232|231f20|Inter Miami CF|Miami
soccer|187|00235d|LA Galaxy
soccer|18966|000000|LAFC
soccer|17362|000000|Minnesota United FC|Minnesota
soccer|18986|ece83a|Nashville SC|Nashville
soccer|189|022166|New England Revolution|New England
soccer|17606|9fd2ff|New York City FC|NYCFC
soccer|12011|60269e|Orlando City SC|Orlando
soccer|10739|051f31|Philadelphia Union|Philadelphia
soccer|9723|2c5234|Portland Timbers|Portland
soccer|4771|a32035|Real Salt Lake|Salt Lake
soccer|190|ba0c2f|Red Bull New York|Red Bull NY
soccer|22529|697a7C|San Diego FC|San Diego
soccer|191|003da6|San Jose Earthquakes|San Jose
soccer|9726|2dc84d|Seattle Sounders FC|Seattle
soccer|186|a7c6ed|Sporting Kansas City|Kansas City
soccer|21812|ec1458|St. Louis CITY SC|St. Louis
soccer|7318|aa182c|Toronto FC|Toronto
soccer|9727|ffffff|Vancouver Whitecaps|Vancouver
"""
}
