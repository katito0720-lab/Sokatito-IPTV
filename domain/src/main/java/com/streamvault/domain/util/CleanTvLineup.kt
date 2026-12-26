package com.streamvault.domain.util

import com.streamvault.domain.model.Channel
import com.streamvault.domain.model.LiveChannelVariant
import com.streamvault.domain.model.LiveChannelVariantAttributes
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import kotlin.math.abs

enum class CleanTvSection {
    BROADCAST, NEWS, SPORTS, KIDS, MOVIES, OTHER, EVENTS, ALWAYS_ON,
}

/** A presentation of the caller's visible raw rows. All playback IDs still belong to the provider. */
object CleanTvLineup {
    private val qualityTags = mapOf(
        "8K" to 4320, "4K" to 2160, "UHD" to 2160, "ULTRAHD" to 2160,
        "2K" to 1440, "QHD" to 1440, "FHD" to 1080, "FULLHD" to 1080,
        "HD" to 720, "SD" to 576,
        "2160P" to 2160, "2160I" to 2160, "1440P" to 1440, "1440I" to 1440,
        "1080P" to 1080, "1080I" to 1080, "720P" to 720, "720I" to 720,
        "576P" to 576, "576I" to 576, "480P" to 480, "480I" to 480,
    )
    private val otherTags = setOf(
        "H264", "H265", "HEVC", "AV1", "HDR10", "HDR", "BACKUP", "ALTERNATE", "VIP", "HLS",
        "24FPS", "25FPS", "30FPS", "50FPS", "60FPS",
    )
    private val multiWordTags = Regex("""(?i)\b(full|ultra)\s+hd\b|\b(24|25|30|50|60)\s+fps\b|\bh\.26[45]\b""")
    private val special = Regex(
        """(?i)\b(24\s*[/x-]\s*7|24\s*hours?|ppv\d*|pay[\s-]*per[\s-]*view|live\s*events?\d*|sports\s*events?|fight\s*pass)\b|^(?:live|next|end)\s*\||\s+vs?\.?\s+""",
    )
    private val inactive = Regex("""(?i)^(?:end\s*\||no event streaming)|\b(?:no events?|offline|off air|event ended|coming soon|no games?)\s*$""")
    private val networks = listOf("ABC", "CBS", "FOX", "PBS", "NBC")
    private val datedSlot = Regex("""\b(20\d\d)[/-](\d{1,2})[/-](\d{1,2})\b|\b(\d{1,2})/(\d{1,2})/(20\d\d)\b""")
    private val months = listOf("JAN", "FEB", "MAR", "APR", "MAY", "JUN", "JUL", "AUG", "SEP", "OCT", "NOV", "DEC")
    private val monthPattern = months.joinToString("|")
    private val monthDay = Regex("""\b(?:(\d{1,2})\s+($monthPattern)|($monthPattern)\s+(\d{1,2}))\b(?:,?\s+(20\d\d)\b)?""")

    private data class StationKey(val providerId: Long, val section: CleanTvSection, val name: String)
    private class Feed(val channel: Channel, val label: String, val height: Int) {
        var copies: MutableList<Feed>? = null
    }
    private data class Station(val channel: Channel, val rank: Int, val sortName: String)

