package com.android.serveeasyops

import android.app.Application
import com.android.serveeasyops.catalogue.CatalogueHost
import com.android.serveeasyops.data.push.BookingAlerts
import com.android.serveeasyops.data.push.DeviceRegistration
import com.android.serveeasyops.data.local.SessionManager
import com.android.serveeasyops.data.remote.BookingLiveConnection
import com.android.serveeasyops.data.repository.BookingRepository
import com.android.serveeasyops.data.sync.BookingSyncScheduler
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

@HiltAndroidApp
class ServeEasyOpsApplication : Application() {
    @Inject lateinit var sessions: SessionManager
    @Inject lateinit var bookings: BookingRepository
    @Inject lateinit var bookingSync: BookingSyncScheduler
    @Inject lateinit var bookingLive: BookingLiveConnection
    @Inject lateinit var catalogueHost: CatalogueHost

    @Inject lateinit var devices: DeviceRegistration
    @Inject lateinit var bookingAlerts: BookingAlerts

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        installDebugStrictMode()
        if (BuildConfig.FCM_ENABLED) bookingAlerts.createChannels()
        scope.launch { bookingLive.followSession() }
        scope.launch(Dispatchers.Main.immediate) { catalogueHost.followSession() }
        scope.launch {
            sessions.restore()
            sessions.activeSession.collect { session ->
                if (BuildConfig.FCM_ENABLED) {
                    devices.reconcileMockOwner()
                    synchronized(sessions) {
                        bookingAlerts.clearOtherRecipients(sessions.activeSession.value?.userId)
                    }
                    devices.schedule()
                }
                val account = session?.accountScope
                if (account != null && bookings.hasPendingStatusChanges(account)) bookingSync.schedule(account)
            }
        }
    }
}
