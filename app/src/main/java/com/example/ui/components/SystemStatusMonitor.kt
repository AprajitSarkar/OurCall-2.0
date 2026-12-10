package com.example.ui.components

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.BatteryManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

enum class ActiveNetworkType(val label: String) {
    WIFI("Wi-Fi"),
    CELLULAR("Cellular"),
    ETHERNET("Ethernet"),
    OFFLINE("Offline")
}

data class SystemStatusSnapshot(
    val networkType: ActiveNetworkType = ActiveNetworkType.OFFLINE,
    val signalStrengthBars: Int = 4, // 0..4
    val batteryPercent: Int = 100,
    val isCharging: Boolean = false
)

/**
 * Observes live active network transport (Wi-Fi / Cellular / Ethernet / Offline)
 * and live battery level + charging state for CustomAppStatusRow and in-call telemetry.
 */
object SystemStatusMonitor {

    fun readCurrentSnapshot(context: Context): SystemStatusSnapshot {
        val network = readActiveNetwork(context)
        val batteryIntent = runCatching {
            context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        }.getOrNull()
        val (pct, charging) = parseBatteryIntent(batteryIntent)
        return SystemStatusSnapshot(
            networkType = network,
            signalStrengthBars = if (network == ActiveNetworkType.OFFLINE) 0 else 4,
            batteryPercent = pct,
            isCharging = charging
        )
    }

    fun readActiveNetwork(context: Context): ActiveNetworkType {
        return try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return ActiveNetworkType.OFFLINE
            val active = cm.activeNetwork ?: return ActiveNetworkType.OFFLINE
            val caps = cm.getNetworkCapabilities(active) ?: return ActiveNetworkType.OFFLINE
            when {
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> ActiveNetworkType.WIFI
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> ActiveNetworkType.ETHERNET
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> ActiveNetworkType.CELLULAR
                else -> ActiveNetworkType.OFFLINE
            }
        } catch (_: Exception) {
            ActiveNetworkType.OFFLINE
        }
    }

    private fun parseBatteryIntent(intent: Intent?): Pair<Int, Boolean> {
        if (intent == null) return 100 to false
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, 100)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
        val pct = ((level * 100f) / scale).toInt().coerceIn(0, 100)
        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
        return pct to charging
    }

    @Composable
    fun rememberSystemStatus(): State<SystemStatusSnapshot> {
        val context = LocalContext.current
        val state = remember { mutableStateOf(readCurrentSnapshot(context)) }

        DisposableEffect(context) {
            val batteryReceiver = object : BroadcastReceiver() {
                override fun onReceive(ctx: Context?, intent: Intent?) {
                    val (pct, charging) = parseBatteryIntent(intent)
                    state.value = state.value.copy(batteryPercent = pct, isCharging = charging)
                }
            }
            try {
                context.registerReceiver(batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            } catch (_: Exception) {
            }

            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            val networkCallback = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    val type = readActiveNetwork(context)
                    state.value = state.value.copy(
                        networkType = type,
                        signalStrengthBars = if (type == ActiveNetworkType.OFFLINE) 0 else 4
                    )
                }

                override fun onLost(network: Network) {
                    val type = readActiveNetwork(context)
                    state.value = state.value.copy(
                        networkType = type,
                        signalStrengthBars = if (type == ActiveNetworkType.OFFLINE) 0 else 4
                    )
                }

                override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                    val type = when {
                        caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> ActiveNetworkType.WIFI
                        caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> ActiveNetworkType.ETHERNET
                        caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> ActiveNetworkType.CELLULAR
                        else -> ActiveNetworkType.OFFLINE
                    }
                    state.value = state.value.copy(
                        networkType = type,
                        signalStrengthBars = if (type == ActiveNetworkType.OFFLINE) 0 else 4
                    )
                }
            }
            try {
                cm?.registerDefaultNetworkCallback(networkCallback)
            } catch (_: Exception) {
            }

            onDispose {
                try {
                    context.unregisterReceiver(batteryReceiver)
                } catch (_: Exception) {
                }
                try {
                    cm?.unregisterNetworkCallback(networkCallback)
                } catch (_: Exception) {
                }
            }
        }
        return state
    }
}