    fun build(channels: List<Channel>, nowMillis: Long): Map<CleanTvSection, List<Channel>> {
        val today = Instant.ofEpochMilli(nowMillis).atZone(ZoneId.systemDefault()).toLocalDate()
        val categories = hashMapOf<String, CleanTvSection>()
        val groups = HashMap<StationKey, Feed>(channels.size)
        for (channel in channels) {
            if (channel.streamUrl.isBlank() || channel.name.isBlank() || ChannelNormalizer.isHashWrappedHeader(channel.name)) continue
            val feed = clean(channel)
            val name = feed.label.uppercase(Locale.ROOT)
            val category = channel.groupTitle?.takeIf { it.isNotBlank() } ?: channel.categoryName.orEmpty()
            val categorySection = categories.getOrPut(category) { classify(category.uppercase(Locale.ROOT)) }
            val titleSection = classify(name)
            val section = when {
                titleSection == CleanTvSection.ALWAYS_ON || titleSection == CleanTvSection.EVENTS -> titleSection
                categorySection == CleanTvSection.ALWAYS_ON || categorySection == CleanTvSection.EVENTS -> categorySection
                titleSection == CleanTvSection.OTHER -> categorySection
                else -> titleSection
            }
            if (isInactive(name) || section == CleanTvSection.EVENTS && staleEvent(name, today)) continue
            val key = StationKey(channel.providerId, section, name)
            val first = groups.putIfAbsent(key, feed)
            if (first != null) {
                val copies = first.copies ?: arrayListOf(first).also { first.copies = it }
                copies.add(feed)
            }
        }

        val sections = mutableMapOf<CleanTvSection, MutableList<Station>>()
        for ((key, first) in groups) {
            val rank = if (key.section == CleanTvSection.BROADCAST) networkRank(key.name) else 0
            val rows = sections.getOrPut(key.section) { mutableListOf() }
            val feeds = first.copies
            if (feeds == null) {
                rows += Station(first.asChannel(), rank, key.name)
                continue
            }
            // A generic network label can mean several cities. Keep conflicting guide IDs separate.
            if (key.section == CleanTvSection.BROADCAST &&
                feeds.mapNotNull { it.channel.epgChannelId?.takeIf(String::isNotBlank) }.distinct().size > 1
            ) {
                feeds.groupBy { it.channel.epgChannelId }.values.forEach {
                    rows += Station(present(it), rank, key.name)
                }
            } else rows += Station(present(feeds), rank, key.name)
        }
        val order = compareBy<Station> { it.rank }.thenBy { it.sortName }.thenBy { it.channel.id }
        return buildMap {
            for (section in CleanTvSection.entries) {
                val stations = sections[section] ?: continue
                stations.sortWith(order)
                put(section, stations.map { it.channel })
            }
        }
    }

    // Android's ICU regex matcher is costly to allocate. Walk ordinary labels once and
    // defer the rare multi-word / dated patterns until a literal indicates a candidate.
    private fun clean(channel: Channel): Feed {
        val source = channel.name.trim()
        var original = if ('ᴿ' in source) source.replace("ᴿᴬᵂ", "").trim() else source
        val uppercase = original.uppercase(Locale.ROOT)
        if ("FULL " in uppercase || "ULTRA " in uppercase || " FPS" in uppercase || "H.26" in uppercase) {
            original = multiWordTags.replace(original) { it.value.filter(Char::isLetterOrDigit) }
        }
        var height = 0
        var offset = 0
        var copied = 0
        var result: StringBuilder? = null
        while (offset < original.length) {
            if (!original[offset].isLetterOrDigit()) {
                offset++
                continue
            }
            val start = offset
            while (offset < original.length && original[offset].isLetterOrDigit()) offset++
            if (offset - start !in 2..9) continue
            val tag = original.substring(start, offset).uppercase(Locale.ROOT)
            val resolution = qualityTags[tag]
            if (resolution == null && tag !in otherTags && (tag != "RAW" || uppercase.startsWith("WWE "))) continue
            height = maxOf(resolution ?: 0, height)
            if (result == null) result = StringBuilder(original.length)
            result.append(original, copied, start).append(' ')
            copied = offset
        }
        val stripped = result?.append(original, copied, original.length)?.toString() ?: original
        val label = if (result == null && stripped.isNotEmpty() &&
            stripped.first() !in "Uu-–:|[(" && stripped.last() !in "-–:|" &&
            "  " !in stripped && '\t' !in stripped && "[]" !in stripped && "()" !in stripped && "||" !in stripped
        ) stripped else tidyLabel(stripped)
        return Feed(channel, label.ifBlank { source }, height)
    }

