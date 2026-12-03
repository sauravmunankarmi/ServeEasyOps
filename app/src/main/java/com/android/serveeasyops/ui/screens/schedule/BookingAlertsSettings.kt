package com.android.serveeasyops.ui.screens.schedule

import android.Manifest
import android.app.NotificationManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.PersistableBundle
import android.provider.Settings
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.android.serveeasyops.BuildConfig
import com.android.serveeasyops.R
import com.android.serveeasyops.data.push.PushTokenSource
import com.android.serveeasyops.ui.components.StatusNotice
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun BookingAlertsSettings(): (() -> Unit)? {
    if (!BuildConfig.FCM_ENABLED) return null
    val context = LocalContext.current
    val manager = context.getSystemService(NotificationManager::class.java)
    val scope = rememberCoroutineScope()
    var open by remember { mutableStateOf(false) }
    var status by remember { mutableIntStateOf(0) }
    var requestingToken by remember { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        status = if (granted) R.string.alerts_enabled else R.string.alerts_disabled
    }
    if (open) AlertDialog(
        onDismissRequest = { open = false },
        title = { Text(stringResource(R.string.booking_alerts)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.booking_alerts_explanation))
                when (status) {
                    R.string.alerts_disabled, R.string.fcm_token_unavailable -> StatusNotice(status)
                    0 -> Unit
                    else -> Text(stringResource(status))
                }
                if (BuildConfig.DEBUG && BuildConfig.USE_MOCK_API) {
                    TextButton(enabled = !requestingToken, onClick = {
                        requestingToken = true
                        scope.launch {
                            try {
                                val token = withContext(Dispatchers.IO) { PushTokenSource.current() }
                                if (token == null) {
                                    status = R.string.fcm_token_unavailable
                                } else {
                                    val clip = ClipData.newPlainText("FCM registration token", token)
                                    clip.description.extras = PersistableBundle().apply {
                                        putBoolean("android.content.extra.IS_SENSITIVE", true)
                                    }
                                    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
                                    status = R.string.fcm_token_copied
                                }
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Exception) {
                                status = R.string.fcm_token_unavailable
                            } finally {
                                requestingToken = false
                            }
                        }
                    }) { Text(stringResource(R.string.copy_fcm_token)) }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (Build.VERSION.SDK_INT >= 33 &&
                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                ) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                else status = if (manager.areNotificationsEnabled()) R.string.alerts_enabled else R.string.alerts_disabled
            }) { Text(stringResource(R.string.enable_booking_alerts)) }
        },
        dismissButton = {
            TextButton(onClick = {
                context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
            }) { Text(stringResource(R.string.alerts_system_settings)) }
        },
    )
    return {
        status = if (manager.areNotificationsEnabled()) R.string.alerts_enabled else 0
        open = true
    }
}
