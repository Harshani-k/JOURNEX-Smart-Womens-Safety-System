package com.journex.safety.ui.screens.safecall

import android.media.Ringtone
import android.media.RingtoneManager
import android.speech.tts.TextToSpeech
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Dialpad
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PhoneInTalk
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.journex.safety.ui.components.AppCard
import com.journex.safety.ui.components.AppDimens
import com.journex.safety.ui.components.AppTopBar
import com.journex.safety.ui.components.PrimaryButton
import com.journex.safety.ui.components.SecondaryButton
import com.journex.safety.ui.theme.EmergencyRed
import com.journex.safety.ui.theme.GuardianTeal
import com.journex.safety.ui.theme.PurplePrimary
import kotlinx.coroutines.delay
import java.util.Locale

enum class FakeCallStage {
    SETUP,
    COUNTDOWN,
    RINGING,
    IN_CALL
}

data class FakeCallerPreset(
    val label: String,
    val callerName: String,
    val phoneNumber: String,
    val voiceScript: String
)

val DEFAULT_FAKE_CALLER_PRESETS = listOf(
    FakeCallerPreset(
        label = "Mom",
        callerName = "Mom",
        phoneNumber = "+91 98765 43210",
        voiceScript = "Hello? I'm waiting right outside the main gate. Where are you? Stay on the line with me until you reach."
    ),
    FakeCallerPreset(
        label = "Dad",
        callerName = "Dad",
        phoneNumber = "+91 98765 11223",
        voiceScript = "Hey, I just parked near the junction. Let me know when you're walking out, I'm watching the road."
    ),
    FakeCallerPreset(
        label = "Sister",
        callerName = "Priya (Sister)",
        phoneNumber = "+91 98400 55667",
        voiceScript = "Hey, are you still on the way? I'm tracking your live location right now, talk to me."
    ),
    FakeCallerPreset(
        label = "Office Cab",
        callerName = "Driver - Rajesh",
        phoneNumber = "+91 99001 22334",
        voiceScript = "Madam, I have reached the pickup point in front of the building. Please come out whenever ready."
    )
)

