package com.example

import android.app.Application
import com.example.call.CallNotificationManager
import com.example.call.CallSessionCoordinator
import com.example.data.PulseCallRepository
import com.example.data.local.PulseCallDatabase
import com.example.data.local.SettingsDataStore
import com.example.diagnostics.AppDiagnosticsLogger
import com.example.p2p.LocalNetworkSignaling
import com.example.update.GitHubUpdateManager

class PulseCallApp : Application() {

    lateinit var repository: PulseCallRepository
        private set

    lateinit var localSignaling: LocalNetworkSignaling
        private set

    lateinit var callCoordinator: CallSessionCoordinator
        private set

    lateinit var updateManager: GitHubUpdateManager
        private set

    override fun onCreate() {
        super.onCreate()
        AppDiagnosticsLogger.install(this)
        CallNotificationManager.ensureChannels(this)
        val db = PulseCallDatabase.getInstance(this)
        val settings = SettingsDataStore(this)
        repository = PulseCallRepository(this, db.pulseCallDao(), settings)
        localSignaling = LocalNetworkSignaling(this, repository)
        callCoordinator = CallSessionCoordinator(this, repository, localSignaling)
        updateManager = GitHubUpdateManager(this, repository)
        updateManager.startBackgroundMonitoring()
    }
}
