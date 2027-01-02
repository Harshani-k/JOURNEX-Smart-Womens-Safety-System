package com.journex.safety.data.repository

import com.journex.safety.data.local.JournexDatabase
import com.journex.safety.data.local.entity.EmergencyAlertDispatchEntity
import com.journex.safety.data.local.entity.EmergencyEventEntity
import com.journex.safety.data.remote.RetrofitClient
import com.journex.safety.data.remote.UiMessageMapper
import com.journex.safety.data.remote.model.EmergencyDeliveryStatusSummary
import com.journex.safety.data.remote.model.EmergencyEventCancelRequest
import com.journex.safety.data.remote.model.EmergencyEventCreateRequest
import com.journex.safety.data.remote.model.EmergencyEventEscalateRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.UUID

class EmergencyRepository(
    private val database: JournexDatabase
) {
    private val emergencyDao = database.emergencyEventDao()
    private val dispatchDao = database.emergencyAlertDispatchDao()
    private val emergencyApi = RetrofitClient.emergencyApi

    @Volatile
    var lastLiveTrackingUrl: String? = null
        private set

    fun getActiveEmergencyFlow(): Flow<EmergencyEventEntity?> {
        return emergencyDao.getActiveEmergencyFlow()
    }

    suspend fun getActiveEmergency(): EmergencyEventEntity? = withContext(Dispatchers.IO) {
        emergencyDao.getActiveEmergency()
    }

    fun getDispatchesForEventFlow(eventId: Long): Flow<List<EmergencyAlertDispatchEntity>> {
        return dispatchDao.getDispatchesForEventFlow(eventId)
    }

    suspend fun triggerEmergencySos(
        journeyId: Long? = null,
        triggerType: String = "MANUAL_SOS",
        latitude: Double? = null,
        longitude: Double? = null,
        accuracy: Float? = null,
        locationAddress: String? = null
    ): Result<EmergencyEventEntity> = withContext(Dispatchers.IO) {
        val clientActionId = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()

        val localEntity = EmergencyEventEntity(
            journeyId = journeyId,
            triggerType = triggerType,
            status = "ACTIVE",
            triggerTimestamp = now,
            latitude = latitude,
            longitude = longitude,
            accuracy = accuracy,
            locationAddress = locationAddress,
            currentEscalationLevel = 1,
            maxEscalationLevel = 3,
            clientActionId = clientActionId,
            syncStatus = "PENDING"
        )
        val localId = emergencyDao.insert(localEntity)
        val savedEntity = localEntity.copy(id = localId)

        try {
            val req = EmergencyEventCreateRequest(
                triggerType = triggerType,
                journeyId = journeyId,
                latitude = latitude,
                longitude = longitude,
                accuracy = accuracy,
                locationAddress = locationAddress,
                clientActionId = clientActionId
            )
            val response = if (journeyId != null && journeyId > 0L) {
                emergencyApi.triggerJourneyEmergency(journeyId, req)
            } else {
                emergencyApi.triggerEmergency(req)
            }

            if (response.isSuccessful && response.body()?.data != null) {
                val dto = response.body()!!.data!!
                lastLiveTrackingUrl = dto.liveTrackingUrl
                emergencyDao.markSynced(localId, dto.id)

                val dispatchEntities = dto.dispatches.map { d ->
                    EmergencyAlertDispatchEntity(
                        serverDispatchId = d.id,
                        emergencyEventId = localId,
                        contactName = d.contactName,
                        contactPhone = d.contactPhone,
                        escalationLevel = d.escalationLevel,
                        channel = d.channel,
                        status = d.status,
                        providerMessageId = d.providerMessageId,
                        errorMessage = d.errorMessage,
                        syncStatus = "SYNCED"
                    )
                }
                dispatchDao.clearForEvent(localId)
                dispatchDao.insertAll(dispatchEntities)

                Result.success(savedEntity.copy(serverEventId = dto.id, syncStatus = "SYNCED"))
            } else {
                val errMsg = UiMessageMapper.mapHttpError(response.code(), response.errorBody()?.string())
                emergencyDao.update(savedEntity.copy(syncStatus = "FAILED"))
                Result.failure(Exception(errMsg))
            }
        } catch (e: IOException) {
            // Genuine offline fallback: keep local PENDING record to sync on reconnect
            Result.success(savedEntity)
        } catch (e: Exception) {
            Result.failure(Exception(UiMessageMapper.mapThrowableToUserMessage(e)))
        }
    }

    suspend fun cancelEmergency(
        eventId: Long,
        serverEventId: Long?,
        cancellationReason: String = "Cancelled by traveler"
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        emergencyDao.markCancelled(eventId, now, cancellationReason, "PENDING")

        if (serverEventId == null) {
            // Never reached server; local cancellation is complete
            emergencyDao.markCancelled(eventId, now, cancellationReason, "SYNCED")
            return@withContext Result.success(Unit)
        }

        try {
            val response = emergencyApi.cancelEmergency(
                serverEventId,
                EmergencyEventCancelRequest(cancellationReason = cancellationReason)
            )
            if (response.isSuccessful) {
                emergencyDao.markCancelled(eventId, now, cancellationReason, "SYNCED")
                Result.success(Unit)
            } else {
                val errMsg = UiMessageMapper.mapHttpError(response.code(), response.errorBody()?.string())
                Result.failure(Exception(errMsg))
            }
        } catch (e: IOException) {
            // Buffered locally as PENDING to sync on reconnect
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(Exception(UiMessageMapper.mapThrowableToUserMessage(e)))
        }
    }

    suspend fun escalateEmergency(
        eventId: Long,
        serverEventId: Long?
    ): Result<Int> = withContext(Dispatchers.IO) {
        val remoteId = serverEventId
            ?: return@withContext Result.failure(Exception("Emergency event is not synced with server yet."))
        try {
            val response = emergencyApi.escalateEmergency(remoteId, EmergencyEventEscalateRequest())
            if (response.isSuccessful && response.body()?.data != null) {
                val dto = response.body()!!.data!!
                emergencyDao.markEscalated(eventId, dto.currentEscalationLevel, "SYNCED")

                val dispatchEntities = dto.dispatches.map { d ->
                    EmergencyAlertDispatchEntity(
                        serverDispatchId = d.id,
                        emergencyEventId = eventId,
                        contactName = d.contactName,
                        contactPhone = d.contactPhone,
                        escalationLevel = d.escalationLevel,
                        channel = d.channel,
                        status = d.status,
                        providerMessageId = d.providerMessageId,
                        errorMessage = d.errorMessage,
                        syncStatus = "SYNCED"
                    )
                }
                dispatchDao.clearForEvent(eventId)
                dispatchDao.insertAll(dispatchEntities)

                Result.success(dto.currentEscalationLevel)
            } else {
                val errMsg = UiMessageMapper.mapHttpError(response.code(), response.errorBody()?.string())
                Result.failure(Exception(errMsg))
            }
        } catch (e: Exception) {
            Result.failure(Exception(UiMessageMapper.mapThrowableToUserMessage(e)))
        }
    }

    suspend fun fetchDeliveryStatus(
        eventId: Long,
        serverEventId: Long?
    ): Result<EmergencyDeliveryStatusSummary> = withContext(Dispatchers.IO) {
        val remoteId = serverEventId
            ?: return@withContext Result.failure(Exception("Event not synced yet."))
        try {
            val response = emergencyApi.getDeliveryStatus(remoteId)
            if (response.isSuccessful && response.body()?.data != null) {
                val summary = response.body()!!.data!!
                val dispatchEntities = summary.dispatches.map { d ->
                    EmergencyAlertDispatchEntity(
                        serverDispatchId = d.id,
                        emergencyEventId = eventId,
                        contactName = d.contactName,
                        contactPhone = d.contactPhone,
                        escalationLevel = d.escalationLevel,
                        channel = d.channel,
                        status = d.status,
                        providerMessageId = d.providerMessageId,
                        errorMessage = d.errorMessage,
                        syncStatus = "SYNCED"
                    )
                }
                dispatchDao.clearForEvent(eventId)
                dispatchDao.insertAll(dispatchEntities)
                Result.success(summary)
            } else {
                Result.failure(Exception(UiMessageMapper.mapHttpError(response.code(), response.errorBody()?.string())))
            }
        } catch (e: Exception) {
            Result.failure(Exception(UiMessageMapper.mapThrowableToUserMessage(e)))
        }
    }

    suspend fun syncPendingEmergencies(): Int = withContext(Dispatchers.IO) {
        val unsynced = emergencyDao.getUnsyncedEmergencies()
        if (unsynced.isEmpty()) return@withContext 0

        var synced = 0
        for (event in unsynced) {
            try {
                if (event.serverEventId == null && event.status == "ACTIVE") {
                    val req = EmergencyEventCreateRequest(
                        triggerType = event.triggerType,
                        journeyId = event.journeyId,
                        latitude = event.latitude,
                        longitude = event.longitude,
                        accuracy = event.accuracy,
                        locationAddress = event.locationAddress,
                        clientActionId = event.clientActionId
                    )
                    val resp = if (event.journeyId != null && event.journeyId > 0L) {
                        emergencyApi.triggerJourneyEmergency(event.journeyId, req)
                    } else {
                        emergencyApi.triggerEmergency(req)
                    }
                    if (resp.isSuccessful && resp.body()?.data != null) {
                        val dto = resp.body()!!.data!!
                        emergencyDao.markSynced(event.id, dto.id)
                        val dispatchEntities = dto.dispatches.map { d ->
                            EmergencyAlertDispatchEntity(
                                serverDispatchId = d.id,
                                emergencyEventId = event.id,
                                contactName = d.contactName,
                                contactPhone = d.contactPhone,
                                escalationLevel = d.escalationLevel,
                                channel = d.channel,
                                status = d.status,
                                providerMessageId = d.providerMessageId,
                                errorMessage = d.errorMessage,
                                syncStatus = "SYNCED"
                            )
                        }
                        dispatchDao.clearForEvent(event.id)
                        dispatchDao.insertAll(dispatchEntities)
                        synced++
                    }
                } else if (event.status == "CANCELLED" && event.serverEventId != null) {
                    val resp = emergencyApi.cancelEmergency(
                        event.serverEventId,
                        EmergencyEventCancelRequest(
                            cancellationReason = event.cancellationReason ?: "Cancelled by traveler"
                        )
                    )
                    if (resp.isSuccessful) {
                        emergencyDao.markCancelled(
                            event.id,
                            event.cancellationTimestamp ?: System.currentTimeMillis(),
                            event.cancellationReason ?: "Cancelled by traveler",
                            "SYNCED"
                        )
                        synced++
                    }
                }
            } catch (_: Exception) {
                // Retain PENDING/FAILED status so next connectivity retry picks it up
            }
        }
        synced
    }
}
