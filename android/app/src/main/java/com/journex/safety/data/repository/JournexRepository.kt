package com.journex.safety.data.repository

import com.journex.safety.data.local.JournexDatabase
import com.journex.safety.data.local.entity.CheckInRecordEntity
import com.journex.safety.data.local.entity.ContactEntity
import com.journex.safety.data.local.entity.IncidentJournalEntity
import com.journex.safety.data.local.entity.JourneyRecordEntity
import com.journex.safety.data.local.entity.SafetyProfileEntity
import com.journex.safety.data.remote.RetrofitClient
import com.journex.safety.data.remote.UiMessageMapper
import com.journex.safety.data.remote.api.JournexAuthApi
import com.journex.safety.data.remote.api.JournexContactsApi
import com.journex.safety.data.remote.api.JournexProfileApi
import com.journex.safety.data.remote.model.ContactInviteCodeDto
import com.journex.safety.data.remote.model.SafetyProfileDto
import com.journex.safety.data.remote.model.SafetyProfileRequest
import com.journex.safety.data.remote.model.TrustedContactCreateRequest
import com.journex.safety.data.remote.model.TrustedContactDto
import com.journex.safety.data.security.JournalEncryptionHelper
import com.journex.safety.data.security.SessionManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import org.json.JSONObject

data class DecryptedIncidentLog(
    val id: Long,
    val title: String,
    val timestamp: Long,
    val category: String,
    val decryptedNotes: String
)

