package com.journex.safety.ui.screens.parent

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.AddLink
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.FamilyRestroom
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.HourglassBottom
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Route
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.journex.safety.data.remote.model.LinkedFamilyMemberSection
import com.journex.safety.data.remote.model.ParentAlertDto
import com.journex.safety.data.remote.model.ParentCheckinStatusDto
import com.journex.safety.data.remote.model.ParentEmergencyHistoryItem
import com.journex.safety.data.remote.model.ParentEmergencyStatusDto
import com.journex.safety.data.remote.model.ParentJourneyHistorySummary
import com.journex.safety.data.remote.model.ParentJourneyStatusSection
import com.journex.safety.data.remote.model.ParentLatestLocationDto
import com.journex.safety.data.remote.model.ParentRiskAnalysisDto
import com.journex.safety.ui.components.AppCard
import com.journex.safety.ui.components.AppDimens
import com.journex.safety.ui.components.AppTopBar
import com.journex.safety.ui.components.EmptyState
import com.journex.safety.ui.components.ErrorState
import com.journex.safety.ui.components.LoadingState
import com.journex.safety.ui.components.PrimaryButton
import com.journex.safety.ui.components.SectionHeader
import com.journex.safety.ui.components.StatusBadge
import com.journex.safety.ui.theme.EmergencyRed
import com.journex.safety.ui.theme.EmergencyRedContainer
import com.journex.safety.ui.theme.EmergencyRedDark
import com.journex.safety.ui.theme.GuardianTeal
import com.journex.safety.ui.theme.GuardianTealContainer
import com.journex.safety.ui.theme.LavenderBorder
import com.journex.safety.ui.theme.LavenderSurface
import com.journex.safety.ui.theme.PurplePrimary
import com.journex.safety.ui.theme.WarningAmber
import com.journex.safety.ui.theme.WarningAmberContainer