    private fun tidyLabel(text: String): String {
        val start = text.indexOfFirst { !it.isWhitespace() }
        if (start < 0) return ""
        var offset = start
        if (text[offset] in "|[(") offset++
        while (offset < text.length && text[offset].isWhitespace()) offset++
        if (text.startsWith("US", offset, ignoreCase = true)) {
            offset += 2
            if (text.getOrNull(offset)?.uppercaseChar() == 'A') offset++
            while (offset < text.length && text[offset].isWhitespace()) offset++
            offset = if (offset < text.length && text[offset] in "]|):–-") offset + 1 else start
        } else offset = start

        val out = StringBuilder(text.length)
        var pendingSpace = false
        while (offset < text.length) {
            val char = text[offset++]
            if (char.isWhitespace()) {
                pendingSpace = true
                continue
            }
            if (char in "[|(") {
                var next = offset
                while (next < text.length && text[next].isWhitespace()) next++
                val closer = when (char) {
                    '[' -> ']'
                    '(' -> ')'
                    else -> '|'
                }
                if (text.getOrNull(next) == closer) {
                    offset = next + 1
                    pendingSpace = true
                    continue
                }
            }
            if (out.isEmpty() && char in "-–|:") continue
            if (pendingSpace && out.isNotEmpty()) out.append(' ')
            out.append(char)
            pendingSpace = false
        }
        while (out.isNotEmpty() && out.last() in " -–|:") out.setLength(out.length - 1)
        return out.toString()
    }

    private fun isInactive(name: String): Boolean {
        if (!name.startsWith("END") && "NO EVENT" !in name && "NO GAME" !in name &&
            !name.endsWith("OFFLINE") && !name.endsWith("OFF AIR") &&
            !name.endsWith("ENDED") && !name.endsWith("COMING SOON")
        ) return false
        return inactive.containsMatchIn(name)
    }

    private fun classify(name: String): CleanTvSection {
        if (name.startsWith("24/7 ") || name.startsWith("24X7 ") ||
            name.endsWith(" 24/7") || name.endsWith(" 24X7")
        ) return CleanTvSection.ALWAYS_ON
        if ("24" in name || "PPV" in name || "PAY" in name || "EVENT" in name || "FIGHT" in name ||
            " V" in name || "\tV" in name || name.startsWith("LIVE") || name.startsWith("NEXT") || name.startsWith("END")
        ) {
            val match = special.find(name)
            if (match != null) {
                return if (match.value.startsWith("24")) CleanTvSection.ALWAYS_ON else CleanTvSection.EVENTS
            }
        }
        if ("20" in name && ('-' in name || '/' in name) && datedSlot.containsMatchIn(name)) {
            return CleanTvSection.EVENTS
        }

        var section = CleanTvSection.OTHER
        var offset = 0
        while (offset < name.length) {
            if (!name[offset].isWordChar()) {
                offset++
                continue
            }
            val start = offset
            while (offset < name.length && name[offset].isWordChar()) offset++
            val word = name.substring(start, offset)
            // Genre names outrank their parent networks (e.g. CBS Sports, FOX News).
            val genre = when (word) {
                "CNBC", "MSNBC", "BLOOMBERG", "WEATHER", "HLN" -> return CleanTvSection.NEWS
                "FS1", "FS2", "MLS", "TENNIS", "GOLF", "LALIGA", "FOOTBALL", "SOCCER", "BASKETBALL",
                "CRICKET", "RACING", "UFC", "DAZN" -> CleanTvSection.SPORTS
                "KID", "KIDS", "CHILDREN", "NICKELODEON", "NICK", "DISNEY", "CBEEBIES", "BOOMERANG" -> CleanTvSection.KIDS
                "MOVIE", "MOVIES", "FILM", "FILMS", "SHOWTIME", "STARZ", "TCM", "AMC", "MGM", "TMC" -> CleanTvSection.MOVIES
                else -> when {
                    word.startsWith("NEWS") || word.startsWith("CNN") ||
                        name.atWord(start, "C-SPAN") || name.atWord(start, "BBC WORLD") ||
                        name.atWord(start, "AL JAZEERA") -> return CleanTvSection.NEWS
                    word.startsWith("SPORT") || word.startsWith("ESPN") || word.startsWith("NFL") ||
                        word.startsWith("NBA") || word.startsWith("MLB") || word.startsWith("NHL") ||
                        name.atWord(start, "PREMIER LEAGUE") || name.atWord(start, "LA LIGA") -> CleanTvSection.SPORTS
                    word.startsWith("CARTOON") -> CleanTvSection.KIDS
                    word.startsWith("CINEMA") || word.startsWith("HBO") -> CleanTvSection.MOVIES
                    else -> continue
                }
            }
            if (genre.ordinal < section.ordinal) section = genre
        }
        return if (section == CleanTvSection.OTHER && networkRank(name) < networks.size) CleanTvSection.BROADCAST else section
    }

