package com.journex.safety.navigation

/**
 * Official Navigation Routes for JOURNEX.
 */
sealed class NavRoutes(val route: String) {
    object Welcome : NavRoutes("welcome")
    object LoginSelection : NavRoutes("login_selection")
    object UserLogin : NavRoutes("user_login")
    object UserRegister : NavRoutes("user_register")
    object ParentLogin : NavRoutes("parent_login")
    object ParentRegister : NavRoutes("parent_register")
    object ForgotPassword : NavRoutes("forgot_password")
    object VerifyOtp : NavRoutes("verify_otp")
    object ResetPassword : NavRoutes("reset_password")
    object ParentDashboard : NavRoutes("parent_dashboard")
    object ParentLink : NavRoutes("parent_link")
    object Dashboard : NavRoutes("dashboard")
    object JourneySetup : NavRoutes("journey_setup")
    object ActiveJourney : NavRoutes("active_journey")
    object Contacts : NavRoutes("contacts")
    object SafePlaces : NavRoutes("safe_places")
    object IncidentJournal : NavRoutes("incident_journal")
    object Profile : NavRoutes("profile")
    object Privacy : NavRoutes("privacy")
    object History : NavRoutes("history")
    object FakeCall : NavRoutes("fake_call")
}
