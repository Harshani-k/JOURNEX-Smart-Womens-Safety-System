package com.journex.safety

import android.content.SharedPreferences
import com.journex.safety.data.local.JournexDatabase
import com.journex.safety.data.local.dao.ActiveJourneyDao
import com.journex.safety.data.local.dao.CheckInRecordDao
import com.journex.safety.data.local.dao.ContactDao
import com.journex.safety.data.local.dao.EmergencyAlertDispatchDao
import com.journex.safety.data.local.dao.EmergencyEventDao
import com.journex.safety.data.local.dao.IncidentJournalDao
import com.journex.safety.data.local.dao.JourneyLocationDao
import com.journex.safety.data.local.dao.JourneyRecordDao
import com.journex.safety.data.local.dao.RiskAnalysisDao
import com.journex.safety.data.local.dao.SafetyEventDao
import com.journex.safety.data.local.dao.SafetyProfileDao
import com.journex.safety.data.local.entity.ActiveJourneyEntity
import com.journex.safety.data.local.entity.CheckInRecordEntity
import com.journex.safety.data.local.entity.ContactEntity
import com.journex.safety.data.local.entity.EmergencyAlertDispatchEntity
import com.journex.safety.data.local.entity.EmergencyEventEntity
import com.journex.safety.data.local.entity.IncidentJournalEntity
import com.journex.safety.data.local.entity.JourneyLocationEntity
import com.journex.safety.data.local.entity.JourneyRecordEntity
import com.journex.safety.data.local.entity.RiskAnalysisEntity
import com.journex.safety.data.local.entity.SafetyEventEntity
import com.journex.safety.data.local.entity.SafetyProfileEntity
import com.journex.safety.data.remote.api.JournexAuthApi
import com.journex.safety.data.remote.model.ApiResponse
import com.journex.safety.data.remote.model.AuthData
import com.journex.safety.data.remote.model.LoginRequest
import com.journex.safety.data.remote.model.RefreshTokenData
import com.journex.safety.data.remote.model.RegisterRequest
import com.journex.safety.data.remote.model.RequestOtpData
import com.journex.safety.data.remote.model.RequestOtpRequest
import com.journex.safety.data.remote.model.ResetPasswordData
import com.journex.safety.data.remote.model.ResetPasswordRequest
import com.journex.safety.data.remote.model.TokensDto
import com.journex.safety.data.remote.model.UserDto
import com.journex.safety.data.remote.model.VerifyOtpData
import com.journex.safety.data.remote.model.VerifyOtpRequest
import com.journex.safety.data.repository.AuthRepository
import com.journex.safety.data.repository.JournexRepository
import com.journex.safety.data.security.EncryptedTokenBlob
import com.journex.safety.data.security.SessionManager
import com.journex.safety.data.security.TokenCipher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Response
import java.lang.reflect.Proxy
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.spec.GCMParameterSpec

@OptIn(ExperimentalCoroutinesApi::class)
class DataIsolationTest {