@Composable
fun ParentDashboardScreen(
    viewModel: ParentDashboardViewModel,
    onLogout: () -> Unit
) {
    val uiState by viewModel.uiState.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    var inviteCodeInput by remember { mutableStateOf("") }

    LaunchedEffect(uiState.linkSuccessMessage) {
        uiState.linkSuccessMessage?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearMessages()
        }
    }

    LaunchedEffect(uiState.errorMessage) {
        uiState.errorMessage?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearMessages()
        }
    }

    // Link Account Dialog
    if (uiState.showLinkDialog) {
        AlertDialog(
            onDismissRequest = { viewModel.setLinkDialogVisible(false) },
            title = {
                Text(
                    text = "Link Family Member",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Enter the unique 8-character invitation code from your family member's Trusted Contacts screen.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    OutlinedTextField(
                        value = inviteCodeInput,
                        onValueChange = { inviteCodeInput = it.uppercase() },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Invitation Code (e.g. JX7K2M)", style = MaterialTheme.typography.bodySmall) },
                        placeholder = { Text("JX...") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp)
                    )

                    if (uiState.linkError != null) {
                        Text(
                            text = uiState.linkError!!,
                            color = EmergencyRed,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            },
            confirmButton = {
                PrimaryButton(
                    text = "Verify & Link",
                    containerColor = GuardianTeal,
                    isLoading = uiState.isLinking,
                    onClick = {
                        if (inviteCodeInput.isNotBlank()) {
                            viewModel.linkUserByInviteCode(inviteCodeInput.trim())
                        }
                    },
                    modifier = Modifier.width(130.dp)
                )
            },
            dismissButton = {
                TextButton(onClick = { viewModel.setLinkDialogVisible(false) }) {
                    Text("Cancel", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        )
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            AppTopBar(
                title = "Parent Dashboard",
                subtitle = "Guardian Safety Portal",
                canNavigateBack = false,
                actions = {
                    IconButton(onClick = { viewModel.setLinkDialogVisible(true) }) {
                        Icon(
                            imageVector = Icons.Default.AddLink,
                            contentDescription = "Link Member",
                            tint = GuardianTeal,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    IconButton(onClick = { viewModel.loadDashboard(isRefresh = true) }) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "Refresh Data",
                            tint = GuardianTeal,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    IconButton(onClick = onLogout) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Logout,
                            contentDescription = "Sign Out",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            )
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { paddingValues ->
        when {
            uiState.isLoading && uiState.data == null -> {
                LoadingState(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(paddingValues),
                    message = "Loading verified family status..."
                )
            }

            uiState.errorMessage != null && uiState.data == null -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(paddingValues)
                        .padding(AppDimens.ScreenPaddingHorizontal),
                    contentAlignment = Alignment.Center
                ) {
                    ErrorState(
                        message = uiState.errorMessage ?: "Failed to load dashboard data.",
                        onRetry = { viewModel.loadDashboard() }
                    )
                }
            }

            uiState.data != null && !uiState.data!!.hasLinkedUser -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(paddingValues)
                        .padding(AppDimens.ScreenPaddingHorizontal),
                    contentAlignment = Alignment.Center
                ) {
                    EmptyState(
                        title = "No Linked Family Members",
                        description = "You haven't linked with any JOURNEX user yet. Have your family member generate an invitation code in their Trusted Contacts screen.",
                        icon = Icons.Default.FamilyRestroom,
                        actionText = "Enter Invitation Code",
                        onActionClick = { viewModel.setLinkDialogVisible(true) }
                    )
                }
            }

            uiState.data != null && uiState.data!!.sections != null -> {
                val sec = uiState.data!!.sections!!
                val overall = uiState.data!!.overallStatus
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(paddingValues)
                        .padding(horizontal = AppDimens.ScreenPaddingHorizontal),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (uiState.isRefreshing) {
                        item {
                            LinearProgressIndicator(
                                modifier = Modifier.fillMaxWidth(),
                                color = GuardianTeal
                            )
                        }
                    }

                    // Linked user selector when parent monitors multiple family members
                    if (uiState.linkedUsers.size > 1) {
                        item {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                uiState.linkedUsers.forEach { linked ->
                                    FilterChip(
                                        selected = uiState.selectedUserId == linked.userId,
                                        onClick = { viewModel.selectLinkedUser(linked.userId) },
                                        label = { Text(linked.fullName) }
                                    )
                                }
                            }
                        }
                    }

                    // Overall Safety Status Header Card
                    item {
                        ParentOverallSafetyCard(overallStatus = overall)
                    }

                    // Section 11: Emergency / SOS Banner (High Priority)
                    if (sec.emergencySosStatus?.isEmergencyActive == true) {
                        item {
                            EmergencyBannerCard(sec.emergencySosStatus)
                        }
                    }

                    // Section 1: Linked Family Member Card
                    if (sec.linkedFamilyMember != null) {
                        item {
                            LinkedMemberCard(sec.linkedFamilyMember)
                        }
                    }

                    // Section 2, 3, 4: Active Journey Status Hero Card
                    if (sec.journeyStatus != null) {
                        item {
                            ParentJourneyStatusCard(
                                journeySection = sec.journeyStatus,
                                delayStatus = sec.delayStatus
                            )
                        }
                    }

                    // Section 10b: ML Risk Analysis & Safety Factors
                    if (sec.riskAnalysis != null) {
                        item {
                            ParentRiskAnalysisCard(sec.riskAnalysis)
                        }
                    }

                    // Section 5 & 6: Latest Shared Location
                    if (sec.latestLocation != null) {
                        item {
                            LatestLocationCard(
                                location = sec.latestLocation,
                                lastUpdate = sec.lastLocationUpdateTime
                            )
                        }
                    }

                    // Section 7: Check-In Status & Missed Check-Ins Card
                    if (sec.checkinStatus != null) {
                        item {
                            ParentCheckInStatusCard(sec.checkinStatus)
                        }
                    }

                    // Section 9 & 10: Safety Alerts (Route Deviation & Unexpected Stops)
                    if (sec.routeDeviationAlerts.isNotEmpty() || sec.unexpectedStopAlerts.isNotEmpty()) {
                        item {
                            SectionHeader(title = "Safety Event Alerts")
                        }
                        items(sec.routeDeviationAlerts) { alert ->
                            ParentAlertCard(alert, Icons.Default.Route, WarningAmber, WarningAmberContainer)
                        }
                        items(sec.unexpectedStopAlerts) { alert ->
                            ParentAlertCard(alert, Icons.Default.Warning, EmergencyRed, EmergencyRedContainer)
                        }
                    }

                    // Section 11b: Emergency Event History
                    if (sec.emergencyHistory.isNotEmpty()) {
                        item {
                            SectionHeader(title = "Emergency Event History")
                        }
                        items(sec.emergencyHistory, key = { it.eventId }) { emItem ->
                            ParentEmergencyHistoryCard(emItem)
                        }
                    }

                    // Section 12: Journey History (Sanitized)
                    if (sec.journeyHistory.isNotEmpty()) {
                        item {
                            SectionHeader(title = "Recent Verified Journeys")
                        }
                        items(sec.journeyHistory) { history ->
                            ParentHistoryCard(history)
                        }
                    }

                    item {
                        Spacer(modifier = Modifier.height(10.dp))
                    }
                }
            }
        }
    }
}

// ============================================================================
// Subcomponents for Parent Dashboard (Compact & Polished)
// ============================================================================

@Composable
private fun EmergencyBannerCard(status: ParentEmergencyStatusDto) {
    AppCard(
        containerColor = EmergencyRed,
        borderColor = EmergencyRedDark,
        internalPadding = 12.dp
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.2f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Warning,
                    contentDescription = "Emergency Alert",
                    tint = Color.White,
                    modifier = Modifier.size(20.dp)
                )
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "EMERGENCY SOS ACTIVE",
                    style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp),
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
                Text(
                    text = status.statusText ?: "An emergency event was triggered by your family member.",
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                    color = Color.White.copy(alpha = 0.9f)
                )
            }

            StatusBadge(
                text = "LEVEL ${status.currentEscalationLevel}",
                containerColor = Color.White,
                contentColor = EmergencyRed
            )
        }
    }
}

