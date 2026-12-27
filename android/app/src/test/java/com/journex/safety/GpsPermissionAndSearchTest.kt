package com.journex.safety

import com.journex.safety.data.remote.model.DestinationSource
import com.journex.safety.data.remote.model.PlaceSuggestion
import com.journex.safety.data.remote.model.RoutePreview
import com.journex.safety.data.remote.model.SelectedDestination
import com.journex.safety.data.repository.DestinationLocationDataSource
import com.journex.safety.data.repository.OsmGeocodingRepository
import com.journex.safety.ui.screens.journey.GpsStatus
import com.journex.safety.ui.screens.journey.JourneySetupViewModel
import com.journex.safety.utils.BackgroundPermissionStrategy
import com.journex.safety.utils.PermissionUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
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
import java.util.concurrent.atomic.AtomicInteger
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class GpsPermissionAndSearchTest {

    private val testDispatcher = StandardTestDispatcher()

    private class FakeLocationSource : DestinationLocationDataSource {
        var searchResult: Result<List<PlaceSuggestion>> = Result.success(emptyList())
        var reverseResult: Result<SelectedDestination> = Result.failure(Exception("not set"))
        var routeResult: Result<RoutePreview> = Result.failure(Exception("not set"))

        override suspend fun searchPlaces(
            query: String,
            originLat: Double?,
            originLng: Double?
        ): Result<List<PlaceSuggestion>> = searchResult

        override suspend fun reverseGeocode(
            latitude: Double,
            longitude: Double
        ): Result<SelectedDestination> = reverseResult

        override suspend fun fetchRoutePreview(
            originLat: Double,
            originLng: Double,
            destLat: Double,
            destLng: Double,
            transitMode: String
        ): Result<RoutePreview> = routeResult
    }

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun testPreciseLocationPermissionGranted() {
        val vm = JourneySetupViewModel(FakeLocationSource())
        val shouldFetch = vm.evaluateLocationEnvironment(
            hasFine = true,
            hasCoarse = true,
            isLocationEnabled = true,
            hasBackground = true
        )
        assertTrue(shouldFetch)
        assertEquals(GpsStatus.LOCATING, vm.uiState.value.gpsStatus)
        assertFalse(vm.uiState.value.hasApproximateOnlyPermission)

        vm.updateOrigin(11.0168, 76.9558, "Gandhipuram, Coimbatore", accuracyMeters = 12f)
        assertEquals(GpsStatus.READY_PRECISE, vm.uiState.value.gpsStatus)
        assertNull(vm.uiState.value.gpsMessage)
    }

    @Test
    fun testLocationPermissionDeniedShowsActionableState() {
        val vm = JourneySetupViewModel(FakeLocationSource())
        val shouldFetch = vm.onLocationPermissionResult(
            fineGranted = false,
            coarseGranted = false,
            shouldShowRationale = true,
            isLocationEnabled = true,
            hasBackground = false
        )
        assertFalse(shouldFetch)
        assertEquals(GpsStatus.PERMISSION_DENIED, vm.uiState.value.gpsStatus)
        assertNotNull(vm.uiState.value.gpsMessage)
        assertTrue(vm.uiState.value.gpsMessage!!.contains("denied", ignoreCase = true))
    }

    @Test
    fun testLocationPermissionPermanentlyDeniedPromptsAppSettings() {
        val vm = JourneySetupViewModel(FakeLocationSource())
        val shouldFetch = vm.onLocationPermissionResult(
            fineGranted = false,
            coarseGranted = false,
            shouldShowRationale = false,
            isLocationEnabled = true,
            hasBackground = false
        )
        assertFalse(shouldFetch)
        assertEquals(GpsStatus.PERMISSION_PERMANENTLY_DENIED, vm.uiState.value.gpsStatus)
        assertTrue(vm.uiState.value.gpsMessage!!.contains("App Settings", ignoreCase = true))
    }

    @Test
    fun testDeviceGpsDisabledShowsEnableLocationPrompt() {
        val vm = JourneySetupViewModel(FakeLocationSource())
        val shouldFetch = vm.evaluateLocationEnvironment(
            hasFine = true,
            hasCoarse = true,
            isLocationEnabled = false,
            hasBackground = true
        )
        assertFalse(shouldFetch)
        assertEquals(GpsStatus.GPS_DISABLED, vm.uiState.value.gpsStatus)
        assertTrue(vm.uiState.value.gpsMessage!!.contains("Enable Location", ignoreCase = true))
    }

    @Test
    fun testGpsEnabledAfterReturningFromSettingsTriggersAutoRefresh() {
        val vm = JourneySetupViewModel(FakeLocationSource())
        // Initially GPS off
        assertFalse(
            vm.evaluateLocationEnvironment(
                hasFine = true,
                hasCoarse = true,
                isLocationEnabled = false,
                hasBackground = false
            )
        )
        assertEquals(GpsStatus.GPS_DISABLED, vm.uiState.value.gpsStatus)

        // User returns from Android Location Settings with GPS turned ON
        val shouldAutoRefresh = vm.onReturnedFromSettings(
            hasFine = true,
            hasCoarse = true,
            isLocationEnabled = true,
            hasBackground = false
        )
        assertTrue(shouldAutoRefresh)
        assertEquals(GpsStatus.LOCATING, vm.uiState.value.gpsStatus)
        assertFalse(vm.uiState.value.hasBackgroundPermission)
    }

    @Test
    fun testApproximateOnlyLocationPermissionHandledDistinctly() {
        val vm = JourneySetupViewModel(FakeLocationSource())
        val shouldFetch = vm.onLocationPermissionResult(
            fineGranted = false,
            coarseGranted = true,
            shouldShowRationale = false,
            isLocationEnabled = true,
            hasBackground = false
        )
        assertTrue(shouldFetch)
        assertTrue(vm.uiState.value.hasApproximateOnlyPermission)

        vm.updateOrigin(11.0200, 77.0000, "Peelamedu, Coimbatore", accuracyMeters = 1200f)
        assertEquals(GpsStatus.READY_APPROXIMATE, vm.uiState.value.gpsStatus)
        assertTrue(vm.uiState.value.gpsMessage!!.contains("Precise", ignoreCase = true))
    }

    @Test
    fun testMultiplePlaceSearchResultsReturnedAndSelected() = runTest {
        val fake = FakeLocationSource()
        val multiResults = listOf(
            PlaceSuggestion(
                placeId = "way:101",
                primaryText = "PSG Hospital",
                secondaryText = "Avinashi Road, Peelamedu, Coimbatore",
                fullText = "PSG Hospital, Avinashi Road, Peelamedu, Coimbatore, Tamil Nadu 641004",
                latitude = 11.01875,
                longitude = 77.00701,
                distanceMeters = 5200
            ),
            PlaceSuggestion(
                placeId = "node:102",
                primaryText = "PSG Hospital Pharmacy",
                secondaryText = "Peelamedu, Coimbatore",
                fullText = "PSG Hospital Pharmacy, Peelamedu, Coimbatore, Tamil Nadu 641004",
                latitude = 11.01890,
                longitude = 77.00720,
                distanceMeters = 5250
            ),
            PlaceSuggestion(
                placeId = "node:103",
                primaryText = "PSG College Bus Stop",
                secondaryText = "Avinashi Road, Coimbatore",
                fullText = "PSG College Bus Stop, Avinashi Road, Coimbatore, Tamil Nadu 641004",
                latitude = 11.02470,
                longitude = 77.00280,
                distanceMeters = 5100
            )
        )
        fake.searchResult = Result.success(multiResults)

        val vm = JourneySetupViewModel(fake)
        vm.openDestinationPicker()
        vm.onSearchQueryChanged("PSG Hospital Coimbatore")
        vm.submitSearch(force = true)
        advanceUntilIdle()

        assertEquals(3, vm.uiState.value.suggestions.size)
        assertEquals("PSG Hospital", vm.uiState.value.suggestions[0].primaryText)
        assertEquals("PSG College Bus Stop", vm.uiState.value.suggestions[2].primaryText)

        vm.selectPlaceSuggestion(multiResults[0])
        advanceUntilIdle()

        val selected = vm.uiState.value.selectedDestination
        assertNotNull(selected)
        assertEquals("PSG Hospital", selected!!.name)
        assertEquals(11.01875, selected.latitude, 0.0001)
        assertEquals(77.00701, selected.longitude, 0.0001)
        assertEquals(DestinationSource.NOMINATIM, selected.source)
        assertFalse(vm.uiState.value.isPickerOpen)
    }

    @Test
    fun testEmptySearchResultsHandledWithoutFabricatedPlaces() = runTest {
        val fake = FakeLocationSource()
        fake.searchResult = Result.success(emptyList())
        val vm = JourneySetupViewModel(fake)
        vm.openDestinationPicker()
        vm.onSearchQueryChanged("NoSuchPlaceXYZ123")
        vm.submitSearch(force = true)
        advanceUntilIdle()

        assertTrue(vm.uiState.value.hasSearched)
        assertTrue(vm.uiState.value.suggestions.isEmpty())
        assertNull(vm.uiState.value.searchError)
    }

    @Test
    fun testOfflineNetworkTimeoutAndApiErrorsNeverReturnEmptyList() = runTest {
        val offlineRepo = OsmGeocodingRepository(isNetworkAvailable = { false })
        val offlineRes = offlineRepo.searchPlaces("PSG Hospital Coimbatore")
        assertTrue(offlineRes.isFailure)
        assertTrue(offlineRes.exceptionOrNull()!!.message!!.contains("internet", ignoreCase = true))

        // API error object must fail loudly, not silently return emptyList()
        val errorObjParsed = OsmGeocodingRepository.parseNominatimSearchResponseStrict(
            """{"error": "Unable to geocode"}"""
        )
        assertTrue(errorObjParsed.isFailure)
        assertTrue(errorObjParsed.exceptionOrNull()!!.message!!.contains("Unable to geocode"))

        // Malformed JSON must fail loudly
        val malformedParsed = OsmGeocodingRepository.parseNominatimSearchResponseStrict("{not-json")
        assertTrue(malformedParsed.isFailure)

        // Timeout surfaced cleanly through ViewModel
        val fakeTimeout = FakeLocationSource().apply {
            searchResult = Result.failure(Exception("Location search timed out. Check your internet connection and tap retry."))
        }
        val vm = JourneySetupViewModel(fakeTimeout)
        vm.openDestinationPicker()
        vm.onSearchQueryChanged("Gandhipuram Bus Stand Coimbatore")
        vm.submitSearch(force = true)
        advanceUntilIdle()

        assertTrue(vm.uiState.value.suggestions.isEmpty())
        assertNotNull(vm.uiState.value.searchError)
        assertTrue(vm.uiState.value.searchError!!.contains("timed out", ignoreCase = true))
    }

    @Test
    fun testStrictParserHandlesMultiplePlacesWithNameAddressAndCoords() {
        val json = """
            [
              {
                "place_id": 1,
                "osm_type": "way",
                "osm_id": 111,
                "lat": "11.0187516",
                "lon": "77.0070134",
                "name": "PSG Hospital",
                "display_name": "PSG Hospital, Avinashi Rd, Peelamedu, Coimbatore, Tamil Nadu, 641004, India"
              },
              {
                "place_id": 2,
                "osm_type": "node",
                "osm_id": 222,
                "lat": "11.0176000",
                "lon": "76.9674000",
                "name": "Gandhipuram Town Bus Stand",
                "display_name": "Gandhipuram Town Bus Stand, Cross Cut Road, Coimbatore, Tamil Nadu, 641012, India"
              }
            ]
        """.trimIndent()

        val result = OsmGeocodingRepository.parseNominatimSearchResponseStrict(json, 11.0168, 76.9558)
        assertTrue(result.isSuccess)
        val list = result.getOrThrow()
        assertEquals(2, list.size)
        assertEquals("PSG Hospital", list[0].primaryText)
        assertEquals(11.0187516, list[0].latitude, 0.00001)
        assertEquals("Gandhipuram Town Bus Stand", list[1].primaryText)
        assertNotNull(list[1].distanceMeters)
    }

    @Test
    fun testBackgroundPermissionStrategyByAndroidVersion() {
        assertEquals(
            BackgroundPermissionStrategy.NOT_REQUIRED,
            PermissionUtils.backgroundPermissionStrategy(sdkInt = 28) // Android 9
        )
        assertEquals(
            BackgroundPermissionStrategy.NATIVE_DIALOG,
            PermissionUtils.backgroundPermissionStrategy(sdkInt = 29) // Android 10
        )
        assertEquals(
            BackgroundPermissionStrategy.SETTINGS_RATIONALE,
            PermissionUtils.backgroundPermissionStrategy(sdkInt = 30) // Android 11
        )
        assertEquals(
            BackgroundPermissionStrategy.SETTINGS_RATIONALE,
            PermissionUtils.backgroundPermissionStrategy(sdkInt = 34) // Android 14
        )
        assertEquals(
            BackgroundPermissionStrategy.SETTINGS_RATIONALE,
            PermissionUtils.backgroundPermissionStrategy(sdkInt = 36) // Android 16 (Vivo V2513)
        )
    }

    @Test
    fun testBackgroundRationaleFlowAndroid10NativeAndAndroid11PlusSettings() {
        val vm = JourneySetupViewModel(FakeLocationSource())

        // Never prompt before foreground permission is granted
        assertFalse(vm.shouldPromptForBackgroundLocation(hasForeground = false, hasBackground = false, sdkInt = 30))
        // Never prompt on Android 9
        assertFalse(vm.shouldPromptForBackgroundLocation(hasForeground = true, hasBackground = false, sdkInt = 28))
        // Never prompt if already granted
        assertFalse(vm.shouldPromptForBackgroundLocation(hasForeground = true, hasBackground = true, sdkInt = 36))

        // Android 10: prompts rationale -> Continue returns NATIVE_DIALOG
        assertTrue(vm.shouldPromptForBackgroundLocation(hasForeground = true, hasBackground = false, sdkInt = 29))
        vm.openBackgroundRationaleDialog()
        assertTrue(vm.uiState.value.showBackgroundRationaleDialog)
        assertEquals(BackgroundPermissionStrategy.NATIVE_DIALOG, vm.confirmBackgroundRationaleDialog(sdkInt = 29))
        assertFalse(vm.uiState.value.showBackgroundRationaleDialog)
        // Must NOT repeatedly prompt after already asked/dismissed
        assertFalse(vm.shouldPromptForBackgroundLocation(hasForeground = true, hasBackground = false, sdkInt = 29))

        // Android 11+/16: fresh ViewModel -> prompts rationale -> Continue returns SETTINGS_RATIONALE
        val vm16 = JourneySetupViewModel(FakeLocationSource())
        assertTrue(vm16.shouldPromptForBackgroundLocation(hasForeground = true, hasBackground = false, sdkInt = 36))
        vm16.openBackgroundRationaleDialog()
        assertEquals(BackgroundPermissionStrategy.SETTINGS_RATIONALE, vm16.confirmBackgroundRationaleDialog(sdkInt = 36))
        assertFalse(vm16.shouldPromptForBackgroundLocation(hasForeground = true, hasBackground = false, sdkInt = 36))
    }

    @Test
    fun testCancelOrDenyBackgroundDoesNotRepeatedlyPromptAndSettingsReturnRechecks() {
        val vm = JourneySetupViewModel(FakeLocationSource())
        vm.openBackgroundRationaleDialog()
        vm.dismissBackgroundRationaleDialog()
        assertFalse(vm.uiState.value.showBackgroundRationaleDialog)
        assertTrue(vm.uiState.value.backgroundPermissionDenied)
        assertFalse(vm.shouldPromptForBackgroundLocation(hasForeground = true, hasBackground = false, sdkInt = 36))

        // Returning from Settings with background permission enabled clears denial state
        val shouldRefresh = vm.onReturnedFromSettings(
            hasFine = true,
            hasCoarse = true,
            isLocationEnabled = true,
            hasBackground = true
        )
        assertTrue(shouldRefresh)
        assertTrue(vm.uiState.value.hasBackgroundPermission)
        assertFalse(vm.uiState.value.backgroundPermissionDenied)
    }

    @Test
    fun testPermanentlyDeniedOpensSettingsDialogAndClearsAfterGrant() {
        val vm = JourneySetupViewModel(FakeLocationSource())
        val shouldFetch = vm.onLocationPermissionResult(
            fineGranted = false,
            coarseGranted = false,
            shouldShowRationale = false,
            isLocationEnabled = true,
            hasBackground = false
        )
        assertFalse(shouldFetch)
        assertTrue(vm.uiState.value.showOpenSettingsDialog)

        val returned = vm.onReturnedFromSettings(
            hasFine = true,
            hasCoarse = true,
            isLocationEnabled = true,
            hasBackground = false
        )
        assertTrue(returned)
        assertFalse(vm.uiState.value.showOpenSettingsDialog)
    }

    @Test
    fun testIndiaWideUrlRestrictsCountryCodeAndHasNoLocalBias() {
        val url = OsmGeocodingRepository.buildIndiaSearchUrl(
            query = "Marina Beach, Chennai & Mylapore"
        )
        assertEquals("in", url.queryParameter("countrycodes"))
        assertEquals("jsonv2", url.queryParameter("format"))
        assertEquals("1", url.queryParameter("addressdetails"))
        assertEquals("Marina Beach, Chennai & Mylapore", url.queryParameter("q"))
        assertNull("Must NOT restrict search with local viewbox bias", url.queryParameter("viewbox"))
        assertNull("Must NOT bound search to GPS area", url.queryParameter("bounded"))
        assertTrue(url.encodedQuery!!.contains("%26"))
    }

    @Test
    fun testStrictParserFiltersOutNonIndiaResults() {
        val json = """
            [
              {
                "place_id": 1,
                "osm_type": "way",
                "osm_id": 1001,
                "lat": "13.0532752",
                "lon": "80.2833106",
                "name": "Marina Beach",
                "display_name": "Marina Beach, Chennai, Tamil Nadu, India",
                "address": {"country_code": "in"}
              },
              {
                "place_id": 2,
                "osm_type": "node",
                "osm_id": 2002,
                "lat": "37.8044",
                "lon": "-122.4678",
                "name": "Marina Beach",
                "display_name": "Marina Beach, San Francisco, USA",
                "address": {"country_code": "us"}
              },
              {
                "place_id": 3,
                "osm_type": "node",
                "osm_id": 3003,
                "lat": "26.9154576",
                "lon": "75.8189817",
                "name": "Jaipur",
                "display_name": "Jaipur, Rajasthan, India",
                "address": {"country_code": "in"}
              }
            ]
        """.trimIndent()

        val res = OsmGeocodingRepository.parseNominatimSearchResponseStrict(json)
        assertTrue(res.isSuccess)
        val items = res.getOrThrow()
        assertEquals(2, items.size)
        assertTrue(items.all { it.fullText.contains("India") })
        assertFalse(items.any { it.fullText.contains("USA") })
    }

    @Test
    fun testInMemorySearchCacheAvoidsDuplicateNetworkRequestsAndDoesNotCacheErrors() = runTest {
        val hits = AtomicInteger(0)
        var returnError = false

        val fakeClient = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                hits.incrementAndGet()
                val req = chain.request()
                if (req.url.host.contains("nominatim")) {
                    assertEquals("in", req.url.queryParameter("countrycodes"))
                } else {
                    assertEquals(OsmGeocodingRepository.INDIA_PHOTON_BBOX, req.url.queryParameter("bbox"))
                }
                if (returnError) {
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(503)
                        .message("Service Unavailable")
                        .body("".toResponseBody("text/plain".toMediaType()))
                        .build()
                } else {
                    val body = """
                        [
                          {
                            "place_id": 77,
                            "osm_type": "way",
                            "osm_id": 7700,
                            "lat": "13.0825901",
                            "lon": "80.2763077",
                            "name": "Chennai Central Railway Station",
                            "display_name": "Chennai Central Railway Station, Chennai, Tamil Nadu, India",
                            "address": {"country_code": "in"}
                          }
                        ]
                    """.trimIndent()
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(body.toResponseBody("application/json".toMediaType()))
                        .build()
                }
            })
            .build()

        val repo = OsmGeocodingRepository(
            httpClient = fakeClient,
            isNetworkAvailable = { true },
            minResultsBeforeFallback = 1
        )

        val r1 = repo.searchPlaces("Chennai Central Railway Station")
        assertTrue(r1.isSuccess)
        assertEquals(1, hits.get())

        // Same query (different casing) hits cache — zero extra HTTP request
        val r2 = repo.searchPlaces("chennai central railway station", originLat = 11.0168, originLng = 76.9558)
        assertTrue(r2.isSuccess)
        assertEquals(1, hits.get())
        assertNotNull(r2.getOrThrow().first().distanceMeters)

        // Error response must NOT be cached (Nominatim + Photon both fail -> retried next call)
        returnError = true
        assertTrue(repo.searchPlaces("Tirupati Temple, Andhra Pradesh").isFailure)
        val afterFirstFailure = hits.get()
        assertTrue("Expected Nominatim + Photon attempts on failure", afterFirstFailure >= 2)
        assertTrue(repo.searchPlaces("Tirupati Temple, Andhra Pradesh").isFailure)
        assertTrue("Errors must never be cached", hits.get() > afterFirstFailure)
    }

    @Test
    fun testRapidSuccessiveSearchesClearPreviousAndKeepLatestOnly() = runTest {
        val fakeSlowThenFast = object : DestinationLocationDataSource {
            override suspend fun searchPlaces(
                query: String,
                originLat: Double?,
                originLng: Double?
            ): Result<List<PlaceSuggestion>> {
                return if (query.contains("Mumbai")) {
                    delay(500L)
                    Result.success(
                        listOf(
                            PlaceSuggestion("w:1", "Mumbai", "Maharashtra, India", "Mumbai, Maharashtra, India", 19.055, 72.869)
                        )
                    )
                } else {
                    delay(50L)
                    Result.success(
                        listOf(
                            PlaceSuggestion("w:2", "Kochi MG Road", "Ernakulam, Kerala, India", "MG Road, Kochi, Kerala, India", 9.983, 76.283)
                        )
                    )
                }
            }

            override suspend fun reverseGeocode(latitude: Double, longitude: Double): Result<SelectedDestination> =
                Result.failure(Exception("unused"))

            override suspend fun fetchRoutePreview(
                originLat: Double, originLng: Double, destLat: Double, destLng: Double, transitMode: String
            ): Result<RoutePreview> = Result.failure(Exception("unused"))
        }

        val vm = JourneySetupViewModel(fakeSlowThenFast)
        // GPS origin intentionally null — search must remain independent of GPS
        assertNull(vm.uiState.value.originLat)

        vm.onSearchQueryChanged("Mumbai")
        vm.submitSearch(force = true)
        advanceTimeBy(10L)
        vm.onSearchQueryChanged("MG Road, Kochi")
        vm.submitSearch(force = true)

        advanceUntilIdle()
        assertEquals(1, vm.uiState.value.suggestions.size)
        assertEquals("Kochi MG Road", vm.uiState.value.suggestions.first().primaryText)
        assertTrue(vm.uiState.value.hasSearched)
    }

    @Test
    fun testApiErrorDoesNotSetHasSearchedEmptyState() = runTest {
        val fake = FakeLocationSource().apply {
            searchResult = Result.failure(Exception("OpenStreetMap is temporarily unavailable (HTTP 503)."))
        }
        val vm = JourneySetupViewModel(fake)
        vm.onSearchQueryChanged("Kolkata, West Bengal")
        vm.submitSearch(force = true)
        advanceUntilIdle()

        assertFalse("API error must never set hasSearched=true (no-results UI)", vm.uiState.value.hasSearched)
        assertNotNull(vm.uiState.value.searchError)
        assertTrue(vm.uiState.value.suggestions.isEmpty())
    }
}
