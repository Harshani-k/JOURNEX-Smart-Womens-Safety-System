package com.journex.safety

import com.journex.safety.data.remote.model.RequestOtpData
import com.journex.safety.data.remote.model.RequestOtpRequest
import com.journex.safety.data.remote.model.ResetPasswordData
import com.journex.safety.data.remote.model.ResetPasswordRequest
import com.journex.safety.data.remote.model.VerifyOtpData
import com.journex.safety.data.remote.model.VerifyOtpRequest
import com.journex.safety.navigation.NavRoutes
import com.journex.safety.ui.screens.auth.AuthUiState
import com.journex.safety.ui.screens.auth.PasswordResetUiState
import com.journex.safety.ui.screens.auth.PasswordResetValidator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PasswordResetTest {

    @Test
    fun testMobileNumberValidationAndNormalization() {
        assertEquals("+919876543210", PasswordResetValidator.normalizeIndianMobile("9876543210"))
        assertEquals("+919876543210", PasswordResetValidator.normalizeIndianMobile("+91 98765-43210"))
        assertEquals("+919876543210", PasswordResetValidator.normalizeIndianMobile("919876543210"))

        assertNull(PasswordResetValidator.normalizeIndianMobile(""))
        assertNull(PasswordResetValidator.normalizeIndianMobile("98765"))
        assertNull(PasswordResetValidator.normalizeIndianMobile("987654321099"))
        assertNull(PasswordResetValidator.normalizeIndianMobile("98765abcd0"))
    }

    @Test
    fun testOtpValidationRules() {
        assertTrue(PasswordResetValidator.isValidOtp("482910"))
        assertTrue(PasswordResetValidator.isValidOtp(" 001234 "))

        assertFalse(PasswordResetValidator.isValidOtp(""))
        assertFalse(PasswordResetValidator.isValidOtp("12345"))
        assertFalse(PasswordResetValidator.isValidOtp("1234567"))
        assertFalse(PasswordResetValidator.isValidOtp("12ab56"))
    }

    @Test
    fun testResetPasswordStrengthAndMatchingValidation() {
        assertNotNull(PasswordResetValidator.validateNewPassword("", ""))
        assertNotNull(PasswordResetValidator.validateNewPassword("Short@1", "Short@1"))
        assertNotNull(PasswordResetValidator.validateNewPassword("alllowercase1@", "alllowercase1@"))
        assertNotNull(PasswordResetValidator.validateNewPassword("ALLUPPERCASE1@", "ALLUPPERCASE1@"))
        assertNotNull(PasswordResetValidator.validateNewPassword("NoNumbersHere@", "NoNumbersHere@"))
        assertNotNull(PasswordResetValidator.validateNewPassword("NoSpecialChar123", "NoSpecialChar123"))
        assertNotNull(PasswordResetValidator.validateNewPassword("StrongPass@123", "Mismatch@123"))

        assertNull(PasswordResetValidator.validateNewPassword("StrongPass@123", "StrongPass@123"))
    }

    @Test
    fun testForgotPasswordNavigationRoutesExist() {
        assertEquals("forgot_password", NavRoutes.ForgotPassword.route)
        assertEquals("verify_otp", NavRoutes.VerifyOtp.route)
        assertEquals("reset_password", NavRoutes.ResetPassword.route)
    }

    @Test
    fun testObsoleteForgotPasswordDialogStateRemoved() {
        val fieldNames = AuthUiState::class.java.declaredFields.map { it.name }
        assertFalse(
            "Informational forgot password dialog flag must be removed",
            fieldNames.contains("showForgotPasswordDialog")
        )
    }

    @Test
    fun testPasswordResetFlowStateTransitionsAndGating() {
        val initial = PasswordResetUiState(role = "USER")
        assertFalse(initial.otpSent)
        assertFalse(initial.otpVerified)
        assertNull(initial.resetToken)

        val otpSentState = initial.copy(
            phoneNumber = "+919876543210",
            otpSent = true,
            resendCooldownSeconds = 60,
            otpExpiresInSeconds = 300
        )
        assertTrue(otpSentState.otpSent)
        assertFalse(otpSentState.otpVerified)
        assertEquals(60, otpSentState.resendCooldownSeconds)

        val verifiedState = otpSentState.copy(
            otpVerified = true,
            resetToken = "verified-single-use-reset-token"
        )
        assertTrue(verifiedState.otpVerified && !verifiedState.resetToken.isNullOrBlank())

        val parentResetState = PasswordResetUiState(role = "PARENT", phoneNumber = "+919876543211")
        assertEquals("PARENT", parentResetState.role)
    }

    @Test
    fun testPasswordResetModelsSerializationStructure() {
        val reqOtp = RequestOtpRequest(phoneNumber = "+919876543210", role = "USER")
        val reqOtpResp = RequestOtpData(
            phoneNumber = "+919876543210",
            expiresInSeconds = 300,
            resendCooldownSeconds = 60,
            providerMessageId = "msg91_req_1"
        )
        val verifyReq = VerifyOtpRequest(phoneNumber = "+919876543210", otp = "654321", role = "USER")
        val verifyResp = VerifyOtpData(
            verified = true,
            phoneNumber = "+919876543210",
            resetToken = "tok_1234567890abcdef",
            expiresInSeconds = 600
        )
        val resetReq = ResetPasswordRequest(
            phoneNumber = "+919876543210",
            resetToken = verifyResp.resetToken,
            newPassword = "StrongPass@123",
            confirmPassword = "StrongPass@123",
            role = "USER"
        )
        val resetResp = ResetPasswordData(passwordUpdated = true, phoneNumber = "+919876543210")

        assertEquals(reqOtp.phoneNumber, reqOtpResp.phoneNumber)
        assertEquals(verifyReq.otp, "654321")
        assertEquals(resetReq.resetToken, verifyResp.resetToken)
        assertTrue(resetResp.passwordUpdated)
    }
}
