package com.android.serveeasyops.data.location

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import com.android.serveeasyops.data.local.SessionManager
import com.android.serveeasyops.data.local.StoredSession
import com.android.serveeasyops.domain.model.SessionRole
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal data class SharingVisit(val lease: String, val id: String, val customer: String, val owner: StoredSession)

@Singleton
class VisitSharingController @Inject constructor(
    @ApplicationContext private val context: Context,
    private val sessions: SessionManager,
) {
    private val current = MutableStateFlow<SharingVisit?>(null)
    internal val active = current.asStateFlow()

    internal fun canShare(assignedStaffId: String?): Boolean {
        val owner = sessions.activeSession.value ?: return false
        return owner.role == SessionRole.STAFF && owner.userId != null && owner.userId == assignedStaffId
    }

    // UI actions and Service callbacks are serialized on the main thread.
    internal fun start(id: String, customer: String, assignedStaffId: String?) {
        if (!canShare(assignedStaffId) || current.value != null || !context.hasVisitLocation() || !context.isDeviceLocationOn()) return
        val session = sessions.activeSession.value?.takeIf { it.expiresAtMillis > System.currentTimeMillis() } ?: return
        val share = SharingVisit(UUID.randomUUID().toString(), id, customer, session)
        current.value = share
        try {
            ContextCompat.startForegroundService(context, intent().putExtra(EXTRA_LEASE, share.lease))
        } catch (_: SecurityException) {
            release(share.lease)
        } catch (_: IllegalStateException) {
            release(share.lease)
        }
    }

    internal fun stop(lease: String) {
        if (release(lease)) context.stopService(intent())
    }

    internal fun release(lease: String): Boolean {
        val sharing = current.value ?: return false
        return sharing.lease == lease && current.compareAndSet(sharing, null)
    }

    private fun intent() = Intent(context, VisitLocationService::class.java)

    internal companion object {
        const val EXTRA_LEASE = "visit_sharing_lease"
    }
}

internal fun Context.hasPreciseVisitLocation(): Boolean =
    ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

internal fun Context.hasVisitLocation(): Boolean =
    hasPreciseVisitLocation() ||
        ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

internal fun Context.isDeviceLocationOn(): Boolean =
    LocationManagerCompat.isLocationEnabled(getSystemService(LocationManager::class.java))
