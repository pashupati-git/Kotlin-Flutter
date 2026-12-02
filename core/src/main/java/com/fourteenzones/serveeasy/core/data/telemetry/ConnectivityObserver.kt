package com.fourteenzones.serveeasy.core.data.telemetry

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Observes real-time device network connectivity via [ConnectivityManager.NetworkCallback].
 * Feeds both the native offline banner and the Flutter header [EventChannel] stream.
 */
interface ConnectivityObserver {
    val isOnline: StateFlow<Boolean>

    /** Optional debug/mock override to simulate offline mode without toggling airplane mode. */
    fun setSimulatedOffline(offline: Boolean)

    fun isSimulatedOffline(): Boolean
}

@Singleton
class AndroidConnectivityObserver
    @Inject
    constructor(
        @ApplicationContext context: Context,
    ) : ConnectivityObserver {
        private val connectivityManager =
            context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager

        @Volatile
        private var simulatedOffline = false

        private val systemOnlineState = MutableStateFlow(checkCurrentConnectivity())
        private val effectiveOnlineState = MutableStateFlow(systemOnlineState.value)
        override val isOnline: StateFlow<Boolean> = effectiveOnlineState.asStateFlow()

        init {
            registerCallback()
        }

        override fun setSimulatedOffline(offline: Boolean) {
            simulatedOffline = offline
            recomputeEffectiveOnline()
        }

        override fun isSimulatedOffline(): Boolean = simulatedOffline

        private fun registerCallback() {
            val manager = connectivityManager ?: return
            val request =
                NetworkRequest.Builder()
                    .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    .build()

            runCatching {
                manager.registerNetworkCallback(
                    request,
                    object : ConnectivityManager.NetworkCallback() {
                        override fun onAvailable(network: Network) {
                            systemOnlineState.value = true
                            recomputeEffectiveOnline()
                        }

                        override fun onLost(network: Network) {
                            systemOnlineState.value = checkCurrentConnectivity()
                            recomputeEffectiveOnline()
                        }

                        override fun onCapabilitiesChanged(
                            network: Network,
                            networkCapabilities: NetworkCapabilities,
                        ) {
                            val hasInternet =
                                networkCapabilities.hasCapability(
                                    NetworkCapabilities.NET_CAPABILITY_INTERNET,
                                )
                            systemOnlineState.value = hasInternet
                            recomputeEffectiveOnline()
                        }
                    },
                )
            }
        }

        private fun checkCurrentConnectivity(): Boolean {
            val manager = connectivityManager ?: return true
            val activeNetwork = manager.activeNetwork ?: return false
            val capabilities = manager.getNetworkCapabilities(activeNetwork) ?: return false
            return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        }

        private fun recomputeEffectiveOnline() {
            effectiveOnlineState.value = !simulatedOffline && systemOnlineState.value
        }
    }
