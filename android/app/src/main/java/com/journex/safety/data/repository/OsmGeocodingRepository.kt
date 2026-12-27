package com.journex.safety.data.repository

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.journex.safety.data.remote.model.DestinationSource
import com.journex.safety.data.remote.model.PlaceSuggestion
import com.journex.safety.data.remote.model.RoutePoint
import com.journex.safety.data.remote.model.RoutePreview
import com.journex.safety.data.remote.model.SelectedDestination
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Abstraction for OpenStreetMap Nominatim geocoding and OSRM route previews
 * so ViewModels stay cleanly unit-testable.
 */
interface DestinationLocationDataSource {
    suspend fun searchPlaces(
        query: String,
        originLat: Double? = null,
        originLng: Double? = null
    ): Result<List<PlaceSuggestion>>

    suspend fun reverseGeocode(
        latitude: Double,
        longitude: Double
    ): Result<SelectedDestination>

    suspend fun fetchRoutePreview(
        originLat: Double,
        originLng: Double,
        destLat: Double,
        destLng: Double,
        transitMode: String
    ): Result<RoutePreview>

    /**
     * Fetches primary and alternative routes (when available from OSRM).
     * Defaults to wrapping [fetchRoutePreview] so existing fake data sources remain compatible.
     */
    suspend fun fetchRouteAlternatives(
        originLat: Double,
        originLng: Double,
        destLat: Double,
        destLng: Double,
        transitMode: String
    ): Result<List<RoutePreview>> =
        fetchRoutePreview(originLat, originLng, destLat, destLng, transitMode).map { listOf(it) }
}

/**
 * Multi-provider India-wide geocoding repository with query normalization and fallback.
 *
 * Provider chain (all restricted strictly to India, no hardcoded city/GPS bias):
 * 1. OpenStreetMap Nominatim (primary, no API key required, `countrycodes=in`).
 * 2. Photon by Komoot (OSM-based fuzzy/partial/typo fallback, no API key required,
 *    India bbox + strict client-side `countrycode == "IN"` filter).
 * 3. Google Maps Geocoding API (optional, key-gated via `GOOGLE_GEOCODING_API_KEY` in
 *    gitignored `local.properties` or env var; disabled when unconfigured).
 *
 * Usage Policy Compliance:
 * - Sends an identifying User-Agent header on every request.
 * - Enforces >= 1.1s minimum interval between consecutive Nominatim requests (<= 1 req/sec).
 * - Intended for submit-based search only (never per-keystroke autocomplete).
 * - Never fabricates coordinates and never masks provider errors as empty results.
 * - Public Nominatim / Photon / OSRM demo servers are NOT guaranteed for high-volume
 *   production traffic without self-hosting or a dedicated commercial SLA provider.
 */