    private class TestCipher : TokenCipher {
        private val key = KeyGenerator.getInstance("AES").apply { init(256, SecureRandom()) }.generateKey()
        override fun encrypt(plainText: String): EncryptedTokenBlob {
            val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key) }
            return EncryptedTokenBlob(
                Base64.getEncoder().encodeToString(c.doFinal(plainText.toByteArray())),
                Base64.getEncoder().encodeToString(c.iv)
            )
        }
        override fun decrypt(blob: EncryptedTokenBlob): String {
            val c = Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, Base64.getDecoder().decode(blob.ivBase64)))
            }
            return String(c.doFinal(Base64.getDecoder().decode(blob.cipherTextBase64)))
        }
    }

    private class MemPrefs : SharedPreferences {
        private val data = mutableMapOf<String, Any?>()
        override fun getAll(): MutableMap<String, *> = HashMap(data)
        override fun getString(key: String?, defValue: String?): String? = (data[key] as? String) ?: defValue
        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? = defValues
        override fun getInt(key: String?, defValue: Int): Int = (data[key] as? Int) ?: defValue
        override fun getLong(key: String?, defValue: Long): Long = (data[key] as? Long) ?: defValue
        override fun getFloat(key: String?, defValue: Float): Float = (data[key] as? Float) ?: defValue
        override fun getBoolean(key: String?, defValue: Boolean): Boolean = (data[key] as? Boolean) ?: defValue
        override fun contains(key: String?): Boolean = data.containsKey(key)
        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            private var clearAll = false
            private val removes = mutableListOf<String>()
            private val puts = mutableMapOf<String, Any?>()
            override fun putString(key: String, value: String?) = apply { puts[key] = value }
            override fun putStringSet(key: String, values: MutableSet<String>?) = apply { puts[key] = values }
            override fun putInt(key: String, value: Int) = apply { puts[key] = value }
            override fun putLong(key: String, value: Long) = apply { puts[key] = value }
            override fun putFloat(key: String, value: Float) = apply { puts[key] = value }
            override fun putBoolean(key: String, value: Boolean) = apply { puts[key] = value }
            override fun remove(key: String) = apply { removes.add(key) }
            override fun clear() = apply { clearAll = true }
            override fun commit(): Boolean { apply(); return true }
            override fun apply() {
                if (clearAll) data.clear()
                removes.forEach { data.remove(it) }
                puts.forEach { (k, v) -> if (v == null) data.remove(k) else data[k] = v }
            }
        }
        override fun registerOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
    }

    private class FakeJournalDao : IncidentJournalDao {
        val rows = MutableStateFlow<List<IncidentJournalEntity>>(emptyList())
        private var nextId = 1L

        override fun getAllIncidentsFlow(): Flow<List<IncidentJournalEntity>> = rows
        override fun getIncidentsForUserFlow(userId: Int): Flow<List<IncidentJournalEntity>> =
            rows.map { list -> list.filter { it.userId == userId } }
        override suspend fun insert(incident: IncidentJournalEntity): Long {
            val id = if (incident.id == 0L) nextId++ else incident.id
            rows.value = rows.value + incident.copy(id = id)
            return id
        }
        override suspend fun delete(incident: IncidentJournalEntity) {
            rows.value = rows.value.filterNot { it.id == incident.id }
        }
        override suspend fun clearAll() {
            rows.value = emptyList()
        }
        override suspend fun clearForUser(userId: Int) {
            rows.value = rows.value.filterNot { it.userId == userId }
        }
    }

    private class ClearTracker {
        val cleared = mutableSetOf<String>()
        fun proxyDao(name: String, clazz: Class<*>): Any =
            Proxy.newProxyInstance(clazz.classLoader, arrayOf(clazz)) { _, method, _ ->
                if (method.name == "clearAll") {
                    cleared.add(name)
                    return@newProxyInstance Unit
                }
                when (method.returnType) {
                    Flow::class.java -> MutableStateFlow<Any?>(null)
                    List::class.java -> emptyList<Any>()
                    java.lang.Long.TYPE -> 0L
                    java.lang.Integer.TYPE -> 0
                    else -> null
                }
            }
    }

    private fun fakeDatabase(journalDao: IncidentJournalDao, tracker: ClearTracker = ClearTracker()): JournexDatabase {
        return object : JournexDatabase() {
            override fun safetyProfileDao(): SafetyProfileDao = tracker.proxyDao("safety_profile", SafetyProfileDao::class.java) as SafetyProfileDao
            override fun contactDao(): ContactDao = tracker.proxyDao("trusted_contacts", ContactDao::class.java) as ContactDao
            override fun journeyRecordDao(): JourneyRecordDao = tracker.proxyDao("journey_records", JourneyRecordDao::class.java) as JourneyRecordDao
            override fun activeJourneyDao(): ActiveJourneyDao = tracker.proxyDao("active_journeys", ActiveJourneyDao::class.java) as ActiveJourneyDao
            override fun checkInRecordDao(): CheckInRecordDao = tracker.proxyDao("checkin_records", CheckInRecordDao::class.java) as CheckInRecordDao
            override fun incidentJournalDao(): IncidentJournalDao = journalDao
            override fun journeyLocationDao(): JourneyLocationDao = tracker.proxyDao("journey_locations", JourneyLocationDao::class.java) as JourneyLocationDao
            override fun safetyEventDao(): SafetyEventDao = tracker.proxyDao("safety_events", SafetyEventDao::class.java) as SafetyEventDao
            override fun riskAnalysisDao(): RiskAnalysisDao = tracker.proxyDao("risk_analyses", RiskAnalysisDao::class.java) as RiskAnalysisDao
            override fun emergencyEventDao(): EmergencyEventDao = tracker.proxyDao("emergency_events", EmergencyEventDao::class.java) as EmergencyEventDao
            override fun emergencyAlertDispatchDao(): EmergencyAlertDispatchDao = tracker.proxyDao("emergency_alert_dispatches", EmergencyAlertDispatchDao::class.java) as EmergencyAlertDispatchDao
            override fun createInvalidationTracker() =
                androidx.room.InvalidationTracker(this, emptyMap(), emptyMap(), "incident_journal")
            override fun createOpenHelper(config: androidx.room.DatabaseConfiguration) = throw UnsupportedOperationException()
            override fun clearAllTables() = Unit
        }
    }

    private fun fakeAuthApi(user: UserDto, tokens: TokensDto) = object : JournexAuthApi {
        override suspend fun register(request: RegisterRequest): Response<ApiResponse<AuthData>> =
            Response.success(ApiResponse(true, "ok", AuthData(user, tokens), 201))
        override suspend fun login(request: LoginRequest): Response<ApiResponse<AuthData>> =
            Response.success(ApiResponse(true, "ok", AuthData(user, tokens), 200))
        override suspend fun getCurrentUser(bearerToken: String): Response<ApiResponse<UserDto>> =
            Response.success(ApiResponse(true, "ok", user, 200))
        override suspend fun refreshToken(bearerToken: String): Response<ApiResponse<RefreshTokenData>> =
            Response.success(ApiResponse(true, "ok", RefreshTokenData("new", "Bearer"), 200))
        override suspend fun logout(bearerToken: String): Response<ApiResponse<Unit>> =
            Response.success(ApiResponse(true, "ok", Unit, 200))
        override suspend fun verifySimForPasswordReset(request: RequestOtpRequest): Response<ApiResponse<VerifyOtpData>> =
            throw UnsupportedOperationException()
        override suspend fun requestPasswordResetOtp(request: RequestOtpRequest): Response<ApiResponse<RequestOtpData>> =
            throw UnsupportedOperationException()
        override suspend fun verifyPasswordResetOtp(request: VerifyOtpRequest): Response<ApiResponse<VerifyOtpData>> =
            throw UnsupportedOperationException()
        override suspend fun resetPassword(request: ResetPasswordRequest): Response<ApiResponse<ResetPasswordData>> =
            throw UnsupportedOperationException()
    }

    @Test
    fun testMultiUserJournalIsolationAndNoLegacyZeroExposure() = runTest {
        val journalDao = FakeJournalDao()
        val sessionManager = SessionManager(MemPrefs(), TestCipher())
        val repo = JournexRepository(fakeDatabase(journalDao), sessionManager)

        // Pre-populate legacy unowned row (userId = 0)
        journalDao.insert(
            IncidentJournalEntity(
                userId = 0,
                title = "Legacy Unowned",
                category = "Note",
                encryptedNotes = "abc",
                ivBase64 = "def"
            )
        )

        // Unauthenticated: empty list
        assertTrue(repo.decryptedIncidentLogsFlow.first().isEmpty())

        // User 1 writes entry
        val user1 = UserDto(101, "Alice", "alice@journex.org", "+919000000001", "USER", true)
        assertTrue(sessionManager.saveSession(user1, TokensDto("a1", "r1", "Bearer")))
        repo.addEncryptedIncident("Alice Note", "Safety", "Alice private incident")

        val aliceLogs = repo.decryptedIncidentLogsFlow.first()
        assertEquals(1, aliceLogs.size)
        assertEquals("Alice Note", aliceLogs.first().title)
        assertEquals("Alice private incident", aliceLogs.first().decryptedNotes)

        // Switch to User 2 -> cannot see Alice's entry OR legacy userId=0 entry
        val user2 = UserDto(202, "Bina", "bina@journex.org", "+919000000002", "USER", true)
        assertTrue(sessionManager.saveSession(user2, TokensDto("a2", "r2", "Bearer")))
        assertTrue(repo.decryptedIncidentLogsFlow.first().isEmpty())

        repo.addEncryptedIncident("Bina Note", "Transit", "Bina private incident")
        val binaLogs = repo.decryptedIncidentLogsFlow.first()
        assertEquals(1, binaLogs.size)
        assertEquals("Bina Note", binaLogs.first().title)

        // Clearing Bina's journal must NOT touch Alice's or legacy row
        repo.clearIncidentLogs()
        assertTrue(repo.decryptedIncidentLogsFlow.first().isEmpty())
        assertEquals(2, journalDao.rows.value.size)
        assertTrue(journalDao.rows.value.any { it.userId == 101 })
        assertTrue(journalDao.rows.value.any { it.userId == 0 })
    }

    @Test(expected = IllegalStateException::class)
    fun testUnauthenticatedJournalWriteIsRejected() = runTest {
        val journalDao = FakeJournalDao()
        val sessionManager = SessionManager(MemPrefs(), TestCipher())
        val repo = JournexRepository(fakeDatabase(journalDao), sessionManager)
        repo.addEncryptedIncident("Should Fail", "Other", "No user logged in")
    }

    @Test
    fun testLogoutAndAccountSwitchClearAllUserScopedCaches() = runTest {
        val journalDao = FakeJournalDao()
        val trackerLogout = ClearTracker()
        val sessionManager = SessionManager(MemPrefs(), TestCipher())
        val userA = UserDto(1, "User A", "a@journex.org", "+919111111111", "USER", true)
        val userB = UserDto(2, "User B", "b@journex.org", "+919222222222", "USER", true)

        val authRepoLogout = AuthRepository(
            sessionManager = sessionManager,
            authApi = fakeAuthApi(userA, TokensDto("tokA", "refA", "Bearer")),
            database = fakeDatabase(journalDao, trackerLogout)
        )
        sessionManager.saveSession(userA, TokensDto("tokA", "refA", "Bearer"))
        authRepoLogout.logout()

        val expectedCleared = setOf(
            "safety_profile",
            "trusted_contacts",
            "journey_records",
            "active_journeys",
            "checkin_records",
            "journey_locations",
            "safety_events",
            "risk_analyses",
            "emergency_alert_dispatches",
            "emergency_events"
        )
        assertEquals(expectedCleared, trackerLogout.cleared)
        assertFalse(sessionManager.isLoggedIn())

        // Account switch (User A -> User B login directly) also clears every cached table
        val trackerSwitch = ClearTracker()
        sessionManager.saveSession(userA, TokensDto("tokA", "refA", "Bearer"))
        val authRepoSwitch = AuthRepository(
            sessionManager = sessionManager,
            authApi = fakeAuthApi(userB, TokensDto("tokB", "refB", "Bearer")),
            database = fakeDatabase(journalDao, trackerSwitch)
        )
        authRepoSwitch.login("b@journex.org", "pass", "USER")
        assertEquals(expectedCleared, trackerSwitch.cleared)
        assertEquals(2, sessionManager.getUserId())
    }
}
