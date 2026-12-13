package com.mytracker.app.feature.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mytracker.app.core.database.LocalDataController
import com.mytracker.app.core.database.LocalDataState
import com.mytracker.app.feature.expenses.ExpenseController
import com.mytracker.app.feature.calendar.CalendarController
import com.mytracker.app.feature.calendar.CalendarSource
import com.mytracker.app.feature.expenses.ExpenseDataSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class AuthUiState(
    val session: AuthSession = AuthSession(),
    val page: AuthPage = AuthPage.SignIn,
    val busy: Boolean = true,
    val processingLink: Boolean = false,
    val message: String? = null,
    val isError: Boolean = false,
    val localData: LocalDataState = LocalDataState(),
    val logoutPendingCount: Int = 0,
    val signingOut: Boolean = false,
)

class AuthViewModel(
    localFactory: (CoroutineScope) -> LocalDataController,
    private val expenseSourceFactory: ((String, LocalDataController, AuthRepository) -> ExpenseDataSource)? = null,
    private val processOwned: Boolean = false,
    private val calendarSourceFactory: ((String, LocalDataController, AuthRepository) -> CalendarSource)? = null,
    private val syncShared: (String) -> Unit = {},
    private val onAccountReady: (String) -> Unit = {},
    repositoryFactory: (CoroutineScope) -> AuthRepository,
) : ViewModel() {
    private val repository = repositoryFactory(viewModelScope)
    private val localData = localFactory(viewModelScope)
    private val mutableState = MutableStateFlow(AuthUiState())
    val state = mutableState.asStateFlow()
    private val operations = Mutex()
    private var pendingOperations = 0
    private var pendingLinks = 0
    private var logoutInProgress = false
    internal val shared = com.mytracker.app.feature.shared.SharedController(viewModelScope) { account, name, args ->
        (repository as SupabaseAuthRepository).sharedRpc(account, name, args)
    }
    val expenses = ExpenseController(viewModelScope)
    val calendar = CalendarController(viewModelScope)
    private var expenseAccount: String? = null

    private fun bindExpenses() {
        val current = state.value
        val account = current.session.userId?.takeIf {
            !current.session.loading && !current.session.needsNewPassword &&
                current.localData.ready && current.localData.accountId == it
        }
        if (account == expenseAccount) return
        expenseAccount = account
        shared.bind(account, account?.let { (localData as? com.mytracker.app.core.database.AccountStorage)?.repository(it) }) {
            if (account != null) syncShared(account)
        }
        calendar.bind(account?.let { calendarSourceFactory?.invoke(it, localData, repository) })
        expenses.bind(if (account == null) null else expenseSourceFactory?.invoke(account, localData, repository))
        if (account != null) onAccountReady(account)
    }

    init {
        viewModelScope.launch {
            repository.session.collectLatest { session ->
                val recovered = state.value.session.refreshFailed && !session.refreshFailed &&
                    state.value.session.userId == session.userId
                mutableState.update {
                    it.copy(session = session,
                        logoutPendingCount = if (it.session.userId == session.userId) it.logoutPendingCount else 0,
                        page = when {
                        session.needsNewPassword -> AuthPage.NewPassword
                        it.page == AuthPage.NewPassword -> AuthPage.SignIn
                        else -> it.page
                    })
                }
                bindExpenses()
                if (!logoutInProgress && !session.loading) localData.switchAccount(session.userId)
                if (recovered && !logoutInProgress && !session.needsNewPassword)
                    session.userId?.let(onAccountReady)
            }
        }
        viewModelScope.launch {
            localData.state.collect { data -> mutableState.update { it.copy(localData = data) }; bindExpenses() }
        }
        perform { repository.restore() }
    }

    fun navigate(page: AuthPage) {
        if (state.value.busy || state.value.session.needsNewPassword || page == AuthPage.NewPassword) return
        mutableState.update { it.copy(page = page, message = null, isError = false) }
    }

    fun submit(email: String, password: String, confirmation: String) {
        if (state.value.busy) return
        val page = state.value.page
        val error = validateAuthInput(page, email, password, confirmation)
        if (error != null) {
            mutableState.update { it.copy(message = error, isError = true) }
            return
        }
        perform {
            when (page) {
                AuthPage.SignIn -> repository.signIn(email.trim(), password)
                AuthPage.Register -> {
                    repository.register(email.trim(), password)
                    message("Check your email for a confirmation link. Open the newest link on this phone. If you already have an account, sign in or reset your password.")
                }
                AuthPage.ForgotPassword -> {
                    repository.recover(email.trim())
                    message("If an account exists for this email, you will receive a reset link. Open the newest link on this phone.")
                }
                AuthPage.NewPassword -> {
                    repository.updatePassword(password)
                    message("Your password has been updated.")
                }
            }
        }
    }

    fun acceptLink(link: String) {
        // Queue behind restoration/requests; a warm-start email intent must not be dropped.
        perform(isLink = true) { repository.acceptLink(link) }
    }

    fun signOut() = signOutInternal(discardPending = false)
    fun discardPendingAndSignOut() = signOutInternal(discardPending = true)
    fun cancelSignOut() { mutableState.update { it.copy(logoutPendingCount = 0) } }

    fun setStartDestination(destination: String) {
        val accountId = state.value.session.userId ?: return
        if (state.value.busy) return
        perform { localData.setStartDestination(accountId, destination) }
    }

    fun retryLocalData() {
        if (state.value.busy) return
        perform { localData.switchAccount(state.value.session.userId) }
    }

    private fun signOutInternal(discardPending: Boolean) {
        if (state.value.busy) return
        perform {
            logoutInProgress = true
            mutableState.update { it.copy(signingOut = true) }
            try {
                val accountId = state.value.session.userId
                if (accountId != null) {
                    val pending = try {
                        localData.prepareLogout(accountId, discardPending)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        throw AuthProblem("Could not clear your local data. You are still signed in. Try again.")
                    }
                    if (pending > 0) {
                        mutableState.update { it.copy(logoutPendingCount = pending) }
                        return@perform
                    }
                }
                mutableState.update { it.copy(logoutPendingCount = 0) }
                val revoked = repository.signOut()
                mutableState.update { it.copy(page = AuthPage.SignIn) }
                message(if (revoked) "You are signed out." else
                    "Signed out on this phone. The server could not be reached to revoke the session.")
            } finally {
                logoutInProgress = false
                mutableState.update { it.copy(signingOut = false) }
                localData.switchAccount(repository.session.value.userId)
            }
        }
    }

    private fun message(value: String) {
        mutableState.update { it.copy(message = value, isError = false) }
    }

    private fun perform(isLink: Boolean = false, block: suspend () -> Unit) {
        // Set synchronously to stop duplicate taps before the coroutine starts.
        pendingOperations++
        if (isLink) pendingLinks++
        mutableState.update { it.copy(busy = true, processingLink = it.processingLink || isLink) }
        viewModelScope.launch {
            operations.withLock {
                mutableState.update { it.copy(busy = true, message = null, isError = false) }
                try {
                    block()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    mutableState.update { it.copy(message = friendlyError(error).userMessage, isError = true) }
                } finally {
                    pendingOperations--
                    if (isLink) pendingLinks--
                    mutableState.update { it.copy(busy = pendingOperations > 0, processingLink = pendingLinks > 0) }
                }
            }
        }
    }

    override fun onCleared() {
        if (processOwned) return // WorkManager shares the process session and storage.
        // A bounded resource cleanup must outlive cancellation of the UI scope.
        viewModelScope.launch(NonCancellable) {
            try { localData.close() } finally { repository.close() }
        }
    }
}
