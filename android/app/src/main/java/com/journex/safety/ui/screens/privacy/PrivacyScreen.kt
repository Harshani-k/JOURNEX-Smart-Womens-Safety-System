package com.journex.safety.ui.screens.privacy

import androidx.compose.foundation.layout.Arrangement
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

    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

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
                .padding(horizontal = AppDimens.ScreenPaddingHorizontal),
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

            Spacer(modifier = Modifier.weight(1f))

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
