package com.android.serveeasyops.data.push

import android.content.Context
import android.os.Build
import android.util.Log
import androidx.work.BackoffPolicy
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.android.serveeasyops.BuildConfig
import com.android.serveeasyops.data.local.SessionManager
import com.android.serveeasyops.data.remote.ApiService
import com.android.serveeasyops.data.remote.SessionChangedException
import com.android.serveeasyops.data.remote.dto.liveSnapshot
import com.android.serveeasyops.data.repository.BookingRepository
import com.android.serveeasyops.domain.model.BookingStatus
import com.google.gson.JsonParseException
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class BookingPushScheduler @Inject constructor(@ApplicationContext private val context: Context) {
    internal fun enqueue(push: BookingPush, expedited: Boolean) {
        val request = OneTimeWorkRequestBuilder<BookingPushWorker>()
            .setInputData(workDataOf(*push.fields().map { it.key to it.value }.toTypedArray()))
            .setConstraints(pushNetwork)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 10, TimeUnit.SECONDS)
            .apply {
                if (expedited && Build.VERSION.SDK_INT >= 31) {
                    setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                }
            }
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            "booking-push-${push.recipient}-${push.id}-${push.revision}",
            ExistingWorkPolicy.KEEP, request,
        )
    }
}

class BookingPushWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val push = BookingPush.decode(inputData.keyValueMap.mapNotNull { (key, value) ->
            (value as? String)?.let { key to it }
        }.toMap()) ?: return@withContext Result.failure()
        val graph = EntryPointAccessors.fromApplication(applicationContext, Dependencies::class.java)
        val sessions = graph.sessions()
        val owner = sessions.currentSession()?.takeIf { it.userId == push.recipient }
            ?: return@withContext Result.success()
        try {
            val response = graph.api().getBooking(push.id, expectedSession = owner)
            response.errorBody()?.close()
            if (!response.isSuccessful) {
                return@withContext if (response.code() >= 500 || response.code() in setOf(408, 429)) {
                    if (runAttemptCount < 4) Result.retry() else Result.failure()
                } else Result.success()
            }
            val snapshot = runCatching { requireNotNull(response.body()).liveSnapshot(push.id) }.getOrNull()
                ?: return@withContext Result.failure()
            if (!owner.canReadBooking(snapshot.booking.assignedStaffId)) return@withContext Result.success()
            if (snapshot.revision < push.revision) {
                return@withContext if (runAttemptCount < 4) Result.retry() else Result.failure()
            }
            if (snapshot.booking.history.none { it.id == push.eventId && it.status == push.type.status } ||
                (snapshot.revision == push.revision && snapshot.booking.status != push.type.status)
            ) return@withContext Result.success()

            val repository = graph.bookings()
            val merged = repository.applyRemoteBooking(snapshot, owner, repairEqualRevision = true)
            if (snapshot.booking.status == BookingStatus.CANCELLED) {
                repository.reconcilePushCancellation(push.id, owner)
            }
            if (snapshot.revision == push.revision) {
                repository.withCurrentRevision(push.id, push.revision) {
                    synchronized(sessions) {
                        if (sessions.activeSession.value === owner) {
                            if (BuildConfig.DEBUG) {
                                val outcome = if (merged) "Merged" else "Verified"
                                Log.d("BookingPush", "$outcome ${push.id} rev=${push.revision}")
                            }
                            graph.alerts().postOnce(push, snapshot.booking)
                        }
                    }
                }
            }
            Result.success()
        } catch (_: SessionChangedException) {
            Result.success()
        } catch (_: IOException) {
            if (runAttemptCount < 4) Result.retry() else Result.failure()
        } catch (_: JsonParseException) {
            Result.failure()
        }
    }

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Dependencies {
        fun sessions(): SessionManager
        fun bookings(): BookingRepository
        fun api(): ApiService
        fun alerts(): BookingAlerts
    }
}