class JournexRepository(
    private val database: JournexDatabase,
    private val sessionManager: SessionManager? = null,
    private val profileApi: JournexProfileApi = RetrofitClient.profileApi,
    private val contactsApi: JournexContactsApi = RetrofitClient.contactsApi,
    private val authApi: JournexAuthApi = RetrofitClient.authApi
) {
    // 1. Safety Profile (Backend + Room cache)
    val safetyProfileFlow: Flow<SafetyProfileEntity?> =
        database.safetyProfileDao().getProfileFlow()

    suspend fun fetchAccountFullNameFromServer(): String? = withContext(Dispatchers.IO) {
        val bearer = sessionManager?.getBearerToken() ?: return@withContext null
        try {
            val meResp = authApi.getCurrentUser(bearer)
            if (meResp.isSuccessful && meResp.body()?.data != null) {
                val name = meResp.body()!!.data!!.fullName.trim()
                if (name.isNotBlank()) {
                    sessionManager.updateFullName(name)
                    return@withContext name
                }
            }
        } catch (_: Exception) {
        }
        sessionManager.getFullName()?.trim()?.takeIf { it.isNotBlank() }
    }

    suspend fun syncProfileFromServer(): Result<SafetyProfileEntity?> = withContext(Dispatchers.IO) {
        try {
            val resp = profileApi.getProfile()
            if (resp.isSuccessful && resp.body()?.data != null) {
                val entity = mapProfileDtoToEntity(resp.body()!!.data!!)
                database.safetyProfileDao().insertOrUpdate(entity)
                if (entity.fullName.isNotBlank()) {
                    sessionManager?.updateFullName(entity.fullName)
                }
                Result.success(entity)
            } else if (resp.code() == 404) {
                // SafetyProfile not created on server yet; sync account name from /auth/me
                fetchAccountFullNameFromServer()
                Result.success(database.safetyProfileDao().getProfile())
            } else {
                val msg = UiMessageMapper.mapHttpError(resp.code(), resp.errorBody()?.string())
                Result.failure(Exception(msg))
            }
        } catch (e: Exception) {
            Result.failure(Exception(UiMessageMapper.mapThrowableToUserMessage(e)))
        }
    }

    suspend fun saveSafetyProfile(profile: SafetyProfileEntity): Result<SafetyProfileEntity> =
        withContext(Dispatchers.IO) {
            val cleanName = profile.fullName.trim()
            val cleanEmergencyMsg = profile.emergencyMessage.trim().ifBlank {
                "Emergency SOS triggered. Please check my live location and contact me immediately."
            }

            val packedNotes = packAdditionalSafetyNotes(
                bloodGroup = profile.bloodGroup,
                allergies = profile.allergies,
                homeAddress = profile.homeAddress,
                emergencyNotes = profile.emergencyNotes
            )

            val localPending = profile.copy(
                id = 1,
                fullName = cleanName,
                preferredLanguage = profile.preferredLanguage.ifBlank { "en" },
                emergencyMessage = cleanEmergencyMsg,
                syncStatus = "LOCAL"
            )
            database.safetyProfileDao().insertOrUpdate(localPending)

            val req = SafetyProfileRequest(
                displayName = cleanName,
                preferredLanguage = localPending.preferredLanguage,
                emergencyMessage = cleanEmergencyMsg,
                additionalSafetyNotes = packedNotes
            )

            try {
                var resp = profileApi.updateProfile(req)
                if (resp.code() == 404) {
                    resp = profileApi.createProfile(req)
                }
                if (resp.isSuccessful && resp.body()?.data != null) {
                    val synced = mapProfileDtoToEntity(resp.body()!!.data!!)
                    database.safetyProfileDao().insertOrUpdate(synced)
                    if (synced.fullName.isNotBlank()) {
                        sessionManager?.updateFullName(synced.fullName)
                    }
                    Result.success(synced)
                } else {
                    database.safetyProfileDao().insertOrUpdate(localPending.copy(syncStatus = "SYNC_FAILED"))
                    val msg = UiMessageMapper.mapHttpError(resp.code(), resp.errorBody()?.string())
                    Result.failure(Exception(msg))
                }
            } catch (e: Exception) {
                database.safetyProfileDao().insertOrUpdate(localPending.copy(syncStatus = "SYNC_FAILED"))
                Result.failure(Exception("Saved locally; server sync failed: ${UiMessageMapper.mapThrowableToUserMessage(e)}"))
            }
        }

    private fun packAdditionalSafetyNotes(
        bloodGroup: String,
        allergies: String,
        homeAddress: String,
        emergencyNotes: String
    ): String {
        val json = JSONObject()
        json.put("blood_group", bloodGroup.trim())
        json.put("allergies", allergies.trim())
        json.put("home_address", homeAddress.trim())
        json.put("emergency_notes", emergencyNotes.trim())
        return json.toString()
    }

    private fun mapProfileDtoToEntity(dto: SafetyProfileDto): SafetyProfileEntity {
        var bloodGroup = ""
        var allergies = ""
        var homeAddress = ""
        var emergencyNotes: String
        val rawNotes = dto.additionalSafetyNotes.orEmpty()
        if (rawNotes.trim().startsWith("{")) {
            try {
                val obj = JSONObject(rawNotes)
                bloodGroup = obj.optString("blood_group", "")
                allergies = obj.optString("allergies", "")
                homeAddress = obj.optString("home_address", "")
                emergencyNotes = obj.optString("emergency_notes", "")
            } catch (_: Exception) {
                emergencyNotes = rawNotes
            }
        } else {
            emergencyNotes = rawNotes
        }
        return SafetyProfileEntity(
            id = 1,
            fullName = dto.displayName,
            bloodGroup = bloodGroup,
            allergies = allergies,
            homeAddress = homeAddress,
            emergencyNotes = emergencyNotes,
            preferredLanguage = dto.preferredLanguage,
            emergencyMessage = dto.emergencyMessage,
            syncStatus = "SYNCED"
        )
    }

    // 2. Trusted Contacts (Backend + Room cache)
    val trustedContactsFlow: Flow<List<ContactEntity>> =
        database.contactDao().getAllContactsFlow()

    val contactsCountFlow: Flow<Int> =
        database.contactDao().getContactsCountFlow()

    suspend fun syncContactsFromServer(): Result<List<ContactEntity>> = withContext(Dispatchers.IO) {
        try {
            val resp = contactsApi.listContacts()
            if (resp.isSuccessful && resp.body()?.success == true) {
                val dtos = resp.body()?.data.orEmpty()
                val entities = dtos.map { mapContactDtoToEntity(it) }
                database.contactDao().clearAll()
                database.contactDao().insertAll(entities)
                Result.success(entities)
            } else {
                val msg = UiMessageMapper.mapHttpError(resp.code(), resp.errorBody()?.string())
                Result.failure(Exception(msg))
            }
        } catch (e: Exception) {
            Result.failure(Exception(UiMessageMapper.mapThrowableToUserMessage(e)))
        }
    }

    suspend fun addContact(
        name: String,
        relationship: String,
        phone: String,
        isPrimary: Boolean = false,
        priority: Int = 1
    ): Result<ContactEntity> = withContext(Dispatchers.IO) {
        try {
            val req = TrustedContactCreateRequest(
                contactName = name.trim(),
                phoneNumber = phone.trim().replace(" ", "").replace("-", ""),
                relationship = relationship.trim(),
                priority = priority.coerceAtLeast(1),
                isPrimary = isPrimary
            )
            val resp = contactsApi.addContact(req)
            if (resp.isSuccessful && resp.body()?.data != null) {
                // Re-sync list so primary flags across other contacts remain accurate
                val entity = mapContactDtoToEntity(resp.body()!!.data!!)
                syncContactsFromServer()
                Result.success(entity)
            } else {
                val msg = UiMessageMapper.mapHttpError(resp.code(), resp.errorBody()?.string())
                Result.failure(Exception(msg))
            }
        } catch (e: Exception) {
            Result.failure(Exception(UiMessageMapper.mapThrowableToUserMessage(e)))
        }
    }

    suspend fun deleteContact(contact: ContactEntity): Result<Unit> = withContext(Dispatchers.IO) {
        val serverId = contact.serverContactId
        if (serverId == null) {
            database.contactDao().delete(contact)
            return@withContext Result.success(Unit)
        }
        try {
            val resp = contactsApi.deleteContact(serverId)
            if (resp.isSuccessful) {
                syncContactsFromServer()
                Result.success(Unit)
            } else {
                val msg = UiMessageMapper.mapHttpError(resp.code(), resp.errorBody()?.string())
                Result.failure(Exception(msg))
            }
        } catch (e: Exception) {
            Result.failure(Exception(UiMessageMapper.mapThrowableToUserMessage(e)))
        }
    }

    suspend fun setPrimaryContact(contact: ContactEntity): Result<Unit> = withContext(Dispatchers.IO) {
        val serverId = contact.serverContactId
            ?: return@withContext Result.failure(Exception("Contact must be synced before setting as primary."))
        try {
            val resp = contactsApi.setPrimaryContact(serverId)
            if (resp.isSuccessful) {
                syncContactsFromServer()
                Result.success(Unit)
            } else {
                val msg = UiMessageMapper.mapHttpError(resp.code(), resp.errorBody()?.string())
                Result.failure(Exception(msg))
            }
        } catch (e: Exception) {
            Result.failure(Exception(UiMessageMapper.mapThrowableToUserMessage(e)))
        }
    }

    suspend fun getOrCreateInviteCode(contact: ContactEntity): Result<ContactInviteCodeDto> =
        withContext(Dispatchers.IO) {
            val serverId = contact.serverContactId
                ?: return@withContext Result.failure(Exception("Contact is not synced with server yet."))
            try {
                val resp = contactsApi.getOrCreateInviteCode(serverId)
                if (resp.isSuccessful && resp.body()?.data != null) {
                    val dto = resp.body()!!.data!!
                    database.contactDao().insert(
                        contact.copy(
                            inviteCode = dto.inviteCode,
                            consentStatus = dto.consentStatus
                        )
                    )
                    Result.success(dto)
                } else {
                    val msg = UiMessageMapper.mapHttpError(resp.code(), resp.errorBody()?.string())
                    Result.failure(Exception(msg))
                }
            } catch (e: Exception) {
                Result.failure(Exception(UiMessageMapper.mapThrowableToUserMessage(e)))
            }
        }

    private fun mapContactDtoToEntity(dto: TrustedContactDto): ContactEntity {
        return ContactEntity(
            id = dto.id,
            serverContactId = dto.id,
            name = dto.contactName,
            relationship = dto.relationship,
            phone = dto.phoneNumber,
            priority = dto.priority,
            isPrimary = dto.isPrimary,
            consentStatus = dto.consentStatus,
            inviteCode = dto.inviteCode,
            syncStatus = "SYNCED"
        )
    }

    // 3. Journey Records
    val journeyHistoryFlow: Flow<List<JourneyRecordEntity>> =
        database.journeyRecordDao().getAllJourneysFlow()

    suspend fun recordCompletedJourney(
        destination: String,
        durationMinutes: Int,
        distanceKm: String,
        safetyStatus: String,
        serverJourneyId: Long? = null,
        journeyTitle: String = "",
        startLocationName: String = "",
        status: String = "COMPLETED"
    ): Long {
        return database.journeyRecordDao().insert(
            JourneyRecordEntity(
                serverJourneyId = serverJourneyId,
                journeyTitle = journeyTitle,
                startLocationName = startLocationName,
                destination = destination,
                durationMinutes = durationMinutes,
                distanceKm = distanceKm,
                safetyStatus = safetyStatus,
                status = status
            )
        )
    }

    suspend fun clearJourneyHistory() {
        database.journeyRecordDao().clearAll()
    }

    // 4. Check-In Records
    suspend fun logCheckIn(journeyId: Long, status: String, responseTimeSeconds: Int): Long {
        return database.checkInRecordDao().insert(
            CheckInRecordEntity(
                journeyId = journeyId,
                status = status,
                responseTimeSeconds = responseTimeSeconds
            )
        )
    }

    // 5. Incident Journal (AES-GCM KeyStore Encrypted, strictly isolated per authenticated userId)
    @OptIn(ExperimentalCoroutinesApi::class)
    val decryptedIncidentLogsFlow: Flow<List<DecryptedIncidentLog>> =
        (sessionManager?.sessionState?.flatMapLatest { session ->
            if (session.isLoggedIn && session.userId > 0) {
                database.incidentJournalDao().getIncidentsForUserFlow(session.userId)
            } else {
                kotlinx.coroutines.flow.flowOf(emptyList())
            }
        } ?: kotlinx.coroutines.flow.flowOf(emptyList())).map { list ->
            list.map { entity ->
                val decrypted = try {
                    JournalEncryptionHelper.decrypt(entity.encryptedNotes, entity.ivBase64)
                } catch (_: Exception) {
                    "[Decryption Error: Key mismatch]"
                }
                DecryptedIncidentLog(
                    id = entity.id,
                    title = entity.title,
                    timestamp = entity.timestamp,
                    category = entity.category,
                    decryptedNotes = decrypted
                )
            }
        }

    suspend fun addEncryptedIncident(title: String, category: String, notes: String): Long {
        val uid = sessionManager?.getUserId() ?: 0
        if (uid <= 0 || sessionManager?.isLoggedIn() != true) {
            throw IllegalStateException("Authenticated user session is required to save journal entries.")
        }
        val payload = JournalEncryptionHelper.encrypt(notes)
        return database.incidentJournalDao().insert(
            IncidentJournalEntity(
                userId = uid,
                title = title,
                category = category,
                encryptedNotes = payload.cipherTextBase64,
                ivBase64 = payload.ivBase64
            )
        )
    }

    suspend fun clearIncidentLogs() {
        val uid = sessionManager?.getUserId() ?: 0
        if (uid > 0 && sessionManager?.isLoggedIn() == true) {
            database.incidentJournalDao().clearForUser(uid)
        }
    }
}