@Composable
private fun LinkedMemberCard(member: LinkedFamilyMemberSection) {
    AppCard(internalPadding = 12.dp) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(GuardianTealContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Person,
                    contentDescription = null,
                    tint = GuardianTeal,
                    modifier = Modifier.size(22.dp)
                )
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = member.fullName,
                        style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.sp),
                        fontWeight = FontWeight.Bold
                    )
                    StatusBadge(
                        text = member.relationship.ifBlank { "Family" },
                        containerColor = LavenderSurface,
                        contentColor = PurplePrimary
                    )
                }
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = member.phoneNumber.ifBlank { "Verified Emergency Link" },
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            StatusBadge(
                text = "Authorized",
                containerColor = GuardianTealContainer,
                contentColor = GuardianTeal,
                icon = Icons.Default.CheckCircle
            )
        }
    }
}

@Composable
private fun ParentJourneyStatusCard(
    journeySection: ParentJourneyStatusSection,
    delayStatus: com.journex.safety.data.remote.model.ParentDelayStatusDto?
) {
    val j = journeySection.journey
    val isActive = journeySection.hasActiveJourney && j != null

    AppCard(
        containerColor = if (isActive) GuardianTealContainer.copy(alpha = 0.35f) else MaterialTheme.colorScheme.surface,
        borderColor = if (isActive) GuardianTeal.copy(alpha = 0.4f) else LavenderBorder,
        internalPadding = 14.dp
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(if (isActive) GuardianTeal else Color(0xFF9E9E9E))
                )
                Text(
                    text = if (isActive) "LIVE JOURNEY" else "MONITORING STANDBY",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                    fontWeight = FontWeight.Bold,
                    color = if (isActive) GuardianTeal else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            StatusBadge(
                text = j?.status ?: "STANDBY",
                containerColor = if (isActive) GuardianTeal else LavenderSurface,
                contentColor = if (isActive) Color.White else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = j?.destination?.name ?: j?.title ?: "No Active Destination",
            style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp),
            fontWeight = FontWeight.Bold
        )

        Spacer(modifier = Modifier.height(6.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            if (j?.actualStartTime != null || j?.plannedStartTime != null) {
                Column {
                    Text(
                        text = "Departed",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = j.actualStartTime ?: j.plannedStartTime ?: "--",
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            if (j?.expectedArrivalTime != null) {
                Column {
                    Text(
                        text = "Expected Arrival",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = j.expectedArrivalTime,
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            if (delayStatus != null && delayStatus.isDelayed) {
                Column {
                    Text(
                        text = "Delay",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                        color = WarningAmber
                    )
                    Text(
                        text = "${delayStatus.delayMinutes}m delay",
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                        fontWeight = FontWeight.Bold,
                        color = WarningAmber
                    )
                }
            }
        }
    }
}

@Composable
private fun LatestLocationCard(
    location: ParentLatestLocationDto,
    lastUpdate: String?
) {
    AppCard(internalPadding = 12.dp) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(GuardianTealContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.LocationOn,
                    contentDescription = null,
                    tint = GuardianTeal,
                    modifier = Modifier.size(20.dp)
                )
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Latest Shared GPS Fix",
                    style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp),
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(modifier = Modifier.height(2.dp))
                val speed = location.speedKmh ?: location.speed?.let { it * 3.6 } ?: 0.0
                Text(
                    text = "Lat: ${String.format(java.util.Locale.US, "%.4f", location.latitude)}, Lng: ${String.format(java.util.Locale.US, "%.4f", location.longitude)} (${String.format(java.util.Locale.US, "%.1f", speed)} km/h)",
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }

            if (lastUpdate != null) {
                StatusBadge(
                    text = lastUpdate,
                    containerColor = LavenderSurface,
                    contentColor = PurplePrimary
                )
            }
        }
    }
}

@Composable
private fun ParentCheckInStatusCard(checkin: ParentCheckinStatusDto) {
    val isConfirmed = checkin.status.equals("CONFIRMED", ignoreCase = true) || checkin.status.equals("CONFIRMED_SAFE", ignoreCase = true)
    val isOverdue = checkin.status.equals("OVERDUE", ignoreCase = true) || checkin.status.equals("MISSED", ignoreCase = true) || checkin.missedCount > 0

    AppCard(
        containerColor = if (checkin.missedCount > 0) EmergencyRedContainer.copy(alpha = 0.4f) else MaterialTheme.colorScheme.surface,
        borderColor = if (checkin.missedCount > 0) EmergencyRed.copy(alpha = 0.45f) else LavenderBorder,
        internalPadding = 12.dp
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(
                        when {
                            isConfirmed && checkin.missedCount == 0 -> GuardianTealContainer
                            isOverdue -> EmergencyRedContainer
                            else -> LavenderSurface
                        }
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (isConfirmed && checkin.missedCount == 0) Icons.Default.CheckCircle else Icons.Default.HourglassBottom,
                    contentDescription = null,
                    tint = if (isConfirmed && checkin.missedCount == 0) GuardianTeal else if (isOverdue) EmergencyRed else PurplePrimary,
                    modifier = Modifier.size(20.dp)
                )
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Safety Check-In Status",
                    style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp),
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = checkin.statusText ?: "Periodic safety check-ins scheduled along path",
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (checkin.missedCount > 0) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "${checkin.missedCount} missed safety check-in(s) recorded on this journey.",
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                        fontWeight = FontWeight.Bold,
                        color = EmergencyRed
                    )
                }
            }

            StatusBadge(
                text = if (checkin.missedCount > 0) "${checkin.missedCount} MISSED" else checkin.status,
                containerColor = when {
                    isConfirmed && checkin.missedCount == 0 -> GuardianTealContainer
                    isOverdue -> EmergencyRedContainer
                    else -> LavenderSurface
                },
                contentColor = when {
                    isConfirmed && checkin.missedCount == 0 -> GuardianTeal
                    isOverdue -> EmergencyRed
                    else -> PurplePrimary
                }
            )
        }
    }
}

