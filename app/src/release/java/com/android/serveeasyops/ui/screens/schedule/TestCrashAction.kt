package com.android.serveeasyops.ui.screens.schedule

import androidx.compose.runtime.Composable

@Composable
@Suppress("UNUSED_PARAMETER")
internal fun TestCrashMenuItem(action: (() -> Unit)?, closeMenu: () -> Unit) = Unit

@Composable
internal fun rememberTestCrashAction(): (() -> Unit)? = null
