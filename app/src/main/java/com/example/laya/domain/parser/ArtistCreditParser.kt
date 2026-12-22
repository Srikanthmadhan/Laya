package com.example.laya.domain.parser

import java.text.Normalizer
import java.util.Locale

data class ParsedArtist(
    val name: String,
    val isPrimary: Boolean,
    val key: String = generateKey(name)
) {
    companion object {
        fun generateKey(name: String): String {
            val normalized = Normalizer.normalize(name, Normalizer.Form.NFKC)
            val clean = normalized.lowercase(Locale.ROOT)
                .replace(Regex("[^\\p{L}\\p{N}\\p{M}]+"), "_")
                .trim('_')
            return clean.ifEmpty { "unknown_artist" }
        }
    }
}

object ArtistCreditParser {

    val EXCEPTIONS = listOf(
        "Tyler, The Creator",
        "AC/DC",
        "Earth, Wind & Fire",
        "Simon & Garfunkel",
        "Crosby, Stills, Nash & Young",
        "Hall & Oates",
        "Emerson, Lake & Palmer",
        "Kool & The Gang",
        "Blood, Sweat & Tears",
        "Huey Lewis & The News",
        "Iron & Wine",
        "The Mamas & The Papas",
        "Brooks & Dunn",
        "Dan + Shay",
        "Above & Beyond",
        "Sunn O)))",
        "Panic! At The Disco",
        "Godspeed You! Black Emperor",
        "+44",
        "Florence + The Machine"
    )

    private val FEATURE_KEYWORDS = listOf(
        "featuring",
        "feat.",
        "feat",
        "ft.",
        "ft",
        "with"
    )

    fun parse(rawArtist: String, songTitle: String = ""): List<ParsedArtist> {
        val trimmed = rawArtist.trim()
        if (trimmed.isEmpty()) {
            return listOf(ParsedArtist(name = "Unknown Artist", isPrimary = true))
        }

        // Quick check for exact exception match
        for (ex in EXCEPTIONS) {
            if (trimmed.equals(ex, ignoreCase = true)) {
                return listOf(ParsedArtist(name = ex, isPrimary = true))
            }
        }

        // 1. Mask exceptions to prevent splitting inside them
        var masked = trimmed
        val placeholderMap = mutableMapOf<String, String>()
        for ((idx, ex) in EXCEPTIONS.withIndex()) {
            val regex = Regex("(?i)\\b" + Regex.escape(ex) + "\\b")
            if (regex.containsMatchIn(masked)) {
                val placeholder = "__EX_${idx}__"
                placeholderMap[placeholder] = ex
                masked = masked.replace(regex, placeholder)
            }
        }

        val primaryList = mutableListOf<String>()
        val featuredList = mutableListOf<String>()

        // 2. Split on primary vs featured boundary
        val featureSplitRegex = Regex("(?i)\\s+(?:featuring|feat\\.?|ft\\.?|with)\\s+")
        val parts = masked.split(featureSplitRegex, limit = 2)

        val rawPrimary = parts[0]
        primaryList.addAll(splitArtists(rawPrimary))

        if (parts.size > 1) {
            featuredList.addAll(splitArtists(parts[1]))
        }

        // 3. Also extract featured artists from song title if present: "Title (feat. Artist)" or "Title [ft. Artist]"
        if (songTitle.isNotEmpty()) {
            val titleFeatureRegex = Regex("(?i)[\\(\\[](?:feat\\.?|ft\\.?|featuring|with)\\s+([^\\]\\)]+)[\\)\\]]")
            val match = titleFeatureRegex.find(songTitle)
            if (match != null) {
                val featuredInTitle = match.groupValues[1]
                featuredList.addAll(splitArtists(featuredInTitle))
            }
        }

        // 4. Restore exceptions and clean names
        val result = mutableListOf<ParsedArtist>()
        val seenKeys = mutableSetOf<String>()

        var isFirst = true
        for (item in primaryList) {
            val restored = restoreAndClean(item, placeholderMap)
            if (restored.isNotEmpty()) {
                val parsed = ParsedArtist(name = restored, isPrimary = isFirst)
                if (parsed.key !in seenKeys) {
                    seenKeys.add(parsed.key)
                    result.add(parsed)
                    isFirst = false
                }
            }
        }

        for (item in featuredList) {
            val restored = restoreAndClean(item, placeholderMap)
            if (restored.isNotEmpty()) {
                val parsed = ParsedArtist(name = restored, isPrimary = false)
                if (parsed.key !in seenKeys) {
                    seenKeys.add(parsed.key)
                    result.add(parsed)
                }
            }
        }

        return result.ifEmpty {
            listOf(ParsedArtist(name = trimmed, isPrimary = true))
        }
    }

    private fun splitArtists(input: String): List<String> {
        // Splits on semicolons, commas, ampersands, or slash
        val splitRegex = Regex("(?:\\s*;\\s*|\\s*,\\s*|\\s+&\\s+|\\s+/\\s+)")
        return input.split(splitRegex)
    }

    private fun restoreAndClean(raw: String, placeholders: Map<String, String>): String {
        var text = raw.trim()
        for ((ph, ex) in placeholders) {
            if (text.contains(ph)) {
                text = text.replace(ph, ex)
            }
        }

        // Unicode NFKC normalization
        val normalized = Normalizer.normalize(text, Normalizer.Form.NFKC)

        // Strip enclosing quotes and brackets
        val stripped = normalized
            .trim(' ', '"', '\'', '(', ')', '[', ']')

        // Ignore noise words
        if (stripped.lowercase(Locale.ROOT) in FEATURE_KEYWORDS) {
            return ""
        }

        return stripped
    }
}
