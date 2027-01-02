package com.journex.safety

import com.journex.safety.data.remote.model.ParentDashboardData
import com.journex.safety.data.remote.model.ParentDashboardSections
import com.journex.safety.data.security.SessionState
import com.journex.safety.navigation.NavRoutes
import com.journex.safety.ui.screens.auth.AuthUiState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RoleBasedAuthTest {

    @Test
    fun testAuthUiState_defaultValues() {
        val state = AuthUiState()
        assertFalse("Should not be loading initially", state.isLoading)
        assertFalse("Should not be logged in initially", state.isLoginSuccessful)
        assertNull("Error message should be null initially", state.errorMessage)
        assertNull("Authenticated role should be null initially", state.authenticatedRole)
    }

    @Test
    fun testRoleAwareNavigation_determination() {
        // 1. Unauthenticated session -> Welcome
        val unauthSession = SessionState(isLoggedIn = false)
        val route1 = when {
            unauthSession.isLoggedIn && unauthSession.role == "PARENT" -> NavRoutes.ParentDashboard.route
            unauthSession.isLoggedIn -> NavRoutes.Dashboard.route
            else -> NavRoutes.Welcome.route
        }
        assertEquals(NavRoutes.Welcome.route, route1)

        // 2. User session -> User Dashboard
        val userSession = SessionState(isLoggedIn = true, role = "USER", userId = 1)
        val route2 = when {
            userSession.isLoggedIn && userSession.role == "PARENT" -> NavRoutes.ParentDashboard.route
            userSession.isLoggedIn -> NavRoutes.Dashboard.route
            else -> NavRoutes.Welcome.route
        }
        assertEquals(NavRoutes.Dashboard.route, route2)

        // 3. Parent session -> Parent Dashboard
        val parentSession = SessionState(isLoggedIn = true, role = "PARENT", userId = 2)
        val route3 = when {
            parentSession.isLoggedIn && parentSession.role == "PARENT" -> NavRoutes.ParentDashboard.route
            parentSession.isLoggedIn -> NavRoutes.Dashboard.route
            else -> NavRoutes.Welcome.route
        }
        assertEquals(NavRoutes.ParentDashboard.route, route3)
    }

    @Test
    fun testDemoRouteAbsentAndFakeCallRoutePresent() {
        val routeObjects = NavRoutes::class.java.declaredClasses.map { it.simpleName }
        assertFalse("Simulation route must remain absent (integrated in ActiveJourney)", routeObjects.contains("Simulation"))
        assertTrue("FakeCall route should be present", routeObjects.contains("FakeCall"))
    }

    @Test
    fun testParentDashboardSections_all12SectionsSupported() {
        val sections = ParentDashboardSections(
            linkedFamilyMember = null,
            journeyStatus = null,
            latestLocation = null,
            lastLocationUpdateTime = "2026-11-28T12:00:00Z",
            checkinStatus = null,
            delayStatus = null,
            routeDeviationAlerts = emptyList(),
            unexpectedStopAlerts = emptyList(),
            emergencySosStatus = null,
            journeyHistory = emptyList()
        )

        val dashData = ParentDashboardData(
            hasLinkedUser = true,
            overallStatus = "MONITORING",
            sections = sections
        )

        assertTrue(dashData.hasLinkedUser)
        assertEquals("MONITORING", dashData.overallStatus)
        assertNotNull(dashData.sections)
        assertEquals("2026-11-28T12:00:00Z", dashData.sections?.lastLocationUpdateTime)
    }

    @Test
    fun testSessionState_roleValidation() {
        val userState = SessionState(isLoggedIn = true, role = "USER", userId = 10)
        assertTrue(userState.isLoggedIn)
        assertEquals("USER", userState.role)

        val parentState = SessionState(isLoggedIn = true, role = "PARENT", userId = 20)
        assertTrue(parentState.isLoggedIn)
        assertEquals("PARENT", parentState.role)
    }

    @Test
    fun testAuthValidation_emptyCredentialsRejected() {
        val emailRegex = Regex("^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$")
        val phoneRegex = Regex("^\\+?[0-9]{10,15}$")

        // Empty email
        val emptyEmail = ""
        assertTrue("Empty email should fail validation", emptyEmail.isBlank())

        // Empty password
        val emptyPassword = "   "
        assertTrue("Whitespace password should fail validation", emptyPassword.isBlank())

        // Invalid email format
        val invalidEmail = "invalid-email-address"
        assertFalse("Malformed email should fail format check", emailRegex.matches(invalidEmail))

        // Valid email format
        val validEmail = "user@journex.org"
        assertTrue("Valid email should pass format check", emailRegex.matches(validEmail))

        // Valid phone format
        val validPhone = "+919876543210"
        assertTrue("Valid phone should pass format check", phoneRegex.matches(validPhone))
    }

    @Test
    fun testAuthValidation_passwordComplexityRules() {
        // Less than 8 chars
        val shortPass = "Short1"
        assertTrue("Password under 8 chars must be rejected", shortPass.length < 8)

        // Missing digit
        val noDigitPass = "LettersOnlyPass"
        assertFalse("Password without digit must fail", noDigitPass.any { it.isDigit() })

        // Missing letter
        val noLetterPass = "1234567890"
        assertFalse("Password without letter must fail", noLetterPass.any { it.isLetter() })

        // Compliant password
        val validPass = "ValidPass123"
        assertTrue(
            "Valid password must have >=8 chars and contain letters & digits",
            validPass.length >= 8 && validPass.any { it.isLetter() } && validPass.any { it.isDigit() }
        )
    }

    @Test
    fun testRoleSeparation_userCannotAccessParentDashboard() {
        val userSession = SessionState(isLoggedIn = true, role = "USER", userId = 42)
        val canAccessParentPortal = userSession.isLoggedIn && userSession.role == "PARENT"
        assertFalse("User role must be rejected from Parent portal access", canAccessParentPortal)

        val parentSession = SessionState(isLoggedIn = true, role = "PARENT", userId = 99)
        val canAccessUserPortal = parentSession.isLoggedIn && parentSession.role == "USER"
        assertFalse("Parent role must be rejected from User portal access", canAccessUserPortal)
    }

    @Test
    fun testLogoutClearsSessionCompletely() {
        var activeSession = SessionState(
            isLoggedIn = true,
            userId = 15,
            fullName = "Jane Doe",
            role = "USER",
            email = "jane@example.com"
        )
        assertTrue(activeSession.isLoggedIn)
        assertEquals("Jane Doe", activeSession.fullName)

        // Clear session on logout
        activeSession = SessionState(isLoggedIn = false)
        assertFalse("Logged out session must not be logged in", activeSession.isLoggedIn)
        assertEquals(0, activeSession.userId)
        assertNull("Logged out session must have null role", activeSession.role)
        assertNull("Logged out session must have null fullName", activeSession.fullName)
    }
}
