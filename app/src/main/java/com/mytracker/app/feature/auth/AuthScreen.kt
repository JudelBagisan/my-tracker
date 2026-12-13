package com.mytracker.app.feature.auth

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mytracker.app.MyTrackerApp
import com.mytracker.app.core.designsystem.TrackerCard
import com.mytracker.app.core.designsystem.IconTile
import com.mytracker.app.core.designsystem.TrackerIcon
import com.mytracker.app.R
import androidx.compose.material3.IconButton
import com.mytracker.app.core.sync.UploadState

@Composable
fun AuthenticatedApp(viewModel: AuthViewModel, upload: UploadState, retry: (String) -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    when {
        state.session.loading || state.processingLink -> Surface(Modifier.fillMaxSize()) {
            Box(Modifier.safeDrawingPadding(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    CircularProgressIndicator()
                    Text(if (state.processingLink) "Opening your email link…" else "Restoring your session…")
                }
            }
        }
        state.session.userId != null && !state.session.needsNewPassword -> key(state.session.userId) {
            if (!state.localData.ready || state.localData.accountId != state.session.userId) {
                Surface(Modifier.fillMaxSize()) {
                    Column(Modifier.safeDrawingPadding().padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        Text(state.localData.error ?: if (state.signingOut) "Signing out…" else "Opening your local data…")
                        if (state.localData.error != null) {
                            Button(onClick = viewModel::retryLocalData, enabled = !state.busy) { Text("Retry") }
                        } else CircularProgressIndicator()
                    }
                }
            } else MyTrackerApp(
                accountId = requireNotNull(state.session.userId),
                accountEmail = state.session.email.orEmpty(),
                authMessage = if (state.session.refreshFailed)
                    "Your session could not refresh. Connect to the internet to access cloud data." else state.message,
                accountBusy = state.busy,
                signingOut = state.signingOut,
                onSignOut = viewModel::signOut,
                startDestination = state.localData.startDestination,
                pendingCount = state.localData.pendingCount,
                upload = upload.takeIf { it.account == state.session.userId } ?: UploadState(),
                retryUpload = { state.session.userId?.let(retry) },
                onStartDestinationChange = viewModel::setStartDestination,
                expenses = viewModel.expenses,
                calendar = viewModel.calendar,
                shared = viewModel.shared,
                settings = com.mytracker.app.feature.shell.SettingsActions(state.localData,
                    viewModel::saveProfile, viewModel::display, viewModel::deleteAccount),
            )
        }
        else -> AuthScreen(state, viewModel::navigate, viewModel::submit, viewModel::signOut)
    }
    if (state.logoutPendingCount > 0) {
        AlertDialog(
            onDismissRequest = viewModel::cancelSignOut,
            title = { Text("Unsynced changes on this phone") },
            text = { Text("${state.logoutPendingCount} pending changes. Signing out discards unsynced purchases, activities, shared edits and private recovery drafts. Only synced records can be restored.") },
            confirmButton = { TextButton(onClick = viewModel::discardPendingAndSignOut, enabled = !state.busy) { Text("Discard and sign out") } },
            dismissButton = { TextButton(onClick = viewModel::cancelSignOut, enabled = !state.busy) { Text("Stay signed in") } },
        )
    }
}

@Composable
private fun AuthScreen(
    state: AuthUiState,
    navigate: (AuthPage) -> Unit,
    submit: (String, String, String) -> Unit,
    signOut: () -> Unit,
) {
    var email by rememberSaveable { mutableStateOf("") }
    // Passwords intentionally use memory only, never rememberSaveable or SavedStateHandle.
    var password by remember(state.page) { mutableStateOf("") }
    var confirmation by remember(state.page) { mutableStateOf("") }
    val newPassword = state.page in setOf(AuthPage.Register, AuthPage.NewPassword)
    val title = when (state.page) {
        AuthPage.SignIn -> "Welcome back"
        AuthPage.Register -> "Create your account"
        AuthPage.ForgotPassword -> "Reset your password"
        AuthPage.NewPassword -> "Choose a new password"
    }
    val action = when (state.page) {
        AuthPage.SignIn -> "Sign in"
        AuthPage.Register -> "Create account"
        AuthPage.ForgotPassword -> "Send reset link"
        AuthPage.NewPassword -> "Save new password"
    }
    BackHandler(enabled = state.page != AuthPage.SignIn && !state.busy) {
        if (state.page == AuthPage.NewPassword) signOut() else navigate(AuthPage.SignIn)
    }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Box(Modifier.safeDrawingPadding().imePadding(), contentAlignment = Alignment.TopCenter) {
            Column(
                Modifier.widthIn(max = 520.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                IconTile(R.drawable.ic_expenses)
                Text("My Tracker", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleMedium)
                Text(title, style = MaterialTheme.typography.headlineLarge)
                TrackerCard {
                    if (state.page != AuthPage.SignIn) Text(when (state.page) {
                        AuthPage.SignIn -> ""
                        AuthPage.Register -> "Use an email you can open on this phone."
                        AuthPage.ForgotPassword -> "We’ll email a link to help you get back in."
                        AuthPage.NewPassword -> "Use at least 8 characters. Choose a password you haven’t used before."
                    }, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (state.page != AuthPage.NewPassword) {
                        OutlinedTextField(
                            email, { email = it }, label = { Text("Email") }, singleLine = true,
                            enabled = !state.busy, modifier = Modifier.fillMaxWidth(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                            leadingIcon = { TrackerIcon(R.drawable.ic_mail) },
                        )
                    }
                    if (state.page != AuthPage.ForgotPassword) {
                        PasswordField(if (newPassword) "New password" else "Password", password, !state.busy) { password = it }
                    }
                    if (newPassword) PasswordField("Confirm password", confirmation, !state.busy) { confirmation = it }
                    state.message?.let {
                        Text(it, color = if (state.isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                    }
                    if (state.session.refreshFailed) {
                        Text("Your saved session could not refresh. Reconnect to the internet; the app will retry automatically.",
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                    }
                    Button(
                        onClick = { submit(email, password, confirmation) }, enabled = !state.busy,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) { Text(if (state.busy) "Please wait…" else action) }
                    if (state.page == AuthPage.SignIn) {
                        TextButton(onClick = { navigate(AuthPage.ForgotPassword) }, enabled = !state.busy) { Text("Forgot password?") }
                        TextButton(onClick = { navigate(AuthPage.Register) }, enabled = !state.busy) { Text("Create an account") }
                    } else {
                        TextButton(onClick = {
                            if (state.page == AuthPage.NewPassword) signOut() else navigate(AuthPage.SignIn)
                        }, enabled = !state.busy) { Text(if (state.page == AuthPage.NewPassword) "Cancel and sign out" else "Back to sign in") }
                    }
                }
            }
        }
    }
}

@Composable
private fun PasswordField(label: String, value: String, enabled: Boolean, onChange: (String) -> Unit) {
    var visible by remember { mutableStateOf(false) }
    OutlinedTextField(
        value, onChange, label = { Text(label) }, singleLine = true, enabled = enabled,
        modifier = Modifier.fillMaxWidth(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        leadingIcon = { TrackerIcon(R.drawable.ic_lock) },
        trailingIcon = {
            IconButton(onClick = { visible = !visible }, enabled = enabled) { TrackerIcon(R.drawable.ic_eye, if (visible) "Hide password" else "Show password") }
        },
    )
}
