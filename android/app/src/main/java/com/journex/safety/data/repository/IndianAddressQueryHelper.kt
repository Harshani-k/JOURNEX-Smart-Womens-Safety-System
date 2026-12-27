package com.journex.safety.data.repository

import com.journex.safety.data.remote.model.PlaceSuggestion
import java.util.Locale

/**
 * Query normalization, abbreviation expansion, PIN-code extraction, and deduplication
 * helpers for reliable India-wide destination search.
 *
 * Design principles:
 * - Preserves the original user query first (never silently discards user intent).
 * - Generates a small, bounded list of fallback queries to respect public geocoder rate limits.
 * - Never fabricates coordinates or invents unverified addresses.
 */
object IndianAddressQueryHelper {

    const val MAX_FALLBACK_CANDIDATES = 4

    // Valid Indian PIN codes are 6 digits starting with 1-9 (e.g. 641004, 110001).
    private val PIN_CODE_REGEX = Regex("""\b([1-9]\d{5})\b""")
    private val SPACED_PIN_REGEX = Regex("""\b([1-9]\d{2})\s+(\d{3})\b""")
    private val MULTI_SPACE_REGEX = Regex("""\s+""")
    private val MULTI_COMMA_REGEX = Regex("""\s*,\s*(?:,\s*)+""")
    private val SPACE_BEFORE_COMMA_REGEX = Regex("""\s+,""")
    private val LEADING_HOUSE_OR_UNIT_REGEX = Regex(
        """^(?:(?:flat|apt|apartment|unit|suite|door|d\.?\s*no\.?|h\.?\s*no\.?|house\s*no\.?|no\.?|plot\s*no\.?|plot|shop\s*no\.?|shop|floor|flr)\s*[:.#-]?\s*)?[a-z0-9/-]{1,8}(?:\s*,\s*|\s+)""",
        RegexOption.IGNORE_CASE
    )
    private val WORD_TOKEN_REGEX = Regex("""[A-Za-z0-9]+""")

    // Common Indian street/address abbreviations (word-boundary matched only).
    private val ABBREVIATIONS: Map<String, String> = mapOf(
        "rd" to "Road",
        "st" to "Street",
        "str" to "Street",
        "ave" to "Avenue",
        "ln" to "Lane",
        "ext" to "Extension",
        "extn" to "Extension",
        "ngr" to "Nagar",
        "hosp" to "Hospital",
        "hsp" to "Hospital",
        "clg" to "College",
        "univ" to "University",
        "jn" to "Junction",
        "jnc" to "Junction",
        "opp" to "Opposite",
        "nr" to "Near",
        "apt" to "Apartments",
        "apts" to "Apartments",
        "bldg" to "Building",
        "blk" to "Block",
        "flr" to "Floor",
        "sec" to "Sector",
        "ph" to "Phase",
        "mkt" to "Market",
        "rly" to "Railway",
        "stn" to "Station",
        "busstd" to "Bus Stand",
        "dist" to "District",
        "tk" to "Taluk",
        "tq" to "Taluk"
    )

    // Conservative alternate spellings and common Indian city aliases/typos.
    // Applied only as a fallback candidate after the original query.
    private val ALTERNATE_SPELLINGS: Map<String, String> = mapOf(
        "banglore" to "Bengaluru",
        "bangalore" to "Bengaluru",
        "bnglr" to "Bengaluru",
        "bengalore" to "Bengaluru",
        "coimbator" to "Coimbatore",
        "coimbature" to "Coimbatore",
        "kovai" to "Coimbatore",
        "cbe" to "Coimbatore",
        "madras" to "Chennai",
        "chenai" to "Chennai",
        "bombay" to "Mumbai",
        "mumbia" to "Mumbai",
        "calcutta" to "Kolkata",
        "calcuta" to "Kolkata",
        "cochin" to "Kochi",
        "trichy" to "Tiruchirappalli",
        "trivandrum" to "Thiruvananthapuram",
        "vizag" to "Visakhapatnam",
        "poona" to "Pune",
        "gurgaon" to "Gurugram",
        "mysore" to "Mysuru",
        "mangalore" to "Mangaluru",
        "baroda" to "Vadodara",
        "banaras" to "Varanasi",
        "benares" to "Varanasi",
        "pondicherry" to "Puducherry",
        "secunderabad" to "Hyderabad",
        "hydrabad" to "Hyderabad",
        "hyderbad" to "Hyderabad",
        "hosptial" to "Hospital",
        "hsopital" to "Hospital",
        "hospitel" to "Hospital",
        "staton" to "Station",
        "staiton" to "Station",
        "airpot" to "Airport",
        "ariport" to "Airport",
        "temlpe" to "Temple",
        "univrsity" to "University",
        "colege" to "College",
        "schol" to "School",
        "hopes" to "Hope College"
    )

