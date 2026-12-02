package com.android.serveeasyops.ui.screens.map

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.tasks.CancellationTokenSource
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

internal enum class LocationAccess { FIRST_REQUEST, DENIED, SETTINGS, APPROXIMATE, PRECISE }

internal data class MapLocationState(
    val access: LocationAccess,
    val enabled: Boolean,
    val requested: Boolean,
    val requestNumber: Int,
    val show: () -> Unit,
)

@Composable
internal fun rememberMapLocation(): MapLocationState {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val preferences = remember(context) { context.getSharedPreferences("map_location", Context.MODE_PRIVATE) }
    val manager = remember(context) { context.getSystemService(LocationManager::class.java) }

    fun readAccess(): LocationAccess = when {
        ContextCompat.checkSelfPermission(context, FINE) == PackageManager.PERMISSION_GRANTED -> LocationAccess.PRECISE
        ContextCompat.checkSelfPermission(context, COARSE) == PackageManager.PERMISSION_GRANTED -> LocationAccess.APPROXIMATE
        !preferences.getBoolean("asked", false) -> LocationAccess.FIRST_REQUEST
        activity != null && listOf(FINE, COARSE).any { ActivityCompat.shouldShowRequestPermissionRationale(activity, it) } ->
            LocationAccess.DENIED
        else -> LocationAccess.SETTINGS
    }

    var access by remember { mutableStateOf(readAccess()) }
    var enabled by remember { mutableStateOf(LocationManagerCompat.isLocationEnabled(manager)) }
    var requested by rememberSaveable { mutableStateOf(false) }
    var requestNumber by rememberSaveable { mutableIntStateOf(0) }

    fun update() {
        access = readAccess()
        enabled = LocationManagerCompat.isLocationEnabled(manager)
    }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        if (result.isNotEmpty()) preferences.edit().putBoolean("asked", true).apply()
        update()
    }
    LifecycleResumeEffect(Unit) {
        update()
        onPauseOrDispose {}
    }

    return MapLocationState(access, enabled, requested, requestNumber) {
        requested = true
        update()
        when {
            access == LocationAccess.FIRST_REQUEST || access == LocationAccess.DENIED ->
                launcher.launch(arrayOf(FINE, COARSE))
            access == LocationAccess.SETTINGS -> context.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)),
            )
            !enabled -> context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
            else -> requestNumber++
        }
    }
}

internal suspend fun currentMapLocation(context: Context, precise: Boolean): LatLng? =
    withTimeoutOrNull(10_000L) {
        suspendCancellableCoroutine { continuation ->
            val cancellation = CancellationTokenSource()
            continuation.invokeOnCancellation { cancellation.cancel() }
            try {
                val priority = if (precise) Priority.PRIORITY_HIGH_ACCURACY else Priority.PRIORITY_BALANCED_POWER_ACCURACY
                LocationServices.getFusedLocationProviderClient(context)
                    .getCurrentLocation(priority, cancellation.token)
                    .addOnCompleteListener { task ->
                        if (continuation.isActive) {
                            continuation.resume(if (task.isSuccessful) task.result?.let {
                                LatLng(it.latitude, it.longitude)
                            } else null)
                        }
                    }
            } catch (_: SecurityException) {
                if (continuation.isActive) continuation.resume(null)
            }
        }
    }

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
private const val FINE = Manifest.permission.ACCESS_FINE_LOCATION
private const val COARSE = Manifest.permission.ACCESS_COARSE_LOCATION
