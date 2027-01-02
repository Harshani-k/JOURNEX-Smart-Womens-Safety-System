package com.journex.safety

import com.journex.safety.data.remote.model.DestinationSource
import com.journex.safety.data.remote.model.PlaceSuggestion
import com.journex.safety.data.remote.model.RoutePoint
import com.journex.safety.data.remote.model.RoutePreview
import com.journex.safety.data.remote.model.SelectedDestination
import com.journex.safety.data.repository.DestinationLocationDataSource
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
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DestinationPickerViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    private class FakeOsmDataSource : DestinationLocationDataSource {
        var searchCallCount = 0
        var lastSearchQuery: String? = null
        var lastOriginLat: Double? = null
        var lastOriginLng: Double? = null
        var searchResult: Result<List<PlaceSuggestion>> = Result.success(emptyList())
        var reverseGeocodeResult: Result<SelectedDestination>? = null
        var routeCallCount = 0
        var lastRouteMode: String? = null
        var routeResult: Result<RoutePreview> = Result.success(
            RoutePreview(
                points = listOf(
                    RoutePoint(11.0168, 76.9558),
                    RoutePoint(11.0247, 77.0028)
                ),
                distanceMeters = 6200.0,
                durationSeconds = 900.0,
                profile = "driving"
            )
        )

        override suspend fun searchPlaces(
            query: String,
            originLat: Double?,
            originLng: Double?
        ): Result<List<PlaceSuggestion>> {
            searchCallCount++
            lastSearchQuery = query
            lastOriginLat = originLat
            lastOriginLng = originLng
            return searchResult
        }

        override suspend fun reverseGeocode(
            latitude: Double,
            longitude: Double
        ): Result<SelectedDestination> {
            return reverseGeocodeResult ?: Result.success(
                SelectedDestination(
                    name = "Peelamedu",
                    formattedAddress = "Avinashi Road, Peelamedu, Coimbatore, Tamil Nadu, India",
                    latitude = latitude,
                    longitude = longitude,
                    placeId = "way:123456",
                    source = DestinationSource.MAP_PIN
                )
            )
        }

        override suspend fun fetchRoutePreview(
            originLat: Double,
            originLng: Double,
            destLat: Double,
            destLng: Double,
            transitMode: String
        ): Result<RoutePreview> {
            routeCallCount++
            lastRouteMode = transitMode
            return routeResult
        }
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
    fun testDebouncedTypingAndExplicitSubmitTriggerSearch() = runTest(testDispatcher) {
        val fake = FakeOsmDataSource()
        val vm = JourneySetupViewModel(fake)

        vm.openDestinationPicker()
        vm.onSearchQueryChanged("P")
        vm.onSearchQueryChanged("PS")
        vm.onSearchQueryChanged("PSG College")
        advanceTimeBy(300L)
        assertEquals("Search must wait for typing debounce", 0, fake.searchCallCount)

        advanceTimeBy(500L)
        advanceUntilIdle()

        assertEquals("Debounced typing must fire exactly once for rapid keystrokes", 1, fake.searchCallCount)

        fake.searchResult = Result.success(
            listOf(
                PlaceSuggestion(
                    placeId = "way:424242",
                    primaryText = "PSG College of Technology",
                    secondaryText = "Avinashi Road, Peelamedu, Coimbatore, Tamil Nadu, India",
                    fullText = "PSG College of Technology, Avinashi Road, Peelamedu, Coimbatore, Tamil Nadu, India",
                    latitude = 11.0247,
                    longitude = 77.0028,
                    distanceMeters = 5200
                )
            )
        )

        vm.submitSearch(force = true)
        advanceUntilIdle()

        assertEquals(2, fake.searchCallCount)
        assertEquals("PSG College", fake.lastSearchQuery)
        assertEquals(1, vm.uiState.value.suggestions.size)
    }

    @Test
    fun testSelectingSuggestionPopulatesDestinationAndFetchesOsrmRoutePreview() = runTest {
        val fake = FakeOsmDataSource()
        val suggestion = PlaceSuggestion(
            placeId = "way:424242",
            primaryText = "PSG College of Technology",
            secondaryText = "Peelamedu, Coimbatore",
            fullText = "PSG College of Technology, Peelamedu, Coimbatore, Tamil Nadu, India",
            latitude = 11.0247,
            longitude = 77.0028,
            distanceMeters = 5200
        )

        val vm = JourneySetupViewModel(fake)
        vm.updateOrigin(11.0168, 76.9558, "Gandhipuram, Coimbatore")
        vm.selectPlaceSuggestion(suggestion)
        advanceUntilIdle()

        val state = vm.uiState.value
        assertFalse(state.isPickerOpen)
        assertNotNull(state.selectedDestination)
        val dest = state.selectedDestination!!
        assertEquals("PSG College of Technology", dest.name)
        assertEquals(suggestion.fullText, dest.formattedAddress)
        assertEquals(11.0247, dest.latitude, 0.0001)
        assertEquals(77.0028, dest.longitude, 0.0001)
        assertEquals("way:424242", dest.placeId)
        assertEquals(DestinationSource.NOMINATIM, dest.source)
        assertNull(vm.validateForSubmit())

        assertEquals(1, fake.routeCallCount)
        assertEquals("Auto / Cab", fake.lastRouteMode)
        assertNotNull(state.routePreview)
        assertEquals(6.2, state.routePreview!!.distanceKm, 0.01)
        assertEquals(15, state.routePreview!!.durationMinutes)
    }

    @Test
    fun testTrainModeSkipsOsrmRoadRouting() = runTest {
        val fake = FakeOsmDataSource()
        val vm = JourneySetupViewModel(fake)
        vm.updateOrigin(13.0067, 80.2206, "Guindy")
        vm.selectTransitMode("Train")
        vm.selectPlaceSuggestion(
            PlaceSuggestion(
                placeId = "node:99",
                primaryText = "Tambaram Railway Station",
                secondaryText = "Tambaram, Chennai",
                fullText = "Tambaram Railway Station, Tambaram, Chennai, Tamil Nadu",
                latitude = 12.9249,
                longitude = 80.1000
            )
        )
        advanceUntilIdle()

        assertEquals(0, fake.routeCallCount)
        assertNull(vm.uiState.value.routePreview)
        assertNotNull(vm.uiState.value.routePreviewError)
    }

    @Test
    fun testShortQueryValidationBlocksNetworkRequest() = runTest {
        val fake = FakeOsmDataSource()
        val vm = JourneySetupViewModel(fake)
        vm.onSearchQueryChanged("a")
        vm.submitSearch(force = true)
        advanceUntilIdle()

        assertEquals(0, fake.searchCallCount)
        assertNotNull(vm.uiState.value.searchError)
    }

    @Test
    fun testEmptySearchAndNetworkErrorWithRetry() = runTest {
        val fake = FakeOsmDataSource()
        fake.searchResult = Result.success(emptyList())
        val vm = JourneySetupViewModel(fake)

        vm.openDestinationPicker()
        vm.onSearchQueryChanged("zzznonexistentplace")
        vm.submitSearch(force = true)
        advanceUntilIdle()

        assertTrue(vm.uiState.value.hasSearched)
        assertTrue(vm.uiState.value.suggestions.isEmpty())
        assertNull(vm.uiState.value.searchError)

        fake.searchResult = Result.failure(Exception("Nominatim search rate limit reached."))
        vm.onSearchQueryChanged("Anna University")
        vm.submitSearch(force = true)
        advanceUntilIdle()

        assertEquals("Nominatim search rate limit reached.", vm.uiState.value.searchError)

        fake.searchResult = Result.success(
            listOf(
                PlaceSuggestion(
                    placeId = "way:77",
                    primaryText = "Anna University",
                    secondaryText = "Guindy, Chennai",
                    fullText = "Anna University, Guindy, Chennai, Tamil Nadu",
                    latitude = 13.0109,
                    longitude = 80.2354
                )
            )
        )
        vm.retrySearch()
        advanceUntilIdle()

        assertNull(vm.uiState.value.searchError)
        assertEquals(1, vm.uiState.value.suggestions.size)
    }

    @Test
    fun testMapPinReverseGeocodeAndConfirm() = runTest {
        val fake = FakeOsmDataSource()
        val vm = JourneySetupViewModel(fake)

        vm.openMapPicker()
        vm.onMapCameraIdle(11.0247, 77.0028)
        advanceTimeBy(JourneySetupViewModel.MAP_SETTLE_DELAY_MS + 50L)
        advanceUntilIdle()

        assertNotNull(vm.uiState.value.mapPinPreview)
        vm.confirmMapPinDestination()

        val dest = vm.uiState.value.selectedDestination
        assertNotNull(dest)
        assertFalse(vm.uiState.value.isMapPickerOpen)
        assertEquals(DestinationSource.MAP_PIN, dest!!.source)
        assertEquals(11.0247, dest.latitude, 0.0001)
        assertEquals(77.0028, dest.longitude, 0.0001)
    }

    @Test
    fun testNominatimSearchAndReverseJsonParsing() {
        val searchJson = """
            [
              {
                "place_id": 1001,
                "osm_type": "way",
                "osm_id": 45678,
                "lat": "11.0247000",
                "lon": "77.0028000",
                "name": "PSG College of Technology",
                "display_name": "PSG College of Technology, Avinashi Road, Peelamedu, Coimbatore, Tamil Nadu, 641004, India"
              }
            ]
        """.trimIndent()
        val suggestions = OsmGeocodingRepository.parseNominatimSearchResponse(
            searchJson,
            originLat = 11.0168,
            originLng = 76.9558
        )
        assertEquals(1, suggestions.size)
        val first = suggestions.first()
        assertEquals("way:45678", first.placeId)
        assertEquals("PSG College of Technology", first.primaryText)
        assertTrue(first.secondaryText.contains("Peelamedu"))
        assertEquals(11.0247, first.latitude, 0.0001)
        assertEquals(77.0028, first.longitude, 0.0001)
        assertNotNull(first.distanceMeters)

        val reverseJson = """
            {
              "osm_type": "node",
              "osm_id": 98765,
              "display_name": "Avinashi Road, Peelamedu, Coimbatore, Tamil Nadu, India",
              "address": {
                "road": "Avinashi Road",
                "suburb": "Peelamedu",
                "city": "Coimbatore"
              }
            }
        """.trimIndent()
        val reversed = OsmGeocodingRepository.parseNominatimReverseResponse(
            reverseJson,
            pinLat = 11.0248,
            pinLng = 77.0029
        )
        assertNotNull(reversed)
        assertEquals("Avinashi Road", reversed!!.name)
        assertEquals("node:98765", reversed.placeId)
        assertEquals(11.0248, reversed.latitude, 0.0001)
        assertEquals(77.0029, reversed.longitude, 0.0001)
    }

    @Test
    fun testOsrmRouteResponseParsingAndBackendTruncation() {
        val osrmJson = """
            {
              "code": "Ok",
              "routes": [
                {
                  "distance": 15842.5,
                  "duration": 1440.0,
                  "geometry": {
                    "type": "LineString",
                    "coordinates": [
                      [80.2206, 13.0067],
                      [80.1600, 12.9650],
                      [80.1000, 12.9249]
                    ]
                  }
                }
              ]
            }
        """.trimIndent()
        val route = OsmGeocodingRepository.parseOsrmRouteResponse(osrmJson, "driving")
        assertNotNull(route)
        assertEquals(3, route!!.points.size)
        assertEquals(13.0067, route.points.first().latitude, 0.0001)
        assertEquals(80.2206, route.points.first().longitude, 0.0001)
        assertEquals(24, route.durationMinutes)

        val longDest = SelectedDestination(
            name = "N".repeat(190),
            formattedAddress = "A".repeat(300),
            latitude = 13.0,
            longitude = 80.2,
            placeId = "way:1"
        )
        assertEquals(150, longDest.toBackendName().length)
        assertEquals(255, longDest.toBackendAddress().length)
    }

    @Test
    fun testCorridorDistanceMatchesHaversine() {
        val km = OsmGeocodingRepository.computeCorridorDistanceKm(13.0067, 80.2206, 12.9249, 80.1000)
        assertTrue("Expected ~15.9 km, got $km", km in 15.0..17.0)
    }
}
