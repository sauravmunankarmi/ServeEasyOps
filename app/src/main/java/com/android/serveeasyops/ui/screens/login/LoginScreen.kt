package com.android.serveeasyops.ui.screens.login

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.android.serveeasyops.R
import com.android.serveeasyops.data.repository.SignInResult
import com.android.serveeasyops.ui.components.FieldError
import com.android.serveeasyops.ui.components.NoticeKind
import com.android.serveeasyops.ui.components.StatusNotice
import com.android.serveeasyops.ui.theme.LocalDaybook
import com.android.serveeasyops.ui.theme.OpsLayout
import com.android.serveeasyops.ui.theme.ServeEasyOpsTheme

@Composable
fun LoginRoute(viewModel: LoginViewModel, expired: Boolean) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    LoginScreen(
        state = state,
        expired = expired,
        onEmailChange = viewModel::updateEmail,
        onPasswordChange = viewModel::updatePassword,
        onSubmit = viewModel::submit,
    )
}

@Composable
fun LoginScreen(
    state: LoginUiState,
    expired: Boolean,
    onEmailChange: (String) -> Unit,
    onPasswordChange: (String) -> Unit,
    onSubmit: () -> Unit,
) {
    var passwordVisible by remember { mutableStateOf(false) }
    val message = when (state.result) {
        SignInResult.INVALID_INPUT -> R.string.login_invalid_input
        SignInResult.BAD_CREDENTIALS -> R.string.login_bad_credentials
        SignInResult.FORBIDDEN_ROLE -> R.string.login_forbidden_role
        SignInResult.CONNECTION_ERROR -> R.string.login_connection_error
        SignInResult.SERVER_ERROR -> R.string.login_server_error
        SignInResult.STORAGE_ERROR -> R.string.login_storage_error
        else -> R.string.login_session_expired.takeIf { expired && !state.submitting }
    }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        unfocusedBorderColor = MaterialTheme.colorScheme.outline,
        focusedContainerColor = MaterialTheme.colorScheme.surface,
        unfocusedContainerColor = MaterialTheme.colorScheme.surface,
        errorContainerColor = MaterialTheme.colorScheme.surface,
    )
    Column(
        Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        BrandPanel()
        Column(
            Modifier.widthIn(max = OpsLayout.formMaxWidth).fillMaxWidth().padding(horizontal = OpsLayout.screenPadding, vertical = OpsLayout.sectionGap),
            verticalArrangement = Arrangement.spacedBy(OpsLayout.sectionGap),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(OpsLayout.labelGap)) {
                Text(stringResource(R.string.login_sign_in), style = MaterialTheme.typography.headlineMedium)
            }
            Column(verticalArrangement = Arrangement.spacedBy(OpsLayout.elementGap)) {
                OutlinedTextField(
                    value = state.email,
                    onValueChange = onEmailChange,
                    modifier = Modifier.fillMaxWidth().heightIn(min = OpsLayout.fieldHeight),
                    shape = OpsLayout.inputShape,
                    colors = fieldColors,
                    enabled = !state.submitting,
                    label = { Text(stringResource(R.string.login_email)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next),
                    isError = state.emailError != null,
                    supportingText = state.emailError?.let { error ->
                        { FieldError(if (error == EmailError.REQUIRED) R.string.login_email_required else R.string.login_email_invalid) }
                    },
                )
                OutlinedTextField(
                    value = state.password,
                    onValueChange = onPasswordChange,
                    modifier = Modifier.fillMaxWidth().heightIn(min = OpsLayout.fieldHeight),
                    shape = OpsLayout.inputShape,
                    colors = fieldColors,
                    enabled = !state.submitting,
                    label = { Text(stringResource(R.string.login_password)) },
                    singleLine = true,
                    visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { passwordVisible = !passwordVisible }, modifier = Modifier.size(OpsLayout.touchTarget)) {
                            Icon(
                                painterResource(if (passwordVisible) R.drawable.ic_visibility_off else R.drawable.ic_visibility),
                                contentDescription = stringResource(if (passwordVisible) R.string.login_hide_password else R.string.login_show_password),
                            )
                        }
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { onSubmit() }),
                    isError = state.passwordRequired,
                    supportingText = if (state.passwordRequired) {
                        { FieldError(R.string.login_password_required) }
                    } else null,
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(OpsLayout.elementGap)) {
                if (message != null) {
                    StatusNotice(
                        message,
                        kind = if (state.result == SignInResult.CONNECTION_ERROR) NoticeKind.Offline else NoticeKind.Error,
                    )
                }
                Button(
                    onClick = onSubmit,
                    enabled = !state.submitting,
                    modifier = Modifier.fillMaxWidth().heightIn(min = OpsLayout.touchTarget),
                    shape = OpsLayout.buttonShape,
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(OpsLayout.labelGap),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (state.submitting) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        Text(stringResource(if (state.submitting) R.string.login_submitting else R.string.login_sign_in))
                    }
                }
            }
        }
    }
}

@Composable
private fun BrandPanel() {
    val colors = LocalDaybook.current
    val compact = LocalConfiguration.current.screenHeightDp < 480 || LocalDensity.current.fontScale >= 1.6f
    BoxWithConstraints(
        Modifier.widthIn(max = OpsLayout.formMaxWidth).fillMaxWidth().background(colors.ticket),
    ) {
        if (!compact && maxWidth >= 280.dp) {
            Image(
                painterResource(R.drawable.brand_dial), null,
                Modifier.height(188.dp).align(Alignment.CenterEnd),
                contentScale = ContentScale.FillHeight,
                colorFilter = ColorFilter.tint(colors.accent),
            )
        }
        Column(
            Modifier.padding(OpsLayout.screenPadding),
            verticalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 32.dp),
        ) {
            Icon(painterResource(R.drawable.brand_mark), null, Modifier.size(36.dp), tint = colors.accent)
            Text(
                stringResource(if (compact) R.string.app_name else R.string.brand_wordmark),
                color = colors.onTicket, style = MaterialTheme.typography.headlineMedium,
            )
        }
    }
}

@PreviewLightDark
@Composable
private fun LoginPreview() {
    ServeEasyOpsTheme {
        Surface(color = MaterialTheme.colorScheme.background) {
            LoginScreen(
                state = LoginUiState(email = "staff", emailError = EmailError.INVALID),
                expired = false,
                onEmailChange = {},
                onPasswordChange = {},
                onSubmit = {},
            )
        }
    }
}