    /**
     * Generates an ordered, deduplicated list of search query candidates:
     * 1. Original trimmed query (whitespace normalized only)
     * 2. Normalized query (expanded abbreviations + fixed PIN spacing)
     * 3. Conservative alternate-spelling query (e.g. Banglore -> Bengaluru)
     * 4. Locality / street / PIN-code fallback (e.g. strips leading door/flat number or keeps locality)
     */
    fun buildQueryCandidates(rawQuery: String, maxCandidates: Int = MAX_FALLBACK_CANDIDATES): List<String> {
        val original = cleanBasicWhitespace(rawQuery)
        if (original.length < 2) return emptyList()

        val candidates = LinkedHashMap<String, String>()
        fun addCandidate(q: String) {
            val cleaned = cleanBasicWhitespace(q).trim(',', ' ')
            if (cleaned.length >= 2) {
                val key = cleaned.lowercase(Locale.ROOT)
                candidates.putIfAbsent(key, cleaned)
            }
        }

        // 1. Original complete query
        addCandidate(original)

        // 2. Normalized query (PIN spacing + abbreviation expansion)
        val normalized = normalizeQuery(original)
        addCandidate(normalized)

        // 3. Alternate spelling variant (only if different)
        val spelled = applyAlternateSpellings(normalized)
        addCandidate(spelled)

        // 4. Door/flat prefix stripping for residential addresses (e.g., "12, Avinashi Road, Peelamedu, Coimbatore 641004")
        val withoutPrefix = stripLeadingHouseOrUnit(spelled)
        if (withoutPrefix != null && withoutPrefix.length >= 4 && !withoutPrefix.equals(spelled, ignoreCase = true)) {
            addCandidate(withoutPrefix)
        }

        // 5. Locality + PIN fallback if query has a 6-digit PIN code and comma-separated parts
        val pin = extractPinCode(spelled)
        val parts = spelled.split(",").map { it.trim() }.filter { it.isNotBlank() }
        if (parts.size >= 3) {
            val tailLocality = parts.drop(1).joinToString(", ")
            addCandidate(tailLocality)
        }
        if (pin != null && parts.size >= 2) {
            val lastPartHasPin = parts.last().contains(pin)
            if (lastPartHasPin) {
                val streetAndPin = "${parts.first()}, $pin"
                addCandidate(streetAndPin)
            }
            addCandidate(pin)
        } else if (pin != null && !spelled.equals(pin, ignoreCase = true)) {
            addCandidate(pin)
        }

        return candidates.values.take(maxCandidates)
    }

    fun cleanBasicWhitespace(query: String): String {
        return query
            .replace(MULTI_COMMA_REGEX, ", ")
            .replace(SPACE_BEFORE_COMMA_REGEX, ",")
            .replace(MULTI_SPACE_REGEX, " ")
            .trim()
    }

    fun normalizeQuery(query: String): String {
        var result = cleanBasicWhitespace(query)
        // Fix spaced Indian PIN codes like "641 004" -> "641004"
        result = SPACED_PIN_REGEX.replace(result) { m -> "${m.groupValues[1]}${m.groupValues[2]}" }
        // Expand abbreviations cleanly token by token while stripping trailing dots on tokens like "Rd." / "St."
        result = result.replace(Regex("""\b([A-Za-z]{2,6})\.\s*""")) { m ->
            val lower = m.groupValues[1].lowercase(Locale.ROOT)
            val replacement = ABBREVIATIONS[lower] ?: m.groupValues[1]
            "$replacement "
        }
        result = WORD_TOKEN_REGEX.replace(result) { m ->
            val token = m.value
            // Do not mutate mixed alphanumeric identifiers (e.g. "2nd", "B12", "641004")
            if (token.any { it.isDigit() }) {
                token
            } else {
                ABBREVIATIONS[token.lowercase(Locale.ROOT)] ?: token
            }
        }
        return cleanBasicWhitespace(result)
    }

