package com.journex.safety

import android.content.SharedPreferences
import com.journex.safety.data.remote.model.TokensDto
import com.journex.safety.data.remote.model.UserDto
import com.journex.safety.data.security.EncryptedTokenBlob
import com.journex.safety.data.security.SessionManager
import com.journex.safety.data.security.TokenCipher
import com.journex.safety.data.security.TokenCryptoException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class SessionManagerEncryptionTest {

    /**
     * Pure-JVM AES-256-GCM TokenCipher mirroring AndroidKeystoreTokenCipher algorithms
     * so unit tests exercise real authenticated encryption without AndroidKeyStore hardware.
     */
    private class JvmAesGcmTokenCipher(
        private val secretKey: SecretKey = KeyGenerator.getInstance("AES").apply {
            init(256, SecureRandom())
        }.generateKey()
    ) : TokenCipher {
        var failEncrypt = false
        var failDecrypt = false

        override fun encrypt(plainText: String): EncryptedTokenBlob {
            if (failEncrypt) throw TokenCryptoException("Simulated key failure during encrypt.")
            if (plainText.isBlank()) throw TokenCryptoException("Empty token.")
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, secretKey)
            val enc = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
            return EncryptedTokenBlob(
                cipherTextBase64 = Base64.getEncoder().encodeToString(enc),
                ivBase64 = Base64.getEncoder().encodeToString(cipher.iv)
            )
        }

        override fun decrypt(blob: EncryptedTokenBlob): String {
            if (failDecrypt) throw TokenCryptoException("Simulated key failure during decrypt.")
            val iv = Base64.getDecoder().decode(blob.ivBase64)
            val data = Base64.getDecoder().decode(blob.cipherTextBase64)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(128, iv))
            return String(cipher.doFinal(data), Charsets.UTF_8)
        }
    }

    /**
     * Minimal in-memory SharedPreferences double for JVM unit tests.
     */
    private class InMemorySharedPreferences : SharedPreferences {
        val map = mutableMapOf<String, Any?>()

        override fun getAll(): MutableMap<String, *> = HashMap(map)
        override fun getString(key: String?, defValue: String?): String? =
            (map[key] as? String) ?: defValue
        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
            (map[key] as? MutableSet<String>) ?: defValues
        override fun getInt(key: String?, defValue: Int): Int = (map[key] as? Int) ?: defValue
        override fun getLong(key: String?, defValue: Long): Long = (map[key] as? Long) ?: defValue
        override fun getFloat(key: String?, defValue: Float): Float = (map[key] as? Float) ?: defValue
        override fun getBoolean(key: String?, defValue: Boolean): Boolean =
            (map[key] as? Boolean) ?: defValue
        override fun contains(key: String?): Boolean = map.containsKey(key)
        override fun edit(): SharedPreferences.Editor = EditorImpl()
        override fun registerOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener?
        ) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener?
        ) = Unit

        private inner class EditorImpl : SharedPreferences.Editor {
            private var clearFlag = false
            private val removals = mutableListOf<String>()
            private val updates = mutableMapOf<String, Any?>()

            override fun putString(key: String, value: String?): SharedPreferences.Editor {
                updates[key] = value
                return this
            }
            override fun putStringSet(key: String, values: MutableSet<String>?): SharedPreferences.Editor {
                updates[key] = values
                return this
            }
            override fun putInt(key: String, value: Int): SharedPreferences.Editor {
                updates[key] = value
                return this
            }
            override fun putLong(key: String, value: Long): SharedPreferences.Editor {
                updates[key] = value
                return this
            }
            override fun putFloat(key: String, value: Float): SharedPreferences.Editor {
                updates[key] = value
                return this
            }
            override fun putBoolean(key: String, value: Boolean): SharedPreferences.Editor {
                updates[key] = value
                return this
            }
            override fun remove(key: String): SharedPreferences.Editor {
                removals.add(key)
                return this
            }
            override fun clear(): SharedPreferences.Editor {
                clearFlag = true
                return this
            }
            override fun commit(): Boolean {
                apply()
                return true
            }
            override fun apply() {
                if (clearFlag) map.clear()
                removals.forEach { map.remove(it) }
                updates.forEach { (k, v) ->
                    if (v == null) map.remove(k) else map[k] = v
                }
            }
        }
    }

    private fun sampleUser() = UserDto(
        id = 42,
        fullName = "Aanya Kumar",
        email = "aanya@journex.org",
        phoneNumber = "+919876543210",
        role = "USER",
        isActive = true
    )

    private fun sampleTokens() = TokensDto(
        accessToken = "eyJhbGciOiJIUzI1NiJ9.access_payload.sig1",
        refreshToken = "eyJhbGciOiJIUzI1NiJ9.refresh_payload.sig2",
        tokenType = "Bearer"
    )

    @Test
    fun testSecureTokenStorageAndRetrievalNoPlaintextInPrefs() {
        val prefs = InMemorySharedPreferences()
        val cipher = JvmAesGcmTokenCipher()
        val manager = SessionManager(prefs, cipher)

        val saved = manager.saveSession(sampleUser(), sampleTokens())
        assertTrue(saved)

        // Plaintext keys must NEVER exist
        assertFalse(prefs.contains(SessionManager.LEGACY_KEY_ACCESS_TOKEN))
        assertFalse(prefs.contains(SessionManager.LEGACY_KEY_REFRESH_TOKEN))

        // Stored values must NOT equal plaintext JWTs
        val rawStoredAccess = prefs.getString(SessionManager.KEY_ENC_ACCESS_TOKEN, null)
        val rawStoredRefresh = prefs.getString(SessionManager.KEY_ENC_REFRESH_TOKEN, null)
        assertNotNull(rawStoredAccess)
        assertNotNull(rawStoredRefresh)
        assertNotEquals(sampleTokens().accessToken, rawStoredAccess)
        assertNotEquals(sampleTokens().refreshToken, rawStoredRefresh)
        assertFalse(rawStoredAccess!!.contains("access_payload"))
        assertFalse(rawStoredRefresh!!.contains("refresh_payload"))

        // Decrypted retrieval returns exact tokens
        assertEquals(sampleTokens().accessToken, manager.getAccessToken())
        assertEquals(sampleTokens().refreshToken, manager.getRefreshToken())
        assertEquals("Bearer ${sampleTokens().accessToken}", manager.getBearerToken())
        assertTrue(manager.isLoggedIn())
        assertTrue(manager.sessionState.value.isLoggedIn)
    }

    @Test
    fun testTokenRefreshEncryptsNewAccessToken() {
        val prefs = InMemorySharedPreferences()
        val cipher = JvmAesGcmTokenCipher()
        val manager = SessionManager(prefs, cipher)
        assertTrue(manager.saveSession(sampleUser(), sampleTokens()))

        val newToken = "eyJhbGciOiJIUzI1NiJ9.refreshed_access_token.sig3"
        assertTrue(manager.updateAccessToken(newToken))

        assertFalse(prefs.contains(SessionManager.LEGACY_KEY_ACCESS_TOKEN))
        val rawStored = prefs.getString(SessionManager.KEY_ENC_ACCESS_TOKEN, null)!!
        assertFalse(rawStored.contains("refreshed_access_token"))
        assertEquals(newToken, manager.getAccessToken())
        assertEquals(sampleTokens().refreshToken, manager.getRefreshToken())
    }

    @Test
    fun testLogoutClearsAllEncryptedTokensAndSession() {
        val prefs = InMemorySharedPreferences()
        val cipher = JvmAesGcmTokenCipher()
        val manager = SessionManager(prefs, cipher)
        assertTrue(manager.saveSession(sampleUser(), sampleTokens()))

        manager.clearSession()

        assertFalse(manager.isLoggedIn())
        assertFalse(manager.sessionState.value.isLoggedIn)
        assertNull(manager.getAccessToken())
        assertNull(manager.getRefreshToken())
        assertTrue(prefs.all.isEmpty())
    }

    @Test
    fun testAppRestartRestoresEncryptedSession() {
        val prefs = InMemorySharedPreferences()
        val cipher = JvmAesGcmTokenCipher()

        val firstInstance = SessionManager(prefs, cipher)
        assertTrue(firstInstance.saveSession(sampleUser(), sampleTokens()))

        // Simulate app restart with new SessionManager over same backing prefs + keystore
        val restartedInstance = SessionManager(prefs, cipher)
        assertTrue(restartedInstance.isLoggedIn())
        assertTrue(restartedInstance.sessionState.value.isLoggedIn)
        assertEquals("Aanya Kumar", restartedInstance.sessionState.value.fullName)
        assertEquals(sampleTokens().accessToken, restartedInstance.getAccessToken())
        assertEquals(sampleTokens().refreshToken, restartedInstance.getRefreshToken())
    }

    @Test
    fun testCorruptedEncryptedDataInvalidatesSessionSafely() {
        val prefs = InMemorySharedPreferences()
        val cipher = JvmAesGcmTokenCipher()
        val manager = SessionManager(prefs, cipher)
        assertTrue(manager.saveSession(sampleUser(), sampleTokens()))

        // Corrupt ciphertext in SharedPreferences
        prefs.edit()
            .putString(SessionManager.KEY_ENC_ACCESS_TOKEN, "NOT_VALID_BASE64_CIPHERTEXT!!!")
            .apply()

        val restarted = SessionManager(prefs, cipher)
        assertFalse(restarted.isLoggedIn())
        assertFalse(restarted.sessionState.value.isLoggedIn)
        assertNull(restarted.getAccessToken())
        assertTrue(prefs.all.isEmpty())
    }

    @Test
    fun testEncryptionKeyFailureDoesNotWritePlaintextAndClearsSession() {
        val prefs = InMemorySharedPreferences()
        val cipher = JvmAesGcmTokenCipher().apply { failEncrypt = true }
        val manager = SessionManager(prefs, cipher)

        val saved = manager.saveSession(sampleUser(), sampleTokens())
        assertFalse(saved)
        assertFalse(manager.isLoggedIn())
        assertTrue(prefs.all.isEmpty())

        // Now test refresh failure when key breaks after login
        cipher.failEncrypt = false
        assertTrue(manager.saveSession(sampleUser(), sampleTokens()))
        cipher.failEncrypt = true

        assertFalse(manager.updateAccessToken("eyJ.new_token.sig"))
        assertFalse(manager.isLoggedIn())
        assertTrue(prefs.all.isEmpty())
    }

    @Test
    fun testDecryptionKeyFailureClearsSessionSafely() {
        val prefs = InMemorySharedPreferences()
        val cipher = JvmAesGcmTokenCipher()
        val manager = SessionManager(prefs, cipher)
        assertTrue(manager.saveSession(sampleUser(), sampleTokens()))

        cipher.failDecrypt = true
        assertNull(manager.getAccessToken())
        assertFalse(manager.isLoggedIn())
        assertTrue(prefs.all.isEmpty())
    }

    @Test
    fun testLegacyPlaintextMigrationEncryptsAndRemovesPlaintextKeys() {
        val prefs = InMemorySharedPreferences()
        prefs.edit()
            .putBoolean(SessionManager.KEY_IS_LOGGED_IN, true)
            .putString(SessionManager.LEGACY_KEY_ACCESS_TOKEN, "legacy.access.jwt")
            .putString(SessionManager.LEGACY_KEY_REFRESH_TOKEN, "legacy.refresh.jwt")
            .putString("key_role", "USER")
            .putInt("key_user_id", 7)
            .apply()

        val cipher = JvmAesGcmTokenCipher()
        val migrated = SessionManager(prefs, cipher)

        assertTrue(migrated.isLoggedIn())
        assertFalse(prefs.contains(SessionManager.LEGACY_KEY_ACCESS_TOKEN))
        assertFalse(prefs.contains(SessionManager.LEGACY_KEY_REFRESH_TOKEN))
        assertEquals("legacy.access.jwt", migrated.getAccessToken())
        assertEquals("legacy.refresh.jwt", migrated.getRefreshToken())
    }

    @Test
    fun testLegacyPlaintextMigrationFailureInvalidatesOldSession() {
        val prefs = InMemorySharedPreferences()
        prefs.edit()
            .putBoolean(SessionManager.KEY_IS_LOGGED_IN, true)
            .putString(SessionManager.LEGACY_KEY_ACCESS_TOKEN, "legacy.access.jwt")
            .putString(SessionManager.LEGACY_KEY_REFRESH_TOKEN, "legacy.refresh.jwt")
            .apply()

        val failingCipher = JvmAesGcmTokenCipher().apply { failEncrypt = true }
        val manager = SessionManager(prefs, failingCipher)

        assertFalse(manager.isLoggedIn())
        assertFalse(prefs.contains(SessionManager.LEGACY_KEY_ACCESS_TOKEN))
        assertFalse(prefs.contains(SessionManager.LEGACY_KEY_REFRESH_TOKEN))
        assertTrue(prefs.all.isEmpty())
    }
}
