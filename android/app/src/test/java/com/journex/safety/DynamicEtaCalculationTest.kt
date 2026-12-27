package com.journex.safety

import com.journex.safety.data.remote.model.PlaceSuggestion
import com.journex.safety.data.remote.model.RoutePoint
import com.journex.safety.data.remote.model.RoutePreview
import com.journex.safety.data.remote.model.SelectedDestination
import com.journex.safety.data.repository.DestinationLocationDataSource
import com.journex.safety.data.repository.OsmGeocodingRepository
import com.journex.safety.domain.EtaCalculator
import com.journex.safety.domain.TransitRoutingSupport
import com.journex.safety.ui.screens.journey.JourneySetupViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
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
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

@OptIn(ExperimentalCoroutinesApi::class)
class DynamicEtaCalculationTest {

    private val testDispatcher = StandardTestDispatcher()
    private val istZone = ZoneId.of("Asia/Kolkata")
    private val utcZone = ZoneId.of("UTC")

    private class FakeRouteDataSource : DestinationLocationDataSource {
        var routeCallCount = 0
        var lastOriginLat: Double? = null
        var lastDestLat: Double? = null
        var lastTransitMode: String? = null
        var routesHandler: suspend (Double, Double, Double, Double, String) -> Result<List<RoutePreview>> = { _, _, _, _, _ ->
            Result.success(
                listOf(
                    RoutePreview(
                        points = listOf(RoutePoint(11.0168, 76.9558), RoutePoint(11.0247, 77.0028)),
                        distanceMeters = 5600.0,
                        durationSeconds = 2100.0, // 35 min
                        profile = "driving",
                        routeIndex = 0,
                        label = "Avinashi Road"
                    )
                )
            )
        }

        override suspend fun searchPlaces(query: String, originLat: Double?, originLng: Double?): Result<List<PlaceSuggestion>> =
            Result.success(emptyList())

        override suspend fun reverseGeocode(latitude: Double, longitude: Double): Result<SelectedDestination> =
            Result.failure(Exception("unused"))

        override suspend fun fetchRoutePreview(
            originLat: Double, originLng: Double, destLat: Double, destLng: Double, transitMode: String
        ): Result<RoutePreview> = fetchRouteAlternatives(originLat, originLng, destLat, destLng, transitMode)
            .map { it.first() }

