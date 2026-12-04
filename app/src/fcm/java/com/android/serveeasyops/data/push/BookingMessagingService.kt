package com.android.serveeasyops.data.push

import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.google.android.gms.tasks.Tasks
import com.android.serveeasyops.data.local.SessionManager
import dagger.hilt.android.AndroidEntryPoint
import java.util.concurrent.TimeUnit
import javax.inject.Inject

@AndroidEntryPoint
class BookingMessagingService : FirebaseMessagingService() {
    @Inject lateinit var sessions: SessionManager
    @Inject lateinit var devices: DeviceRegistration
    @Inject lateinit var delivery: BookingPushScheduler

    override fun onNewToken(token: String) {
        devices.schedule()
    }

    override fun onMessageReceived(message: RemoteMessage) {
        if (message.notification != null) return
        val event = BookingPush.decode(message.data) ?: return
        if (sessions.currentSession()?.userId != event.recipient) return
        delivery.enqueue(event, expedited = message.priority == RemoteMessage.PRIORITY_HIGH)
    }
}

internal object PushTokenSource {
    fun current(): String = Tasks.await(FirebaseMessaging.getInstance().token, 15, TimeUnit.SECONDS)
}
