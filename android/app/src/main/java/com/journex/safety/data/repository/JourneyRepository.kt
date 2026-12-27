package com.journex.safety.data.repository

import com.journex.safety.data.local.JournexDatabase
import com.journex.safety.data.local.entity.ActiveJourneyEntity
import com.journex.safety.data.local.entity.JourneyRecordEntity
import com.journex.safety.data.remote.RetrofitClient
import com.journex.safety.data.remote.UiMessageMapper
import com.journex.safety.data.remote.api.JournexJourneyApi
import com.journex.safety.data.remote.model.JourneyCancelRequest
import com.journex.safety.data.remote.model.JourneyCreateRequest
import com.journex.safety.data.remote.model.JourneyDto
import com.journex.safety.data.security.SessionManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

class JourneyRepository(
    private val database: JournexDatabase,
    private val sessionManager: SessionManager,
    private val journeyApi: JournexJourneyApi = RetrofitClient.journeyApi,
    private val locationSyncRepository: LocationSyncRepository = LocationSyncRepository(database.journeyLocationDao()),
    private val checkInRepository: CheckInRepository? = null,
    private val safetyEventRepository: SafetyEventRepository? = null
) {
    private val activeJourneyDao = database.activeJourneyDao()
    private val historyDao = database.journeyRecordDao()

    val activeJourneyFlow: Flow<ActiveJourneyEntity?> = activeJourneyDao.getActiveJourneyFlow()

    companion object {
        private val isoFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }

        fun parseIsoToMillis(iso: String?): Long? {
            if (iso.isNullOrBlank()) return null
            return try {
                val cleaned = iso.replace(Regex("\\.\\d+"), "").replace("+00:00", "Z")
                isoFormat.parse(cleaned)?.time
            } catch (_: Exception) {
                null
            }
        }
    }

    suspend fun syncActiveJourney(): Result<ActiveJourneyEntity?> = withContext(Dispatchers.IO) {
        try {
            val resp = journeyApi.getActiveJourney()
            if (resp.isSuccessful && resp.body()?.success == true) {
                val dto = resp.body()?.data
                if (dto != null && dto.status == "ACTIVE") {
                    val entity = mapDtoToActiveEntity(dto)
                    activeJourneyDao.upsert(entity)
                    Result.success(entity)
                } else {
                    activeJourneyDao.clearAll()
                    Result.success(null)
                }
            } else {
                val msg = UiMessageMapper.mapHttpError(resp.code(), resp.errorBody()?.string())
                Result.failure(Exception(msg))
            }
        } catch (e: Exception) {
            Result.failure(Exception(UiMessageMapper.mapThrowableToUserMessage(e)))
        }
    }

    suspend fun createAndStartJourney(
        journeyTitle: String,
        startLocationName: String,
        startLocationAddress: String,
        startLatitude: Double?,
        startLongitude: Double?,
        destinationName: String,
        destinationAddress: String,
        destinationLatitude: Double?,
        destinationLongitude: Double?,
        etaMinutes: Int
    ): Result<ActiveJourneyEntity> = withContext(Dispatchers.IO) {
        val nowMs = System.currentTimeMillis()
        val expectedArrivalMs = nowMs + (etaMinutes.coerceIn(5, 720) * 60_000L)

        val req = JourneyCreateRequest(
            journeyTitle = journeyTitle.trim(),
            startLocationName = startLocationName.trim(),
            startLocationAddress = startLocationAddress.trim(),
            startLatitude = startLatitude,
            startLongitude = startLongitude,
            destinationName = destinationName.trim(),
            destinationAddress = destinationAddress.trim(),
            destinationLatitude = destinationLatitude,
            destinationLongitude = destinationLongitude,
            plannedStartTime = isoFormat.format(Date(nowMs)),
            expectedArrivalTime = isoFormat.format(Date(expectedArrivalMs))
        )

        try {
            val createResp = journeyApi.createJourney(req)
            if (!createResp.isSuccessful || createResp.body()?.data == null) {
                val msg = UiMessageMapper.mapHttpError(createResp.code(), createResp.errorBody()?.string())
                return@withContext Result.failure(Exception(msg))
            }

            val created = createResp.body()!!.data!!
            val startResp = journeyApi.startJourney(created.id)
            if (!startResp.isSuccessful || startResp.body()?.data == null) {
                val msg = UiMessageMapper.mapHttpError(startResp.code(), startResp.errorBody()?.string())
                return@withContext Result.failure(Exception(msg))
            }

            val startedDto = startResp.body()!!.data!!
            val activeEntity = mapDtoToActiveEntity(startedDto)
            activeJourneyDao.upsert(activeEntity)
            Result.success(activeEntity)
        } catch (e: Exception) {
            Result.failure(Exception(UiMessageMapper.mapThrowableToUserMessage(e)))
        }
    }

    suspend fun completeActiveJourney(
        journeyId: Long,
        incognitoMode: Boolean = false
    ): Result<JourneyDto> = withContext(Dispatchers.IO) {
        try {
            // Flush pending offline telemetry while journey is still ACTIVE on backend
            sessionManager.getBearerToken()?.let { bearer ->
                locationSyncRepository.syncPendingLocations(journeyId, bearer)
            }
            checkInRepository?.syncPendingCheckIns()
            safetyEventRepository?.syncPendingEvents()

            val resp = journeyApi.completeJourney(journeyId)
            if (resp.isSuccessful && resp.body()?.data != null) {
                val dto = resp.body()!!.data!!
                activeJourneyDao.clearAll()
                if (!incognitoMode) {
                    historyDao.insert(mapDtoToRecordEntity(dto))
                }
                Result.success(dto)
            } else {
                val msg = UiMessageMapper.mapHttpError(resp.code(), resp.errorBody()?.string())
                Result.failure(Exception(msg))
            }
        } catch (e: Exception) {
            Result.failure(Exception(UiMessageMapper.mapThrowableToUserMessage(e)))
        }
    }

    suspend fun cancelActiveJourney(
        journeyId: Long,
        reason: String = "Cancelled by traveler"
    ): Result<JourneyDto> = withContext(Dispatchers.IO) {
        try {
            val resp = journeyApi.cancelJourney(journeyId, JourneyCancelRequest(reason))
            if (resp.isSuccessful && resp.body()?.data != null) {
                val dto = resp.body()!!.data!!
                activeJourneyDao.clearAll()
                historyDao.insert(mapDtoToRecordEntity(dto))
                Result.success(dto)
            } else {
                val msg = UiMessageMapper.mapHttpError(resp.code(), resp.errorBody()?.string())
                Result.failure(Exception(msg))
            }
        } catch (e: Exception) {
            Result.failure(Exception(UiMessageMapper.mapThrowableToUserMessage(e)))
        }
    }

    suspend fun syncHistoryFromServer(): Result<List<JourneyRecordEntity>> = withContext(Dispatchers.IO) {
        try {
            val resp = journeyApi.getJourneyHistory(page = 1, perPage = 30)
            if (resp.isSuccessful && resp.body()?.data != null) {
                val entities = resp.body()!!.data!!.journeys.map { mapDtoToRecordEntity(it) }
                historyDao.clearAll()
                historyDao.insertAll(entities)
                Result.success(entities)
            } else {
                val msg = UiMessageMapper.mapHttpError(resp.code(), resp.errorBody()?.string())
                Result.failure(Exception(msg))
            }
        } catch (e: Exception) {
            Result.failure(Exception(UiMessageMapper.mapThrowableToUserMessage(e)))
        }
    }

    private fun mapDtoToActiveEntity(dto: JourneyDto): ActiveJourneyEntity {
        val nowMs = System.currentTimeMillis()
        val plannedMs = parseIsoToMillis(dto.plannedStartTime) ?: nowMs
        val expectedMs = parseIsoToMillis(dto.expectedArrivalTime) ?: (nowMs + 30 * 60_000L)
        val actualStartMs = parseIsoToMillis(dto.actualStartTime)
        return ActiveJourneyEntity(
            id = 1,
            serverJourneyId = dto.id,
            journeyTitle = dto.journeyTitle,
            startLocationName = dto.startLocation.name,
            startLocationAddress = dto.startLocation.address,
            startLatitude = dto.startLocation.latitude,
            startLongitude = dto.startLocation.longitude,
            destinationName = dto.destination.name,
            destinationAddress = dto.destination.address,
            destinationLatitude = dto.destination.latitude,
            destinationLongitude = dto.destination.longitude,
            plannedStartTimeMs = plannedMs,
            expectedArrivalTimeMs = expectedMs,
            actualStartTimeMs = actualStartMs,
            status = dto.status,
            isDelayed = dto.isDelayed
        )
    }

    private fun mapDtoToRecordEntity(dto: JourneyDto): JourneyRecordEntity {
        val startMs = parseIsoToMillis(dto.actualStartTime ?: dto.plannedStartTime) ?: System.currentTimeMillis()
        val endMs = parseIsoToMillis(dto.actualArrivalTime) ?: System.currentTimeMillis()
        val durationMins = ((endMs - startMs) / 60_000L).toInt().coerceAtLeast(1)
        val statusSummary = when (dto.status) {
            "COMPLETED" -> if (dto.isDelayed) "Completed (Delayed)" else "Completed Safely"
            "CANCELLED" -> dto.cancellationReason?.takeIf { it.isNotBlank() } ?: "Journey Cancelled"
            else -> dto.status
        }
        return JourneyRecordEntity(
            id = dto.id,
            serverJourneyId = dto.id,
            journeyTitle = dto.journeyTitle,
            startLocationName = dto.startLocation.name,
            destination = dto.destination.name,
            timestamp = endMs,
            durationMinutes = durationMins,
            distanceKm = computeApproxDistanceLabel(dto),
            safetyStatus = statusSummary,
            status = dto.status
        )
    }

    private fun computeApproxDistanceLabel(dto: JourneyDto): String {
        val sLat = dto.startLocation.latitude
        val sLon = dto.startLocation.longitude
        val dLat = dto.destination.latitude
        val dLon = dto.destination.longitude
        if (sLat == null || sLon == null || dLat == null || dLon == null) {
            return "Route logged"
        }
        val r = 6371.0
        val dPhi = Math.toRadians(dLat - sLat)
        val dLam = Math.toRadians(dLon - sLon)
        val a = Math.sin(dPhi / 2) * Math.sin(dPhi / 2) +
            Math.cos(Math.toRadians(sLat)) * Math.cos(Math.toRadians(dLat)) *
            Math.sin(dLam / 2) * Math.sin(dLam / 2)
        val c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(Math.max(0.0, 1.0 - a)))
        val km = r * c
        return String.format(Locale.US, "%.1f km", km)
    }
}
