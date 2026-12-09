package com.fourteenzones.serveeasy

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.fourteenzones.serveeasy.core.data.security.TokenManager
import com.fourteenzones.serveeasy.core.data.sync.AppForegroundNotice
import com.fourteenzones.serveeasy.core.data.sync.ForegroundEventBus
import com.fourteenzones.serveeasy.core.domain.usecase.ObserveSessionUseCase
import com.fourteenzones.serveeasy.feature.bookings.ui.bookings.BookingListRoute
import com.fourteenzones.serveeasy.feature.bookings.ui.dashboard.DashboardRoute
import com.fourteenzones.serveeasy.feature.bookings.ui.detail.BookingDetailRoute
import com.fourteenzones.serveeasy.feature.bookings.ui.detail.BookingDetailViewModel
import com.fourteenzones.serveeasy.feature.bookings.ui.login.LoginRoute
import com.fourteenzones.serveeasy.feature.bookings.ui.map.BookingsMapRoute
import com.fourteenzones.serveeasy.feature.bookings.ui.theme.ServeEasyTheme
import com.fourteenzones.serveeasy.flutter.FlutterBridgeManager
import com.fourteenzones.serveeasy.flutter.FlutterCatalogueActivity
import com.fourteenzones.serveeasy.location.LocationSharingService
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import javax.inject.Inject

/**
 * Single-activity Compose host handling:
 * - Encrypted session gate (survives process death & app restart)
 * - 401 forced sign-out return to Login
 * - Deep links `serveeasy-ops://bookings/{id}` from foreground, background, and cold start
 * - Launching the cached Flutter Service Catalogue activity
 * - Android 13+ `POST_NOTIFICATIONS` permission prompt
 */