class OsmGeocodingRepository(
    private val httpClient: OkHttpClient = defaultHttpClient(),
    private val isNetworkAvailable: () -> Boolean = { true },
    private val searchBaseUrl: String = NOMINATIM_SEARCH_URL,
    private val reverseBaseUrl: String = NOMINATIM_REVERSE_URL,
    private val osrmBaseUrl: String = OSRM_ROUTE_BASE_URL,
    private val photonSearchBaseUrl: String = PHOTON_SEARCH_URL,
    private val googleGeocodingBaseUrl: String = GOOGLE_GEOCODING_URL,
    private val googleGeocodingApiKey: String = "",
    private val minResultsBeforeFallback: Int = MIN_RESULTS_BEFORE_FALLBACK
) : DestinationLocationDataSource {

    // Serializes Nominatim requests and enforces >= 1100ms gap to respect usage policy.
    private val nominatimRateMutex = Mutex()
    private var lastNominatimRequestAtMs: Long = 0L

    // Bounded in-memory cache of successful India-wide searches to respect public rate limits.
    private data class CachedSearch(val results: List<PlaceSuggestion>, val cachedAtMs: Long)
    private val searchCacheLock = Any()
    private val searchCache = object : LinkedHashMap<String, CachedSearch>(CACHE_MAX_ENTRIES, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CachedSearch>?): Boolean {
            return size > CACHE_MAX_ENTRIES
        }
    }

    private suspend fun throttleNominatim() {
        nominatimRateMutex.withLock {
            val now = System.currentTimeMillis()
            val elapsed = now - lastNominatimRequestAtMs
            if (lastNominatimRequestAtMs > 0L && elapsed < NOMINATIM_MIN_INTERVAL_MS) {
                delay(NOMINATIM_MIN_INTERVAL_MS - elapsed)
            }
            lastNominatimRequestAtMs = System.currentTimeMillis()
        }
    }

    private fun getCachedResults(normalizedKey: String): List<PlaceSuggestion>? {
        synchronized(searchCacheLock) {
            val entry = searchCache[normalizedKey] ?: return null
            if (System.currentTimeMillis() - entry.cachedAtMs > CACHE_TTL_MS) {
                searchCache.remove(normalizedKey)
                return null
            }
            return entry.results
        }
    }

    private fun putCachedResults(normalizedKey: String, results: List<PlaceSuggestion>) {
        synchronized(searchCacheLock) {
            searchCache[normalizedKey] = CachedSearch(results, System.currentTimeMillis())
        }
    }

    private fun attachDisplayDistances(
        items: List<PlaceSuggestion>,
        originLat: Double?,
        originLng: Double?
    ): List<PlaceSuggestion> {
        if (!isValidLatLng(originLat, originLng)) return items
        return items.map { item ->
            val meters = (computeCorridorDistanceKm(
                originLat!!, originLng!!, item.latitude, item.longitude
            ) * 1000.0).roundToInt()
            item.copy(distanceMeters = meters)
        }
    }

    override suspend fun searchPlaces(
        query: String,
        originLat: Double?,
        originLng: Double?
    ): Result<List<PlaceSuggestion>> = withContext(Dispatchers.IO) {
        val trimmedQuery = IndianAddressQueryHelper.cleanBasicWhitespace(query)
        if (trimmedQuery.length < 2) {
            return@withContext Result.success(emptyList())
        }

        val cacheKey = trimmedQuery.lowercase(Locale.ROOT)
        getCachedResults(cacheKey)?.let { cached ->
            return@withContext Result.success(attachDisplayDistances(cached, originLat, originLng))
        }

        if (!isNetworkAvailable()) {
            return@withContext Result.failure(
                Exception("No internet connection. Please connect to Wi-Fi or mobile data and try again.")
            )
        }

        val candidates = IndianAddressQueryHelper.buildQueryCandidates(trimmedQuery)
        val aggregated = mutableListOf<PlaceSuggestion>()
        var anyProviderSucceeded = false
        var lastError: Exception? = null

        // Phase A: Nominatim (primary India-only search)
        val primaryQuery = candidates.first()
        val nomPrimary = executeNominatimSearch(primaryQuery)
        nomPrimary.onSuccess { list ->
            anyProviderSucceeded = true
            aggregated.addAll(list)
        }.onFailure { err ->
            lastError = Exception(err.localizedMessage ?: "OpenStreetMap search failed.")
        }

        // If Nominatim succeeded with 0 hits and we have a normalized/alternate-spelling candidate,
        // try that one extra candidate against Nominatim before moving to secondary providers.
        if (nomPrimary.isSuccess && aggregated.isEmpty() && candidates.size > 1) {
            val secondQuery = candidates[1]
            executeNominatimSearch(secondQuery).onSuccess { list ->
                anyProviderSucceeded = true
                aggregated.addAll(list)
            }.onFailure { err ->
                lastError = Exception(err.localizedMessage ?: "OpenStreetMap search failed.")
            }
        }

        // Phase B: Photon (no-key OSM fuzzy fallback) when Nominatim failed or returned insufficient matches
        val currentDedupedCount = IndianAddressQueryHelper.deduplicateResults(aggregated).size
        if (currentDedupedCount < minResultsBeforeFallback) {
            var photonMatched = false
            val photonQueries = candidates.take(3)
            for (pq in photonQueries) {
                if (photonMatched) break
                val photonRes = executePhotonSearch(pq)
                photonRes.onSuccess { list ->
                    anyProviderSucceeded = true
                    if (list.isNotEmpty()) {
                        aggregated.addAll(list)
                        if (IndianAddressQueryHelper.deduplicateResults(aggregated).size >= minResultsBeforeFallback || pq == primaryQuery) {
                            photonMatched = true
                        }
                    }
                }.onFailure { err ->
                    if (lastError == null) {
                        lastError = Exception(err.localizedMessage ?: "Photon search failed.")
                    }
                }
                // Only continue probing fallback queries on Photon if we still have zero results overall.
                if (aggregated.isNotEmpty() && photonRes.isSuccess) break
            }
        }

        // Phase C: Optional key-gated Google Maps Geocoding API (India-only) when configured
        val afterPhotonCount = IndianAddressQueryHelper.deduplicateResults(aggregated).size
        if (googleGeocodingApiKey.isNotBlank() && afterPhotonCount < minResultsBeforeFallback) {
            val googleRes = executeGoogleGeocodingSearch(primaryQuery)
            googleRes.onSuccess { list ->
                anyProviderSucceeded = true
                aggregated.addAll(list)
            }.onFailure { err ->
                if (lastError == null) {
                    lastError = Exception(err.localizedMessage ?: "Google Geocoding search failed.")
                }
            }
        }

        // Phase D: Last-resort remaining locality/PIN candidates on Photon if still zero hits
        if (aggregated.isEmpty() && candidates.size > 3) {
            for (fallbackQuery in candidates.drop(3)) {
                executePhotonSearch(fallbackQuery).onSuccess { list ->
                    anyProviderSucceeded = true
                    aggregated.addAll(list)
                }.onFailure { err ->
                    if (lastError == null) {
                        lastError = Exception(err.localizedMessage ?: "Fallback location search failed.")
                    }
                }
                if (aggregated.isNotEmpty()) break
            }
        }

        if (!anyProviderSucceeded) {
            return@withContext Result.failure(
                lastError ?: Exception("Unable to reach location search services. Check your connection and retry.")
            )
        }

        val deduped = IndianAddressQueryHelper.deduplicateResults(aggregated, MAX_SEARCH_RESULTS)
        putCachedResults(cacheKey, deduped)
        Result.success(attachDisplayDistances(deduped, originLat, originLng))
    }

    private suspend fun executeNominatimSearch(query: String): Result<List<PlaceSuggestion>> {
        throttleNominatim()

        // India-wide search: restrict strictly to countrycodes=in with NO local GPS/viewbox bias.
        val url = buildIndiaSearchUrl(searchBaseUrl, query)
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", APP_USER_AGENT)
            .header("Accept", "application/json")
            .header("Accept-Language", ACCEPT_LANGUAGE_INDIA)
            .get()
            .build()

        return try {
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return Result.failure(
                        Exception(mapHttpStatusError(response.code, "OpenStreetMap search"))
                    )
                }
                val body = response.body?.string().orEmpty()
                if (body.isBlank()) {
                    return Result.failure(
                        Exception("OpenStreetMap returned an empty response. Please try again.")
                    )
                }
                parseNominatimSearchResponseStrict(body, originLat = null, originLng = null)
            }
        } catch (_: SocketTimeoutException) {
            Result.failure(
                Exception("Location search timed out. Check your internet connection and tap retry.")
            )
        } catch (_: UnknownHostException) {
            Result.failure(
                Exception("No internet connection. Unable to reach OpenStreetMap.")
            )
        } catch (_: ConnectException) {
            Result.failure(
                Exception("Could not connect to OpenStreetMap server. Please try again shortly.")
            )
        } catch (_: IOException) {
            Result.failure(
                Exception("Network error while searching OpenStreetMap. Check your connection and retry.")
            )
        } catch (e: Exception) {
            Result.failure(
                Exception(e.localizedMessage ?: "Failed to parse location search results.")
            )
        }
    }

    private fun executePhotonSearch(query: String): Result<List<PlaceSuggestion>> {
        val url = buildPhotonIndiaSearchUrl(photonSearchBaseUrl, query)
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", APP_USER_AGENT)
            .header("Accept", "application/json")
            .header("Accept-Language", ACCEPT_LANGUAGE_INDIA)
            .get()
            .build()

        return try {
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return Result.failure(
                        Exception(mapHttpStatusError(response.code, "Photon search"))
                    )
                }
                val body = response.body?.string().orEmpty()
                if (body.isBlank()) {
                    return Result.failure(
                        Exception("Photon returned an empty response. Please try again.")
                    )
                }
                parsePhotonSearchResponseStrict(body, originLat = null, originLng = null)
            }
        } catch (_: SocketTimeoutException) {
            Result.failure(
                Exception("Fallback location search timed out. Check your connection and retry.")
            )
        } catch (_: UnknownHostException) {
            Result.failure(
                Exception("No internet connection. Unable to reach fallback geocoding service.")
            )
        } catch (_: ConnectException) {
            Result.failure(
                Exception("Could not connect to fallback geocoding server. Please retry shortly.")
            )
        } catch (_: IOException) {
            Result.failure(
                Exception("Network error while contacting fallback location search.")
            )
        } catch (e: Exception) {
            Result.failure(
                Exception(e.localizedMessage ?: "Failed to parse fallback search results.")
            )
        }
    }

    private fun executeGoogleGeocodingSearch(query: String): Result<List<PlaceSuggestion>> {
        if (googleGeocodingApiKey.isBlank()) {
            return Result.failure(Exception("Google Geocoding API key is not configured."))
        }
        val url = buildGoogleIndiaGeocodingUrl(googleGeocodingBaseUrl, query, googleGeocodingApiKey)
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", APP_USER_AGENT)
            .header("Accept", "application/json")
            .get()
            .build()

        return try {
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return Result.failure(
                        Exception(mapHttpStatusError(response.code, "Google Geocoding"))
                    )
                }
                val body = response.body?.string().orEmpty()
                if (body.isBlank()) {
                    return Result.failure(Exception("Google Geocoding returned an empty response."))
                }
                parseGoogleGeocodingResponseStrict(body, originLat = null, originLng = null)
            }
        } catch (_: SocketTimeoutException) {
            Result.failure(Exception("Google Geocoding request timed out."))
        } catch (_: IOException) {
            Result.failure(Exception("Network error while contacting Google Geocoding."))
        } catch (_: Exception) {
            // Never expose request URL or API key in error messages.
            Result.failure(Exception("Failed to parse Google Geocoding response."))
        }
    }

    override suspend fun reverseGeocode(
        latitude: Double,
        longitude: Double
    ): Result<SelectedDestination> = withContext(Dispatchers.IO) {
        if (!isValidLatLng(latitude, longitude)) {
            return@withContext Result.failure(Exception("Invalid map coordinates selected."))
        }

        if (!isNetworkAvailable()) {
            return@withContext Result.failure(
                Exception("No internet connection. Unable to resolve the pinned location.")
            )
        }

        throttleNominatim()

        val url = reverseBaseUrl.toHttpUrl().newBuilder()
            .addQueryParameter("lat", String.format(Locale.US, "%.6f", latitude))
            .addQueryParameter("lon", String.format(Locale.US, "%.6f", longitude))
            .addQueryParameter("format", "jsonv2")
            .addQueryParameter("addressdetails", "1")
            .addQueryParameter("zoom", "18")
            .build()

        val request = Request.Builder()
            .url(url)
            .header("User-Agent", APP_USER_AGENT)
            .header("Accept", "application/json")
            .header("Accept-Language", ACCEPT_LANGUAGE_INDIA)
            .get()
            .build()

        try {
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return@withContext Result.failure(
                        Exception(mapHttpStatusError(response.code, "Nominatim reverse geocoding"))
                    )
                }
                val body = response.body?.string().orEmpty()
                if (body.isBlank()) {
                    return@withContext Result.failure(
                        Exception("No address details returned for this map pin.")
                    )
                }
                val parsed = parseNominatimReverseResponse(body, latitude, longitude)
                if (parsed != null) {
                    Result.success(parsed)
                } else {
                    Result.failure(Exception("Could not resolve an address for this map pin."))
                }
            }
        } catch (_: IOException) {
            Result.failure(
                Exception("Network error while resolving pinned location. Check your connection and tap retry.")
            )
        } catch (e: Exception) {
            Result.failure(
                Exception(e.localizedMessage ?: "Failed to resolve pinned map location.")
            )
        }
    }

    override suspend fun fetchRoutePreview(
        originLat: Double,
        originLng: Double,
        destLat: Double,
        destLng: Double,
        transitMode: String
    ): Result<RoutePreview> =
        fetchRouteAlternatives(originLat, originLng, destLat, destLng, transitMode)
            .mapCatching { list ->
                list.firstOrNull()
                    ?: throw Exception("No route preview available from OSRM for these coordinates.")
            }

    override suspend fun fetchRouteAlternatives(
        originLat: Double,
        originLng: Double,
        destLat: Double,
        destLng: Double,
        transitMode: String
    ): Result<List<RoutePreview>> = withContext(Dispatchers.IO) {
        if (!isValidLatLng(originLat, originLng) || !isValidLatLng(destLat, destLng)) {
            return@withContext Result.failure(Exception("Origin and destination coordinates are required."))
        }

        val profile = mapTransitModeToOsrmProfile(transitMode)
            ?: return@withContext Result.failure(
                Exception("Road route preview is not applicable for $transitMode. Straight-line corridor distance is shown.")
            )

        if (!isNetworkAvailable()) {
            return@withContext Result.failure(
                Exception("No internet connection. Unable to calculate route and ETA.")
            )
        }

        val coordsSegment = String.format(
            Locale.US,
            "%.6f,%.6f;%.6f,%.6f",
            originLng,
            originLat,
            destLng,
            destLat
        )
        val url = "$osrmBaseUrl/$profile/$coordsSegment".toHttpUrl().newBuilder()
            .addQueryParameter("overview", "full")
            .addQueryParameter("geometries", "geojson")
            .addQueryParameter("alternatives", "true")
            .build()

        val request = Request.Builder()
            .url(url)
            .header("User-Agent", APP_USER_AGENT)
            .header("Accept", "application/json")
            .get()
            .build()

        try {
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return@withContext Result.failure(
                        Exception(mapHttpStatusError(response.code, "OSRM route preview"))
                    )
                }
                val body = response.body?.string().orEmpty()
                val routes = parseOsrmRoutesResponse(body, profile)
                if (routes.isNotEmpty()) {
                    Result.success(routes)
                } else {
                    Result.failure(Exception("No route preview available from OSRM for these coordinates."))
                }
            }
        } catch (_: SocketTimeoutException) {
            Result.failure(
                Exception("Route calculation timed out. Tap Retry to recalculate ETA.")
            )
        } catch (_: IOException) {
            Result.failure(
                Exception("Unable to load OSRM route preview. Check your internet connection.")
            )
        } catch (e: Exception) {
            Result.failure(
                Exception(e.localizedMessage ?: "Failed to parse route preview.")
            )
        }
    }

    private fun mapHttpStatusError(code: Int, serviceName: String): String {
        return when (code) {
            429 -> "$serviceName rate limit reached. Please wait a few seconds and try again."
            403 -> "$serviceName rejected the request (HTTP 403). Please respect the public service usage policy."
            in 500..599 -> "$serviceName is temporarily unavailable (HTTP $code). Please retry shortly."
            else -> "$serviceName request failed (HTTP $code)."
        }
    }

    companion object {
        const val APP_USER_AGENT = "JOURNEX-SafetyApp/1.0 (Android; Smart Womens Safety Check-In)"
        const val NOMINATIM_SEARCH_URL = "https://nominatim.openstreetmap.org/search"
        const val NOMINATIM_REVERSE_URL = "https://nominatim.openstreetmap.org/reverse"
        const val PHOTON_SEARCH_URL = "https://photon.komoot.io/api"
        const val GOOGLE_GEOCODING_URL = "https://maps.googleapis.com/maps/api/geocode/json"
        const val OSRM_ROUTE_BASE_URL = "https://router.project-osrm.org/route/v1"
        const val INDIA_COUNTRY_CODE = "in"
        const val INDIA_PHOTON_BBOX = "68.0,6.4,97.6,37.6"
        const val ACCEPT_LANGUAGE_INDIA = "en-IN,en;q=0.9"
        const val NOMINATIM_MIN_INTERVAL_MS = 1100L
        const val MAX_SEARCH_RESULTS = 10
        const val MIN_RESULTS_BEFORE_FALLBACK = 3
        const val CACHE_MAX_ENTRIES = 30
        const val CACHE_TTL_MS = 5 * 60 * 1000L

        /**
         * Builds a URL-encoded India-wide Nominatim search URL restricted strictly to `countrycodes=in`
         * without local viewbox or hardcoded city/GPS bias.
         */
        fun buildIndiaSearchUrl(
            baseUrl: String = NOMINATIM_SEARCH_URL,
            query: String,
            limit: Int = MAX_SEARCH_RESULTS
        ): okhttp3.HttpUrl {
            return baseUrl.toHttpUrl().newBuilder()
                .addQueryParameter("q", query.trim())
                .addQueryParameter("format", "jsonv2")
                .addQueryParameter("addressdetails", "1")
                .addQueryParameter("countrycodes", INDIA_COUNTRY_CODE)
                .addQueryParameter("limit", limit.toString())
                .build()
        }

        /**
         * Builds an India-wide Photon (Komoot / OSM) fuzzy search URL.
         * Uses the India bounding box; client-side parser also enforces `countrycode == "IN"`.
         */
        fun buildPhotonIndiaSearchUrl(
            baseUrl: String = PHOTON_SEARCH_URL,
            query: String,
            limit: Int = MAX_SEARCH_RESULTS
        ): okhttp3.HttpUrl {
            return baseUrl.toHttpUrl().newBuilder()
                .addQueryParameter("q", query.trim())
                .addQueryParameter("bbox", INDIA_PHOTON_BBOX)
                .addQueryParameter("lang", "en")
                .addQueryParameter("limit", limit.toString())
                .build()
        }

        /**
         * Builds an optional India-restricted Google Maps Geocoding API URL.
         * Only invoked when a developer supplies `GOOGLE_GEOCODING_API_KEY` externally.
         */
        fun buildGoogleIndiaGeocodingUrl(
            baseUrl: String = GOOGLE_GEOCODING_URL,
            query: String,
            apiKey: String
        ): okhttp3.HttpUrl {
            return baseUrl.toHttpUrl().newBuilder()
                .addQueryParameter("address", query.trim())
                .addQueryParameter("components", "country:IN")
                .addQueryParameter("region", INDIA_COUNTRY_CODE)
                .addQueryParameter("key", apiKey.trim())
                .build()
        }

        private fun defaultHttpClient(): OkHttpClient {
            return OkHttpClient.Builder()
                .connectTimeout(12, TimeUnit.SECONDS)
                .readTimeout(15, TimeUnit.SECONDS)
                .callTimeout(20, TimeUnit.SECONDS)
                .build()
        }

        fun isValidLatLng(lat: Double?, lng: Double?): Boolean {
            return lat != null &&
                lng != null &&
                lat in -90.0..90.0 &&
                lng in -180.0..180.0 &&
                !lat.isNaN() && !lng.isNaN()
        }

        fun mapTransitModeToOsrmProfile(transitMode: String): String? {
            return com.journex.safety.domain.EtaCalculator.osrmProfileForMode(transitMode)
        }

        /**
         * Strictly parses a Nominatim `/search?format=jsonv2` response so API error objects
         * or malformed JSON return [Result.failure] instead of silently pretending zero results.
         */
        fun parseNominatimSearchResponseStrict(
            json: String,
            originLat: Double? = null,
            originLng: Double? = null
        ): Result<List<PlaceSuggestion>> {
            return try {
                val element = JsonParser.parseString(json)
                if (element.isJsonObject) {
                    val err = element.asJsonObject.get("error")?.asString?.trim()
                    return Result.failure(
                        Exception(
                            if (!err.isNullOrBlank()) "OpenStreetMap search error: $err"
                            else "OpenStreetMap returned an unexpected response. Please try again."
                        )
                    )
                }
                if (!element.isJsonArray) {
                    return Result.failure(
                        Exception("OpenStreetMap returned an unexpected response format.")
                    )
                }
                Result.success(parseNominatimSearchResponse(json, originLat, originLng))
            } catch (_: Exception) {
                Result.failure(
                    Exception("Unable to read OpenStreetMap search response. Please retry.")
                )
            }
        }

        /**
         * Parses a Nominatim `/search?format=jsonv2` JSON array into [PlaceSuggestion] items.
         */
        fun parseNominatimSearchResponse(
            json: String,
            originLat: Double? = null,
            originLng: Double? = null
        ): List<PlaceSuggestion> {
            val element = JsonParser.parseString(json)
            if (!element.isJsonArray) return emptyList()

            val results = mutableListOf<PlaceSuggestion>()
            for (item in element.asJsonArray) {
                if (!item.isJsonObject) continue
                val obj = item.asJsonObject
                val lat = obj.get("lat")?.asString?.toDoubleOrNull() ?: continue
                val lon = obj.get("lon")?.asString?.toDoubleOrNull() ?: continue
                if (!isValidLatLng(lat, lon)) continue

                // Defensive country guard: if address.country_code is present, keep only India ("in").
                val countryCode = obj.get("address")
                    ?.takeIf { it.isJsonObject }
                    ?.asJsonObject
                    ?.get("country_code")
                    ?.takeIf { !it.isJsonNull }
                    ?.asString
                    ?.trim()
                    ?.lowercase(Locale.ROOT)
                if (!countryCode.isNullOrBlank() && countryCode != INDIA_COUNTRY_CODE) {
                    continue
                }

                val displayName = obj.get("display_name")?.asString?.trim().orEmpty()
                if (displayName.isBlank()) continue

                val rawName = obj.get("name")?.asString?.trim().orEmpty()
                val primaryText = rawName.ifBlank {
                    displayName.substringBefore(",").trim().ifBlank { displayName }
                }
                val secondaryText = if (displayName.startsWith(primaryText, ignoreCase = true) &&
                    displayName.length > primaryText.length
                ) {
                    displayName.substring(primaryText.length).trimStart(',', ' ')
                } else {
                    displayName
                }

                val osmType = obj.get("osm_type")?.asString?.trim().orEmpty()
                val osmId = obj.get("osm_id")?.asString?.trim().orEmpty()
                val placeId = when {
                    osmType.isNotBlank() && osmId.isNotBlank() -> "$osmType:$osmId"
                    obj.has("place_id") -> "nominatim:${obj.get("place_id").asString}"
                    else -> String.format(Locale.US, "%.5f,%.5f", lat, lon)
                }

                val distanceMeters = if (isValidLatLng(originLat, originLng)) {
                    (computeCorridorDistanceKm(originLat!!, originLng!!, lat, lon) * 1000.0).roundToInt()
                } else {
                    null
                }

                results.add(
                    PlaceSuggestion(
                        placeId = placeId,
                        primaryText = primaryText,
                        secondaryText = secondaryText,
                        fullText = displayName,
                        latitude = lat,
                        longitude = lon,
                        distanceMeters = distanceMeters,
                        provider = PlaceSuggestion.PROVIDER_NOMINATIM
                    )
                )
            }
            return results
        }

        /**
         * Strictly parses a Photon GeoJSON FeatureCollection response into India-only [PlaceSuggestion] items.
         */
        fun parsePhotonSearchResponseStrict(
            json: String,
            originLat: Double? = null,
            originLng: Double? = null
        ): Result<List<PlaceSuggestion>> {
            return try {
                val root = JsonParser.parseString(json)
                if (!root.isJsonObject) {
                    return Result.failure(Exception("Photon returned an unexpected response format."))
                }
                val features = root.asJsonObject.get("features")
                if (features == null || !features.isJsonArray) {
                    val errMsg = root.asJsonObject.get("message")?.asString?.trim()
                    return Result.failure(
                        Exception(
                            if (!errMsg.isNullOrBlank()) "Photon search error: $errMsg"
                            else "Photon returned an unexpected response format."
                        )
                    )
                }

                val results = mutableListOf<PlaceSuggestion>()
                for (el in features.asJsonArray) {
                    if (!el.isJsonObject) continue
                    val feature = el.asJsonObject
                    val geom = feature.get("geometry")?.takeIf { it.isJsonObject }?.asJsonObject ?: continue
                    val coords = geom.get("coordinates")?.takeIf { it.isJsonArray }?.asJsonArray ?: continue
                    if (coords.size() < 2) continue
                    val lon = coords[0].asDouble
                    val lat = coords[1].asDouble
                    if (!isValidLatLng(lat, lon) || !IndianAddressQueryHelper.isWithinIndiaBounds(lat, lon)) {
                        continue
                    }

                    val props = feature.get("properties")?.takeIf { it.isJsonObject }?.asJsonObject ?: continue
                    val countryCode = props.get("countrycode")
                        ?.takeIf { !it.isJsonNull }?.asString?.trim()?.lowercase(Locale.ROOT)
                    if (!countryCode.isNullOrBlank() && countryCode != INDIA_COUNTRY_CODE) {
                        continue
                    }

                    fun prop(key: String): String =
                        props.get(key)?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()

                    val name = prop("name")
                    val street = prop("street")
                    val houseNumber = prop("housenumber")
                    val locality = prop("locality")
                    val district = prop("district")
                    val city = prop("city")
                    val county = prop("county")
                    val state = prop("state")
                    val postcode = prop("postcode")
                    val country = prop("country").ifBlank { "India" }

                    val primaryText = listOf(name, street, locality, district, city, postcode)
                        .firstOrNull { it.isNotBlank() } ?: continue

                    val streetLine = listOf(houseNumber, street).filter { it.isNotBlank() }.joinToString(" ")
                    val addressParts = linkedSetOf<String>()
                    listOf(primaryText, streetLine, locality, district, city, county, state, postcode, country)
                        .filter { it.isNotBlank() }
                        .forEach { addressParts.add(it) }
                    val fullText = addressParts.joinToString(", ")
                    val secondaryText = addressParts.drop(1).joinToString(", ").ifBlank { fullText }

                    val osmType = prop("osm_type")
                    val osmId = prop("osm_id")
                    val placeId = if (osmType.isNotBlank() && osmId.isNotBlank()) {
                        "photon:$osmType:$osmId"
                    } else {
                        String.format(Locale.US, "photon:%.5f,%.5f", lat, lon)
                    }

                    val distanceMeters = if (isValidLatLng(originLat, originLng)) {
                        (computeCorridorDistanceKm(originLat!!, originLng!!, lat, lon) * 1000.0).roundToInt()
                    } else {
                        null
                    }

                    results.add(
                        PlaceSuggestion(
                            placeId = placeId,
                            primaryText = primaryText,
                            secondaryText = secondaryText,
                            fullText = fullText,
                            latitude = lat,
                            longitude = lon,
                            distanceMeters = distanceMeters,
                            provider = PlaceSuggestion.PROVIDER_PHOTON
                        )
                    )
                }
                Result.success(results)
            } catch (_: Exception) {
                Result.failure(Exception("Unable to read fallback geocoding search response."))
            }
        }

        /**
         * Strictly parses a Google Maps Geocoding API JSON response restricted to India.
         */
        fun parseGoogleGeocodingResponseStrict(
            json: String,
            originLat: Double? = null,
            originLng: Double? = null
        ): Result<List<PlaceSuggestion>> {
            return try {
                val root = JsonParser.parseString(json)
                if (!root.isJsonObject) {
                    return Result.failure(Exception("Google Geocoding returned an unexpected format."))
                }
                val obj = root.asJsonObject
                val status = obj.get("status")?.asString?.trim().orEmpty()
                if (status.equals("ZERO_RESULTS", ignoreCase = true)) {
                    return Result.success(emptyList())
                }
                if (!status.equals("OK", ignoreCase = true)) {
                    return Result.failure(Exception("Google Geocoding status: ${status.ifBlank { "UNKNOWN" }}."))
                }
                val items = obj.get("results")?.takeIf { it.isJsonArray }?.asJsonArray
                    ?: return Result.success(emptyList())

                val results = mutableListOf<PlaceSuggestion>()
                for (el in items) {
                    if (!el.isJsonObject) continue
                    val entry = el.asJsonObject
                    val formattedAddress = entry.get("formatted_address")?.asString?.trim().orEmpty()
                    if (formattedAddress.isBlank()) continue

                    val loc = entry.get("geometry")
                        ?.takeIf { it.isJsonObject }?.asJsonObject
                        ?.get("location")
                        ?.takeIf { it.isJsonObject }?.asJsonObject ?: continue
                    val lat = loc.get("lat")?.asDouble ?: continue
                    val lon = loc.get("lng")?.asDouble ?: continue
                    if (!isValidLatLng(lat, lon) || !IndianAddressQueryHelper.isWithinIndiaBounds(lat, lon)) {
                        continue
                    }

                    // Ensure country component is India when address_components are present
                    val components = entry.get("address_components")?.takeIf { it.isJsonArray }?.asJsonArray
                    if (components != null) {
                        var hasCountry = false
                        var isIndia = false
                        for (cEl in components) {
                            if (!cEl.isJsonObject) continue
                            val c = cEl.asJsonObject
                            val types = c.get("types")?.takeIf { it.isJsonArray }?.asJsonArray ?: continue
                            if (types.any { it.asString == "country" }) {
                                hasCountry = true
                                val shortName = c.get("short_name")?.asString?.trim().orEmpty()
                                if (shortName.equals("IN", ignoreCase = true)) {
                                    isIndia = true
                                }
                            }
                        }
                        if (hasCountry && !isIndia) continue
                    }

                    val primaryText = formattedAddress.substringBefore(",").trim().ifBlank { formattedAddress }
                    val secondaryText = if (formattedAddress.startsWith(primaryText) &&
                        formattedAddress.length > primaryText.length
                    ) {
                        formattedAddress.substring(primaryText.length).trimStart(',', ' ')
                    } else {
                        formattedAddress
                    }
                    val placeId = entry.get("place_id")?.asString?.trim().orEmpty()
                        .ifBlank { String.format(Locale.US, "google:%.5f,%.5f", lat, lon) }
                    val distanceMeters = if (isValidLatLng(originLat, originLng)) {
                        (computeCorridorDistanceKm(originLat!!, originLng!!, lat, lon) * 1000.0).roundToInt()
                    } else {
                        null
                    }

                    results.add(
                        PlaceSuggestion(
                            placeId = placeId,
                            primaryText = primaryText,
                            secondaryText = secondaryText,
                            fullText = formattedAddress,
                            latitude = lat,
                            longitude = lon,
                            distanceMeters = distanceMeters,
                            provider = PlaceSuggestion.PROVIDER_GOOGLE
                        )
                    )
                }
                Result.success(results)
            } catch (_: Exception) {
                Result.failure(Exception("Unable to read Google Geocoding response."))
            }
        }

        /**
         * Parses a Nominatim `/reverse?format=jsonv2` JSON object into a [SelectedDestination].
         * Keeps the user's exact pinned [pinLat]/[pinLng] coordinates rather than snapping away.
         */
        fun parseNominatimReverseResponse(
            json: String,
            pinLat: Double,
            pinLng: Double
        ): SelectedDestination? {
            val element = JsonParser.parseString(json)
            if (!element.isJsonObject) return null
            val obj = element.asJsonObject
            if (obj.has("error")) return null

            val displayName = obj.get("display_name")?.asString?.trim().orEmpty()
            val rawName = obj.get("name")?.asString?.trim().orEmpty()
            val addressObj = obj.get("address")?.takeIf { it.isJsonObject }?.asJsonObject

            val resolvedName = extractShortName(rawName, addressObj, displayName)
            val resolvedAddress = displayName.ifBlank {
                String.format(Locale.US, "%.5f, %.5f", pinLat, pinLng)
            }

            val osmType = obj.get("osm_type")?.asString?.trim().orEmpty()
            val osmId = obj.get("osm_id")?.asString?.trim().orEmpty()
            val placeId = if (osmType.isNotBlank() && osmId.isNotBlank()) "$osmType:$osmId" else ""

            return SelectedDestination(
                name = resolvedName,
                formattedAddress = resolvedAddress,
                latitude = pinLat,
                longitude = pinLng,
                placeId = placeId,
                source = DestinationSource.MAP_PIN
            )
        }

        private fun extractShortName(
            rawName: String,
            addressObj: JsonObject?,
            displayName: String
        ): String {
            if (rawName.isNotBlank()) return rawName
            val candidateKeys = listOf(
                "amenity", "building", "road", "neighbourhood",
                "suburb", "city_district", "town", "city", "village"
            )
            if (addressObj != null) {
                for (key in candidateKeys) {
                    val value = addressObj.get(key)?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
                    if (value.isNotBlank()) return value
                }
            }
            return displayName.substringBefore(",").trim().ifBlank { "Pinned Location" }
        }

        /**
         * Parses an OSRM `/route/v1/...` GeoJSON response into its primary [RoutePreview].
         */
        fun parseOsrmRouteResponse(json: String, profile: String): RoutePreview? {
            return parseOsrmRoutesResponse(json, profile).firstOrNull()
        }

        /**
         * Parses all valid routes from an OSRM `/route/v1/...` GeoJSON response,
         * sorted by shortest travel duration first.
         */
        fun parseOsrmRoutesResponse(json: String, profile: String): List<RoutePreview> {
            return try {
                val root = JsonParser.parseString(json)
                if (!root.isJsonObject) return emptyList()
                val obj = root.asJsonObject
                val code = obj.get("code")?.asString.orEmpty()
                if (!code.equals("Ok", ignoreCase = true)) return emptyList()

                val routes = obj.getAsJsonArray("routes") ?: return emptyList()
                val parsed = mutableListOf<RoutePreview>()
                for (i in 0 until routes.size()) {
                    val routeEl = routes[i]
                    if (!routeEl.isJsonObject) continue
                    val routeObj = routeEl.asJsonObject
                    val distance = routeObj.get("distance")?.asDouble ?: continue
                    val duration = routeObj.get("duration")?.asDouble ?: continue
                    if (!distance.isFinite() || distance <= 0.0 || !duration.isFinite() || duration <= 0.0) {
                        continue
                    }
                    val geometry = routeObj.getAsJsonObject("geometry") ?: continue
                    val coordsArray = geometry.getAsJsonArray("coordinates") ?: continue

                    val points = mutableListOf<RoutePoint>()
                    for (coordEl in coordsArray) {
                        if (!coordEl.isJsonArray) continue
                        val pair = coordEl.asJsonArray
                        if (pair.size() < 2) continue
                        val lon = pair[0].asDouble
                        val lat = pair[1].asDouble
                        if (isValidLatLng(lat, lon)) {
                            points.add(RoutePoint(latitude = lat, longitude = lon))
                        }
                    }
                    if (points.size < 2) continue

                    val legSummary = routeObj.getAsJsonArray("legs")
                        ?.takeIf { it.size() > 0 && it[0].isJsonObject }
                        ?.get(0)?.asJsonObject
                        ?.get("summary")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()

                    parsed.add(
                        RoutePreview(
                            points = points,
                            distanceMeters = distance,
                            durationSeconds = duration,
                            profile = profile,
                            routeIndex = i,
                            label = legSummary
                        )
                    )
                }
                parsed.sortedBy { it.durationSeconds }.mapIndexed { idx, route ->
                    val defaultLabel = if (idx == 0) "Fastest route" else "Alternative ${idx}"
                    route.copy(
                        routeIndex = idx,
                        label = route.label.ifBlank { defaultLabel }
                    )
                }
            } catch (_: Exception) {
                emptyList()
            }
        }

        /**
         * Great-circle distance in kilometers between two coordinate pairs (matches backend Haversine formula).
         */
        fun computeCorridorDistanceKm(
            startLat: Double,
            startLng: Double,
            endLat: Double,
            endLng: Double
        ): Double {
            val earthRadiusKm = 6371.0
            val dLat = Math.toRadians(endLat - startLat)
            val dLng = Math.toRadians(endLng - startLng)
            val a = sin(dLat / 2) * sin(dLat / 2) +
                cos(Math.toRadians(startLat)) * cos(Math.toRadians(endLat)) *
                sin(dLng / 2) * sin(dLng / 2)
            val c = 2 * atan2(sqrt(a), sqrt((1.0 - a).coerceAtLeast(0.0)))
            return earthRadiusKm * c
        }
    }
}