@Composable
private fun ParentOverallSafetyCard(overallStatus: String) {
    val (label, tint, bg) = when (overallStatus.uppercase()) {
        "EMERGENCY" -> Triple("EMERGENCY ACTIVE", EmergencyRed, EmergencyRedContainer)
        "WARNING" -> Triple("ATTENTION NEEDED", WarningAmber, WarningAmberContainer)
        "MONITORING" -> Triple("LIVE MONITORING", GuardianTeal, GuardianTealContainer)
        else -> Triple("SAFE / STANDBY", PurplePrimary, LavenderSurface)
    }
    AppCard(
        containerColor = bg.copy(alpha = 0.45f),
        borderColor = tint.copy(alpha = 0.4f),
        internalPadding = 12.dp
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Shield,
                    contentDescription = "Safety Status",
                    tint = tint,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = "Overall Safety Status",
                    style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp),
                    fontWeight = FontWeight.Bold
                )
            }
            StatusBadge(text = label, containerColor = bg, contentColor = tint)
        }
    }
}

@Composable
private fun ParentRiskAnalysisCard(risk: ParentRiskAnalysisDto) {
    val (tint, bg) = when (risk.riskCategory.uppercase()) {
        "LOW" -> GuardianTeal to GuardianTealContainer
        "MODERATE" -> WarningAmber to WarningAmberContainer
        "HIGH" -> Color(0xFFE65100) to Color(0xFFFFE0B2)
        "CRITICAL" -> EmergencyRed to EmergencyRedContainer
        else -> PurplePrimary to LavenderSurface
    }
    AppCard(
        containerColor = LavenderSurface.copy(alpha = 0.4f),
        borderColor = tint.copy(alpha = 0.35f),
        internalPadding = 12.dp
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Analytics,
                    contentDescription = null,
                    tint = PurplePrimary,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = "Journey Telemetry Risk (${risk.modelVersion})",
                    style = MaterialTheme.typography.titleSmall.copy(fontSize = 13.sp),
                    fontWeight = FontWeight.Bold
                )
            }
            StatusBadge(
                text = "${risk.riskCategory} (${(risk.riskScore * 100).toInt()}%)",
                containerColor = bg,
                contentColor = tint
            )
        }
        if (risk.contributingFactors.isNotEmpty()) {
            Spacer(modifier = Modifier.height(6.dp))
            risk.contributingFactors.take(3).forEach { factor ->
                Text(
                    text = "• ${factor.factor}: ${factor.description}",
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun ParentEmergencyHistoryCard(item: ParentEmergencyHistoryItem) {
    val isActive = item.status == "ACTIVE" || item.status == "ESCALATED"
    val isCancelled = item.status == "CANCELLED"
    AppCard(
        containerColor = if (isActive) EmergencyRedContainer.copy(alpha = 0.4f) else MaterialTheme.colorScheme.surface,
        borderColor = if (isActive) EmergencyRed.copy(alpha = 0.4f) else LavenderBorder,
        internalPadding = 12.dp
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Default.NotificationsActive,
                contentDescription = null,
                tint = if (isActive) EmergencyRed else if (isCancelled) GuardianTeal else PurplePrimary,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "${item.triggerType} (Level ${item.currentEscalationLevel})",
                    style = MaterialTheme.typography.titleSmall.copy(fontSize = 13.sp),
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = item.cancellationReason ?: item.locationAddress ?: item.triggerTimestamp ?: "Recorded",
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            StatusBadge(
                text = item.status,
                containerColor = if (isActive) EmergencyRedContainer else if (isCancelled) GuardianTealContainer else LavenderSurface,
                contentColor = if (isActive) EmergencyRed else if (isCancelled) GuardianTeal else PurplePrimary
            )
        }
    }
}

@Composable
private fun ParentAlertCard(
    alert: ParentAlertDto,
    icon: ImageVector,
    tint: Color,
    containerColor: Color
) {
    AppCard(
        containerColor = containerColor.copy(alpha = 0.5f),
        borderColor = tint.copy(alpha = 0.3f),
        internalPadding = 12.dp
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = alert.triggerReason,
                    style = MaterialTheme.typography.titleSmall.copy(fontSize = 13.sp),
                    fontWeight = FontWeight.Bold,
                    color = tint
                )
                Text(
                    text = "Severity: ${alert.severity} • Status: ${alert.status}",
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            if (alert.detectedAt != null) {
                Text(
                    text = alert.detectedAt,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun ParentHistoryCard(history: ParentJourneyHistorySummary) {
    AppCard(internalPadding = 12.dp) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(LavenderSurface),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.History,
                    contentDescription = null,
                    tint = PurplePrimary,
                    modifier = Modifier.size(18.dp)
                )
            }

            Spacer(modifier = Modifier.width(10.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = history.destination,
                    style = MaterialTheme.typography.titleSmall.copy(fontSize = 13.sp),
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "${history.arrivalTime ?: history.startTime ?: "Completed"} • Arrived Safely",
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            StatusBadge(
                text = "Safe",
                containerColor = GuardianTealContainer,
                contentColor = GuardianTeal
            )
        }
    }
}