@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject lateinit var tokenManager: TokenManager

    @Inject lateinit var observeSessionUseCase: ObserveSessionUseCase

    @Inject lateinit var flutterBridgeManager: FlutterBridgeManager

    @Inject lateinit var foregroundEventBus: ForegroundEventBus

    private val deepLinkBookingId = MutableStateFlow<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        extractBookingDeepLink(intent)?.let { deepLinkBookingId.value = it }

        // Warm up the cached FlutterEngine once the main thread is idle after the first native frame
        Looper.myQueue().addIdleHandler {
            flutterBridgeManager.getOrCreateCachedEngine(applicationContext)
            false
        }

        setContent {
            ServeEasyTheme {
                ServeEasyAppRoot(
                    tokenManager = tokenManager,
                    observeSessionUseCase = observeSessionUseCase,
                    flutterBridgeManager = flutterBridgeManager,
                    foregroundEventBus = foregroundEventBus,
                    deepLinkBookingIdFlow = deepLinkBookingId,
                    onConsumeDeepLink = { deepLinkBookingId.value = null },
                    onStartLocationSharing = { bookingId ->
                        LocationSharingService.start(this, bookingId)
                    },
                    onStopLocationSharing = {
                        LocationSharingService.stop(this)
                    },
                    onOpenFlutterCatalogue = {
                        startActivity(FlutterCatalogueActivity.createIntent(this))
                    },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        extractBookingDeepLink(intent)?.let { deepLinkBookingId.value = it }
    }

    private fun extractBookingDeepLink(intent: Intent?): String? {
        val data: Uri? = intent?.data
        if (data != null && data.scheme == "serveeasy-ops" && data.host == "bookings") {
            return data.lastPathSegment?.takeIf { it.isNotBlank() }
        }
        // Fallback for Firebase Console notification+data pushes launched by system tray on tap
        return intent?.getStringExtra("booking_id")?.takeIf { it.isNotBlank() }
    }
}

private object Routes {
    const val LOGIN = "login"
    const val DASHBOARD = "dashboard"
    const val BOOKINGS = "bookings"
    const val MAP = "map"
    const val BOOKING_DETAIL = "bookings/{${BookingDetailViewModel.ARG_BOOKING_ID}}"

    fun bookingDetail(id: String): String = "bookings/$id"
}

@Composable
private fun ServeEasyAppRoot(
    tokenManager: TokenManager,
    observeSessionUseCase: ObserveSessionUseCase,
    flutterBridgeManager: FlutterBridgeManager,
    foregroundEventBus: ForegroundEventBus,
    deepLinkBookingIdFlow: MutableStateFlow<String?>,
    onConsumeDeepLink: () -> Unit,
    onStartLocationSharing: (String) -> Unit,
    onStopLocationSharing: () -> Unit,
    onOpenFlutterCatalogue: () -> Unit,
) {
    val isHydrated by tokenManager.isHydrated.collectAsStateWithLifecycle()
    val session by observeSessionUseCase().collectAsStateWithLifecycle(initialValue = tokenManager.getCurrentSession())
    val pendingDeepLink by deepLinkBookingIdFlow.collectAsStateWithLifecycle()
    val context = LocalContext.current

    var authBannerMessage by rememberSaveable { mutableStateOf<String?>(null) }
    var dashboardRefreshSignal by remember { mutableIntStateOf(0) }
    var activeForegroundNotice by remember { mutableStateOf<AppForegroundNotice?>(null) }
    var pendingLocationBookingId by rememberSaveable { mutableStateOf<String?>(null) }

    val notificationPermissionLauncher =
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.RequestPermission(),
        ) { _ -> }

    val locationPermissionLauncher =
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.RequestMultiplePermissions(),
        ) { grants ->
            val granted =
                grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
                    grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
            val targetBookingId = pendingLocationBookingId
            pendingLocationBookingId = null
            if (granted && targetBookingId != null) {
                onStartLocationSharing(targetBookingId)
            } else if (!granted && targetBookingId != null) {
                activeForegroundNotice =
                    AppForegroundNotice(
                        title = "Location Permission Needed",
                        message = "Booking $targetBookingId is In Progress, but GPS sharing requires location permission.",
                        bookingId = targetBookingId,
                        isUrgent = true,
                    )
            }
        }

    val startLocationWithPermission: (String) -> Unit = { bookingId ->
        val hasFine =
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ACCESS_FINE_LOCATION,
            ) == PackageManager.PERMISSION_GRANTED
        val hasCoarse =
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ACCESS_COARSE_LOCATION,
            ) == PackageManager.PERMISSION_GRANTED
        if (hasFine || hasCoarse) {
            onStartLocationSharing(bookingId)
        } else {
            pendingLocationBookingId = bookingId
            locationPermissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION,
                ),
            )
        }
    }

    // Collect in-app foreground notices (FCM push, offline sync completion, location ping)
    LaunchedEffect(Unit) {
        foregroundEventBus.notices.collect { notice ->
            activeForegroundNotice = notice
        }
    }

    LaunchedEffect(activeForegroundNotice) {
        if (activeForegroundNotice != null) {
            delay(4_500L)
            activeForegroundNotice = null
        }
    }

    // Refresh native dashboard whenever a service is saved in the Flutter module
    LaunchedEffect(Unit) {
        flutterBridgeManager.serviceSavedSignals.collect {
            dashboardRefreshSignal++
        }
    }

    // Listen for global 401 sign-outs triggered by OkHttp Interceptor / Authenticator
    LaunchedEffect(Unit) {
        observeSessionUseCase.observeUnauthorizedSignOuts().collect { reason ->
            authBannerMessage = reason
            onStopLocationSharing()
        }
    }

    if (!isHydrated) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }

    val navController = rememberNavController()
    val startDestination = if (session != null) Routes.DASHBOARD else Routes.LOGIN

    // Keep navigation synchronized with active session (process death restore + 401 sign-out)
    LaunchedEffect(session) {
        val currentRoute = navController.currentBackStackEntry?.destination?.route
        if (session == null && currentRoute != Routes.LOGIN) {
            navController.navigate(Routes.LOGIN) {
                popUpTo(0) { inclusive = true }
            }
        } else if (session != null && currentRoute == Routes.LOGIN) {
            authBannerMessage = null
            navController.navigate(Routes.DASHBOARD) {
                popUpTo(Routes.LOGIN) { inclusive = true }
            }
        }
    }

    // Handle deep links serveeasy-ops://bookings/{id} once authenticated
    LaunchedEffect(session, pendingDeepLink) {
        val targetId = pendingDeepLink
        if (session != null && !targetId.isNullOrBlank()) {
            onConsumeDeepLink()
            navController.navigate(Routes.bookingDetail(targetId)) {
                launchSingleTop = true
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        NavHost(
            navController = navController,
            startDestination = startDestination,
        ) {
            composable(Routes.LOGIN) {
                LoginRoute(
                    externalMessage = authBannerMessage,
                    onLoginSuccess = {
                        authBannerMessage = null
                        navController.navigate(Routes.DASHBOARD) {
                            popUpTo(Routes.LOGIN) { inclusive = true }
                        }
                    },
                )
            }

            composable(Routes.DASHBOARD) {
                DashboardRoute(
                    onOpenBookings = { navController.navigate(Routes.BOOKINGS) },
                    onOpenMap = { navController.navigate(Routes.MAP) },
                    onOpenServiceCatalogue = onOpenFlutterCatalogue,
                    onOpenBookingDetail = { id -> navController.navigate(Routes.bookingDetail(id)) },
                    onStopLocationSharing = onStopLocationSharing,
                    onRequestNotificationPermission = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            val granted =
                                ContextCompat.checkSelfPermission(
                                    context,
                                    Manifest.permission.POST_NOTIFICATIONS,
                                ) == PackageManager.PERMISSION_GRANTED
                            if (!granted) {
                                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        }
                    },
                    refreshSignal = dashboardRefreshSignal,
                )
            }

            composable(Routes.BOOKINGS) {
                BookingListRoute(
                    onBack = { navController.popBackStack() },
                    onOpenBookingDetail = { id -> navController.navigate(Routes.bookingDetail(id)) },
                    onBookingStatusChangedToInProgress = startLocationWithPermission,
                    onBookingStatusStoppedSharing = { onStopLocationSharing() },
                )
            }

            composable(Routes.MAP) {
                BookingsMapRoute(
                    onBack = { navController.popBackStack() },
                    onOpenBookingDetail = { id -> navController.navigate(Routes.bookingDetail(id)) },
                    onStopLocationSharing = onStopLocationSharing,
                )
            }

            composable(
                route = Routes.BOOKING_DETAIL,
                arguments =
                    listOf(
                        navArgument(BookingDetailViewModel.ARG_BOOKING_ID) {
                            type = NavType.StringType
                        },
                    ),
            ) {
                BookingDetailRoute(
                    onBack = { navController.popBackStack() },
                    onMovedToInProgress = startLocationWithPermission,
                    onMovedOutOfInProgress = { onStopLocationSharing() },
                )
            }
        }

        AnimatedVisibility(
            visible = activeForegroundNotice != null && session != null,
            enter = slideInVertically { -it } + fadeIn(),
            exit = slideOutVertically { -it } + fadeOut(),
            modifier =
                Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
        ) {
            activeForegroundNotice?.let { notice ->
                val containerColor =
                    if (notice.isUrgent) {
                        MaterialTheme.colorScheme.errorContainer
                    } else {
                        MaterialTheme.colorScheme.primaryContainer
                    }
                val contentColor =
                    if (notice.isUrgent) {
                        MaterialTheme.colorScheme.onErrorContainer
                    } else {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    }
                ElevatedCard(
                    colors = CardDefaults.elevatedCardColors(containerColor = containerColor),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.NotificationsActive,
                            contentDescription = null,
                            tint = contentColor,
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = notice.title,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = contentColor,
                            )
                            Text(
                                text = notice.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = contentColor,
                            )
                        }
                        notice.bookingId?.let { id ->
                            TextButton(
                                onClick = {
                                    activeForegroundNotice = null
                                    navController.navigate(Routes.bookingDetail(id)) {
                                        launchSingleTop = true
                                    }
                                },
                            ) {
                                Text("View", color = contentColor, fontWeight = FontWeight.SemiBold)
                            }
                        }
                        IconButton(onClick = { activeForegroundNotice = null }) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Dismiss",
                                tint = contentColor,
                            )
                        }
                    }
                }
            }
        }
    }
}