    fun applyAlternateSpellings(query: String): String {
        val replaced = WORD_TOKEN_REGEX.replace(query) { m ->
            val token = m.value
            if (token.any { it.isDigit() }) {
                token
            } else {
                ALTERNATE_SPELLINGS[token.lowercase(Locale.ROOT)] ?: token
            }
        }
        return cleanBasicWhitespace(replaced)
    }

    fun extractPinCode(query: String): String? {
        val compact = SPACED_PIN_REGEX.replace(query) { m -> "${m.groupValues[1]}${m.groupValues[2]}" }
        return PIN_CODE_REGEX.find(compact)?.groupValues?.get(1)
    }

    /**
     * Strips leading house/flat/door numbers (e.g. "Flat 3B, ", "No. 12, ", "45/2 ")
     * ONLY when the remaining string still contains meaningful street/locality context.
     */
    fun stripLeadingHouseOrUnit(query: String): String? {
        val firstTokenHasDigitOrUnitPrefix = Regex(
            """^(?:flat|apt|apartment|unit|suite|door|d\.?\s*no|h\.?\s*no|house\s*no|no\.|plot|shop|floor|flr|\d)""",
            RegexOption.IGNORE_CASE
        ).containsMatchIn(query.trim())
        if (!firstTokenHasDigitOrUnitPrefix) return null

        val match = LEADING_HOUSE_OR_UNIT_REGEX.find(query.trim()) ?: return null
        val remainder = query.trim().substring(match.range.last + 1).trim(',', ' ')
        // Ensure we didn't strip down to almost nothing (must still have letters)
        return if (remainder.length >= 4 && remainder.any { it.isLetter() }) {
            // If it was e.g. "Flat 3B, No. 12, MG Road", strip one more leading unit if present
            val second = if (Regex("""^(?:no\.|door|plot|shop|\d)""", RegexOption.IGNORE_CASE)
                    .containsMatchIn(remainder)
            ) {
                LEADING_HOUSE_OR_UNIT_REGEX.find(remainder)?.let { m2 ->
                    val r2 = remainder.substring(m2.range.last + 1).trim(',', ' ')
                    if (r2.length >= 4 && r2.any { it.isLetter() }) r2 else remainder
                } ?: remainder
            } else {
                remainder
            }
            second
        } else {
            null
        }
    }

    /**
     * Bounding box covering mainland India, Andaman & Nicobar, and Lakshadweep.
     * Used as a defensive sanity guard alongside explicit country_code filtering.
     */
    fun isWithinIndiaBounds(lat: Double, lon: Double): Boolean {
        return lat in 6.4..37.6 && lon in 68.0..97.6
    }

    /**
     * Deduplicates suggestions returned across fallback queries and providers while preserving order.
     */
    fun deduplicateResults(
        items: List<PlaceSuggestion>,
        maxResults: Int = OsmGeocodingRepository.MAX_SEARCH_RESULTS
    ): List<PlaceSuggestion> {
        val output = mutableListOf<PlaceSuggestion>()
        for (candidate in items) {
            val normName = candidate.primaryText.lowercase(Locale.ROOT).trim()
            val isDuplicate = output.any { existing ->
                val distKm = OsmGeocodingRepository.computeCorridorDistanceKm(
                    existing.latitude, existing.longitude,
                    candidate.latitude, candidate.longitude
                )
                val sameNameNear = existing.primaryText.lowercase(Locale.ROOT).trim() == normName && distKm < 0.15
                val practicallySamePoint = distKm < 0.025
                sameNameNear || practicallySamePoint
            }
            if (!isDuplicate) {
                output.add(candidate)
                if (output.size >= maxResults) break
            }
        }
        return output
    }
}
