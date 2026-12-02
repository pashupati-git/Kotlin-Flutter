package com.fourteenzones.serveeasy.feature.bookings.ui.map

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fourteenzones.serveeasy.core.domain.model.BookingStatus
import com.fourteenzones.serveeasy.feature.bookings.ui.components.BookingStatusBadge
import com.google.android.gms.maps.model.BitmapDescriptorFactory
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.LatLng
import com.google.maps.android.compose.GoogleMap
import com.google.maps.android.compose.MapProperties
import com.google.maps.android.compose.MapUiSettings
import com.google.maps.android.compose.Marker
import com.google.maps.android.compose.MarkerState
import com.google.maps.android.compose.rememberCameraPositionState

@Composable
fun BookingsMapRoute(
    onBack: () -> Unit,
    onOpenBookingDetail: (String) -> Unit,
    onStopLocationSharing: () -> Unit,
    viewModel: BookingsMapViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    BookingsMapScreen(
        uiState = uiState,
        onBack = onBack,
        onSelectBooking = viewModel::selectBooking,
        onOpenBookingDetail = onOpenBookingDetail,
        onStopLocationSharing = onStopLocationSharing,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BookingsMapScreen(
    uiState: BookingsMapUiState,
    onBack: () -> Unit,
    onSelectBooking: (String?) -> Unit,
    onOpenBookingDetail: (String) -> Unit,
    onStopLocationSharing: () -> Unit,
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val lifecycleOwner = LocalLifecycleOwner.current

    fun checkPermissionGranted(): Boolean =
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ACCESS_COARSE_LOCATION,
            ) == PackageManager.PERMISSION_GRANTED

    var hasLocationPermission by remember { mutableStateOf(checkPermissionGranted()) }
    var askedOnce by rememberSaveable { mutableStateOf(false) }
    var permanentlyDenied by remember { mutableStateOf(false) }

    val permissionLauncher =
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.RequestMultiplePermissions(),
        ) { grants ->
            val granted =
                grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
                    grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
            hasLocationPermission = granted
            askedOnce = true
            if (!granted && activity != null) {
                val shouldShowRationale =
                    ActivityCompat.shouldShowRequestPermissionRationale(
                        activity,
                        Manifest.permission.ACCESS_FINE_LOCATION,
                    )
                permanentlyDenied = !shouldShowRationale
            } else {
                permanentlyDenied = false
            }
        }

    // Re-check permission if the user returns from App Settings
    DisposableEffect(lifecycleOwner) {
        val observer =
            LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) {
                    hasLocationPermission = checkPermissionGranted()
                    if (hasLocationPermission) permanentlyDenied = false
                }
            }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(Unit) {
        if (!hasLocationPermission && !askedOnce) {
            permissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION,
                ),
            )
        }
    }

    val initialLatLng =
        uiState.todayBookings.firstOrNull()?.let {
            LatLng(it.latitude, it.longitude)
        } ?: LatLng(27.7000, 85.3240) // Kathmandu default center

    val cameraPositionState =
        rememberCameraPositionState {
            position = CameraPosition.fromLatLngZoom(initialLatLng, 12.5f)
        }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Today's Map (${uiState.todayBookings.size})") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
    ) { innerPadding ->
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
        ) {
            GoogleMap(
                modifier = Modifier.fillMaxSize(),
                cameraPositionState = cameraPositionState,
                properties = MapProperties(isMyLocationEnabled = hasLocationPermission),
                uiSettings =
                    MapUiSettings(
                        myLocationButtonEnabled = hasLocationPermission,
                        zoomControlsEnabled = true,
                    ),
                onMapClick = { onSelectBooking(null) },
            ) {
                uiState.todayBookings.forEach { booking ->
                    val markerState =
                        remember(booking.id, booking.latitude, booking.longitude) {
                            MarkerState(position = LatLng(booking.latitude, booking.longitude))
                        }
                    Marker(
                        state = markerState,
                        title = booking.customerName,
                        snippet = "${booking.serviceName} · ${booking.status.displayName}",
                        icon = BitmapDescriptorFactory.defaultMarker(booking.status.markerHue()),
                        onClick = {
                            onSelectBooking(booking.id)
                            false
                        },
                    )
                }
            }

            Column(
                modifier =
                    Modifier
                        .align(Alignment.TopCenter)
                        .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (!hasLocationPermission) {
                    Card(
                        colors =
                            CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
                            ),
                    ) {
                        Row(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Default.MyLocation, contentDescription = null)
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text =
                                    if (permanentlyDenied) {
                                        "Location permission was denied. Enable it in Settings to show your live position."
                                    } else {
                                        "Allow location access to display your field position alongside bookings."
                                    },
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(
                                onClick = {
                                    if (permanentlyDenied) {
                                        val intent =
                                            Intent(
                                                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                                Uri.fromParts("package", context.packageName, null),
                                            )
                                        context.startActivity(intent)
                                    } else {
                                        permissionLauncher.launch(
                                            arrayOf(
                                                Manifest.permission.ACCESS_FINE_LOCATION,
                                                Manifest.permission.ACCESS_COARSE_LOCATION,
                                            ),
                                        )
                                    }
                                },
                            ) {
                                Text(if (permanentlyDenied) "Settings" else "Allow")
                            }
                        }
                    }
                }

                uiState.activeLocationBookingId?.let { activeId ->
                    Card(
                        colors =
                            CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                            ),
                    ) {
                        Row(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Default.LocationOn, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Sharing GPS for $activeId",
                                style = MaterialTheme.typography.labelLarge,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = onStopLocationSharing) {
                                Text("Stop")
                            }
                        }
                    }
                }
            }

            uiState.selectedBooking?.let { selected ->
                ElevatedCard(
                    modifier =
                        Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .padding(16.dp),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = selected.customerName,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                            )
                            BookingStatusBadge(status = selected.status)
                        }
                        Text(
                            text = "${selected.serviceName} · ${selected.slotLabel}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = selected.address,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Button(
                            onClick = { onOpenBookingDetail(selected.id) },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Open Booking Detail")
                        }
                    }
                }
            }
        }
    }
}

private fun BookingStatus.markerHue(): Float =
    when (this) {
        BookingStatus.PENDING -> BitmapDescriptorFactory.HUE_ORANGE
        BookingStatus.CONFIRMED -> BitmapDescriptorFactory.HUE_AZURE
        BookingStatus.IN_PROGRESS -> BitmapDescriptorFactory.HUE_CYAN
        BookingStatus.COMPLETED -> BitmapDescriptorFactory.HUE_GREEN
        BookingStatus.CANCELLED -> BitmapDescriptorFactory.HUE_RED
    }