fun formatCallDuration(totalSeconds: Int): String {
    val mins = totalSeconds / 60
    val secs = totalSeconds % 60
    return String.format(Locale.US, "%02d:%02d", mins, secs)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FakeCallScreen(
    onNavigateBack: () -> Unit
) {
    val context = LocalContext.current
    var stage by remember { mutableStateOf(FakeCallStage.SETUP) }
    var selectedPreset by remember { mutableStateOf(DEFAULT_FAKE_CALLER_PRESETS.first()) }
    var customCallerName by remember { mutableStateOf(selectedPreset.callerName) }
    var customPhone by remember { mutableStateOf(selectedPreset.phoneNumber) }
    var delaySeconds by remember { mutableIntStateOf(0) }
    var countdownRemaining by remember { mutableIntStateOf(0) }
    var callDurationSeconds by remember { mutableIntStateOf(0) }
    var isMuted by remember { mutableStateOf(false) }
    var isSpeakerOn by remember { mutableStateOf(true) }

    // Manage device default ringtone safely
    val ringtone: Ringtone? = remember(context) {
        try {
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            RingtoneManager.getRingtone(context, uri)
        } catch (_: Exception) {
            null
        }
    }

    // Manage Android TextToSpeech for realistic voice when call is accepted
    var ttsReady by remember { mutableStateOf(false) }
    val tts = remember(context) {
        var instance: TextToSpeech? = null
        try {
            instance = TextToSpeech(context) { status ->
                if (status == TextToSpeech.SUCCESS) {
                    instance?.language = Locale("en", "IN")
                    ttsReady = true
                }
            }
        } catch (_: Exception) {
            // Ignore on devices/emulators without TTS engine
        }
        instance
    }

    DisposableEffect(Unit) {
        onDispose {
            try {
                ringtone?.stop()
            } catch (_: Exception) {}
            try {
                tts?.stop()
                tts?.shutdown()
            } catch (_: Exception) {}
        }
    }

    // Countdown timer before ringing
    LaunchedEffect(stage, countdownRemaining) {
        if (stage == FakeCallStage.COUNTDOWN) {
            if (countdownRemaining > 0) {
                delay(1000L)
                countdownRemaining -= 1
            } else {
                stage = FakeCallStage.RINGING
            }
        }
    }

    // Ringtone playback during RINGING stage
    LaunchedEffect(stage) {
        if (stage == FakeCallStage.RINGING) {
            try {
                ringtone?.play()
            } catch (_: Exception) {}
        } else {
            try {
                if (ringtone?.isPlaying == true) {
                    ringtone.stop()
                }
            } catch (_: Exception) {}
        }
    }

    // In-call timer and TTS voice prompt
    LaunchedEffect(stage) {
        if (stage == FakeCallStage.IN_CALL) {
            callDurationSeconds = 0
            if (ttsReady && isSpeakerOn) {
                try {
                    tts?.speak(
                        selectedPreset.voiceScript,
                        TextToSpeech.QUEUE_FLUSH,
                        null,
                        "journex_fake_call_voice"
                    )
                } catch (_: Exception) {}
            }
            while (stage == FakeCallStage.IN_CALL) {
                delay(1000L)
                callDurationSeconds += 1
            }
        } else {
            try {
                tts?.stop()
            } catch (_: Exception) {}
        }
    }

    when (stage) {
        FakeCallStage.SETUP, FakeCallStage.COUNTDOWN -> {
            Scaffold(
                topBar = {
                    AppTopBar(
                        title = "Safe Exit / Fake Call",
                        canNavigateBack = true,
                        onNavigateBack = {
                            stage = FakeCallStage.SETUP
                            onNavigateBack()
                        }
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
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Spacer(modifier = Modifier.height(4.dp))

                    Text(
                        text = "Discreet Escape Call",
                        style = MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp),
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Simulate a realistic incoming phone call to excuse yourself from uncomfortable or unsafe social situations.",
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    AppCard(internalPadding = 14.dp) {
                        Text(
                            text = "Caller Identity",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            DEFAULT_FAKE_CALLER_PRESETS.forEach { preset ->
                                FilterChip(
                                    selected = selectedPreset.label == preset.label,
                                    onClick = {
                                        selectedPreset = preset
                                        customCallerName = preset.callerName
                                        customPhone = preset.phoneNumber
                                    },
                                    label = { Text(preset.label) }
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        OutlinedTextField(
                            value = customCallerName,
                            onValueChange = { customCallerName = it },
                            label = { Text("Caller Name") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        OutlinedTextField(
                            value = customPhone,
                            onValueChange = { customPhone = it },
                            label = { Text("Caller Number") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    AppCard(internalPadding = 14.dp) {
                        Text(
                            text = "Trigger Delay",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        val delayOptions = listOf(0 to "Immediate", 10 to "10 sec", 30 to "30 sec", 60 to "60 sec")
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            delayOptions.forEach { (secs, label) ->
                                FilterChip(
                                    selected = delaySeconds == secs,
                                    onClick = { delaySeconds = secs },
                                    label = { Text(label) }
                                )
                            }
                        }
                    }

                    if (stage == FakeCallStage.COUNTDOWN) {
                        AppCard(
                            internalPadding = 16.dp,
                            containerColor = MaterialTheme.colorScheme.primaryContainer
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = Icons.Default.Timer,
                                        contentDescription = null,
                                        tint = PurplePrimary
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Column {
                                        Text(
                                            text = "Call incoming in ${countdownRemaining}s",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            text = "You can lock or lower your phone now.",
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                    }
                                }
                            }
                        }
                        SecondaryButton(
                            text = "Cancel Scheduled Call",
                            onClick = { stage = FakeCallStage.SETUP }
                        )
                    } else {
                        PrimaryButton(
                            text = if (delaySeconds == 0) "Trigger Fake Call Now" else "Schedule Fake Call (${delaySeconds}s)",
                            icon = Icons.Default.PhoneInTalk,
                            onClick = {
                                if (delaySeconds <= 0) {
                                    stage = FakeCallStage.RINGING
                                } else {
                                    countdownRemaining = delaySeconds
                                    stage = FakeCallStage.COUNTDOWN
                                }
                            }
                        )
                    }

                    Spacer(modifier = Modifier.height(16.dp))
                }
            }
        }

        FakeCallStage.RINGING -> {
            val infiniteTransition = rememberInfiniteTransition(label = "ring_pulse")
            val pulseScale by infiniteTransition.animateFloat(
                initialValue = 1.0f,
                targetValue = 1.16f,
                animationSpec = infiniteRepeatable(
                    animation = tween(700),
                    repeatMode = RepeatMode.Reverse
                ),
                label = "pulse_scale"
            )

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color(0xFF141824), Color(0xFF1F273D), Color(0xFF10131C))
                        )
                    )
                    .padding(horizontal = 28.dp, vertical = 48.dp)
            ) {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = "Incoming voice call",
                            color = Color(0xFFB0BEC5),
                            fontSize = 15.sp
                        )
                        Spacer(modifier = Modifier.height(28.dp))
                        Box(
                            modifier = Modifier
                                .size(110.dp)
                                .scale(pulseScale)
                                .clip(CircleShape)
                                .background(Color(0xFF2D3959)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Person,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(56.dp)
                            )
                        }
                        Spacer(modifier = Modifier.height(20.dp))
                        Text(
                            text = customCallerName.ifBlank { "Mom" },
                            color = Color.White,
                            fontSize = 30.sp,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Mobile  ${customPhone.ifBlank { "+91 98765 43210" }}",
                            color = Color(0xFFCFD8DC),
                            fontSize = 15.sp
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CallCircleAction(
                            icon = Icons.Default.CallEnd,
                            label = "Decline",
                            backgroundColor = EmergencyRed,
                            onClick = {
                                stage = FakeCallStage.SETUP
                                onNavigateBack()
                            }
                        )
                        CallCircleAction(
                            icon = Icons.Default.Call,
                            label = "Accept",
                            backgroundColor = GuardianTeal,
                            onClick = {
                                stage = FakeCallStage.IN_CALL
                            }
                        )
                    }
                }
            }
        }

        FakeCallStage.IN_CALL -> {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color(0xFF141824), Color(0xFF1C2336), Color(0xFF10131C))
                        )
                    )
                    .padding(horizontal = 28.dp, vertical = 48.dp)
            ) {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = formatCallDuration(callDurationSeconds),
                            color = Color(0xFF80CBC4),
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Medium
                        )
                        Spacer(modifier = Modifier.height(24.dp))
                        Box(
                            modifier = Modifier
                                .size(96.dp)
                                .clip(CircleShape)
                                .background(Color(0xFF2D3959)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Person,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(48.dp)
                            )
                        }
                        Spacer(modifier = Modifier.height(16.dp))
                        Text(
                            text = customCallerName.ifBlank { "Mom" },
                            color = Color.White,
                            fontSize = 28.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = customPhone.ifBlank { "+91 98765 43210" },
                            color = Color(0xFFB0BEC5),
                            fontSize = 14.sp
                        )
                    }

                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(28.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly
                        ) {
                            InCallToggleButton(
                                icon = Icons.Default.MicOff,
                                label = "Mute",
                                active = isMuted,
                                onClick = { isMuted = !isMuted }
                            )
                            InCallToggleButton(
                                icon = Icons.Default.Dialpad,
                                label = "Keypad",
                                active = false,
                                onClick = {}
                            )
                            InCallToggleButton(
                                icon = Icons.AutoMirrored.Filled.VolumeUp,
                                label = "Speaker",
                                active = isSpeakerOn,
                                onClick = { isSpeakerOn = !isSpeakerOn }
                            )
                        }

                        CallCircleAction(
                            icon = Icons.Default.CallEnd,
                            label = "End Call",
                            backgroundColor = EmergencyRed,
                            onClick = {
                                stage = FakeCallStage.SETUP
                                onNavigateBack()
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CallCircleAction(
    icon: ImageVector,
    label: String,
    backgroundColor: Color,
    onClick: () -> Unit
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier = Modifier
                .size(68.dp)
                .clip(CircleShape)
                .background(backgroundColor)
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = Color.White,
                modifier = Modifier.size(30.dp)
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = label,
            color = Color.White,
            fontSize = 13.sp
        )
    }
}

@Composable
private fun InCallToggleButton(
    icon: ImageVector,
    label: String,
    active: Boolean,
    onClick: () -> Unit
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier = Modifier
                .size(56.dp)
                .clip(RoundedCornerShape(28.dp))
                .background(if (active) Color.White.copy(alpha = 0.28f) else Color.White.copy(alpha = 0.10f))
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = Color.White,
                modifier = Modifier.size(24.dp)
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = label,
            color = Color(0xFFCFD8DC),
            fontSize = 12.sp
        )
    }
}
