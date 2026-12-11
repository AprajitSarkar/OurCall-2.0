package com.example.p2p

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

enum class ConnectivityBannerState {
    HIDDEN,
    OFFLINE,
    ONLINE_RECOVERED
}

/**
 * Monitors real-time Android internet connectivity using ConnectivityManager.registerDefaultNetworkCallback.
 * - Shows OFFLINE immediately when internet drops.
 * - Automatically transitions to ONLINE_RECOVERED when internet returns, invokes [onNetworkRestored],
 *   and auto-hides after 2 seconds without requiring any manual refresh.
 */
class NetworkConnectivityMonitor(
    context: Context,
    private val onNetworkRestored: () -> Unit
) {
    private val connectivityManager =
        context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _isOnline = MutableStateFlow(checkCurrentlyOnline())
    val isOnline: StateFlow<Boolean> = _isOnline.asStateFlow()

    private val _bannerState = MutableStateFlow(
        if (_isOnline.value) ConnectivityBannerState.HIDDEN else ConnectivityBannerState.OFFLINE
    )
    val bannerState: StateFlow<ConnectivityBannerState> = _bannerState.asStateFlow()

    @Volatile
    private var wasOffline: Boolean = !_isOnline.value
    private var hideOnlineJob: Job? = null
    private var networkLostDebounceJob: Job? = null

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            networkLostDebounceJob?.cancel()
            evaluateConnectivity()
        }

        override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
            val online = hasValidatedInternet(networkCapabilities)
            if (online) {
                networkLostDebounceJob?.cancel()
                handleOnlineTransition()
            } else {
                scheduleOfflineCheck()
            }
        }

        override fun onLost(network: Network) {
            // Brief debounce avoids false offline flashes when switching seamlessly between Wi-Fi and cellular
            scheduleOfflineCheck()
        }

        override fun onUnavailable() {
            scheduleOfflineCheck()
        }
    }

    init {
        runCatching {
            connectivityManager.registerDefaultNetworkCallback(networkCallback)
        }
    }

    private fun checkCurrentlyOnline(): Boolean {
        return runCatching {
            val active = connectivityManager.activeNetwork ?: return false
            val caps = connectivityManager.getNetworkCapabilities(active) ?: return false
            hasValidatedInternet(caps)
        }.getOrDefault(false)
    }

    private fun hasValidatedInternet(caps: NetworkCapabilities): Boolean {
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    private fun evaluateConnectivity() {
        val online = checkCurrentlyOnline()
        if (online) {
            handleOnlineTransition()
        } else {
            scheduleOfflineCheck()
        }
    }

    private fun scheduleOfflineCheck() {
        networkLostDebounceJob?.cancel()
        networkLostDebounceJob = scope.launch {
            delay(350L)
            if (!checkCurrentlyOnline()) {
                hideOnlineJob?.cancel()
                _isOnline.value = false
                wasOffline = true
                _bannerState.value = ConnectivityBannerState.OFFLINE
            }
        }
    }

    private fun handleOnlineTransition() {
        scope.launch {
            networkLostDebounceJob?.cancel()
            val previouslyOffline = wasOffline || !_isOnline.value
            _isOnline.value = true
            if (previouslyOffline) {
                wasOffline = false
                _bannerState.value = ConnectivityBannerState.ONLINE_RECOVERED
                runCatching { onNetworkRestored() }
                hideOnlineJob?.cancel()
                hideOnlineJob = scope.launch {
                    delay(2_000L)
                    if (_isOnline.value) {
                        _bannerState.value = ConnectivityBannerState.HIDDEN
                    }
                }
            }
        }
    }
}
