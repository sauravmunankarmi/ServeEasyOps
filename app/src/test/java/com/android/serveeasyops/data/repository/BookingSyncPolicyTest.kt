package com.android.serveeasyops.data.repository

import com.android.serveeasyops.domain.model.BookingStatus
import org.junit.Assert.assertEquals
import org.junit.Test

class BookingSyncPolicyTest {
    @Test
    fun outboxDistinguishesConflictAndTemporaryFailuresFromRejectedChanges() {
        assertEquals(StatusChangeResponse.ACKNOWLEDGE, StatusChangeResponse.fromHttp(200))
        assertEquals(StatusChangeResponse.SESSION_ENDED, StatusChangeResponse.fromHttp(401))
        assertEquals(StatusChangeResponse.FETCH_CONFLICT, StatusChangeResponse.fromHttp(409))
        for (code in listOf(408, 425, 429, 500, 503)) {
            assertEquals("HTTP $code", StatusChangeResponse.RETRY, StatusChangeResponse.fromHttp(code))
        }
        assertEquals(StatusChangeResponse.REJECT, StatusChangeResponse.fromHttp(422))
        assertEquals(
            SyncIssue.CUSTOMER_CANCELLED_CONFIRMATION,
            conflictIssue("CONFIRMED", BookingStatus.CANCELLED),
        )
        assertEquals(SyncIssue.CONFLICT, conflictIssue("IN_PROGRESS", BookingStatus.CANCELLED))
    }

    @Test
    fun liveMergeIgnoresReplayedAndOlderEventsAndLimitsCatchUpRepairs() {
        assertEquals(RemoteSnapshotUpdate.REPLACE, RemoteSnapshotUpdate.decide(3, null, false))
        assertEquals(RemoteSnapshotUpdate.REPLACE, RemoteSnapshotUpdate.decide(3, 2, false))
        assertEquals(RemoteSnapshotUpdate.IGNORE, RemoteSnapshotUpdate.decide(3, 3, false))
        assertEquals(RemoteSnapshotUpdate.IGNORE, RemoteSnapshotUpdate.decide(2, 3, false))
        assertEquals(RemoteSnapshotUpdate.REPAIR_EQUAL, RemoteSnapshotUpdate.decide(3, 3, true))
        assertEquals(RemoteSnapshotUpdate.REPAIR_MEMBERSHIP, RemoteSnapshotUpdate.decide(2, 3, true))
    }
}
