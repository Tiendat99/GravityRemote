package com.gravity.remote

import android.app.Application
import com.gravity.remote.data.local.AppPreferencesRepository
import com.gravity.remote.data.remote.MultiPcCoordinator
import com.gravity.remote.service.ApprovalNotifier
import com.gravity.remote.update.AppUpdateManager

class GravityRemoteApp : Application() {
    lateinit var preferencesRepository: AppPreferencesRepository
        private set

    lateinit var coordinator: MultiPcCoordinator
        private set

    lateinit var updateManager: AppUpdateManager
        private set

    override fun onCreate() {
        super.onCreate()
        ApprovalNotifier.ensureChannels(this)
        preferencesRepository = AppPreferencesRepository(this)
        coordinator = MultiPcCoordinator(this, preferencesRepository)
        updateManager = AppUpdateManager(this, coordinator.apiClient.httpClient())
        coordinator.startInitialDiscoveryIfConfigured()
    }
}
