package com.android.serveeasyops.data.remote

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.android.serveeasyops.ServeEasyOpsApplication
import com.android.serveeasyops.data.push.MockDeviceRegistry
import com.android.serveeasyops.di.MockTestEntryPoint
import com.android.serveeasyops.BuildConfig
import com.android.serveeasyops.domain.model.BookingStatus
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class MockSyncControlsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != "com.android.serveeasyops.mock.SYNC_CONTROL") return
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val graph = EntryPointAccessors.fromApplication(context, MockTestEntryPoint::class.java)
                val mock = graph.okHttpClient().interceptors.filterIsInstance<MockApiInterceptor>().single()
                val booking = intent.getStringExtra("booking")
                    ?: if (BuildConfig.USE_PITCH_BOOKINGS) "pitch-mira" else "booking-001"
                val mode = intent.getStringExtra("mode")
                val applied = when (mode) {
                    "offline" -> true.also { mock.controls.offline = true }
                    "reset" -> true.also { mock.controls.reset() }
                    "patch500" -> true.also {
                        mock.controls.failNext("PATCH", "/admin/bookings/$booking/status")
                    }
                    "lose-reply" -> true.also { mock.controls.loseNextReply(booking) }
                    "cancel-on-server" -> mock.cancelAsCustomer(booking)
                    "inspect-devices" -> true.also {
                        val app = context.applicationContext as ServeEasyOpsApplication
                        pending.resultData = MockDeviceRegistry(context).summary(app.devices.installationId)
                    }
                    "push-seed-new", "push-seed-cancel" -> {
                        val updated = if (!BuildConfig.USE_PITCH_BOOKINGS) null
                        else if (mode == "push-seed-new") mock.bookings.createSana()
                        else mock.bookings.changeFromServer(booking, BookingStatus.CANCELLED)
                        if (updated != null) {
                            val event = updated.getAsJsonArray("history").last().asJsonObject
                            pending.resultData = "booking_id=${updated["id"].asString} " +
                                "revision=${updated["revision"].asLong} event_id=${event["id"].asString} " +
                                "assigned_staff_id=${updated["assigned_staff_id"].asString}"
                        }
                        updated != null
                    }
                    "emit-new" -> graph.mockBookingSocket().emitNewBooking()
                    "emit-status" -> {
                        val target = intent.getStringExtra("status") ?: "CANCELLED"
                        BookingStatus.entries.firstOrNull { it.toWireValue() == target }
                            ?.let { graph.mockBookingSocket().emitStatus(booking, it) } ?: false
                    }
                    "drop-socket" -> graph.mockBookingSocket().setDisconnected(true)
                    "resume-socket" -> graph.mockBookingSocket().setDisconnected(false)
                    "location500" -> true.also { mock.controls.failNext("POST", "/staff/location") }
                    "inspect-location" -> true.also {
                        val samples = mock.acceptedLocations()
                        pending.resultData = samples.joinToString(separator = "; ", prefix = "accepted=${samples.size} ") {
                            "booking=${it.report.bookingId} recorded_at=${it.report.recordedAt} received_at=${it.receivedAt}"
                        }
                    }
                    "slow-search", "expire-catalogue", "catalogue-load500", "catalogue-append500",
                    "catalogue-save500", "catalogue-toggle500" -> true.also {
                        mock.controls.catalogueFault(mode)
                        Log.d("CatalogueApi", "Armed one-shot fault $mode")
                    }
                    else -> false
                }
                pending.resultCode = if (applied) Activity.RESULT_OK else Activity.RESULT_CANCELED
            } finally {
                pending.finish()
            }
        }
    }
}
