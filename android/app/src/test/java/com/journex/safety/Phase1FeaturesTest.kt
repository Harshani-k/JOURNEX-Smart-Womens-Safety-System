package com.journex.safety

import com.journex.safety.data.repository.OverpassSafePlacesRepository
import com.journex.safety.data.repository.SafePlaceCategory
import com.journex.safety.location.DemoScenario
import com.journex.safety.location.SimulationManager
import com.journex.safety.ui.screens.safecall.formatCallDuration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase1FeaturesTest {

    @Test
    fun overpassParser_parsesAndSortsSafePlacesByDistance() {
        val sampleJson = """
            {
              "elements": [
                {
                  "type": "node",
                  "id": 101,
                  "lat": 11.0300,
                  "lon": 77.0100,
                  "tags": {
                    "amenity": "hospital",
                    "name": "City Care Hospital",
                    "addr:street": "Avinashi Road"
                  }
                },
                {
                  "type": "way",
                  "id": 202,
                  "center": { "lat": 11.0180, "lon": 76.9600 },
                  "tags": {
                    "amenity": "police",
                    "name": "RS Puram Police Station",
                    "phone": "0422-254100"
                  }
                },
                {
                  "type": "node",
                  "id": 303,
                  "lat": 11.0200,
                  "lon": 76.9700,
                  "tags": {
                    "amenity": "bus_station",
                    "name": "Gandhipuram Central Bus Stand"
                  }
                }
              ]
            }
        """.trimIndent()

        val results = OverpassSafePlacesRepository.parseOverpassResponse(
            jsonBody = sampleJson,
            userLat = 11.0168,
            userLng = 76.9558
        )

        assertEquals(3, results.size)
        // Nearest should be RS Puram Police Station
        assertEquals("RS Puram Police Station", results[0].name)
        assertEquals(SafePlaceCategory.POLICE, results[0].category)
        assertEquals("0422-254100", results[0].phone)

        // Hospital has no phone tag -> falls back to 108
        val hospital = results.first { it.category == SafePlaceCategory.HOSPITAL }
        assertEquals("108", hospital.phone)
        assertEquals("Avinashi Road", hospital.address)

        // Strictly sorted ascending by distance
        assertTrue(results[0].distanceMeters <= results[1].distanceMeters)
        assertTrue(results[1].distanceMeters <= results[2].distanceMeters)
    }

    @Test
    fun simulationManager_generatesValidScenarioFixes() {
        val normal = SimulationManager.generateScenarioFixes(DemoScenario.NORMAL_COMMUTE)
        assertEquals(5, normal.size)
        assertTrue(normal.all { it.isValid() && (it.speed ?: 0f) > 0f })

        val deviation = SimulationManager.generateScenarioFixes(DemoScenario.ROUTE_DEVIATION)
        assertEquals(4, deviation.size)
        assertTrue(deviation.all { it.isValid() })
        // Deviation step 1+ should be shifted north (~0.0045 deg)
        assertTrue(deviation[1].latitude > normal[0].latitude + 0.003)

        val stop = SimulationManager.generateScenarioFixes(DemoScenario.UNEXPECTED_STOP)
        assertEquals(4, stop.size)
        assertTrue(stop.all { it.isValid() && it.speed == 0.0f })
    }

    @Test
    fun fakeCall_formatsDurationCorrectly() {
        assertEquals("00:00", formatCallDuration(0))
        assertEquals("00:09", formatCallDuration(9))
        assertEquals("01:05", formatCallDuration(65))
    }
}
