package com.example

import android.app.Application
import com.example.backup.EncryptedBackupManager
import com.example.call.CallNotificationManager
import com.example.call.CallSessionCoordinator
import com.example.chat.AvatarStore
import com.example.crypto.LocalVaultCrypto
import com.example.data.PulseCallRepository
import com.example.data.local.PulseCallDatabase
import com.example.data.local.SettingsDataStore
import com.example.diagnostics.AppDiagnosticsLogger
import com.example.location.LiveLocationManager
import com.example.location.LocationMessagePayload
import com.example.p2p.LocalNetworkSignaling
import com.example.p2p.NetworkConnectivityMonitor
import com.example.p2p.OurCallInboxJobService
import com.example.ui.components.OurCallBitmapCache
import com.example.update.GitHubUpdateManager
import com.google.firebase.FirebaseApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class PulseCallApp : Application() {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    lateinit var repository: PulseCallRepository
        private set

    lateinit var localSignaling: LocalNetworkSignaling
        private set

    lateinit var connectivityMonitor: NetworkConnectivityMonitor
        private set

    lateinit var callCoordinator: CallSessionCoordinator
        private set

    lateinit var liveLocationManager: LiveLocationManager
        private set

    lateinit var updateManager: GitHubUpdateManager
        private set

    lateinit var backupManager: EncryptedBackupManager
        private set

    override fun onCreate() {
        super.onCreate()
        AppDiagnosticsLogger.install(this)
        runCatching {
            if (FirebaseApp.getApps(this).isEmpty()) {
                FirebaseApp.initializeApp(this)
            }
        }
        LocalVaultCrypto.init(this)
        LocalVaultCrypto.clearEphemeralCache(this)
        AvatarStore.init(this)
        OurCallBitmapCache.init(this)
        CallNotificationManager.ensureChannels(this)
        val db = PulseCallDatabase.getInstance(this)
        val settings = SettingsDataStore(this)
        repository = PulseCallRepository(this, db.pulseCallDao(), settings)
        localSignaling = LocalNetworkSignaling(this, repository)
        connectivityMonitor = NetworkConnectivityMonitor(this) {
            localSignaling.onNetworkRestored()
        }
        callCoordinator = CallSessionCoordinator(this, repository, localSignaling)
        liveLocationManager = LiveLocationManager(this, repository, localSignaling)
        localSignaling.onIncomingLiveLocation = { peerId, peerName, locationJson, isLiveUpdate ->
            if (!isLiveUpdate) {
                LocationMessagePayload.fromJson(locationJson)?.let { parsed ->
                    liveLocationManager.onIncomingLiveLocationFromPeer(peerId, peerName, parsed)
                }
            }
        }
        updateManager = GitHubUpdateManager(this, repository, localSignaling)
        backupManager = EncryptedBackupManager(this, repository)

        appScope.launch {
            runCatching { localSignaling.prewarmFirebaseAuth() }
            runCatching { localSignaling.startIfReady() }
            runCatching {
                if (repository.getProfileOnce() != null) {
                    com.example.p2p.OurCallSyncService.startIfPossible(this@PulseCallApp)
                }
            }
        }
        appScope.launch {
            runCatching { repository.syncBuildGitHubRepoIfChanged() }
            runCatching { repository.migrateLegacyPlaintextStorageToEncryptedVault() }
        }
        OurCallInboxJobService.schedulePeriodic(this)
        updateManager.startBackgroundMonitoring()
    }
}
