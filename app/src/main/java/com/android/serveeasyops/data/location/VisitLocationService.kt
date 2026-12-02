package com.android.serveeasyops.data.location

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat
import com.android.serveeasyops.BuildConfig
import com.android.serveeasyops.R
import com.android.serveeasyops.data.local.SessionManager
import com.android.serveeasyops.data.remote.ApiService
import com.android.serveeasyops.data.remote.StaffLocationReport
import com.android.serveeasyops.data.repository.BookingRepository
import dagger.hilt.android.AndroidEntryPoint
import java.time.Instant
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

@AndroidEntryPoint
class VisitLocationService : Service() {
    @Inject lateinit var sharing: VisitSharingController
    @Inject lateinit var sessions: SessionManager
    @Inject lateinit var bookings: BookingRepository
    @Inject lateinit var api: ApiService

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var running: SharingVisit? = null
    private var worker: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val lease = intent?.getStringExtra(VisitSharingController.EXTRA_LEASE)
        val active = sharing.active.value
        if (active == null) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        if (lease != active.lease) return START_NOT_STICKY
        if (intent.action == STOP) {
            if (intent.getStringExtra(STOP_BOOKING_ID) == active.id) sharing.stop(active.lease)
            return START_NOT_STICKY
        }
        if (running === active) return START_NOT_STICKY
        if (!hasVisitLocation() || !isDeviceLocationOn() || sessions.activeSession.value !== active.owner) {
            sharing.stop(active.lease)
            return START_NOT_STICKY
        }

        val notification = sharingNotification(active)
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTIFICATION, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
            } else {
                startForeground(NOTIFICATION, notification)
            }
        } catch (_: SecurityException) {
            sharing.stop(active.lease)
            return START_NOT_STICKY
        } catch (_: IllegalStateException) {
            sharing.stop(active.lease)
            return START_NOT_STICKY
        }

        worker?.cancel()
        running = active
        worker = scope.launch {
            combine(bookings.canKeepSharing(active.id), sessions.activeSession, sharing.active) { eligible, owner, current ->
                eligible && owner === active.owner && current === active
            }.distinctUntilChanged().collectLatest { eligible ->
                if (eligible) reportWhileActive(active) else sharing.stop(active.lease)
            }
        }
        return START_NOT_STICKY
    }

    private suspend fun reportWhileActive(active: SharingVisit) {
        var deadline = SystemClock.elapsedRealtime()
        while (scope.isActive && sharing.active.value === active) {
            if (!hasVisitLocation() || !isDeviceLocationOn()) {
                sharing.stop(active.lease)
                return
            }
            try {
                val fix = currentDeviceLocation(this, hasPreciseVisitLocation())
                if (sharing.active.value !== active || sessions.activeSession.value !== active.owner) return
                if (fix != null) {
                    val submitted = api.reportLocation(
                        StaffLocationReport(fix.latitude, fix.longitude, active.id, Instant.ofEpochMilli(fix.time).toString()),
                        active.owner,
                    )
                    submitted.errorBody()?.close()
                    if (!submitted.isSuccessful) trace("report rejected HTTP ${submitted.code()} booking=${active.id}")
                } else trace("no fix booking=${active.id}")
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                trace("report failed booking=${active.id}")
            }

            // Anchor attempts to elapsed time and skip any slots crossed by a slow request.
            val now = SystemClock.elapsedRealtime()
            deadline = nextLocationAttempt(deadline, now)
            delay((deadline - SystemClock.elapsedRealtime()).coerceAtLeast(0L))
        }
    }

    private fun sharingNotification(active: SharingVisit): Notification {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.sharing_channel), NotificationManager.IMPORTANCE_LOW),
        )
        val stop = Intent(this, VisitLocationService::class.java)
            .setAction(STOP)
            .setData(Uri.fromParts("serveeasy-sharing", active.lease, null))
            .putExtra(VisitSharingController.EXTRA_LEASE, active.lease)
            .putExtra(STOP_BOOKING_ID, active.id)
        val action = PendingIntent.getService(this, 0, stop, PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_location_sharing)
            .setContentTitle(getString(R.string.sharing_customer, active.customer))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(0, getString(R.string.sharing_stop), action)
            .build()
    }

    override fun onDestroy() {
        scope.cancel()
        running?.let { sharing.release(it.lease) }
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    private fun trace(message: String) {
        if (BuildConfig.DEBUG) Log.d("VisitLocation", message)
    }

    private companion object {
        const val CHANNEL = "visit_location"
        const val NOTIFICATION = 152
        const val STOP = "com.android.serveeasyops.STOP_VISIT_LOCATION"
        const val STOP_BOOKING_ID = "stop_booking_id"
    }
}

internal fun nextLocationAttempt(deadline: Long, now: Long): Long {
    val intervalMs = 60_000L
    return deadline + ((now - deadline).coerceAtLeast(0L) / intervalMs + 1) * intervalMs
}
