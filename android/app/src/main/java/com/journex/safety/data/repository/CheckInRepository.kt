package com.journex.safety.data.repository

import android.content.Context
import android.util.Log
import com.journex.safety.data.local.JournexDatabase
import com.journex.safety.data.local.entity.CheckInRecordEntity
import com.journex.safety.data.remote.RetrofitClient
import com.journex.safety.data.remote.model.CheckInConfirmRequest
import com.journex.safety.data.remote.model.CheckInCreateRequest
import com.journex.safety.data.remote.model.DelayStatusDto
import com.journex.safety.notification.CheckInNotificationManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

class CheckInRepository(
    private val database: JournexDatabase,
    private val authTokenProvider: () -> String? = { null }
) {
    private val checkInDao = database.checkInRecordDao()
    private val checkInApi = RetrofitClient.checkInApi

    companion object {
        private const val TAG = "CheckInRepository"
        private val isoFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }

        private fun parseIsoToMillis(iso: String?): Long? {
            if (iso.isNullOrBlank()) return null
            return try {
                val cleaned = iso.replace(Regex("\\.\\d+"), "").replace("+00:00", "Z")
                isoFormat.parse(cleaned)?.time
            } catch (_: Exception) {
                null
            }
        }
    }

    fun getLatestCheckInFlow(journeyId: Long): Flow<CheckInRecordEntity?> {
        return checkInDao.getLatestCheckInFlow(journeyId)
    }

    fun getUnsyncedCountFlow(journeyId: Long): Flow<Int> {
        return checkInDao.getUnsyncedCheckInCountFlow(journeyId)
    }

    /**
     * Fetches current pending check-in from server if available, or schedules next check-in.
     */
    suspend fun ensureActiveCheckIn(
        context: Context,
        journeyId: Long,
        intervalMinutes: Int = 10,
        gracePeriodMinutes: Int = 6
    ): CheckInRecordEntity = withContext(Dispatchers.IO) {
        val localLatest = checkInDao.getLatestCheckIn(journeyId)
        if (localLatest != null && (localLatest.status == "SCHEDULED" || localLatest.status == "REMINDED")) {
            return@withContext localLatest
        }

        val token = authTokenProvider()
        if (token != null) {
            try {
                val pendingResp = checkInApi.getPendingCheckIn(journeyId, "Bearer $token")
                val serverDto = pendingResp.body()?.data
                if (pendingResp.isSuccessful && serverDto != null) {
                    val entity = CheckInRecordEntity(
                        journeyId = journeyId,
                        status = serverDto.status,
                        serverCheckinId = serverDto.id,
                        scheduledAt = parseIsoToMillis(serverDto.scheduledAt) ?: System.currentTimeMillis(),
                        deadlineAt = parseIsoToMillis(serverDto.deadlineAt) ?: (System.currentTimeMillis() + 360_000L),
                        clientActionId = serverDto.clientActionId ?: UUID.randomUUID().toString(),
                        syncStatus = "SYNCED"
                    )
                    val localId = checkInDao.insert(entity)
                    CheckInNotificationManager.scheduleCheckInAlarm(
                        context = context,
                        journeyId = journeyId,
                        checkInId = localId,
                        triggerAtMillis = entity.scheduledAt
                    )
                    return@withContext entity.copy(id = localId)
                }
            } catch (e: Exception) {
                Log.w(TAG, "Unable to query remote pending check-in: ${e.message}")
            }
        }

        scheduleNextCheckIn(context, journeyId, intervalMinutes, gracePeriodMinutes)
    }

    /**
     * Initializes a new scheduled check-in locally and attempts to sync to backend.
     */
    suspend fun scheduleNextCheckIn(
        context: Context,
        journeyId: Long,
        intervalMinutes: Int = 10,
        gracePeriodMinutes: Int = 6
    ): CheckInRecordEntity = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val scheduledAt = now + (intervalMinutes * 60 * 1000L)
        val deadlineAt = scheduledAt + (gracePeriodMinutes * 60 * 1000L)
        val clientActionId = UUID.randomUUID().toString()

        val entity = CheckInRecordEntity(
            journeyId = journeyId,
            timestamp = now,
            status = "SCHEDULED",
            scheduledAt = scheduledAt,
            deadlineAt = deadlineAt,
            clientActionId = clientActionId,
            syncStatus = "PENDING"
        )
        val localId = checkInDao.insert(entity)
        val inserted = entity.copy(id = localId)

        // Schedule system notification alarm
        CheckInNotificationManager.scheduleCheckInAlarm(
            context = context,
            journeyId = journeyId,
            checkInId = localId,
            triggerAtMillis = scheduledAt
        )

        // Try backend sync if token available
        val token = authTokenProvider()
        if (token != null) {
            try {
                val req = CheckInCreateRequest(
                    scheduledAt = isoFormat.format(Date(scheduledAt)),
                    deadlineAt = isoFormat.format(Date(deadlineAt)),
                    clientActionId = clientActionId
                )
                val resp = checkInApi.createCheckIn(journeyId, req, "Bearer $token")
                if (resp.isSuccessful && resp.body()?.data != null) {
                    val serverDto = resp.body()!!.data!!
                    checkInDao.markSynced(localId, serverDto.id)
                    return@withContext inserted.copy(serverCheckinId = serverDto.id, syncStatus = "SYNCED")
                }
            } catch (e: Exception) {
                Log.w(TAG, "Offline or backend unreachable for schedule check-in: ${e.message}")
            }
        }

        inserted
    }

    suspend fun markCheckInMissed(checkInId: Long) = withContext(Dispatchers.IO) {
        checkInDao.updateStatus(checkInId, "MISSED", null, "PENDING")
    }

    /**
     * Confirms safety when user taps "I Am Safe".
     * Performs optimistic local update, records device response timestamp,
     * and attempts remote sync or queues offline.
     */
    suspend fun confirmSafety(journeyId: Long, checkInId: Long): CheckInRecordEntity? = withContext(Dispatchers.IO) {
        val checkIn = if (checkInId > 0) {
            checkInDao.getLatestCheckIn(journeyId)?.takeIf { it.id == checkInId }
                ?: checkInDao.getLatestCheckIn(journeyId)
        } else {
            checkInDao.getLatestCheckIn(journeyId)
        } ?: return@withContext null

        val now = System.currentTimeMillis()

        // Check if deadline already passed locally
        if (now > checkIn.deadlineAt) {
            Log.w(TAG, "Cannot confirm safety: Check-in deadline expired ($now > ${checkIn.deadlineAt})")
            checkInDao.updateStatus(checkIn.id, "MISSED", checkIn.respondedAt, "PENDING")
            return@withContext checkIn.copy(status = "MISSED")
        }

        // Optimistic update
        checkInDao.updateStatus(
            id = checkIn.id,
            status = "CONFIRMED_SAFE",
            respondedAt = now,
            syncStatus = "PENDING"
        )

        var updated = checkIn.copy(
            status = "CONFIRMED_SAFE",
            respondedAt = now,
            syncStatus = "PENDING"
        )

        // Sync with backend (create remotely first if it was created offline)
        val token = authTokenProvider()
        if (token != null) {
            try {
                var serverId = checkIn.serverCheckinId
                if (serverId == null) {
                    val createReq = CheckInCreateRequest(
                        scheduledAt = isoFormat.format(Date(checkIn.scheduledAt)),
                        deadlineAt = isoFormat.format(Date(checkIn.deadlineAt)),
                        clientActionId = checkIn.clientActionId
                    )
                    val createResp = checkInApi.createCheckIn(journeyId, createReq, "Bearer $token")
                    if (createResp.isSuccessful && createResp.body()?.data != null) {
                        serverId = createResp.body()!!.data!!.id
                        checkInDao.markSynced(checkIn.id, serverId)
                    }
                }

                if (serverId != null) {
                    val req = CheckInConfirmRequest(
                        respondedAt = isoFormat.format(Date(now)),
                        responseType = "MANUAL_TAP",
                        clientActionId = checkIn.clientActionId
                    )
                    val resp = checkInApi.confirmCheckIn(serverId, req, "Bearer $token")
                    if (resp.isSuccessful) {
                        checkInDao.updateStatus(checkIn.id, "CONFIRMED_SAFE", now, "SYNCED")
                        updated = updated.copy(serverCheckinId = serverId, syncStatus = "SYNCED")
                    } else if (resp.code() == 409) {
                        checkInDao.updateStatus(checkIn.id, "MISSED", now, "PENDING")
                        return@withContext updated.copy(status = "MISSED", syncStatus = "PENDING")
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Network offline. Confirmation buffered locally: ${e.message}")
            }
        }

        updated
    }

    /**
     * Flushes offline pending check-in actions to backend when connectivity is restored.
     */
    suspend fun syncPendingCheckIns(): Int = withContext(Dispatchers.IO) {
        val token = authTokenProvider() ?: return@withContext 0
        val pending = checkInDao.getPendingSyncCheckIns()
        var syncedCount = 0

        for (item in pending) {
            try {
                var serverId = item.serverCheckinId
                if (serverId == null) {
                    val createReq = CheckInCreateRequest(
                        scheduledAt = isoFormat.format(Date(item.scheduledAt)),
                        deadlineAt = isoFormat.format(Date(item.deadlineAt)),
                        clientActionId = item.clientActionId
                    )
                    val createResp = checkInApi.createCheckIn(item.journeyId, createReq, "Bearer $token")
                    if (createResp.isSuccessful && createResp.body()?.data != null) {
                        serverId = createResp.body()!!.data!!.id
                        checkInDao.markSynced(item.id, serverId)
                        if (item.status == "SCHEDULED") {
                            syncedCount++
                        }
                    }
                }

                if (item.status == "MISSED" && serverId != null) {
                    checkInApi.detectMissedCheckIns("Bearer $token")
                    checkInDao.updateStatus(item.id, "MISSED", item.respondedAt, "SYNCED")
                    syncedCount++
                }

                if (item.status == "CONFIRMED_SAFE" && serverId != null) {
                    val req = CheckInConfirmRequest(
                        respondedAt = item.respondedAt?.let { isoFormat.format(Date(it)) },
                        responseType = "OFFLINE_SYNC",
                        clientActionId = item.clientActionId
                    )
                    val resp = checkInApi.confirmCheckIn(serverId, req, "Bearer $token")
                    if (resp.isSuccessful) {
                        checkInDao.updateStatus(item.id, "CONFIRMED_SAFE", item.respondedAt, "SYNCED")
                        syncedCount++
                    } else if (resp.code() == 409) {
                        checkInDao.updateStatus(item.id, "MISSED", item.respondedAt, "SYNCED")
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Sync failed for item ${item.id}: ${e.message}")
            }
        }
        syncedCount
    }

    /**
     * Runs the server-side missed-check-in sweep for the signed-in user.
     * The backend applies the configured six-minute check-in grace and starts
     * an idempotent emergency event for each missed check-in.
     */
    suspend fun detectMissedCheckIns(): Int = withContext(Dispatchers.IO) {
        val token = authTokenProvider() ?: return@withContext 0
        try {
            val response = checkInApi.detectMissedCheckIns("Bearer $token")
            if (response.isSuccessful) {
                response.body()?.data?.get("missed_count") ?: 0
            } else {
                Log.w(TAG, "Missed check-in sweep failed: HTTP ${response.code()}")
                0
            }
        } catch (e: Exception) {
            Log.w(TAG, "Missed check-in sweep unavailable: ${e.message}")
            0
        }
    }

    /**
     * Fetches current journey delay status from backend.
     */
    suspend fun fetchJourneyDelayStatus(journeyId: Long): DelayStatusDto? = withContext(Dispatchers.IO) {
        val token = authTokenProvider() ?: return@withContext null
        try {
            val resp = checkInApi.getDelayStatus(journeyId, "Bearer $token")
            if (resp.isSuccessful && resp.body()?.data != null) {
                return@withContext resp.body()!!.data
            }
        } catch (e: Exception) {
            Log.w(TAG, "Unable to query journey delay status: ${e.message}")
        }
        null
    }
}
