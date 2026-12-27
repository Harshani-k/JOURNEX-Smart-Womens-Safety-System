package com.journex.safety

import com.journex.safety.utils.BackgroundPermissionStrategy
import com.journex.safety.utils.DeviceCompatibilityHelper
import com.journex.safety.utils.PermissionUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CrossDeviceCompatibilityTest {

    @Test
    fun testProductionUrlValidatorEnforcesLaptopIndependence() {
        // Valid production HTTPS domains
        assertNull(DeviceCompatibilityHelper.validateProductionBaseUrl("https://api.journex.org/"))
        assertNull(DeviceCompatibilityHelper.validateProductionBaseUrl("https://safety-api.example.com/v1/"))

        // Rejected: cleartext HTTP, localhost, ADB reverse, emulator loopback, private LAN IPs
        assertNotNull(DeviceCompatibilityHelper.validateProductionBaseUrl(""))
        assertNotNull(DeviceCompatibilityHelper.validateProductionBaseUrl("http://api.journex.org/"))
        assertNotNull(DeviceCompatibilityHelper.validateProductionBaseUrl("https://localhost:5000/"))
        assertNotNull(DeviceCompatibilityHelper.validateProductionBaseUrl("https://127.0.0.1:5000/"))
        assertNotNull(DeviceCompatibilityHelper.validateProductionBaseUrl("https://10.0.2.2:5000/"))
        assertNotNull(DeviceCompatibilityHelper.validateProductionBaseUrl("https://192.168.1.42/"))
        assertNotNull(DeviceCompatibilityHelper.validateProductionBaseUrl("https://10.0.0.5/"))
        assertNotNull(DeviceCompatibilityHelper.validateProductionBaseUrl("https://172.16.0.10/"))
    }

    @Test
    fun testOemBackgroundGuidanceCoversAllTargetManufacturers() {
        val brands = listOf(
            "Samsung" to "Unrestricted",
            "vivo" to "High background power",
            "iQOO" to "High background power",
            "OPPO" to "Allow background activity",
            "Realme" to "Allow background activity",
            "OnePlus" to "Allow background activity",
            "Xiaomi" to "Autostart",
            "Redmi" to "Autostart",
            "POCO" to "Autostart",
            "motorola" to "Unrestricted",
            "Google" to "Unrestricted",
            "UnknownOEM" to "Unrestricted"
        )
        for ((brand, expectedHint) in brands) {
            val guidance = DeviceCompatibilityHelper.oemBackgroundGuidance(brand)
            assertTrue("Missing label for $brand", guidance.manufacturerLabel.isNotBlank())
            assertTrue("Missing explanation for $brand", guidance.explanation.isNotBlank())
            assertTrue(
                "Expected '$expectedHint' in settingsPathHint for $brand, got: ${guidance.settingsPathHint}",
                guidance.settingsPathHint.contains(expectedHint, ignoreCase = true)
            )
        }
    }

    @Test
    fun testBackgroundPermissionStrategyMatrixAcrossApiLevels() {
        // Android 8.0 / 8.1 / 9 (API 26-28)
        assertEquals(BackgroundPermissionStrategy.NOT_REQUIRED, PermissionUtils.backgroundPermissionStrategy(26))
        assertEquals(BackgroundPermissionStrategy.NOT_REQUIRED, PermissionUtils.backgroundPermissionStrategy(27))
        assertEquals(BackgroundPermissionStrategy.NOT_REQUIRED, PermissionUtils.backgroundPermissionStrategy(28))
        // Android 10 (API 29)
        assertEquals(BackgroundPermissionStrategy.NATIVE_DIALOG, PermissionUtils.backgroundPermissionStrategy(29))
        // Android 11 - 16 (API 30-36)
        for (api in listOf(30, 31, 32, 33, 34, 35, 36)) {
            assertEquals(BackgroundPermissionStrategy.SETTINGS_RATIONALE, PermissionUtils.backgroundPermissionStrategy(api))
        }
    }
}
