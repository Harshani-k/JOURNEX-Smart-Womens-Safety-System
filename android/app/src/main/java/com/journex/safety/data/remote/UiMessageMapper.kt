package com.journex.safety.data.remote

import android.util.Log
import org.json.JSONObject
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/**
 * Centralized Human-Readable Error & Success Message Mapper for JOURNEX.
 *
 * Guarantees that users never see raw HTTP status codes (400, 401, 403, 404, 409, 422, 429, 500),
 * Retrofit stack traces, raw JSON bodies, or internal server errors.
 * Technical exceptions are routed exclusively to internal Android logs.
 */
object UiMessageMapper {

    private const val TAG = "UiMessageMapper"

    // Standard User-Facing Message Constants
    const val MSG_LOGIN_SUCCESS = "Login successful! Welcome to JOURNEX."
    const val MSG_REGISTER_SUCCESS = "Your account has been created successfully! Please log in."
    const val MSG_SESSION_EXPIRED = "Your session has expired. Please log in again."
    const val MSG_NO_INTERNET = "No internet connection. Please check your network."
    const val MSG_SERVER_UNAVAILABLE = "Unable to connect right now. Please try again later."
    const val MSG_TIMEOUT = "The request took too long. Please try again."
    const val MSG_GENERIC_ERROR = "Something went wrong. Please try again."
    const val MSG_INVALID_CREDENTIALS = "Invalid email or password. Please check your details."
    const val MSG_ROLE_MISMATCH = "This account cannot be used for this login option."
    const val MSG_DISABLED_ACCOUNT = "Your account is currently disabled. Please contact support."
    const val MSG_RATE_LIMITED = "Too many login attempts. Please try again later."

    /**
     * Map network and I/O exceptions into safe, user-friendly messages.
     */
    fun mapThrowableToUserMessage(t: Throwable): String {
        Log.e(TAG, "Network exception intercepted: ${t.javaClass.simpleName} - ${t.message}")
        return when (t) {
            is SocketTimeoutException -> MSG_TIMEOUT
            is UnknownHostException -> MSG_NO_INTERNET
            is ConnectException -> MSG_SERVER_UNAVAILABLE
            is IOException -> MSG_SERVER_UNAVAILABLE
            else -> MSG_GENERIC_ERROR
        }
    }

    /**
     * Parse and map an HTTP error response body and status code into a human-readable message.
     */
    fun mapHttpError(statusCode: Int, rawBody: String?): String {
        Log.w(TAG, "HTTP Error code $statusCode intercepted.")

        // Extract any safe server-provided message
        val extractedMessage = parseServerMessage(rawBody)

        return when (statusCode) {
            400 -> {
                // Validation error or bad request
                if (!extractedMessage.isNullOrBlank() && !isTechnicalError(extractedMessage)) {
                    extractedMessage
                } else {
                    "Please check your input details and try again."
                }
            }
            401 -> MSG_INVALID_CREDENTIALS
            403 -> {
                if (extractedMessage?.contains("disabled", ignoreCase = true) == true) {
                    MSG_DISABLED_ACCOUNT
                } else if (extractedMessage?.contains("role", ignoreCase = true) == true ||
                    extractedMessage?.contains("account", ignoreCase = true) == true
                ) {
                    MSG_ROLE_MISMATCH
                } else {
                    MSG_ROLE_MISMATCH
                }
            }
            404 -> "Requested information was not found."
            409 -> {
                if (extractedMessage?.contains("email", ignoreCase = true) == true) {
                    "This email address is already registered. Please log in instead."
                } else if (extractedMessage?.contains("phone", ignoreCase = true) == true ||
                    extractedMessage?.contains("mobile", ignoreCase = true) == true
                ) {
                    "This mobile number is already registered."
                } else {
                    "This account is already registered. Please sign in."
                }
            }
            422 -> "Input validation failed. Please review the highlighted fields."
            429 -> MSG_RATE_LIMITED
            in 500..599 -> MSG_SERVER_UNAVAILABLE
            else -> MSG_GENERIC_ERROR
        }
    }

    private fun parseServerMessage(rawBody: String?): String? {
        if (rawBody.isNullOrBlank()) return null
        return try {
            val json = JSONObject(rawBody)
            json.optString("message").takeIf { it.isNotBlank() }
                ?: json.optJSONObject("errors")?.optString("description")
                ?: json.optJSONObject("data")?.optString("message")
        } catch (_: Exception) {
            null
        }
    }

    private fun isTechnicalError(msg: String): Boolean {
        val lower = msg.lowercase()
        return lower.contains("exception") ||
                lower.contains("traceback") ||
                lower.contains("syntaxerror") ||
                lower.contains("sql") ||
                lower.contains("sqlite") ||
                lower.contains("pymysql") ||
                lower.contains("http") ||
                lower.contains("nullpointer") ||
                lower.contains("internal server error")
    }

    /**
     * Maps emergency dispatch lifecycle status to user-friendly UI text.
     * Prevents technical carrier codes from being shown to users.
     */
    fun mapEmergencyDispatchStatus(status: String?, isMock: Boolean = false): String {
        if (isMock || status.equals("MOCK_LOGGED", ignoreCase = true)) {
            return "Mock provider active (no real SMS sent)"
        }
        return when (status?.uppercase()?.trim()) {
            "ALERT_CREATED" -> "Alert recorded"
            "ALERT_QUEUED" -> "SMS queued for provider"
            "DELIVERY_ATTEMPTED", "SENT" -> "Sent to SMS provider"
            "DELIVERY_CONFIRMED", "DELIVERED" -> "SMS delivery confirmed"
            "DELIVERY_FAILED", "FAILED" -> "SMS delivery failed"
            "ACKNOWLEDGED" -> "Alert acknowledged by contact"
            else -> "Processing alert..."
        }
    }
}
