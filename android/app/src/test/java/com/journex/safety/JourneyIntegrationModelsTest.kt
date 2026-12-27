package com.journex.safety

import com.google.gson.Gson
import com.journex.safety.data.remote.model.JourneyDto
import com.journex.safety.data.remote.model.ParentDashboardData
import com.journex.safety.data.remote.model.SafetyProfileDto
import com.journex.safety.data.remote.model.TrustedContactDto
import com.journex.safety.data.repository.JourneyRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class JourneyIntegrationModelsTest {

    private val gson = Gson()

    @Test
    fun testJourneyDtoDeserializationAndIsoParsing() {
        val json = """
            {
                "id": 42,
                "journey_title": "Evening Bus to Tambaram",
                "start_location": {
                    "name": "Guindy",
                    "address": "Guindy Metro",
                    "latitude": 13.0067,
                    "longitude": 80.2206
                },
                "destination": {
                    "name": "Tambaram",
                    "address": "Tambaram Station",
                    "latitude": 12.9249,
                    "longitude": 80.1000
                },
                "planned_start_time": "2026-12-14T14:00:00Z",
                "expected_arrival_time": "2026-12-14T14:45:00Z",
                "status": "ACTIVE",
                "is_delayed": false
            }
        """.trimIndent()

        val dto = gson.fromJson(json, JourneyDto::class.java)
        assertEquals(42L, dto.id)
        assertEquals("ACTIVE", dto.status)
        assertEquals("Guindy", dto.startLocation.name)
        assertEquals("Tambaram", dto.destination.name)
        assertNotNull(JourneyRepository.parseIsoToMillis(dto.plannedStartTime))
        assertNotNull(JourneyRepository.parseIsoToMillis(dto.expectedArrivalTime))
    }

    @Test
    fun testParentDashboardRiskMissedCheckinAndEmergencyHistoryParsing() {
        val json = """
            {
                "has_linked_user": true,
                "overall_status": "WARNING",
                "sections": {
                    "checkin_status": {
                        "status": "MISSED",
                        "missed_count": 2,
                        "status_text": "Latest safety check-in was missed past deadline"
                    },
                    "risk_analysis": {
                        "id": 9,
                        "risk_score": 0.78,
                        "risk_category": "HIGH",
                        "model_version": "1.0.0-rf",
                        "contributing_factors": [
                            {"factor": "Missed Safety Check-In", "impact": "CRITICAL", "description": "2 check-ins missed"}
                        ]
                    },
                    "emergency_history": [
                        {
                            "event_id": 5,
                            "trigger_type": "MANUAL_SOS",
                            "status": "CANCELLED",
                            "current_escalation_level": 1,
                            "cancellation_reason": "Traveler confirmed safe"
                        }
                    ]
                }
            }
        """.trimIndent()

        val data = gson.fromJson(json, ParentDashboardData::class.java)
        assertTrue(data.hasLinkedUser)
        assertEquals("WARNING", data.overallStatus)
        assertEquals(2, data.sections?.checkinStatus?.missedCount)
        assertEquals("HIGH", data.sections?.riskAnalysis?.riskCategory)
        assertEquals(1, data.sections?.riskAnalysis?.contributingFactors?.size)
        assertEquals(1, data.sections?.emergencyHistory?.size)
        assertEquals("CANCELLED", data.sections?.emergencyHistory?.first()?.status)
    }

    @Test
    fun testProfileAndContactDtos() {
        val profileJson = """
            {
                "id": 1,
                "display_name": "Aanya",
                "preferred_language": "en",
                "emergency_message": "Please call me immediately",
                "additional_safety_notes": "{\"blood_group\":\"O+\"}"
            }
        """.trimIndent()
        val profile = gson.fromJson(profileJson, SafetyProfileDto::class.java)
        assertEquals("Aanya", profile.displayName)
        assertEquals("en", profile.preferredLanguage)

        val contactJson = """
            {
                "id": 7,
                "contact_name": "Mother",
                "phone_number": "+919876543210",
                "relationship": "Parent",
                "priority": 1,
                "is_primary": true,
                "consent_status": "ACCEPTED",
                "invite_code": "JX7K2M9A"
            }
        """.trimIndent()
        val contact = gson.fromJson(contactJson, TrustedContactDto::class.java)
        assertEquals(7L, contact.id)
        assertEquals("JX7K2M9A", contact.inviteCode)
        assertTrue(contact.isPrimary)
    }
}
