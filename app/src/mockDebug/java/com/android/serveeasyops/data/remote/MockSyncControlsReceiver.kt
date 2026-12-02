package com.android.serveeasyops.data.remote

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.android.serveeasyops.di.MockTestEntryPoint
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
                val client = EntryPointAccessors.fromApplication(context, MockTestEntryPoint::class.java).okHttpClient()
                val mock = client.interceptors.filterIsInstance<MockApiInterceptor>().single()
                val booking = intent.getStringExtra("booking") ?: "pitch-mira"
                val applied = when (intent.getStringExtra("mode")) {
                    "offline" -> true.also { mock.controls.offline = true }
                    "reset" -> true.also { mock.controls.reset() }
                    "patch500" -> true.also {
                        mock.controls.failNext("PATCH", "/admin/bookings/$booking/status")
                    }
                    "lose-reply" -> true.also { mock.controls.loseNextReply(booking) }
                    "cancel-on-server" -> mock.cancelAsCustomer(booking)
                    else -> false
                }
                pending.resultCode = if (applied) Activity.RESULT_OK else Activity.RESULT_CANCELED
            } finally {
                pending.finish()
            }
        }
    }
}
