package com.android.serveeasyops.data.local.booking

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "booking_page_keys")
data class BookingPageKey(@PrimaryKey val filterKey: String, val nextPage: Int?)

@Entity(
    tableName = "booking_query_entries",
    primaryKeys = ["filterKey", "bookingId"],
    foreignKeys = [
        ForeignKey(
            entity = BookingPageKey::class,
            parentColumns = ["filterKey"],
            childColumns = ["filterKey"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = BookingEntity::class,
            parentColumns = ["id"],
            childColumns = ["bookingId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("bookingId")],
)
data class BookingQueryEntry(val filterKey: String, val bookingId: String)