        override suspend fun fetchRouteAlternatives(
            originLat: Double, originLng: Double, destLat: Double, destLng: Double, transitMode: String
        ): Result<List<RoutePreview>> {
            routeCallCount++
            lastOriginLat = originLat
            lastDestLat = destLat
            lastTransitMode = transitMode
            return routesHandler(originLat, originLng, destLat, destLng, transitMode)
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
    fun testEtaFormulaAndTimezoneFormatting() {
        // 2026-12-27T13:40:00Z == 7:10 PM IST (Asia/Kolkata, +05:30)
        val nowMs = Instant.parse("2026-12-27T13:40:00Z").toEpochMilli()
        val route = RoutePreview(
            points = listOf(RoutePoint(11.0, 76.9), RoutePoint(11.1, 77.0)),
            distanceMeters = 12_400.0,
            durationSeconds = 35 * 60.0,
            profile = "driving"
        )

        val istEta = EtaCalculator.calculate(route, "Auto / Cab", nowMs, istZone, Locale.US)!!
        assertEquals(35, istEta.durationMinutes)
        assertEquals("35 min", istEta.formattedDuration)
        assertEquals("12.4 km", istEta.formattedDistance)
        assertEquals("7:45 PM", istEta.formattedArrivalTime)
        assertEquals("7:10 PM", istEta.formattedCalculatedAt)
        assertFalse(istEta.crossesMidnight)
        assertFalse(istEta.hasLiveTraffic)
        assertTrue(istEta.profileDisclaimer.contains("without live traffic", ignoreCase = true))
        assertEquals(35, EtaCalculator.remainingMinutes(istEta.arrivalTimeMs, nowMs))
        assertEquals(25, EtaCalculator.remainingMinutes(istEta.arrivalTimeMs, nowMs + 10 * 60_000L))

        val utcEta = EtaCalculator.calculate(route, "Auto / Cab", nowMs, utcZone, Locale.US)!!
        assertEquals("2:15 PM", utcEta.formattedArrivalTime)
    }

    @Test
    fun testMidnightRolloverAcrossLocalTimezone() {
        // 2026-12-27T18:15:00Z == 11:45 PM IST
        val nowMs = Instant.parse("2026-12-27T18:15:00Z").toEpochMilli()
        val route = RoutePreview(
            points = listOf(RoutePoint(13.0, 80.2), RoutePoint(12.9, 80.1)),
            distanceMeters = 18_000.0,
            durationSeconds = 35 * 60.0,
            profile = "driving"
        )

        val eta = EtaCalculator.calculate(route, "Personal Car", nowMs, istZone, Locale.US)!!
        assertTrue(eta.crossesMidnight)
        assertEquals(1L, eta.dayOffset)
        assertEquals("12:20 AM (+1 day)", eta.formattedArrivalTime)
    }

    @Test
    fun testHonestTransitProfileSupportAndWalkEstimate() {
        val nowMs = Instant.parse("2026-12-27T10:00:00Z").toEpochMilli()
        val route = RoutePreview(
            points = listOf(RoutePoint(11.0, 76.9), RoutePoint(11.02, 76.92)),
            distanceMeters = 4800.0, // 4.8 km -> 60 min at 4.8 km/h walking speed
            durationSeconds = 360.0, // OSRM car speed (6 min)
            profile = "driving"
        )

        val walkEta = EtaCalculator.calculate(route, "Walk", nowMs, utcZone, Locale.US)!!
        assertEquals(TransitRoutingSupport.OSRM_DISTANCE_WALK_ESTIMATE, walkEta.support)
        assertEquals(60, walkEta.durationMinutes)
        assertEquals("1 hr", walkEta.formattedDuration)
        assertTrue(walkEta.profileDisclaimer.contains("dedicated foot profile", ignoreCase = true))

        val busEta = EtaCalculator.calculate(route, "Bus", nowMs, utcZone, Locale.US)!!
        assertEquals(TransitRoutingSupport.OSRM_ROAD_ESTIMATE, busEta.support)
        assertTrue(busEta.profileDisclaimer.contains("bus stops", ignoreCase = true))

        assertNull(
            "Train must NEVER fabricate an ETA without a transit timetable provider",
            EtaCalculator.calculate(route, "Train", nowMs, utcZone, Locale.US)
        )
        assertNull(EtaCalculator.osrmProfileForMode("Train"))
    }

    @Test
    fun testDestinationPickupModeAndAlternativeRouteRecalculateEta() = runTest {
        var fakeClock = Instant.parse("2026-12-27T14:00:00Z").toEpochMilli() // 7:30 PM IST
        val fake = FakeRouteDataSource()
        val vm = JourneySetupViewModel(fake, clockMillis = { fakeClock }, zoneIdProvider = { istZone })

        // Origin + Destination 1
        vm.updateOrigin(11.0168, 76.9558, "Gandhipuram")
        vm.selectPlaceSuggestion(
            PlaceSuggestion("w:1", "PSG Hospital", "Peelamedu", "PSG Hospital, Coimbatore", 11.0187, 77.0070)
        )
        advanceUntilIdle()
        assertEquals(1, fake.routeCallCount)
        assertEquals(35, vm.uiState.value.etaResult!!.durationMinutes)
        assertEquals("5.6 km", vm.uiState.value.etaResult!!.formattedDistance)

        // Small GPS jitter (< 50m) must NOT trigger duplicate route request
        vm.updateOrigin(11.01685, 76.95585, "Gandhipuram")
        advanceUntilIdle()
        assertEquals(1, fake.routeCallCount)

        // Meaningful pickup move (>= 50m) triggers recalculation
        vm.updateOrigin(11.0300, 76.9600, "RS Puram")
        advanceUntilIdle()
        assertEquals(2, fake.routeCallCount)

        // Destination change returns 2 alternative routes
        fake.routesHandler = { _, _, _, _, _ ->
            Result.success(
                listOf(
                    RoutePreview(listOf(RoutePoint(11.03, 76.96), RoutePoint(11.05, 77.02)), 8000.0, 1200.0, "driving", 0, "Fastest"),
                    RoutePreview(listOf(RoutePoint(11.03, 76.96), RoutePoint(11.04, 77.03)), 9500.0, 1800.0, "driving", 1, "Ring Road")
                )
            )
        }
        vm.selectPlaceSuggestion(
            PlaceSuggestion("w:2", "Coimbatore Airport", "Peelamedu", "Airport, Coimbatore", 11.0300, 77.0434)
        )
        advanceUntilIdle()
        assertEquals(3, fake.routeCallCount)
        assertEquals(2, vm.uiState.value.routeAlternatives.size)
        assertEquals(20, vm.uiState.value.etaResult!!.durationMinutes)

        // Selecting alternative route recalculates ETA immediately (no extra network call)
        vm.selectRouteAlternative(1)
        assertEquals(3, fake.routeCallCount)
        assertEquals(1, vm.uiState.value.selectedRouteIndex)
        assertEquals(30, vm.uiState.value.etaResult!!.durationMinutes)
        assertEquals("9.5 km", vm.uiState.value.etaResult!!.formattedDistance)

        // Time advances by 10 minutes -> ETA refreshes cleanly with zero extra HTTP call
        fakeClock += 10 * 60_000L
        val beforeArrival = vm.uiState.value.etaResult!!.arrivalTimeMs
        vm.refreshEtaWithCurrentTime()
        assertEquals(3, fake.routeCallCount)
        assertEquals(beforeArrival + 10 * 60_000L, vm.uiState.value.etaResult!!.arrivalTimeMs)

        // Transport mode change triggers recalculation (Walk adjusts duration based on real distance)
        vm.selectTransitMode("Walk")
        advanceUntilIdle()
        assertEquals(4, fake.routeCallCount)
        assertEquals(TransitRoutingSupport.OSRM_DISTANCE_WALK_ESTIMATE, vm.uiState.value.etaResult!!.support)
        assertTrue(vm.uiState.value.etaResult!!.durationMinutes > 90)
    }

    @Test
    fun testRouteErrorShowsErrorWithoutFabricatingEtaAndRetryRecovers() = runTest {
        val fake = FakeRouteDataSource()
        fake.routesHandler = { _, _, _, _, _ ->
            Result.failure(Exception("Route calculation timed out. Tap Retry to recalculate ETA."))
        }
        val vm = JourneySetupViewModel(fake, zoneIdProvider = { istZone })
        vm.updateOrigin(11.0168, 76.9558, "Gandhipuram")
        vm.selectPlaceSuggestion(
            PlaceSuggestion("w:1", "Peelamedu", "Coimbatore", "Peelamedu, Coimbatore", 11.0247, 77.0028)
        )
        advanceUntilIdle()

        assertNull("Never fabricate ETA on route error", vm.uiState.value.etaResult)
        assertNotNull(vm.uiState.value.routePreviewError)

        // Retry succeeds
        fake.routesHandler = { _, _, _, _, _ ->
            Result.success(
                listOf(RoutePreview(listOf(RoutePoint(11.0168, 76.9558), RoutePoint(11.0247, 77.0028)), 5000.0, 900.0, "driving"))
            )
        }
        vm.retryRoutePreview()
        advanceUntilIdle()

        assertNull(vm.uiState.value.routePreviewError)
        assertEquals(15, vm.uiState.value.etaResult!!.durationMinutes)
    }

    @Test
    fun testStaleRouteResponseIgnoredAndManualOverridePreserved() = runTest {
        val fake = FakeRouteDataSource()
        fake.routesHandler = { _, _, dLat, _, _ ->
            if (dLat < 11.5) {
                delay(500L) // slow stale response for first destination
                Result.success(listOf(RoutePreview(listOf(RoutePoint(11.0, 76.9), RoutePoint(11.1, 77.0)), 4000.0, 3600.0, "driving")))
            } else {
                delay(50L) // fast fresh response for second destination
                Result.success(listOf(RoutePreview(listOf(RoutePoint(11.0, 76.9), RoutePoint(12.0, 77.0)), 10000.0, 1500.0, "driving")))
            }
        }
        val vm = JourneySetupViewModel(fake, zoneIdProvider = { istZone })
        vm.updateOrigin(11.0168, 76.9558, "Gandhipuram")

        vm.selectPlaceSuggestion(PlaceSuggestion("w:1", "SlowDest", "A", "SlowDest", 11.2, 77.0))
        advanceTimeBy(10L)
        vm.selectPlaceSuggestion(PlaceSuggestion("w:2", "FastDest", "B", "FastDest", 12.0, 77.0))
        advanceUntilIdle()

        // Must keep FastDest (25 min / 10 km), NOT overwritten by stale SlowDest (60 min)
        assertEquals(25, vm.uiState.value.etaResult!!.durationMinutes)
        assertEquals("10.0 km", vm.uiState.value.etaResult!!.formattedDistance)

        // Manual override must NOT be overwritten when route changes
        vm.updateEtaMinutes(55f)
        assertTrue(vm.uiState.value.isManualEtaOverride)
        assertEquals(55, vm.selectedEtaMinutesForSubmit())

        fake.routesHandler = { _, _, _, _, _ ->
            Result.success(listOf(RoutePreview(listOf(RoutePoint(11.0, 76.9), RoutePoint(13.0, 80.2)), 20000.0, 2400.0, "driving")))
        }
        vm.selectPlaceSuggestion(PlaceSuggestion("w:3", "NewDest", "C", "NewDest", 13.0, 80.2))
        advanceUntilIdle()

        assertEquals(55, vm.selectedEtaMinutesForSubmit())
        assertEquals(40f, vm.uiState.value.autoEtaSuggestedMinutes)
        assertEquals(40, vm.uiState.value.etaResult!!.durationMinutes)

        // Explicitly resetting switches back to auto ETA
        vm.resetToAutoEta()
        assertFalse(vm.uiState.value.isManualEtaOverride)
        assertEquals(40, vm.selectedEtaMinutesForSubmit())
    }

    @Test
    fun testParseOsrmRoutesResponseSortsByDurationAndPreservesAlternatives() {
        val json = """
            {
              "code": "Ok",
              "routes": [
                {
                  "distance": 9200.0,
                  "duration": 1800.0,
                  "legs": [{"summary": "Longer Road"}],
                  "geometry": {"coordinates": [[76.95, 11.01], [77.00, 11.02]]}
                },
                {
                  "distance": 7400.0,
                  "duration": 1200.0,
                  "legs": [{"summary": "Avinashi Flyover"}],
                  "geometry": {"coordinates": [[76.95, 11.01], [77.00, 11.02]]}
                }
              ]
            }
        """.trimIndent()

        val routes = OsmGeocodingRepository.parseOsrmRoutesResponse(json, "driving")
        assertEquals(2, routes.size)
        assertEquals("Avinashi Flyover", routes[0].label)
        assertEquals(1200.0, routes[0].durationSeconds, 0.01)
        assertEquals(0, routes[0].routeIndex)
        assertEquals("Longer Road", routes[1].label)
        assertEquals(1, routes[1].routeIndex)
    }

    @Test
    fun testOsrmDistanceConversionAndClockConsistencyRegression() {
        // Exact OSRM distance conversion: distanceMeters / 1000.0 formatted to 1 decimal place
        assertEquals(3.5, EtaCalculator.metersToKm(3500.0), 0.0001)
        assertEquals("3.5 km", EtaCalculator.formatDistanceMeters(3500.0))
        assertEquals("0.5 km", EtaCalculator.formatDistanceMeters(450.0))
        assertEquals(300, JourneySetupViewModel.ROUTE_DEVIATION_THRESHOLD_METERS)

        // Screenshot 1 regression: 8:00:05 PM IST + 310s (5m 10s) must show "5 min" and "8:05 PM" (never "6 min" vs "8:05 PM")
        val nowMs = Instant.parse("2026-12-27T14:30:05Z").toEpochMilli() // 8:00:05 PM IST
        val route = RoutePreview(
            points = listOf(RoutePoint(11.0256, 77.0071), RoutePoint(11.0400, 77.0150)),
            distanceMeters = 3500.0,
            durationSeconds = 310.0,
            profile = "driving"
        )
        val eta = EtaCalculator.calculate(route, "Auto / Cab", nowMs, istZone, Locale.US)!!
        assertEquals("8:00 PM", eta.formattedCalculatedAt)
        assertEquals("8:05 PM", eta.formattedArrivalTime)
        assertEquals(5, eta.durationMinutes)
        assertEquals("5 min", eta.formattedDuration)
        assertEquals("3.5 km", eta.formattedDistance)
    }

    @Test
    fun testRouteDistanceEtaSeparationAndImmediateInvalidationOnLoading() = runTest {
        val fake = FakeRouteDataSource()
        fake.routesHandler = { _, _, dLat, _, _ ->
            if (dLat > 11.03) {
                delay(400L) // in-flight delay so we can inspect loading state
                Result.success(listOf(RoutePreview(listOf(RoutePoint(11.02, 77.00), RoutePoint(11.04, 77.02)), 8400.0, 900.0, "driving")))
            } else {
                // OSRM road route = 3.5 km, even though straight-line distance is ~1.6 km
                Result.success(listOf(RoutePreview(listOf(RoutePoint(11.02562, 77.00709), RoutePoint(11.037, 77.016)), 3500.0, 310.0, "driving")))
            }
        }
        val vm = JourneySetupViewModel(fake, zoneIdProvider = { istZone })
        vm.updateOrigin(11.03700, 77.01600, "Peelamedu")
        vm.selectPlaceSuggestion(PlaceSuggestion("w:1483835870", "GRG PARKING", "Peelamedu", "GRG PARKING, Coimbatore", 11.02562, 77.00709))
        advanceUntilIdle()

        val state = vm.uiState.value
        assertEquals(3.5, state.selectedRouteDistanceKm!!, 0.01)
        assertEquals("3.5 km", state.etaResult!!.formattedDistance)
        assertNotNull(state.straightLineDistanceKm)
        assertTrue(
            "Straight-line distance (~1.6 km) must stay separate from road route distance (3.5 km)",
            state.straightLineDistanceKm!! < 2.0
        )

        // Switching mode immediately invalidates old route distance & ETA while new route loads
        vm.selectTransitMode("Bus")
        // Advance just enough for coroutine to enter loading state? No, request for Bus has same dLat<=11.03.
        // Change destination to trigger delayed in-flight load:
        vm.selectPlaceSuggestion(PlaceSuggestion("w:999", "NewPlace", "Peelamedu", "NewPlace, Coimbatore", 11.0500, 77.0300))
        advanceTimeBy(10L)

        assertTrue(vm.uiState.value.isLoadingRoutePreview)
        assertNull("Old route distance must not display while loading", vm.uiState.value.selectedRouteDistanceKm)
        assertNull("Old ETA must not display while loading", vm.uiState.value.etaResult)

        advanceUntilIdle()
        assertFalse(vm.uiState.value.isLoadingRoutePreview)
        assertEquals(8.4, vm.uiState.value.selectedRouteDistanceKm!!, 0.01)
        assertEquals("8.4 km", vm.uiState.value.etaResult!!.formattedDistance)
    }
}
