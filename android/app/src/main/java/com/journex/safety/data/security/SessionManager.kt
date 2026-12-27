package com.journex.safety.data.security

import android.content.Context
import android.content.SharedPreferences
import com.journex.safety.data.remote.model.TokensDto
import com.journex.safety.data.remote.model.UserDto
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class SessionState(
    val isLoggedIn: Boolean = false,
    val role: String? = null,
    val userId: Int = 0,
    val fullName: String? = null,
    val email: String? = null,
    val phoneNumber: String? = null
)

/**
 * Manages authenticated user session with Android Keystore-backed AES-256-GCM encryption
 * for JWT access and refresh tokens.
 *
 * Security guarantees:
 * - Access and refresh tokens are NEVER persisted in plaintext SharedPreferences.
 * - Legacy plaintext tokens (from older installs) are migrated to encrypted storage and removed
 *   immediately, or the entire session is invalidated if migration fails.
 * - Corrupted ciphertext or Keystore failures safely clear the session and require re-login.
 * - Tokens are never logged or embedded in exception messages.
 */
class SessionManager(
    private val prefs: SharedPreferences,
    private val tokenCipher: TokenCipher
) {

    constructor(context: Context) : this(
        prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE),
        tokenCipher = AndroidKeystoreTokenCipher()
    )

    private val _sessionState = MutableStateFlow(SessionState())

    init {
        migrateLegacyPlaintextTokensIfNeeded()
        _sessionState.value = readAndValidateCurrentSession()
    }

    val sessionState: StateFlow<SessionState>
        get() = _sessionState.asStateFlow()

    /**
     * Encrypts and stores access/refresh tokens alongside non-secret session metadata.
     * Returns false and clears the session if encryption fails; never writes plaintext tokens.
     */
    fun saveSession(user: UserDto, tokens: TokensDto): Boolean {
        val rawAccess = tokens.accessToken
        val rawRefresh = tokens.refreshToken
        if (rawAccess.isNullOrBlank() || rawRefresh.isNullOrBlank()) {
            clearSession()
            return false
        }

        val encAccess: EncryptedTokenBlob
        val encRefresh: EncryptedTokenBlob
        try {
            encAccess = tokenCipher.encrypt(rawAccess)
            encRefresh = tokenCipher.encrypt(rawRefresh)
        } catch (_: Exception) {
            clearSession()
            return false
        }

        prefs.edit()
            .remove(LEGACY_KEY_ACCESS_TOKEN)
            .remove(LEGACY_KEY_REFRESH_TOKEN)
            .putBoolean(KEY_IS_LOGGED_IN, true)
            .putString(KEY_ENC_ACCESS_TOKEN, encAccess.cipherTextBase64)
            .putString(KEY_ENC_ACCESS_TOKEN_IV, encAccess.ivBase64)
            .putString(KEY_ENC_REFRESH_TOKEN, encRefresh.cipherTextBase64)
            .putString(KEY_ENC_REFRESH_TOKEN_IV, encRefresh.ivBase64)
            .putString(KEY_ROLE, user.role)
            .putInt(KEY_USER_ID, user.id)
            .putString(KEY_FULL_NAME, user.fullName)
            .putString(KEY_EMAIL, user.email)
            .putString(KEY_PHONE, user.phoneNumber)
            .apply()

        _sessionState.value = SessionState(
            isLoggedIn = true,
            role = user.role,
            userId = user.id,
            fullName = user.fullName,
            email = user.email,
            phoneNumber = user.phoneNumber
        )
        return true
    }

    /**
     * Encrypts and updates the stored access token during token refresh.
     * Returns false and invalidates the session if encryption fails; never writes plaintext.
     */
    fun updateAccessToken(newAccessToken: String): Boolean {
        if (newAccessToken.isBlank()) {
            clearSession()
            return false
        }
        val encAccess = try {
            tokenCipher.encrypt(newAccessToken)
        } catch (_: Exception) {
            clearSession()
            return false
        }

        prefs.edit()
            .remove(LEGACY_KEY_ACCESS_TOKEN)
            .putString(KEY_ENC_ACCESS_TOKEN, encAccess.cipherTextBase64)
            .putString(KEY_ENC_ACCESS_TOKEN_IV, encAccess.ivBase64)
            .apply()
        return true
    }

    fun updateFullName(fullName: String) {
        val clean = fullName.trim()
        prefs.edit().putString(KEY_FULL_NAME, clean).apply()
        _sessionState.value = _sessionState.value.copy(fullName = clean)
    }

    fun clearSession() {
        prefs.edit().clear().apply()
        _sessionState.value = SessionState()
    }

    fun getAccessToken(): String? = readDecryptedToken(KEY_ENC_ACCESS_TOKEN, KEY_ENC_ACCESS_TOKEN_IV)

    fun getBearerToken(): String? {
        val token = getAccessToken() ?: return null
        return if (token.startsWith("Bearer ")) token else "Bearer $token"
    }

    fun getRefreshToken(): String? = readDecryptedToken(KEY_ENC_REFRESH_TOKEN, KEY_ENC_REFRESH_TOKEN_IV)

    fun getRole(): String? = prefs.getString(KEY_ROLE, null)

    fun isLoggedIn(): Boolean = prefs.getBoolean(KEY_IS_LOGGED_IN, false)

    fun getUserId(): Int = prefs.getInt(KEY_USER_ID, 0)

    fun getFullName(): String? = prefs.getString(KEY_FULL_NAME, null)

    fun hasRole(expectedRole: String): Boolean {
        return isLoggedIn() && getRole().equals(expectedRole, ignoreCase = true)
    }

    private fun readDecryptedToken(cipherKey: String, ivKey: String): String? {
        val cipherText = prefs.getString(cipherKey, null)
        val iv = prefs.getString(ivKey, null)
        if (cipherText.isNullOrBlank() || iv.isNullOrBlank()) {
            if (isLoggedIn()) {
                clearSession()
            }
            return null
        }
        return try {
            tokenCipher.decrypt(EncryptedTokenBlob(cipherText, iv))
        } catch (_: Exception) {
            // Corrupted ciphertext or invalidated Keystore key -> fail closed and force re-login
            clearSession()
            null
        }
    }

    private fun migrateLegacyPlaintextTokensIfNeeded() {
        val hasLegacyAccess = prefs.contains(LEGACY_KEY_ACCESS_TOKEN)
        val hasLegacyRefresh = prefs.contains(LEGACY_KEY_REFRESH_TOKEN)
        if (!hasLegacyAccess && !hasLegacyRefresh) return

        val legacyAccess = prefs.getString(LEGACY_KEY_ACCESS_TOKEN, null)
        val legacyRefresh = prefs.getString(LEGACY_KEY_REFRESH_TOKEN, null)

        // Always strip legacy plaintext keys immediately
        val editor = prefs.edit()
            .remove(LEGACY_KEY_ACCESS_TOKEN)
            .remove(LEGACY_KEY_REFRESH_TOKEN)

        if (!prefs.getBoolean(KEY_IS_LOGGED_IN, false) ||
            legacyAccess.isNullOrBlank() ||
            legacyRefresh.isNullOrBlank()
        ) {
            editor.clear().apply()
            return
        }

        try {
            val encAccess = tokenCipher.encrypt(legacyAccess)
            val encRefresh = tokenCipher.encrypt(legacyRefresh)
            editor
                .putString(KEY_ENC_ACCESS_TOKEN, encAccess.cipherTextBase64)
                .putString(KEY_ENC_ACCESS_TOKEN_IV, encAccess.ivBase64)
                .putString(KEY_ENC_REFRESH_TOKEN, encRefresh.cipherTextBase64)
                .putString(KEY_ENC_REFRESH_TOKEN_IV, encRefresh.ivBase64)
                .apply()
        } catch (_: Exception) {
            // Migration could not be completed securely -> invalidate old session
            prefs.edit().clear().apply()
        }
    }

    private fun readAndValidateCurrentSession(): SessionState {
        val loggedIn = prefs.getBoolean(KEY_IS_LOGGED_IN, false)
        if (!loggedIn) {
            return SessionState()
        }

        // Validate encrypted tokens can be decrypted on session restoration
        val access = readDecryptedToken(KEY_ENC_ACCESS_TOKEN, KEY_ENC_ACCESS_TOKEN_IV)
        val refresh = readDecryptedToken(KEY_ENC_REFRESH_TOKEN, KEY_ENC_REFRESH_TOKEN_IV)
        if (access.isNullOrBlank() || refresh.isNullOrBlank()) {
            prefs.edit().clear().apply()
            return SessionState()
        }

        return SessionState(
            isLoggedIn = true,
            role = prefs.getString(KEY_ROLE, null),
            userId = prefs.getInt(KEY_USER_ID, 0),
            fullName = prefs.getString(KEY_FULL_NAME, null),
            email = prefs.getString(KEY_EMAIL, null),
            phoneNumber = prefs.getString(KEY_PHONE, null)
        )
    }

    companion object {
        internal const val PREFS_NAME = "journex_secure_session_prefs"
        internal const val KEY_IS_LOGGED_IN = "key_is_logged_in"

        // Encrypted token storage keys
        internal const val KEY_ENC_ACCESS_TOKEN = "key_enc_access_token"
        internal const val KEY_ENC_ACCESS_TOKEN_IV = "key_enc_access_token_iv"
        internal const val KEY_ENC_REFRESH_TOKEN = "key_enc_refresh_token"
        internal const val KEY_ENC_REFRESH_TOKEN_IV = "key_enc_refresh_token_iv"

        // Legacy plaintext keys (migrated/removed only, NEVER written)
        internal const val LEGACY_KEY_ACCESS_TOKEN = "key_access_token"
        internal const val LEGACY_KEY_REFRESH_TOKEN = "key_refresh_token"

        private const val KEY_ROLE = "key_role"
        private const val KEY_USER_ID = "key_user_id"
        private const val KEY_FULL_NAME = "key_full_name"
        private const val KEY_EMAIL = "key_email"
        private const val KEY_PHONE = "key_phone"
    }
}
