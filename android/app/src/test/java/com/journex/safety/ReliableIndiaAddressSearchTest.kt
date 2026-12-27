package com.journex.safety

import com.journex.safety.data.remote.model.DestinationSource
import com.journex.safety.data.remote.model.PlaceSuggestion
import com.journex.safety.data.remote.model.RoutePreview
import com.journex.safety.data.remote.model.SelectedDestination
import com.journex.safety.data.repository.DestinationLocationDataSource
import com.journex.safety.data.repository.IndianAddressQueryHelper
import com.journex.safety.data.repository.OsmGeocodingRepository
import com.journex.safety.ui.screens.journey.JourneySetupViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.SocketTimeoutException
import java.util.concurrent.CopyOnWriteArrayList

@OptIn(ExperimentalCoroutinesApi::class)
class ReliableIndiaAddressSearchTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun jsonResponse(request: okhttp3.Request, code: Int, body: String): Response {
        return Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message(if (code == 200) "OK" else "Error")
            .body(body.toResponseBody("application/json".toMediaType()))
            .build()
    }

    @Test
    fun testQueryNormalizationAbbreviationsAndPinCode() {
        val normalized = IndianAddressQueryHelper.normalizeQuery("  12,  MG Rd.,  PSG Hosp , Coimbatore  641 004  ")
        assertTrue(normalized.contains("Road"))
        assertTrue(normalized.contains("Hospital"))
        assertTrue(normalized.contains("641004"))
        assertFalse(normalized.contains("  "))
        assertEquals("641004", IndianAddressQueryHelper.extractPinCode("Peelamedu 641 004"))
        assertNull(IndianAddressQueryHelper.extractPinCode("Sector 12 Noida"))
    }

    @Test
    fun testAlternateSpellingsPreserveIntentWithoutHardcodingSingleCity() {
        assertEquals("Bengaluru Airport", IndianAddressQueryHelper.applyAlternateSpellings("Banglore Airpot"))
        assertEquals("Coimbatore Railway Station", IndianAddressQueryHelper.applyAlternateSpellings("Coimbator Railway Staton"))
        assertEquals("Hope College Hospital, Coimbatore", IndianAddressQueryHelper.applyAlternateSpellings("Hopes Hospital, Coimbatore"))
        assertEquals("MG Road, Kochi", IndianAddressQueryHelper.applyAlternateSpellings("MG Road, Cochin"))
        assertEquals("Chennai Central", IndianAddressQueryHelper.applyAlternateSpellings("Madras Central"))
    }

    @Test
    fun testResidentialDoorNumberStrippingAndBoundedCandidates() {
        val candidates = IndianAddressQueryHelper.buildQueryCandidates(
            "Flat 3B, No. 12, Avinashi Road, Peelamedu, Coimbatore 641004"
        )
        assertTrue(candidates.isNotEmpty())
        assertTrue(candidates.size <= IndianAddressQueryHelper.MAX_FALLBACK_CANDIDATES)
        assertEquals("Flat 3B, No. 12, Avinashi Road, Peelamedu, Coimbatore 641004", candidates.first())
        assertTrue(
            "Expected stripped street/locality fallback in $candidates",
            candidates.any { it.contains("Avinashi Road") && !it.startsWith("Flat 3B") }
        )
    }

    @Test
    fun testPhotonParserFiltersStrictlyToIndia() {
        val photonJson = """
            {
              "type": "FeatureCollection",
              "features": [
                {
                  "type": "Feature",
                  "geometry": {"type": "Point", "coordinates": [77.0028, 11.0247]},
                  "properties": {
                    "osm_type": "W",
                    "osm_id": 5001,
                    "name": "Hope College",
                    "street": "Avinashi Road",
                    "city": "Coimbatore",
                    "state": "Tamil Nadu",
                    "postcode": "641004",
                    "countrycode": "IN",
                    "country": "India"
                  }
                },
                {
                  "type": "Feature",
                  "geometry": {"type": "Point", "coordinates": [-0.1276, 51.5072]},
                  "properties": {
                    "osm_type": "N",
                    "osm_id": 9001,
                    "name": "Hope Street",
                    "city": "London",
                    "countrycode": "GB",
                    "country": "United Kingdom"
                  }
                },
                {
                  "type": "Feature",
                  "geometry": {"type": "Point", "coordinates": [88.3639, 22.5726]},
                  "properties": {
                    "osm_type": "N",
                    "osm_id": 6002,
                    "name": "Park Street",
                    "city": "Kolkata",
                    "state": "West Bengal",
                    "countrycode": "IN",
                    "country": "India"
                  }
                }
              ]
            }
        """.trimIndent()

        val parsed = OsmGeocodingRepository.parsePhotonSearchResponseStrict(photonJson)
        assertTrue(parsed.isSuccess)
        val list = parsed.getOrThrow()
        assertEquals(2, list.size)
        assertTrue(list.all { it.provider == PlaceSuggestion.PROVIDER_PHOTON })
        assertTrue(list.all { it.fullText.contains("India") })
        assertFalse(list.any { it.primaryText == "Hope Street" })
    }

    @Test
    fun testGoogleGeocodingParserFiltersStrictlyToIndia() {
        val googleJson = """
            {
              "status": "OK",
              "results": [
                {
                  "place_id": "ChIJIndia1",
                  "formatted_address": "12, Avinashi Rd, Peelamedu, Coimbatore, Tamil Nadu 641004, India",
                  "geometry": {"location": {"lat": 11.0247, "lng": 77.0028}},
                  "address_components": [
                    {"short_name": "IN", "types": ["country", "political"]}
                  ]
                },
                {
                  "place_id": "ChIJUS2",
                  "formatted_address": "12 Main St, Austin, TX, USA",
                  "geometry": {"location": {"lat": 30.2672, "lng": -97.7431}},
                  "address_components": [
                    {"short_name": "US", "types": ["country", "political"]}
                  ]
                }
              ]
            }
        """.trimIndent()

        val parsed = OsmGeocodingRepository.parseGoogleGeocodingResponseStrict(googleJson)
        assertTrue(parsed.isSuccess)
        val list = parsed.getOrThrow()
        assertEquals(1, list.size)
        assertEquals(PlaceSuggestion.PROVIDER_GOOGLE, list[0].provider)
        assertEquals("ChIJIndia1", list[0].placeId)
    }

    @Test
    fun testNominatimZeroResultsFallsBackToPhoton() = runTest {
        val calledUrls = CopyOnWriteArrayList<String>()
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val url = chain.request().url.toString()
                calledUrls.add(url)
                if (url.contains("nominatim")) {
                    jsonResponse(chain.request(), 200, "[]")
                } else {
                    jsonResponse(
                        chain.request(),
                        200,
                        """
                        {
                          "type": "FeatureCollection",
                          "features": [
                            {
                              "type": "Feature",
                              "geometry": {"type": "Point", "coordinates": [77.7066, 13.1986]},
                              "properties": {
                                "osm_type": "W",
                                "osm_id": 777,
                                "name": "Kempegowda International Airport",
                                "city": "Bengaluru",
                                "state": "Karnataka",
                                "postcode": "560300",
                                "countrycode": "IN",
                                "country": "India"
                              }
                            }
                          ]
                        }
                        """.trimIndent()
                    )
                }
            })
            .build()

        val repo = OsmGeocodingRepository(
            httpClient = client,
            isNetworkAvailable = { true },
            googleGeocodingApiKey = ""
        )
        val result = repo.searchPlaces("Banglore Airport")
        assertTrue(result.isSuccess)
        val list = result.getOrThrow()
        assertEquals(1, list.size)
        assertEquals("Kempegowda International Airport", list[0].primaryText)
        assertEquals(PlaceSuggestion.PROVIDER_PHOTON, list[0].provider)
        assertTrue(calledUrls.any { it.contains("nominatim") })
        assertTrue(calledUrls.any { it.contains("photon") })
        assertFalse("Google Geocoding must NOT be called when key is blank", calledUrls.any { it.contains("googleapis") })
    }

    @Test
    fun testNominatimTimeoutFallsBackToPhotonAndAllFailReturnsFailure() = runTest {
        // Case 1: Nominatim times out, Photon succeeds
        val fallbackClient = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val url = chain.request().url.toString()
                if (url.contains("nominatim")) {
                    throw SocketTimeoutException("Simulated Nominatim timeout")
                }
                jsonResponse(
                    chain.request(),
                    200,
                    """
                    {
                      "type": "FeatureCollection",
                      "features": [
                        {
                          "type": "Feature",
                          "geometry": {"type": "Point", "coordinates": [76.9669, 10.9968]},
                          "properties": {
                            "osm_type": "N",
                            "osm_id": 888,
                            "name": "Coimbatore Railway Station",
                            "city": "Coimbatore",
                            "state": "Tamil Nadu",
                            "countrycode": "IN",
                            "country": "India"
                          }
                        }
                      ]
                    }
                    """.trimIndent()
                )
            })
            .build()

        val repoFallback = OsmGeocodingRepository(httpClient = fallbackClient, isNetworkAvailable = { true })
        val fallbackRes = repoFallback.searchPlaces("Coimbator Railway Station")
        assertTrue(fallbackRes.isSuccess)
        assertEquals("Coimbatore Railway Station", fallbackRes.getOrThrow().first().primaryText)
        assertEquals(PlaceSuggestion.PROVIDER_PHOTON, fallbackRes.getOrThrow().first().provider)

        // Case 2: Both Nominatim and Photon fail -> MUST return failure, NOT empty list
        val allFailClient = OkHttpClient.Builder()
            .addInterceptor(Interceptor { _ ->
                throw SocketTimeoutException("Network timeout")
            })
            .build()
        val repoFail = OsmGeocodingRepository(httpClient = allFailClient, isNetworkAvailable = { true })
        val failRes = repoFail.searchPlaces("Saravana Stores, T Nagar, Chennai")
        assertTrue(failRes.isFailure)
        assertTrue(failRes.exceptionOrNull()!!.message!!.contains("timed out", ignoreCase = true))
    }

    @Test
    fun testOptionalGoogleGeocodingTriggeredOnlyWhenKeyConfiguredAndNeverLeaksKey() = runTest {
        val fakeKey = "TEST_EXTERNAL_KEY_PLACEHOLDER"
        val calledUrls = CopyOnWriteArrayList<String>()
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val url = chain.request().url.toString()
                calledUrls.add(url)
                when {
                    url.contains("nominatim") -> jsonResponse(chain.request(), 200, "[]")
                    url.contains("photon") -> jsonResponse(chain.request(), 200, """{"type":"FeatureCollection","features":[]}""")
                    url.contains("googleapis") -> {
                        assertEquals("country:IN", chain.request().url.queryParameter("components"))
                        jsonResponse(
                            chain.request(),
                            200,
                            """
                            {
                              "status": "OK",
                              "results": [
                                {
                                  "place_id": "g_place_1",
                                  "formatted_address": "Shree Sai Residency, Lane 4, Pune, Maharashtra 411001, India",
                                  "geometry": {"location": {"lat": 18.5204, "lng": 73.8567}},
                                  "address_components": [{"short_name": "IN", "types": ["country"]}]
                                }
                              ]
                            }
                            """.trimIndent()
                        )
                    }
                    else -> jsonResponse(chain.request(), 404, "{}")
                }
            })
            .build()

        val repo = OsmGeocodingRepository(
            httpClient = client,
            isNetworkAvailable = { true },
            googleGeocodingApiKey = fakeKey
        )
        val res = repo.searchPlaces("Shree Sai Residency, Lane 4, Pune 411001")
        assertTrue(res.isSuccess)
        assertEquals(PlaceSuggestion.PROVIDER_GOOGLE, res.getOrThrow().first().provider)
        assertTrue(calledUrls.any { it.contains("googleapis") })

        // Verify error path never leaks key in message
        val errClient = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val url = chain.request().url.toString()
                if (url.contains("googleapis")) {
                    throw java.io.IOException("Failed connecting with key=$fakeKey")
                }
                jsonResponse(chain.request(), 503, "")
            })
            .build()
        val errRepo = OsmGeocodingRepository(httpClient = errClient, isNetworkAvailable = { true }, googleGeocodingApiKey = fakeKey)
        val errRes = errRepo.searchPlaces("Unreachable Apartment, Mumbai")
        assertTrue(errRes.isFailure)
        assertFalse(errRes.exceptionOrNull()!!.message.orEmpty().contains(fakeKey))
    }

    @Test
    fun testDeduplicationCollapsesSamePlaceAcrossProviders() {
        val items = listOf(
            PlaceSuggestion("way:1", "Prestige Lakeside Habitat", "Varthur, Bengaluru, India", "Prestige Lakeside Habitat, Varthur, Bengaluru, India", 12.9400, 77.7450, provider = PlaceSuggestion.PROVIDER_NOMINATIM),
            PlaceSuggestion("photon:W:1", "Prestige Lakeside Habitat", "Whitefield, Bengaluru, India", "Prestige Lakeside Habitat, Whitefield, Bengaluru, India", 12.9403, 77.7452, provider = PlaceSuggestion.PROVIDER_PHOTON),
            PlaceSuggestion("node:2", "Alangulam", "Tenkasi, Tamil Nadu, India", "Alangulam, Tenkasi, Tamil Nadu, India", 8.8675, 77.4981, provider = PlaceSuggestion.PROVIDER_NOMINATIM)
        )
        val deduped = IndianAddressQueryHelper.deduplicateResults(items)
        assertEquals(2, deduped.size)
        assertEquals("Nominatim (OSM)", deduped[0].provider)
        assertEquals("Alangulam", deduped[1].primaryText)
    }

    @Test
    fun testProviderPreservedOnSelectionAndManualMapPinFallbackRestoresCoordinates() = runTest {
        val fakeSource = object : DestinationLocationDataSource {
            override suspend fun searchPlaces(query: String, originLat: Double?, originLng: Double?): Result<List<PlaceSuggestion>> =
                Result.success(
                    listOf(
                        PlaceSuggestion(
                            placeId = "photon:W:42",
                            primaryText = "100 Feet Road",
                            secondaryText = "Gandhipuram, Coimbatore, Tamil Nadu 641001, India",
                            fullText = "100 Feet Road, Gandhipuram, Coimbatore, Tamil Nadu 641001, India",
                            latitude = 11.0185,
                            longitude = 76.9682,
                            provider = PlaceSuggestion.PROVIDER_PHOTON
                        )
                    )
                )

            override suspend fun reverseGeocode(latitude: Double, longitude: Double): Result<SelectedDestination> =
                Result.success(
                    SelectedDestination(
                        name = "Unmapped Lane",
                        formattedAddress = "Near Village Panchayat, Munnar, Kerala, India",
                        latitude = latitude,
                        longitude = longitude,
                        placeId = "node:909",
                        source = DestinationSource.MAP_PIN
                    )
                )

            override suspend fun fetchRoutePreview(
                originLat: Double, originLng: Double, destLat: Double, destLng: Double, transitMode: String
            ): Result<RoutePreview> = Result.failure(Exception("not needed"))
        }

        val vm = JourneySetupViewModel(fakeSource)
        vm.onSearchQueryChanged("100 Feet Road, Gandhipuram, Coimbatore")
        vm.submitSearch(force = true)
        advanceUntilIdle()

        val photonItem = vm.uiState.value.suggestions.first()
        vm.selectPlaceSuggestion(photonItem)
        advanceUntilIdle()

        val selected = vm.uiState.value.selectedDestination!!
        assertEquals(DestinationSource.PHOTON, selected.source)
        assertEquals(PlaceSuggestion.PROVIDER_PHOTON, selected.provider)
        assertEquals(11.0185, selected.latitude, 0.0001)
        assertEquals(76.9682, selected.longitude, 0.0001)
        assertNull(vm.validateForSubmit())

        // Manual map pin fallback overrides destination with exact pinned coordinates
        vm.openMapPicker()
        vm.onMapCameraIdle(10.0889, 77.0595)
        advanceTimeBy(JourneySetupViewModel.MAP_SETTLE_DELAY_MS + 100L)
        advanceUntilIdle()
        vm.confirmMapPinDestination()

        val pinned = vm.uiState.value.selectedDestination!!
        assertEquals(DestinationSource.MAP_PIN, pinned.source)
        assertEquals(PlaceSuggestion.PROVIDER_MAP_PIN, pinned.provider)
        assertEquals(10.0889, pinned.latitude, 0.0001)
        assertEquals(77.0595, pinned.longitude, 0.0001)
        assertEquals("Unmapped Lane", pinned.toBackendName())
    }
}
