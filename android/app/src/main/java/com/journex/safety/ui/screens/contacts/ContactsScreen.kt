package com.journex.safety.ui.screens.contacts

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.journex.safety.ui.components.AppCard
import com.journex.safety.ui.components.AppDimens
import com.journex.safety.ui.components.AppTopBar
import com.journex.safety.ui.components.EmptyState
import com.journex.safety.ui.components.ErrorState
import com.journex.safety.ui.components.PrimaryButton
import com.journex.safety.ui.components.SecondaryButton
import com.journex.safety.ui.components.StatusBadge
import com.journex.safety.ui.theme.GuardianTeal
import com.journex.safety.ui.theme.GuardianTealContainer
import com.journex.safety.ui.theme.LavenderBorder
import com.journex.safety.ui.theme.LavenderPrimary
import com.journex.safety.ui.theme.LavenderSurface
import com.journex.safety.ui.theme.PurpleDark
import com.journex.safety.ui.theme.PurplePrimary
import kotlinx.coroutines.launch

@Composable
fun ContactsScreen(
    viewModel: ContactsViewModel,
    onNavigateBack: () -> Unit
) {
    val context = LocalContext.current
    val contacts by viewModel.contacts.collectAsState()
    val uiState by viewModel.uiState.collectAsState()
    var showAddDialog by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    LaunchedEffect(uiState.statusMessage) {
        uiState.statusMessage?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearMessages()
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            AppTopBar(
                title = "Trusted Contacts",
                canNavigateBack = true,
                onNavigateBack = onNavigateBack,
                actions = {
                    IconButton(onClick = { viewModel.refreshContacts() }) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "Refresh Contacts",
                            tint = PurplePrimary
                        )
                    }
                }
            )
        },
        floatingActionButton = {
            if (contacts.size < 5) {
                FloatingActionButton(
                    onClick = { showAddDialog = true },
                    containerColor = PurplePrimary,
                    contentColor = Color.White,
                    shape = CircleShape
                ) {
                    Icon(imageVector = Icons.Default.Add, contentDescription = "Add Contact")
                }
            }
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { paddingValues ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .padding(horizontal = AppDimens.ScreenPaddingHorizontal),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (uiState.isLoading || uiState.isMutating) {
                item {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth(),
                        color = PurplePrimary
                    )
                }
            }

            if (uiState.errorMessage != null) {
                item {
                    ErrorState(
                        message = uiState.errorMessage!!,
                        onRetry = { viewModel.refreshContacts() }
                    )
                }
            }

            item {
                Spacer(modifier = Modifier.height(2.dp))
                Column {
                    Text(
                        text = "Emergency Guardians (${contacts.size}/5)",
                        style = MaterialTheme.typography.titleLarge.copy(fontSize = 19.sp),
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Synced with JOURNEX backend. Share a guardian's Invite Code so they can link their Parent Dashboard to monitor your journeys.",
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (contacts.isEmpty() && !uiState.isLoading) {
                item {
                    EmptyState(
                        title = "No Guardians Added Yet",
                        description = "Add at least one trusted friend or family member for emergency escalation and parent linking.",
                        icon = Icons.Default.People,
                        actionText = "Add First Guardian",
                        onActionClick = { showAddDialog = true }
                    )
                }
            } else {
                items(contacts, key = { it.id }) { contact ->
                    AppCard(internalPadding = 12.dp) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(CircleShape)
                                    .background(LavenderSurface),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Person,
                                    contentDescription = "Contact",
                                    tint = PurplePrimary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }

                            Spacer(modifier = Modifier.width(12.dp))

                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = contact.name,
                                        style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp),
                                        fontWeight = FontWeight.Bold
                                    )
                                    if (contact.isPrimary) {
                                        StatusBadge(
                                            text = "PRIMARY",
                                            containerColor = LavenderPrimary,
                                            contentColor = PurpleDark
                                        )
                                    }
                                    if (contact.consentStatus == "ACCEPTED" || contact.consentStatus == "VERIFIED") {
                                        StatusBadge(
                                            text = "LINKED",
                                            containerColor = GuardianTealContainer,
                                            contentColor = GuardianTeal
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = "${contact.relationship} • ${contact.phone} • Tier ${contact.priority}",
                                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            if (!contact.isPrimary) {
                                IconButton(onClick = { viewModel.setPrimaryContact(contact) }) {
                                    Icon(
                                        imageVector = Icons.Default.StarOutline,
                                        contentDescription = "Set Primary",
                                        tint = PurplePrimary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            } else {
                                Icon(
                                    imageVector = Icons.Default.Star,
                                    contentDescription = "Primary Contact",
                                    tint = PurplePrimary,
                                    modifier = Modifier.padding(horizontal = 10.dp).size(18.dp)
                                )
                            }

                            IconButton(onClick = { viewModel.openParentInviteCode(contact) }) {
                                Icon(
                                    imageVector = Icons.Default.Key,
                                    contentDescription = "Parent Invite Code",
                                    tint = GuardianTeal,
                                    modifier = Modifier.size(18.dp)
                                )
                            }

                            IconButton(onClick = { viewModel.deleteContact(contact) }) {
                                Icon(
                                    imageVector = Icons.Default.Delete,
                                    contentDescription = "Delete",
                                    tint = MaterialTheme.colorScheme.outline,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }

            item {
                Spacer(modifier = Modifier.height(60.dp))
            }
        }
    }

    // Parent Invite Code Dialog
    val inviteInfo = uiState.activeInviteDialog
    if (inviteInfo != null) {
        AlertDialog(
            onDismissRequest = { viewModel.dismissInviteDialog() },
            title = {
                Text(
                    text = "Parent Linking Code",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Give this code to ${inviteInfo.contactName} (${inviteInfo.relationship}). They can enter it in their JOURNEX Parent Dashboard to link securely.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    AppCard(
                        containerColor = LavenderSurface,
                        borderColor = PurplePrimary.copy(alpha = 0.4f),
                        internalPadding = 14.dp
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = inviteInfo.inviteCode,
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.ExtraBold,
                                color = PurpleDark,
                                letterSpacing = 2.sp
                            )
                            StatusBadge(
                                text = if (inviteInfo.isLinked) "LINKED" else inviteInfo.consentStatus,
                                containerColor = if (inviteInfo.isLinked) GuardianTealContainer else LavenderPrimary,
                                contentColor = if (inviteInfo.isLinked) GuardianTeal else PurpleDark
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SecondaryButton(
                            text = "Copy",
                            icon = Icons.Default.ContentCopy,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                clipboard.setPrimaryClip(ClipData.newPlainText("JOURNEX Invite Code", inviteInfo.inviteCode))
                                scope.launch {
                                    snackbarHostState.showSnackbar("Invite code ${inviteInfo.inviteCode} copied.")
                                }
                            }
                        )
                        PrimaryButton(
                            text = "Share",
                            icon = Icons.Default.Share,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(
                                        Intent.EXTRA_TEXT,
                                        "Link with me on JOURNEX Safety App using invitation code: ${inviteInfo.inviteCode}"
                                    )
                                }
                                context.startActivity(Intent.createChooser(shareIntent, "Share Guardian Invite Code"))
                            }
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { viewModel.dismissInviteDialog() }) {
                    Text("Done", fontWeight = FontWeight.Bold, color = PurplePrimary)
                }
            }
        )
    }

    if (showAddDialog) {
        var newName by remember { mutableStateOf("") }
        var newRelation by remember { mutableStateOf("") }
        var newPhone by remember { mutableStateOf("") }
        var newPriority by remember { mutableStateOf("1") }
        var validationError by remember { mutableStateOf<String?>(null) }

        Dialog(onDismissRequest = { showAddDialog = false }) {
            AppCard(internalPadding = 16.dp) {
                Text(
                    text = "Add Trusted Contact",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it; validationError = null },
                    label = { Text("Full Name", style = MaterialTheme.typography.bodySmall) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = PurplePrimary,
                        unfocusedBorderColor = LavenderBorder
                    )
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = newRelation,
                    onValueChange = { newRelation = it; validationError = null },
                    label = { Text("Relationship (e.g. Mother, Sister)", style = MaterialTheme.typography.bodySmall) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = PurplePrimary,
                        unfocusedBorderColor = LavenderBorder
                    )
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = newPhone,
                    onValueChange = { newPhone = it; validationError = null },
                    label = { Text("Phone Number (e.g. +919876543210)", style = MaterialTheme.typography.bodySmall) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = PurplePrimary,
                        unfocusedBorderColor = LavenderBorder
                    )
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = newPriority,
                    onValueChange = { newPriority = it.filter { ch -> ch.isDigit() }.take(1) },
                    label = { Text("Escalation Tier (1=Primary, 2=Secondary, 3=Other)", style = MaterialTheme.typography.bodySmall) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = PurplePrimary,
                        unfocusedBorderColor = LavenderBorder
                    )
                )

                if (validationError != null) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = validationError!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }

                Spacer(modifier = Modifier.height(14.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = { showAddDialog = false }) {
                        Text("Cancel")
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    PrimaryButton(
                        text = "Save Guardian",
                        modifier = Modifier.width(140.dp),
                        onClick = {
                            val cleanName = newName.trim()
                            val cleanRel = newRelation.trim().ifBlank { "Guardian" }
                            val cleanPhone = newPhone.trim().replace(" ", "").replace("-", "")
                            val digitsCount = cleanPhone.count { it.isDigit() }
                            if (cleanName.length < 2) {
                                validationError = "Contact name must be at least 2 characters."
                            } else if (digitsCount !in 10..15) {
                                validationError = "Phone number must have 10 to 15 digits."
                            } else {
                                val tier = (newPriority.toIntOrNull() ?: 1).coerceIn(1, 3)
                                viewModel.addContact(
                                    name = cleanName,
                                    relationship = cleanRel,
                                    phone = cleanPhone,
                                    isPrimary = contacts.isEmpty() || tier == 1,
                                    priority = tier
                                )
                                showAddDialog = false
                            }
                        }
                    )
                }
            }
        }
    }
}
