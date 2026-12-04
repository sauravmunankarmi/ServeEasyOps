package com.android.serveeasyops.ui.screens.detail

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.android.serveeasyops.R
import com.android.serveeasyops.data.location.SharingVisit
import com.android.serveeasyops.data.location.VisitSharingController
import com.android.serveeasyops.domain.model.Booking
import com.android.serveeasyops.domain.model.BookingStatus
import com.android.serveeasyops.ui.screens.map.LocationAccess
import com.android.serveeasyops.ui.screens.map.rememberMapLocation

internal data class SharingControls(
    val active: SharingVisit?,
    val start: (Boolean) -> Unit,
    val stop: (String) -> Unit,
)

@Composable
internal fun rememberVisitSharing(controller: VisitSharingController, booking: Booking?): SharingControls? {
    if (!controller.canShare(booking?.assignedStaffId)) return null
    val location = rememberMapLocation()
    val active by controller.active.collectAsStateWithLifecycle()
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    val context = LocalContext.current
    val preferences = remember(context) { context.getSharedPreferences("visit_sharing", Context.MODE_PRIVATE) }
    var pending by rememberSaveable { mutableStateOf(false) }
    var requestAccess by rememberSaveable { mutableStateOf(false) }
    var askingNotification by rememberSaveable { mutableStateOf(false) }
    val notification = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        askingNotification = false
    }

    LaunchedEffect(pending, requestAccess, location.access, location.enabled, booking?.status, lifecycle,
        askingNotification, active) {
        if (!pending || booking?.status != BookingStatus.IN_PROGRESS ||
            lifecycle != Lifecycle.State.RESUMED || askingNotification) return@LaunchedEffect
        if (active != null) {
            pending = false
            return@LaunchedEffect
        }
        val granted = location.access == LocationAccess.PRECISE || location.access == LocationAccess.APPROXIMATE
        if (!granted || !location.enabled) {
            if (requestAccess) {
                requestAccess = false
                location.show()
            }
            return@LaunchedEffect
        }

        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
            !preferences.getBoolean("asked_notifications", false)
        ) {
            preferences.edit().putBoolean("asked_notifications", true).apply()
            askingNotification = true
            notification.launch(Manifest.permission.POST_NOTIFICATIONS)
            return@LaunchedEffect
        }
        pending = false
        requestAccess = false
        controller.start(booking.id, booking.customer, booking.assignedStaffId)
    }

    return SharingControls(active, { explicit ->
        requestAccess = explicit || location.access == LocationAccess.FIRST_REQUEST
        pending = true
    }, controller::stop)
}

@Composable
internal fun VisitSharingControls(id: String, controls: SharingControls) {
    Text(stringResource(R.string.sharing_title), style = MaterialTheme.typography.titleMedium)
    val active = controls.active
    when {
        active?.id == id -> {
            Text(stringResource(R.string.sharing_customer, active.customer))
            TextButton(onClick = { controls.stop(active.lease) }) { Text(stringResource(R.string.sharing_stop)) }
        }
        active != null -> Text(stringResource(R.string.sharing_other_visit, active.customer))
        else -> {
            Text(stringResource(R.string.sharing_off))
            TextButton(onClick = { controls.start(true) }) { Text(stringResource(R.string.sharing_enable)) }
        }
    }
}