    private fun Char.isWordChar() = isLetterOrDigit() || this == '_'

    private fun String.atWord(start: Int, term: String): Boolean =
        startsWith(term, start) && getOrNull(start + term.length)?.isWordChar() != true

    private fun networkRank(name: String): Int {
        for (index in name.indices) {
            if (name[index] !in "ACFPN" || index > 0 && name[index - 1].isWordChar()) continue
            for (rank in networks.indices) {
                if (!name.startsWith(networks[rank], index)) continue
                val after = name.getOrNull(index + 3)
                if (after == null || after.isDigit() || !after.isWordChar()) return rank
            }
        }
        return networks.size
    }

    // Without a reliable end time, keep yesterday's slots through the overnight crossover.
    private fun staleEvent(name: String, today: LocalDate): Boolean {
        if (name.none(Char::isDigit)) return false
        val numeric = if ("20" in name && ('-' in name || '/' in name)) datedSlot.find(name)?.groupValues else null
        val date = if (numeric != null) {
            if (numeric[1].isNotEmpty()) validDate(numeric[1].toInt(), numeric[2].toInt(), numeric[3].toInt())
            else validDate(numeric[6].toInt(), numeric[4].toInt(), numeric[5].toInt())
        } else {
            if (months.none { it in name }) return false
            val fields = monthDay.find(name)?.groupValues ?: return false
            val month = months.indexOf(fields[2].ifEmpty { fields[3] }) + 1
            val day = fields[1].ifEmpty { fields[4] }.toInt()
            val year = fields[5].toIntOrNull()
            if (year != null) validDate(year, month, day) else {
                (today.year - 1..today.year + 1).mapNotNull { validDate(it, month, day) }
                    .minByOrNull { abs(it.toEpochDay() - today.toEpochDay()) }
            }
        }
        return date != null && date.isBefore(today.minusDays(1))
    }

    private fun validDate(year: Int, month: Int, day: Int): LocalDate? {
        if (month !in 1..12 || day !in 1..31) return null
        val first = LocalDate.of(year, month, 1)
        return if (day <= first.lengthOfMonth()) first.withDayOfMonth(day) else null
    }

    private val preference = compareBy<Feed> { it.channel.errorCount }
        .thenBy { it.channel.epgChannelId.isNullOrBlank() }
        .thenByDescending { it.height }
        .thenBy { it.channel.id }

    private fun Feed.asChannel(): Channel =
        if (channel.name == label && channel.canonicalName == label) channel
        else channel.copy(name = label, canonicalName = label)

    private fun present(feeds: List<Feed>): Channel {
        if (feeds.size == 1) return feeds.first().asChannel()
        val ordered = feeds.sortedWith(preference)
        val selected = ordered.first()
        val logo = ordered.firstNotNullOfOrNull { it.channel.logoUrl?.takeIf(String::isNotBlank) }
        val group = selected.channel.copy(
            name = selected.label,
            canonicalName = selected.label,
            logoUrl = logo,
            isFavorite = feeds.any { it.channel.isFavorite },
            variants = ordered.map { it.toVariant() },
        )
        return checkNotNull(group.withSelectedVariant(selected.channel.id))
    }

    private fun Feed.toVariant(): LiveChannelVariant {
        channel.currentVariant?.let { return it }
        val pixels = height.takeIf { it > 0 }
        return LiveChannelVariant(
            rawChannelId = channel.id,
            logicalGroupId = channel.logicalGroupId,
            providerId = channel.providerId,
            originalName = channel.name,
            canonicalName = label,
            streamUrl = channel.streamUrl,
            streamId = channel.streamId,
            epgChannelId = channel.epgChannelId,
            number = channel.number,
            errorCount = channel.errorCount,
            catchUpSupported = channel.catchUpSupported,
            catchUpDays = channel.catchUpDays,
            catchUpSource = channel.catchUpSource,
            attributes = LiveChannelVariantAttributes(declaredHeight = pixels, resolutionLabel = pixels?.let { it.toString() + "p" }),
        )
    }
}
