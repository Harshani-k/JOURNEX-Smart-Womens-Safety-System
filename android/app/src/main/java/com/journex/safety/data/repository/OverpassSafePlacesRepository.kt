package com.journex.safety.data.repository

import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

enum class SafePlaceCategory(val label: String, val defaultHelpline: String) {
    POLICE("Police", "112"),
    HOSPITAL("Hospital", "108"),
    TRANSIT("Transit Hub", "1091")
}

data class SafePlaceResult(
    val id: String,
    val name: String,
    val category: SafePlaceCategory,
    val latitude: Double,
    val longitude: Double,
    val distanceMeters: Double,
    val address: String,
    val phone: String
) {
    fun formattedDistance(): String {
        return if (distanceMeters < 1000.0) {
            "${distanceMeters.toInt()} m away"
        } else {
            String.format(Locale.US, "%.1f km away", distanceMeters / 1000.0)
        }
    }
}

class OverpassSafePlacesRepository(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build(),
    private val isNetworkAvailable: () -> Boolean = { true }
) {
    companion object {
        private const val OVERPASS_URL = "https://overpass-api.de/api/interpreter"
        private const val USER_AGENT = "JOURNEX-Safety-App/1.0 (college-safety-project)"
        private const val CACHE_TTL_MS = 5 * 60 * 1000L

        fun haversineMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
            val r = 6371000.0
            val dLat = Math.toRadians(lat2 - lat1)
            val dLon = Math.toRadians(lon2 - lon1)
            val a = sin(dLat / 2).pow(2) +
                cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2).pow(2)
            return 2 * r * asin(sqrt(a.coerceIn(0.0, 1.0)))
        }

        fun buildOverpassQuery(lat: Double, lng: Double, radiusMeters: Int = 5000): String {
            return """
                [out:json][timeout:12];
                (
                  node["amenity"="police"](around:$radiusMeters,$lat,$lng);
                  way["amenity"="police"](around:$radiusMeters,$lat,$lng);
                  node["amenity"="hospital"](around:$radiusMeters,$lat,$lng);
                  way["amenity"="hospital"](around:$radiusMeters,$lat,$lng);
                  node["amenity"="bus_station"](around:$radiusMeters,$lat,$lng);
                  node["railway"="station"](around:$radiusMeters,$lat,$lng);
                  node["station"="subway"](around:$radiusMeters,$lat,$lng);
                );
                out center 30;
            """.trimIndent()
        }

        fun parseOverpassResponse(
            jsonBody: String,
            userLat: Double,
            userLng: Double
        ): List<SafePlaceResult> {
            val root = JsonParser.parseString(jsonBody).asJsonObject
            val elements = root.getAsJsonArray("elements") ?: return emptyList()
            val results = mutableListOf<SafePlaceResult>()
            val seenNames = mutableSetOf<String>()

            for (i in 0 until elements.size()) {
                val el = elements[i]?.takeIf { it.isJsonObject }?.asJsonObject ?: continue
                val tags = el.getAsJsonObject("tags") ?: continue
                val center = el.getAsJsonObject("center")
                val lat = el.get("lat")?.takeIf { it.isJsonPrimitive }?.asDouble
                    ?: center?.get("lat")?.takeIf { it.isJsonPrimitive }?.asDouble
                    ?: continue
                val lng = el.get("lon")?.takeIf { it.isJsonPrimitive }?.asDouble
                    ?: center?.get("lon")?.takeIf { it.isJsonPrimitive }?.asDouble
                    ?: continue

                val amenity = tags.get("amenity")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
                val railway = tags.get("railway")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
                val station = tags.get("station")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()

                val category = when {
                    amenity == "police" -> SafePlaceCategory.POLICE
                    amenity == "hospital" -> SafePlaceCategory.HOSPITAL
                    amenity == "bus_station" || railway == "station" || station == "subway" -> SafePlaceCategory.TRANSIT
                    else -> continue
                }

                val name = tags.get("name")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty().ifBlank {
                    when (category) {
                        SafePlaceCategory.POLICE -> "Police Station"
                        SafePlaceCategory.HOSPITAL -> "Hospital / Medical Center"
                        SafePlaceCategory.TRANSIT -> "Transit Station"
                    }
                }

                val dedupKey = "${category.name}:${name.lowercase(Locale.US)}"
                if (!seenNames.add(dedupKey)) continue

                val addressParts = listOfNotNull(
                    tags.get("addr:street")?.takeIf { it.isJsonPrimitive }?.asString?.takeIf { it.isNotBlank() },
                    tags.get("addr:suburb")?.takeIf { it.isJsonPrimitive }?.asString?.takeIf { it.isNotBlank() },
                    tags.get("addr:city")?.takeIf { it.isJsonPrimitive }?.asString?.takeIf { it.isNotBlank() }
                )
                val address = if (addressParts.isNotEmpty()) {
                    addressParts.joinToString(", ")
                } else {
                    String.format(Locale.US, "%.4f, %.4f", lat, lng)
                }

                val phone = tags.get("phone")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
                    .ifBlank { tags.get("contact:phone")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty() }
                    .ifBlank { category.defaultHelpline }

                val id = el.get("id")?.takeIf { it.isJsonPrimitive }?.asLong?.toString() ?: i.toString()
                val dist = haversineMeters(userLat, userLng, lat, lng)
                results.add(
                    SafePlaceResult(
                        id = id,
                        name = name,
                        category = category,
                        latitude = lat,
                        longitude = lng,
                        distanceMeters = dist,
                        address = address,
                        phone = phone
                    )
                )
            }

            return results.sortedBy { it.distanceMeters }
        }
    }

    private data class CacheEntry(
        val key: String,
        val timestampMs: Long,
        val results: List<SafePlaceResult>
    )

    private var lastCache: CacheEntry? = null

    suspend fun fetchNearbySafePlaces(
        lat: Double,
        lng: Double,
        radiusMeters: Int = 5000
    ): Result<List<SafePlaceResult>> = withContext(Dispatchers.IO) {
        val bucketKey = String.format(Locale.US, "%.3f,%.3f,%d", lat, lng, radiusMeters)
        val cached = lastCache
        if (cached != null && cached.key == bucketKey &&
            (System.currentTimeMillis() - cached.timestampMs) < CACHE_TTL_MS
        ) {
            return@withContext Result.success(cached.results)
        }

        if (!isNetworkAvailable()) {
            return@withContext Result.failure(IllegalStateException("Offline: showing emergency helpline directory."))
        }

        try {
            val query = buildOverpassQuery(lat, lng, radiusMeters)
            val body = FormBody.Builder().add("data", query).build()
            val request = Request.Builder()
                .url(OVERPASS_URL)
                .header("User-Agent", USER_AGENT)
                .post(body)
                .build()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return@withContext Result.failure(
                        IllegalStateException("Overpass API returned HTTP ${response.code}")
                    )
                }
                val jsonBody = response.body?.string().orEmpty()
                val parsed = parseOverpassResponse(jsonBody, lat, lng)
                lastCache = CacheEntry(bucketKey, System.currentTimeMillis(), parsed)
                Result.success(parsed)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
