package com.android.serveeasyops.data.repository

import com.android.serveeasyops.domain.model.BookingStatus

internal enum class StatusChangeResponse {
    ACKNOWLEDGE, SESSION_ENDED, FETCH_CONFLICT, REJECT, RETRY;

    companion object {
        fun fromHttp(code: Int): StatusChangeResponse = when (code) {
            in 200..299 -> ACKNOWLEDGE
            401 -> SESSION_ENDED
            409 -> FETCH_CONFLICT
            408, 425, 429 -> RETRY
            in 400..499 -> REJECT
            else -> RETRY
        }
    }
}

internal fun conflictIssue(target: String, serverStatus: BookingStatus): SyncIssue =
    if (target == BookingStatus.CONFIRMED.toWireValue() && serverStatus == BookingStatus.CANCELLED) {
        SyncIssue.CUSTOMER_CANCELLED_CONFIRMATION
    } else {
        SyncIssue.CONFLICT
    }

internal enum class RemoteSnapshotUpdate {
    REPLACE, REPAIR_EQUAL, REPAIR_MEMBERSHIP, IGNORE;

    companion object {
        fun decide(incoming: Long, current: Long?, repairCache: Boolean): RemoteSnapshotUpdate = when {
            current == null || incoming > current -> REPLACE
            !repairCache -> IGNORE
            incoming == current -> REPAIR_EQUAL
            else -> REPAIR_MEMBERSHIP
        }
    }
}
