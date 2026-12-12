package com.music.myusiq.utils

import java.time.LocalDate
import java.util.Locale

/**
 * Reads a year out of tag text, a file name or a folder name, and turns a raw
 * genre string into one canonical name. Plain Kotlin on purpose: both are
 * covered by JVM unit tests, and both are used by the Janitor, the scanner and
 * the tag writer.
 */
object YearParser {

    /** Oldest year a music file can plausibly carry. */
    const val MIN_YEAR = 1900

    /** One run of exactly four digits, not part of a longer number. */
    private val FOUR_DIGITS = Regex("""(?<!\d)(\d{4})(?!\d)""")

    private val JUNK = setOf("", "0", "-", "?", "null", "undefined", "unknown", "n/a", "na", "none")

    /** Tag values such as 1999, 1999-05-01, 05/1999, (1999), 1999a and 1999/2000. */
    fun parse(raw: String?): Int? {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty() || text.lowercase(Locale.ROOT) in JUNK) return null
        val match = FOUR_DIGITS.find(text) ?: return null
        val year = match.value.toIntOrNull() ?: return null
        return year.takeIf { it in MIN_YEAR..latestPlausibleYear() }
    }

    /** The first usable year among the candidates, in the order they are given. */
    fun firstOf(vararg candidates: String?): Int? = candidates.firstNotNullOfOrNull { parse(it) }

    /**
     * Walks a path from the file outwards: "Artist - Album (1999)/01 - Song.mp3"
     * gives 1999 from the album folder. Three levels is enough for the common
     * Music/Artist/Album/Track.mp3 layout without inventing years from far away.
     */
    fun fromPath(path: String?, levels: Int = 3): Int? {
        if (path.isNullOrBlank()) return null
        val parts = path.split('/', '\\').filter { it.isNotBlank() }.reversed()
        return parts.take(levels).firstNotNullOfOrNull { parse(it) }
    }

    /** Last year a file can carry: the next one, for releases dated early. */
    fun latestPlausibleYear(): Int = LocalDate.now().year + 1

    /** True when the value is missing or one of the placeholders the app used to store. */
    fun isMissing(raw: String?): Boolean {
        val text = raw?.trim().orEmpty()
        return text.isEmpty() || text.lowercase(Locale.ROOT) in JUNK || parse(text) == null
    }
}

/**
 * Maps the many spellings of a genre onto one name, and drops values that carry
 * no information. "hip hop", "hip-hop" and "HipHop" all become "Hip-Hop";
 * "rnb" becomes "R&B"; "Unknown", "Other", "13" and "" become null.
 */
object GenreNormalizer {

    private val REJECTED = setOf(
        "", "-", "?", "0", "--", "n/a", "na", "none", "null", "undefined", "unknown",
        "unknown genre", "other", "others", "misc", "miscellaneous", "genre", "music",
        "tag", "audio", "no genre", "not set",
    )

