package com.android.serveeasyops.data.sync

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.android.serveeasyops.data.repository.BookingRepository
import com.android.serveeasyops.data.repository.SyncResult
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val ACCOUNT = "account"

class BookingSyncScheduler @Inject constructor(@ApplicationContext private val context: Context) {
    fun schedule(account: String) {
        val work = OneTimeWorkRequestBuilder<BookingSyncWorker>()
            .setInputData(workDataOf(ACCOUNT to account))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 10, TimeUnit.SECONDS)
            .build()
        // An enqueue can race the last read of an active worker. Give it a follow-up run.
        WorkManager.getInstance(context).enqueueUniqueWork(
            "booking-status-$account", ExistingWorkPolicy.APPEND_OR_REPLACE, work,
        )
    }
}

class BookingSyncWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val account = inputData.getString(ACCOUNT) ?: return@withContext Result.failure()
        val repository = EntryPointAccessors.fromApplication(
            applicationContext, Dependencies::class.java,
        ).bookingRepository()
        when (repository.syncPendingStatusChanges(account)) {
            SyncResult.DRAINED, SyncResult.SESSION_ENDED -> Result.success()
            SyncResult.RETRY -> Result.retry()
        }
    }

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Dependencies {
        fun bookingRepository(): BookingRepository
    }
}
