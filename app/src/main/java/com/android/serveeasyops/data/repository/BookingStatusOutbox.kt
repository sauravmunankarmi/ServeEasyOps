package com.android.serveeasyops.data.repository

import androidx.room.withTransaction
import com.android.serveeasyops.data.local.SessionManager
import com.android.serveeasyops.data.local.StoredSession
import com.android.serveeasyops.data.local.booking.BookingDatabase
import com.android.serveeasyops.data.local.booking.BookingEntity
import com.android.serveeasyops.data.local.booking.BookingHistoryEntity
import com.android.serveeasyops.data.local.booking.BookingSyncIssue
import com.android.serveeasyops.data.local.booking.PendingBookingChange
import com.android.serveeasyops.data.local.booking.acceptsSnapshot
import com.android.serveeasyops.data.local.booking.toEntity
import com.android.serveeasyops.data.remote.ApiService
import com.android.serveeasyops.data.remote.SessionChangedException
import com.android.serveeasyops.data.remote.dto.BookingResponse
import com.android.serveeasyops.data.remote.dto.StatusChangeRequest
import com.android.serveeasyops.data.remote.dto.toDomain
import com.android.serveeasyops.domain.model.Booking
import com.android.serveeasyops.domain.model.BookingStatus
import com.google.gson.JsonParseException
import java.io.IOException
import java.time.Clock
import java.util.UUID
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal enum class SyncResult { DRAINED, RETRY, SESSION_ENDED }

internal enum class SyncIssue { CUSTOMER_CANCELLED_CONFIRMATION, CONFLICT, REJECTED }

internal data class BookingDetail(
    val booking: Booking,
    val canQueue: Boolean,
    val waitingToSync: Boolean,
    val issue: SyncIssue?,
)

