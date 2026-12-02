package com.android.serveeasyops.data.push

import android.content.Context
import android.util.Log
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ListenableWorker.Result
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.android.serveeasyops.BuildConfig
import com.android.serveeasyops.data.local.SessionManager
import com.android.serveeasyops.data.local.StoredSession
import com.android.serveeasyops.data.remote.ApiService
import com.android.serveeasyops.data.remote.SessionChangedException
import com.google.gson.annotations.SerializedName
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

data class DeviceRegistrationBody(
    @SerializedName("installation_id") val installationId: String,
    @SerializedName("token") val token: String,
)

@Singleton
class DeviceRegistration @Inject constructor(
    @ApplicationContext private val context: Context,
    private val sessions: SessionManager,
    private val api: ApiService,
) {
    internal val installationId: String by lazy {
        val file = java.io.File(context.noBackupFilesDir, "booking-device-id")
        if (file.exists()) file.readText() else UUID.randomUUID().toString().also(file::writeText)
    }

    internal fun schedule() {
        if (!BuildConfig.FCM_ENABLED || sessions.activeSession.value == null) return
        val work = OneTimeWorkRequestBuilder<DeviceRegistrationWorker>()
            .setConstraints(pushNetwork)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 10, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork("booking-device-registration", ExistingWorkPolicy.APPEND_OR_REPLACE, work)
    }

    internal fun reconcileMockOwner() {
        if (BuildConfig.FCM_ENABLED && BuildConfig.USE_MOCK_API) {
            synchronized(sessions) {
                MockDeviceRegistry(context).retainOwner(installationId, sessions.activeSession.value?.userId)
            }
        }
    }

    internal suspend fun revoke(owner: StoredSession?) {
        if (!BuildConfig.FCM_ENABLED || owner == null || BuildConfig.USE_MOCK_API) return
        withTimeoutOrNull(2_000) {
            try {
                api.removeDevice(installationId, owner).errorBody()?.close()
            } catch (_: IOException) {
                // The server must also expire registrations when it revokes the session.
            }
        }
    }

    internal suspend fun register(): Result {
        val owner = sessions.currentSession() ?: return Result.success()
        return try {
            val token = PushTokenSource.current() ?: return Result.success()
            val response = api.registerDevice(DeviceRegistrationBody(installationId, token), owner)
            response.errorBody()?.close()
            if (response.isSuccessful && BuildConfig.DEBUG && sessions.activeSession.value === owner) {
                Log.d("BookingPush", "Device registered for ${owner.userId}")
            }
            if (response.code() in setOf(408, 429) || response.code() >= 500) Result.retry()
            else Result.success()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: SessionChangedException) {
            Result.success()
        } catch (_: Exception) {
            Result.retry()
        } finally {
            reconcileMockOwner()
        }
    }
}

internal val pushNetwork: Constraints =
    Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

class DeviceRegistrationWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        EntryPointAccessors.fromApplication(applicationContext, Dependencies::class.java).devices().register()
    }

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Dependencies {
        fun devices(): DeviceRegistration
    }
}
