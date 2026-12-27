package com.journex.safety.data.security

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class EncryptedTokenBlob(
    val cipherTextBase64: String,
    val ivBase64: String
)

/**
 * Thrown when token encryption or decryption fails.
 * Messages must NEVER include plaintext token content.
 */
class TokenCryptoException(message: String, cause: Throwable? = null) : Exception(message, cause)

interface TokenCipher {
    @Throws(TokenCryptoException::class)
    fun encrypt(plainText: String): EncryptedTokenBlob

    @Throws(TokenCryptoException::class)
    fun decrypt(blob: EncryptedTokenBlob): String
}

/**
 * Hardware/OS-backed AES-256-GCM cipher using Android Keystore for JWT tokens.
 * Uses a dedicated key alias separate from journal encryption.
 *
 * Fail-closed guarantee: Never falls back to plaintext or a hardcoded/in-memory key.
 */
class AndroidKeystoreTokenCipher(
    private val keyAlias: String = DEFAULT_KEY_ALIAS
) : TokenCipher {

    private fun getOrCreateKey(): SecretKey {
        try {
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            val existing = keyStore.getKey(keyAlias, null)
            if (existing is SecretKey) {
                return existing
            }
            val keyGen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
            val keySpec = KeyGenParameterSpec.Builder(
                keyAlias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .setKeySize(KEY_SIZE_BITS)
                .build()
            keyGen.init(keySpec)
            return keyGen.generateKey()
        } catch (e: Exception) {
            throw TokenCryptoException("Unable to access Android Keystore token key.", e)
        }
    }

    override fun encrypt(plainText: String): EncryptedTokenBlob {
        if (plainText.isBlank()) {
            throw TokenCryptoException("Cannot encrypt empty token.")
        }
        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
            val iv = cipher.iv
            val cipherBytes = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
            EncryptedTokenBlob(
                cipherTextBase64 = Base64.getEncoder().encodeToString(cipherBytes),
                ivBase64 = Base64.getEncoder().encodeToString(iv)
            )
        } catch (e: TokenCryptoException) {
            throw e
        } catch (e: Exception) {
            throw TokenCryptoException("Token encryption failed.", e)
        }
    }

    override fun decrypt(blob: EncryptedTokenBlob): String {
        if (blob.cipherTextBase64.isBlank() || blob.ivBase64.isBlank()) {
            throw TokenCryptoException("Encrypted token data is incomplete.")
        }
        return try {
            val iv = Base64.getDecoder().decode(blob.ivBase64)
            val cipherBytes = Base64.getDecoder().decode(blob.cipherTextBase64)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            val spec = GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), spec)
            val plainBytes = cipher.doFinal(cipherBytes)
            val decoded = String(plainBytes, Charsets.UTF_8)
            if (decoded.isBlank()) {
                throw TokenCryptoException("Decrypted token is blank.")
            }
            decoded
        } catch (e: TokenCryptoException) {
            throw e
        } catch (e: Exception) {
            throw TokenCryptoException("Token decryption failed.", e)
        }
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val DEFAULT_KEY_ALIAS = "JournexSessionTokenKey"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val KEY_SIZE_BITS = 256
        private const val GCM_TAG_LENGTH_BITS = 128
    }
}
