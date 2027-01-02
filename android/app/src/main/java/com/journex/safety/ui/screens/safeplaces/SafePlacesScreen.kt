package com.journex.safety.ui.screens.safeplaces

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Directions
import androidx.compose.material.icons.filled.LocalHospital
import androidx.compose.material.icons.filled.LocalPolice
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Train
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import com.journex.safety.data.repository.OverpassSafePlacesRepository
import com.journex.safety.data.repository.SafePlaceCategory
import com.journex.safety.data.repository.SafePlaceResult
import com.journex.safety.location.RealLocationManager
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
import com.journex.safety.ui.theme.WarningAmber
import com.journex.safety.ui.theme.WarningAmberContainer
import com.journex.safety.utils.PermissionUtils
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

data class FallbackSafePlace(
    val id: String,
    val name: String,
    val category: SafePlaceCategory,
    val subtitle: String,
    val mapQuery: String,
    val phone: String
)

private val FALLBACK_SAFE_PLACES = listOf(
    FallbackSafePlace(
        "fallback_police",
        "Nearest Police Station",
        SafePlaceCategory.POLICE,
        "National Emergency: 112 • Women Helpline: 1091",
        "police station near me",
        "112"
    ),
    FallbackSafePlace(
        "fallback_hospital",
        "Nearest 24/7 Hospital / ER",
        SafePlaceCategory.HOSPITAL,
        "Ambulance Helpline: 108 • Open Map for Nearest ER",
        "hospital emergency near me",
        "108"
    ),
    FallbackSafePlace(
        "fallback_transit",
        "Women Helpline & Transit Hub",
        SafePlaceCategory.TRANSIT,
        "Women Helpline: 1091 • Find Nearby Metro / Bus Hub",
        "metro or bus station near me",
        "1091"
    )
)

private fun categoryIcon(category: SafePlaceCategory): ImageVector = when (category) {
    SafePlaceCategory.POLICE -> Icons.Default.LocalPolice
    SafePlaceCategory.HOSPITAL -> Icons.Default.LocalHospital
    SafePlaceCategory.TRANSIT -> Icons.Default.Train
}

