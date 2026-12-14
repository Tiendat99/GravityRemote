package com.gravity.remote

import android.app.Application
import android.os.Build
import com.gravity.remote.data.local.AppPreferencesRepository
import com.gravity.remote.data.remote.MultiPcCoordinator
import com.gravity.remote.service.ApprovalNotifier
import com.gravity.remote.ui.i18n.AppStrings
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
        updateManager = AppUpdateManager(
            context = this,
            httpClient = coordinator.apiClient.httpClient(),
            isVietnameseProvider = { AppStrings.resolve(coordinator.settings.value.language).isVietnamese },
        )
        // Avoid launching live /24 LAN subnet scans on Dispatchers.IO during JVM Robolectric unit tests
        if (!Build.FINGERPRINT.equals("robolectric", ignoreCase = true)) {
            coordinator.startInitialDiscoveryIfConfigured()
        }
    }

    override fun onTerminate() {
        if (::coordinator.isInitialized) {
            coordinator.shutdown()
        }
        super.onTerminate()
    }
}
