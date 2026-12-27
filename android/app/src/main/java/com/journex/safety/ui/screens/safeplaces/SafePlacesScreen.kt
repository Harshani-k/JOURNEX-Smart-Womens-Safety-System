package com.journex.safety.ui.screens.safeplaces

import android.content.Intent
import android.net.Uri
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Directions
import androidx.compose.material.icons.filled.LocalHospital
import androidx.compose.material.icons.filled.LocalPolice
import androidx.compose.material.icons.filled.Train
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.journex.safety.ui.components.AppCard
import com.journex.safety.ui.components.AppDimens
import com.journex.safety.ui.components.AppTopBar
import com.journex.safety.ui.components.PrimaryButton
import com.journex.safety.ui.components.SecondaryButton
import com.journex.safety.ui.components.StatusBadge
import com.journex.safety.ui.theme.GuardianTeal
import com.journex.safety.ui.theme.GuardianTealContainer
import com.journex.safety.ui.theme.LavenderSurface
import com.journex.safety.ui.theme.PurplePrimary
import kotlinx.coroutines.launch

data class SafePlace(
    val id: String,
    val name: String,
    val category: String,
    val subtitle: String,
    val mapQuery: String,
    val phone: String,
    val icon: ImageVector
)

@Composable
fun SafePlacesScreen(
    onNavigateBack: () -> Unit
) {
    val context = LocalContext.current
    val safePlaces = listOf(
        SafePlace(
            "1",
            "Nearest Police Station",
            "Police & Women's Desk",
            "National Emergency: 112 • Women Helpline: 1091",
            "police station near me",
            "112",
            Icons.Default.LocalPolice
        ),
        SafePlace(
            "2",
            "Nearest 24/7 Hospital / ER",
            "Medical Emergency",
            "Ambulance Helpline: 108 • Open Map for Nearest ER",
            "hospital emergency near me",
            "108",
            Icons.Default.LocalHospital
        ),
        SafePlace(
            "3",
            "Women Helpline & Transit Hub",
            "Support & Transit",
            "Women Helpline: 1091 • Find Nearby Metro / Bus Hub",
            "metro or bus station near me",
            "1091",
            Icons.Default.Train
        )
    )

    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            AppTopBar(
                title = "Safe Places Directory",
                canNavigateBack = true,
                onNavigateBack = onNavigateBack
            )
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
            item {
                Spacer(modifier = Modifier.height(2.dp))
                Column {
                    Text(
                        text = "Nearby 24/7 Verified Safe Havens",
                        style = MaterialTheme.typography.titleLarge.copy(fontSize = 19.sp),
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Turn-by-turn routing and emergency helplines to verified safe zones in your vicinity.",
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            items(safePlaces) { place ->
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
                                imageVector = place.icon,
                                contentDescription = place.name,
                                tint = GuardianTeal,
                                modifier = Modifier.size(20.dp)
                            )
                        }

                        Spacer(modifier = Modifier.width(12.dp))

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = place.name,
                                style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp),
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = place.subtitle,
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        StatusBadge(
                            text = place.category,
                            containerColor = LavenderSurface,
                            contentColor = PurplePrimary
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SecondaryButton(
                            text = "Dial ${place.phone}",
                            icon = Icons.Default.Call,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                try {
                                    val dialIntent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:${place.phone}"))
                                    context.startActivity(dialIntent)
                                } catch (e: Exception) {
                                    scope.launch {
                                        snackbarHostState.showSnackbar("Unable to open phone dialer on this device.")
                                    }
                                }
                            }
                        )

                        PrimaryButton(
                            text = "Find Nearby",
                            icon = Icons.Default.Directions,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                try {
                                    val geoUri = Uri.parse("geo:0,0?q=${Uri.encode(place.mapQuery)}")
                                    val mapIntent = Intent(Intent.ACTION_VIEW, geoUri)
                                    context.startActivity(mapIntent)
                                } catch (e: Exception) {
                                    scope.launch {
                                        snackbarHostState.showSnackbar("No maps application found to search nearby safe places.")
                                    }
                                }
                            }
                        )
                    }
                }
            }

            item {
                Spacer(modifier = Modifier.height(10.dp))
            }
        }
    }
}