@SuppressLint("MissingPermission")
private suspend fun fetchCurrentLatLng(context: android.content.Context): Pair<Double, Double>? {
    if (!PermissionUtils.hasLocationPermission(context) || !RealLocationManager.isLocationEnabled(context)) {
        return null
    }
    val client = LocationServices.getFusedLocationProviderClient(context)
    return suspendCancellableCoroutine { cont ->
        val cts = CancellationTokenSource()
        cont.invokeOnCancellation { cts.cancel() }
        client.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, cts.token)
            .addOnSuccessListener { loc ->
                if (loc != null) {
                    cont.resume(loc.latitude to loc.longitude)
                } else {
                    client.lastLocation
                        .addOnSuccessListener { last ->
                            if (last != null) cont.resume(last.latitude to last.longitude)
                            else cont.resume(null)
                        }
                        .addOnFailureListener { cont.resume(null) }
                }
            }
            .addOnFailureListener { cont.resume(null) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SafePlacesScreen(
    onNavigateBack: () -> Unit
) {
    val context = LocalContext.current
    val repository = remember {
        OverpassSafePlacesRepository(
            isNetworkAvailable = { PermissionUtils.isNetworkConnected(context) }
        )
    }

    var isLoading by remember { mutableStateOf(true) }
    var statusNotice by remember { mutableStateOf<String?>(null) }
    var nearbyPlaces by remember { mutableStateOf<List<SafePlaceResult>>(emptyList()) }
    var selectedCategory by remember { mutableStateOf<SafePlaceCategory?>(null) }
    var refreshTrigger by remember { mutableStateOf(0) }

    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    LaunchedEffect(refreshTrigger) {
        isLoading = true
        statusNotice = null
        val coords = fetchCurrentLatLng(context)
        if (coords == null) {
            isLoading = false
            statusNotice = "GPS location unavailable. Showing national emergency helplines & quick map search."
            return@LaunchedEffect
        }

        val result = repository.fetchNearbySafePlaces(coords.first, coords.second)
        isLoading = false
        result.onSuccess { places ->
            nearbyPlaces = places
            if (places.isEmpty()) {
                statusNotice = "No mapped OpenStreetMap safe places within 5 km. Showing emergency helplines."
            }
        }.onFailure { err ->
            statusNotice = err.message ?: "Unable to fetch nearby safe places. Showing emergency helplines."
        }
    }

    val filteredNearby = remember(nearbyPlaces, selectedCategory) {
        if (selectedCategory == null) nearbyPlaces
        else nearbyPlaces.filter { it.category == selectedCategory }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            AppTopBar(
                title = "Safe Places Directory",
                canNavigateBack = true,
                onNavigateBack = onNavigateBack,
                actions = {
                    IconButton(onClick = { refreshTrigger += 1 }) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "Refresh Nearby Safe Places",
                            tint = PurplePrimary
                        )
                    }
                }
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
                        text = "Nearby 24/7 Safe Havens",
                        style = MaterialTheme.typography.titleLarge.copy(fontSize = 19.sp),
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Live OpenStreetMap police stations, hospitals, and transit hubs within 5 km.",
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            item {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    FilterChip(
                        selected = selectedCategory == null,
                        onClick = { selectedCategory = null },
                        label = { Text("All (${nearbyPlaces.size})") }
                    )
                    SafePlaceCategory.entries.forEach { cat ->
                        val count = nearbyPlaces.count { it.category == cat }
                        FilterChip(
                            selected = selectedCategory == cat,
                            onClick = { selectedCategory = cat },
                            label = { Text("${cat.label} ($count)") }
                        )
                    }
                }
            }

            if (isLoading) {
                item {
                    AppCard(internalPadding = 16.dp) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(
                                text = "Scanning nearby police stations, hospitals & transit hubs...",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }
            }

            statusNotice?.let { notice ->
                item {
                    AppCard(
                        internalPadding = 12.dp,
                        containerColor = WarningAmberContainer
                    ) {
                        Text(
                            text = notice,
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                            color = WarningAmber,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }

            if (filteredNearby.isNotEmpty()) {
                items(filteredNearby, key = { "${it.category.name}_${it.id}" }) { place ->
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
                                    imageVector = categoryIcon(place.category),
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
                                    text = "${place.formattedDistance()} • ${place.address}",
                                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            StatusBadge(
                                text = place.category.label,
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
                                    } catch (_: Exception) {
                                        scope.launch {
                                            snackbarHostState.showSnackbar("Unable to open phone dialer on this device.")
                                        }
                                    }
                                }
                            )

                            PrimaryButton(
                                text = "Navigate",
                                icon = Icons.Default.Directions,
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    try {
                                        val geoUri = Uri.parse(
                                            "geo:${place.latitude},${place.longitude}?q=${place.latitude},${place.longitude}(${Uri.encode(place.name)})"
                                        )
                                        context.startActivity(Intent(Intent.ACTION_VIEW, geoUri))
                                    } catch (_: Exception) {
                                        scope.launch {
                                            snackbarHostState.showSnackbar("No maps application found to navigate.")
                                        }
                                    }
                                }
                            )
                        }
                    }
                }
            } else if (!isLoading) {
                items(FALLBACK_SAFE_PLACES, key = { it.id }) { place ->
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
                                    imageVector = categoryIcon(place.category),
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
                                text = place.category.label,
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
                                    } catch (_: Exception) {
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
                                        context.startActivity(Intent(Intent.ACTION_VIEW, geoUri))
                                    } catch (_: Exception) {
                                        scope.launch {
                                            snackbarHostState.showSnackbar("No maps application found to search nearby safe places.")
                                        }
                                    }
                                }
                            )
                        }
                    }
                }
            }

            item {
                Spacer(modifier = Modifier.height(10.dp))
            }
        }
    }
}