internal class BookingStatusOutbox(
    private val api: ApiService,
    private val database: BookingDatabase,
    private val sessions: SessionManager?,
    private val clock: Clock,
    private val onStatusAcknowledged: (BookingStatus, BookingStatus) -> Unit,
) {
    private val bookings = database.bookingDao()
    private val queue = database.outboxDao()
    private val drainLock = Mutex()

    suspend fun hasPending(account: String): Boolean = queue.next(account) != null

    suspend fun enqueue(id: String, target: BookingStatus, account: String) = database.withTransaction {
        val booking = requireNotNull(bookings.booking(id))
        val latest = queue.forBooking(id, account).lastOrNull()
        val localStatus = BookingStatus.fromWireValue(latest?.target ?: booking.status)
        require(localStatus.canTransitionTo(target))
        val baseRevision = requireNotNull(latest?.baseRevision ?: booking.revision)
        val change = PendingBookingChange(
            bookingId = id, accountScope = account, target = target.toWireValue(),
            baseRevision = baseRevision, mutationId = UUID.randomUUID().toString(),
        )
        bookings.upsertHistory(listOf(BookingHistoryEntity(
            id, change.provisionalEventId, change.target, clock.millis(), account,
        )))
        queue.clearIssue(id, account)
        // The newest outbox target is also the optimistic status projected by Room.
        queue.insert(change)
    }

    suspend fun drain(account: String, onSettled: () -> Unit): SyncResult = drainLock.withLock {
        val manager = sessions ?: return@withLock SyncResult.SESSION_ENDED
        val session = manager.currentSession()?.takeIf { it.accountScope == account }
            ?: return@withLock SyncResult.SESSION_ENDED
        try {
            while (manager.currentSession() === session) {
                val change = queue.next(account) ?: return@withLock SyncResult.DRAINED
                val result = send(change, session)
                if (result != SyncResult.DRAINED) return@withLock result
                onSettled()
            }
            SyncResult.SESSION_ENDED
        } catch (_: SessionChangedException) {
            SyncResult.SESSION_ENDED
        } catch (_: IOException) {
            SyncResult.RETRY
        } catch (_: JsonParseException) {
            SyncResult.RETRY
        }
    }

    suspend fun reconcileCancellation(id: String, owner: StoredSession) = drainLock.withLock {
        val account = owner.accountScope ?: return@withLock
        if (sessions?.activeSession?.value !== owner) return@withLock
        database.withTransaction {
            if (bookings.booking(id)?.status != BookingStatus.CANCELLED.toWireValue()) return@withTransaction
            val change = queue.forBooking(id, account).firstOrNull() ?: return@withTransaction
            reject(change, snapshot = null, issue = conflictIssue(change.target, BookingStatus.CANCELLED))
        }
    }

    private suspend fun send(change: PendingBookingChange, session: StoredSession): SyncResult {
        if (change.awaitingConflictDetail) return recoverConflict(change, session)
        val response = api.changeStatus(
            change.bookingId,
            StatusChangeRequest(change.target, change.baseRevision, change.mutationId),
            expectedSession = session,
        )
        response.errorBody()?.close()
        return when (StatusChangeResponse.fromHttp(response.code())) {
            StatusChangeResponse.ACKNOWLEDGE -> {
                val snapshot = response.body().snapshot(change.bookingId) ?: return SyncResult.RETRY
                if (snapshot.revision <= change.baseRevision ||
                    snapshot.booking.status.toWireValue() != change.target ||
                    snapshot.booking.history.none { it.status == snapshot.booking.status }
                ) {
                    return SyncResult.RETRY
                }
                acknowledge(change, snapshot)
                SyncResult.DRAINED
            }
            StatusChangeResponse.SESSION_ENDED -> SyncResult.SESSION_ENDED
            StatusChangeResponse.FETCH_CONFLICT -> {
                queue.awaitConflictDetail(change.mutationId)
                recoverConflict(change, session)
            }
            StatusChangeResponse.REJECT -> {
                reject(change, snapshot = null, issue = SyncIssue.REJECTED)
                SyncResult.DRAINED
            }
            StatusChangeResponse.RETRY -> SyncResult.RETRY
        }
    }

    private suspend fun recoverConflict(change: PendingBookingChange, session: StoredSession): SyncResult {
        val response = api.getBooking(change.bookingId, expectedSession = session)
        response.errorBody()?.close()
        if (response.code() == 401) return SyncResult.SESSION_ENDED
        if (!response.isSuccessful) return SyncResult.RETRY
        val snapshot = response.body().snapshot(change.bookingId) ?: return SyncResult.RETRY
        reject(change, snapshot, conflictIssue(change.target, snapshot.booking.status))
        return SyncResult.DRAINED
    }

    private suspend fun acknowledge(change: PendingBookingChange, snapshot: BookingSnapshot) {
        val previous = database.withTransaction {
            if (queue.byMutationId(change.mutationId) == null) return@withTransaction null
            val confirmed = bookings.booking(change.bookingId)
            val nextStatus = snapshot.booking.status
            // Live updates can already have advanced the local row before the PATCH returns.
            val priorStatus = confirmed?.takeIf { it.revision == change.baseRevision }
                ?.let { BookingStatus.fromWireValue(it.status) }
                ?: snapshot.booking.history.sortedBy { it.timestamp }.let { history ->
                    history.getOrNull(history.indexOfLast { it.status == nextStatus } - 1)?.status
                }
            storeServerSnapshot(snapshot)
            remove(change)
            val next = queue.forBooking(change.bookingId, change.accountScope).firstOrNull()
            if (next != null) queue.rebase(next.mutationId, snapshot.revision)
            priorStatus?.takeIf { it.canTransitionTo(nextStatus) }
        }
        if (previous != null) onStatusAcknowledged(previous, snapshot.booking.status)
    }

    private suspend fun reject(change: PendingBookingChange, snapshot: BookingSnapshot?, issue: SyncIssue) =
        database.withTransaction {
            if (queue.byMutationId(change.mutationId) == null) return@withTransaction
            if (snapshot != null) storeServerSnapshot(snapshot)
            remove(change)
            val saved = requireNotNull(bookings.booking(change.bookingId))
            var status = BookingStatus.fromWireValue(saved.status)
            val later = queue.forBooking(change.bookingId, change.accountScope)
            for (command in later) {
                val target = BookingStatus.fromWireValue(command.target)
                if (snapshot != null && status.canTransitionTo(target)) {
                    status = target
                } else {
                    remove(command)
                }
            }
            val next = queue.forBooking(change.bookingId, change.accountScope).firstOrNull()
            if (next != null) queue.rebase(next.mutationId, requireNotNull(saved.revision))
            queue.saveIssue(BookingSyncIssue(change.bookingId, change.accountScope, issue.name))
        }

    private suspend fun remove(change: PendingBookingChange) {
        bookings.deleteHistoryEvent(change.bookingId, change.provisionalEventId)
        queue.delete(change.mutationId)
    }

    private suspend fun storeServerSnapshot(snapshot: BookingSnapshot) {
        if (!bookings.acceptsSnapshot(snapshot.entity)) return
        val id = snapshot.booking.id
        bookings.upsertBookings(listOf(snapshot.entity))
        bookings.deleteServerHistory(id)
        bookings.upsertHistory(snapshot.booking.history.map { it.toEntity(id) })
    }
}

private class BookingSnapshot(val booking: Booking, val revision: Long) {
    val entity: BookingEntity get() = booking.toEntity(revision)
}

private fun BookingResponse?.snapshot(id: String): BookingSnapshot? {
    val response = this ?: return null
    val revision = response.revision ?: return null
    if (response.id != id) return null
    return runCatching { BookingSnapshot(response.toDomain(), revision) }.getOrNull()
}
