package com.android.serveeasyops.data.location

import android.content.Context
import android.location.Location
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

internal suspend fun currentDeviceLocation(context: Context, precise: Boolean): Location? =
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
                            continuation.resume(if (task.isSuccessful) task.result else null)
                        }
                    }
            } catch (_: SecurityException) {
                if (continuation.isActive) continuation.resume(null)
            }
        }
    }