    /** Variant (lowercase) to canonical name. Add to this list, never fork a second one. */
    private val CANONICAL = mapOf(
        "hip hop" to "Hip-Hop",
        "hip-hop" to "Hip-Hop",
        "hiphop" to "Hip-Hop",
        "hip_hop" to "Hip-Hop",
        "hip hop/rap" to "Hip-Hop",
        "hip-hop/rap" to "Hip-Hop",
        "r&b" to "R&B",
        "r & b" to "R&B",
        "rnb" to "R&B",
        "r'n'b" to "R&B",
        "r n b" to "R&B",
        "rhythm and blues" to "R&B",
        "rhythm & blues" to "R&B",
        "drum & bass" to "Drum & Bass",
        "drum and bass" to "Drum & Bass",
        "drum n bass" to "Drum & Bass",
        "drum'n'bass" to "Drum & Bass",
        "dnb" to "Drum & Bass",
        "d&b" to "Drum & Bass",
        "lo-fi" to "Lo-Fi",
        "lofi" to "Lo-Fi",
        "lo fi" to "Lo-Fi",
        "edm" to "EDM",
        "electronic dance music" to "EDM",
        "idm" to "IDM",
        "uk garage" to "UK Garage",
        "k-pop" to "K-Pop",
        "kpop" to "K-Pop",
        "j-pop" to "J-Pop",
        "jpop" to "J-Pop",
        "synth-pop" to "Synth-Pop",
        "synthpop" to "Synth-Pop",
        "post-rock" to "Post-Rock",
        "post rock" to "Post-Rock",
        "alt rock" to "Alternative Rock",
        "alternative rock" to "Alternative Rock",
        "indie rock" to "Indie Rock",
        "hard rock" to "Hard Rock",
        "classic rock" to "Classic Rock",
        "progressive rock" to "Progressive Rock",
        "prog rock" to "Progressive Rock",
        "heavy metal" to "Heavy Metal",
        "death metal" to "Death Metal",
        "black metal" to "Black Metal",
        "nu metal" to "Nu Metal",
        "new wave" to "New Wave",
        "new age" to "New Age",
        "soundtrack" to "Soundtrack",
        "original soundtrack" to "Soundtrack",
        "ost" to "Soundtrack",
        "film score" to "Soundtrack",
        "world music" to "World",
        "world" to "World",
        "kids" to "Children's",
        "children" to "Children's",
        "children's music" to "Children's",
        "spoken word" to "Spoken Word",
        "hip-hop/rap" to "Hip-Hop",
    )

    private val SMALL_WORDS = setOf("and", "of", "the", "a", "an", "n", "with", "in", "on", "for")

    fun normalize(raw: String?): String? {
        val text = raw?.trim()?.replace(Regex("\\s+"), " ") ?: return null
        if (text.isEmpty()) return null
        val key = text.lowercase(Locale.ROOT)
        if (key in REJECTED || text.all { it.isDigit() } || text.all { !it.isLetter() }) return null
        CANONICAL[key]?.let { return it }
        // "Rock/Pop" or "Soul; Funk": normalise each part and keep two distinct names.
        val parts = text.split('/', ';', '|', ',').map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.size > 1) {
            val mapped = parts.mapNotNull { part -> CANONICAL[part.lowercase(Locale.ROOT)] ?: titleCase(part) }
                .distinct()
            if (mapped.isNotEmpty()) return mapped.take(2).joinToString(", ")
        }
        return titleCase(text)
    }

    /** True for a genre the app already cleaned, so a second pass changes nothing. */
    fun isCanonical(raw: String?): Boolean {
        val text = raw?.trim().orEmpty()
        return text.isNotEmpty() && normalize(text) == text
    }

    private fun titleCase(text: String): String? {
        val words = text.split(' ').filter { it.isNotEmpty() }
        if (words.isEmpty()) return null
        val cleaned = words.mapIndexed { index, word ->
            // "POP" must become "Pop"; acronyms such as EDM and R&B are found in
            // CANONICAL before this runs, and "&" and digits are left as they are.
            if (word.none { it.isLetter() }) word
            else if (index > 0 && word.lowercase(Locale.ROOT) in SMALL_WORDS) word.lowercase(Locale.ROOT)
            else word.lowercase(Locale.ROOT).replaceFirstChar { it.titlecase(Locale.ROOT) }
        }.joinToString(" ")
        return cleaned.takeIf { it.isNotBlank() }
    }
}

/**
 * Decade mixes must read [Song.year]. The old code searched the epoch millis of
 * `dateAdded`, so a "1990s" mix returned whatever was added last.
 */
object DecadeMatcher {

    /** decadePrefix may be "199", "1990" or "1990s"; a real four-digit year is required. */
    fun matches(year: String?, decadePrefix: String): Boolean {
        val value = YearParser.parse(year) ?: return false
        val prefix = decadePrefix.trim().lowercase(Locale.ROOT).removeSuffix("s")
        if (prefix.isEmpty() || prefix.length > 4 || prefix.any { !it.isDigit() }) return false
        val text = value.toString()
        // "1990" and "1990s" mean the whole decade, so 1991 to 1999 match too.
        return if (prefix.length == 4 && prefix.endsWith("0")) {
            text.take(3) == prefix.take(3)
        } else {
            text.startsWith(prefix)
        }
    }
}
