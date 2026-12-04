package com.android.serveeasyops.ui.screens.schedule

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import com.android.serveeasyops.BuildConfig
import com.android.serveeasyops.R

@Composable
internal fun TestCrashMenuItem(action: (() -> Unit)?, closeMenu: () -> Unit) {
    if (action != null) {
        DropdownMenuItem(text = { Text(stringResource(R.string.test_crash)) }, onClick = {
            closeMenu()
            action()
        })
    }
}

@Composable
internal fun rememberTestCrashAction(): (() -> Unit)? {
    if (!BuildConfig.TELEMETRY_ENABLED) return null
    var confirm by rememberSaveable { mutableStateOf(false) }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text(stringResource(R.string.test_crash)) },
            text = { Text(stringResource(R.string.test_crash_message)) },
            confirmButton = {
                TextButton(onClick = { throw RuntimeException("ServeEasy Ops Crashlytics test crash") }) {
                    Text(stringResource(R.string.test_crash_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirm = false }) { Text(stringResource(R.string.test_crash_cancel)) }
            },
        )
    }
    return { confirm = true }
}
