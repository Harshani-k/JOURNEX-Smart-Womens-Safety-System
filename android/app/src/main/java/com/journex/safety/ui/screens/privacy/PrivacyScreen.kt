package com.journex.safety.ui.screens.privacy

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.journex.safety.data.repository.JournexRepository
import com.journex.safety.data.security.PrivacyPreferences
import com.journex.safety.ui.components.AppCard
import com.journex.safety.ui.components.AppDimens
import com.journex.safety.ui.components.AppTopBar
import com.journex.safety.ui.components.SecondaryButton
import com.journex.safety.ui.theme.EmergencyRed
import com.journex.safety.ui.theme.PurplePrimary
import com.journex.safety.utils.SmsAndCallHelper
import kotlinx.coroutines.launch

@Composable
fun PrivacyScreen(
    repository: JournexRepository? = null,
    onNavigateBack: () -> Unit
) {
    val context = LocalContext.current
    val privacyPrefs = remember { PrivacyPreferences(context) }
    var shareLocationOnDemandOnly by remember { mutableStateOf(privacyPrefs.isEmergencyOnlyGpsBroadcast()) }
    var incognitoJourneyMode by remember { mutableStateOf(privacyPrefs.isIncognitoJourneyMode()) }
    var offlineSmsFallback by remember { mutableStateOf(privacyPrefs.isOfflineSmsFallbackEnabled()) }
    var autoCallTier3 by remember { mutableStateOf(privacyPrefs.isAutoCallTier3Enabled()) }
    var shakeToSos by remember { mutableStateOf(privacyPrefs.isShakeToSosEnabled()) }
    var duressPinInput by remember { mutableStateOf(privacyPrefs.getDuressPin()) }

    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    val smsPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        offlineSmsFallback = granted
        privacyPrefs.setOfflineSmsFallbackEnabled(granted)
        if (!granted) {
            scope.launch { snackbarHostState.showSnackbar("SMS permission denied — offline SIM SMS fallback disabled.") }
        }
    }

    val callPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        autoCallTier3 = granted
        privacyPrefs.setAutoCallTier3Enabled(granted)
        if (!granted) {
            scope.launch { snackbarHostState.showSnackbar("Call permission denied — auto-dialing disabled.") }
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            AppTopBar(
                title = "Privacy Controls",
                canNavigateBack = true,
                onNavigateBack = onNavigateBack
            )
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .padding(horizontal = AppDimens.ScreenPaddingHorizontal)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Spacer(modifier = Modifier.height(2.dp))

            Column {
                Text(
                    text = "Privacy by Design",
                    style = MaterialTheme.typography.titleLarge.copy(fontSize = 19.sp),
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "JOURNEX processes travel data locally on your device. GPS coordinates are only shared with guardians during verified emergency escalations.",
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // Switch 1: Broadcast Only on Escalation
            AppCard(internalPadding = 14.dp) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Emergency-Only GPS Broadcast",
                            style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp),
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "Transmit coordinates to guardians only during Level 2 & 3 escalations.",
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = shareLocationOnDemandOnly,
                        onCheckedChange = {
                            shareLocationOnDemandOnly = it
                            privacyPrefs.setEmergencyOnlyGpsBroadcast(it)
                        },
                        colors = SwitchDefaults.colors(checkedThumbColor = PurplePrimary)
                    )
                }
            }

            // Switch 2: Incognito Journey Mode
            AppCard(internalPadding = 14.dp) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Incognito Journey Mode",
                            style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp),
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "Do not save trip coordinates to past travel history logs.",
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = incognitoJourneyMode,
                        onCheckedChange = {
                            incognitoJourneyMode = it
                            privacyPrefs.setIncognitoJourneyMode(it)
                        },
                        colors = SwitchDefaults.colors(checkedThumbColor = PurplePrimary)
                    )
                }
            }

            // Switch 3: Offline SIM SMS Fallback
            AppCard(internalPadding = 14.dp) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Offline SIM SMS Fallback",
                            style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp),
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "Send emergency SMS directly via your SIM card when mobile data is unavailable (₹0 API cost).",
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = offlineSmsFallback,
                        onCheckedChange = { enabled ->
                            if (enabled && !SmsAndCallHelper.hasSmsPermission(context)) {
                                smsPermLauncher.launch(Manifest.permission.SEND_SMS)
                            } else {
                                offlineSmsFallback = enabled
                                privacyPrefs.setOfflineSmsFallbackEnabled(enabled)
                            }
                        },
                        colors = SwitchDefaults.colors(checkedThumbColor = PurplePrimary)
                    )
                }
            }

            // Switch 4: Auto-Dial Primary Guardian on Tier-3 SOS
            AppCard(internalPadding = 14.dp) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Auto-Dial on Tier-3 SOS",
                            style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp),
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "Automatically place a cellular call to your primary guardian when SOS reaches Level 3.",
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = autoCallTier3,
                        onCheckedChange = { enabled ->
                            if (enabled && !SmsAndCallHelper.hasCallPermission(context)) {
                                callPermLauncher.launch(Manifest.permission.CALL_PHONE)
                            } else {
                                autoCallTier3 = enabled
                                privacyPrefs.setAutoCallTier3Enabled(enabled)
                            }
                        },
                        colors = SwitchDefaults.colors(checkedThumbColor = PurplePrimary)
                    )
                }
            }

            // Switch 5: Shake-to-SOS
            AppCard(internalPadding = 14.dp) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Shake-to-SOS (Pocket Trigger)",
                            style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp),
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "Shake phone vigorously 3 times during a journey to trigger silent SOS.",
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = shakeToSos,
                        onCheckedChange = { enabled ->
                            shakeToSos = enabled
                            privacyPrefs.setShakeToSosEnabled(enabled)
                            if (enabled && !SmsAndCallHelper.hasCallPermission(context)) {
                                callPermLauncher.launch(Manifest.permission.CALL_PHONE)
                            }
                        },
                        colors = SwitchDefaults.colors(checkedThumbColor = PurplePrimary)
                    )
                }
            }

            // Card 6: Duress PIN (Decoy Cancel)
            AppCard(internalPadding = 14.dp) {
                Text(
                    text = "Duress PIN (Decoy SOS Cancel)",
                    style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp),
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "Optional 4-digit PIN. Entering this PIN during SOS cancel looks like a cancellation on screen while silently escalating to guardians.",
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(8.dp))
                androidx.compose.material3.OutlinedTextField(
                    value = duressPinInput,
                    onValueChange = { raw ->
                        val digits = raw.filter { it.isDigit() }.take(4)
                        duressPinInput = digits
                        privacyPrefs.setDuressPin(digits)
                    },
                    label = { Text("4-digit Duress PIN (leave blank to disable)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Data Wipe Action
            SecondaryButton(
                text = "Clear All Local History & Journal",
                icon = Icons.Default.Delete,
                contentColor = EmergencyRed,
                borderColor = EmergencyRed.copy(alpha = 0.5f),
                onClick = {
                    scope.launch {
                        repository?.clearJourneyHistory()
                        repository?.clearIncidentLogs()
                        snackbarHostState.showSnackbar("All local journey history and incident logs wiped cleanly.")
                    }
                }
            )

            Spacer(modifier = Modifier.height(10.dp))
        }
    }
}
