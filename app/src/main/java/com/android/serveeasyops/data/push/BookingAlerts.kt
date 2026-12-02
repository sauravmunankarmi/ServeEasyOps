package com.android.serveeasyops.data.push

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.core.app.NotificationCompat
import com.android.serveeasyops.MainActivity
import com.android.serveeasyops.R
import com.android.serveeasyops.domain.model.Booking
import com.android.serveeasyops.navigation.bookingUri
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.Clock
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class BookingAlerts @Inject constructor(
    @ApplicationContext private val context: Context,
    private val clock: Clock,
) {
    private val manager = context.getSystemService(NotificationManager::class.java)

    internal fun createChannels() {
        manager.createNotificationChannels(listOf(
            NotificationChannel(NEW_CHANNEL, context.getString(R.string.alert_channel_new), NotificationManager.IMPORTANCE_DEFAULT),
            NotificationChannel(CANCELLED_CHANNEL, context.getString(R.string.alert_channel_cancelled), NotificationManager.IMPORTANCE_DEFAULT),
        ))
    }

    internal fun postOnce(push: BookingPush, booking: Booking) {
        // REST or the socket may reach Room before an FCM delivery, especially on a cold process.
        // Remember which FCM revisions have been presented independently of the Room revision.
        val receipts = context.getSharedPreferences("booking_push_receipts", Context.MODE_PRIVATE)
        val key = "${push.recipient}:${push.id}"
        if (receipts.getLong(key, 0) >= push.revision) return
        if (!receipts.edit().putLong(key, push.revision).commit()) return
        if (!manager.areNotificationsEnabled()) return
        post(push.type, booking, push.recipient)
    }

    private fun post(type: BookingPushType, booking: Booking, recipient: String) {
        val channel = if (type == BookingPushType.NEW) NEW_CHANNEL else CANCELLED_CHANNEL
        if (manager.getNotificationChannel(channel)?.importance == NotificationManager.IMPORTANCE_NONE) return
        val intent = Intent(context, MainActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            data = bookingUri(booking.id)
            putExtra(RECIPIENT, recipient)
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val tap = PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val time = DateTimeFormatter.ofPattern("HH:mm").withZone(clock.zone).format(booking.slot)
        val title = if (type == BookingPushType.NEW) R.string.alert_channel_new else R.string.alert_title_cancelled
        val notification = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_booking_alert)
            .setContentTitle(context.getString(title))
            .setContentText(context.getString(R.string.alert_booking_summary, booking.customer, booking.service, time))
            .setContentIntent(tap)
            .setAutoCancel(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setExtras(Bundle().apply { putString(RECIPIENT, recipient) })
            .build()
        val tag = "$TAG_PREFIX${booking.id}"
        if (type == BookingPushType.CANCELLED) manager.cancel(tag, NOTIFICATION_ID)
        manager.notify(tag, NOTIFICATION_ID, notification)
    }

    internal fun clearOtherRecipients(recipient: String?) {
        manager.activeNotifications.forEach {
            if (it.tag?.startsWith(TAG_PREFIX) == true &&
                (recipient == null || it.notification.extras.getString(RECIPIENT) != recipient)
            ) manager.cancel(it.tag, it.id)
        }
    }

    companion object {
        const val RECIPIENT = "booking_notification_recipient"
        private const val NEW_CHANNEL = "new_bookings"
        private const val CANCELLED_CHANNEL = "booking_cancelled"
        private const val TAG_PREFIX = "booking-alert:"
        private const val NOTIFICATION_ID = 1
    }
}
