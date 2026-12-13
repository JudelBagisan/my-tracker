package com.mytracker.app.feature.auth

import androidx.lifecycle.ViewModelStore
import com.mytracker.app.core.database.AccountSettings
import com.mytracker.app.core.database.Appearance
import com.mytracker.app.core.database.Profile
import com.mytracker.app.core.database.LocalDataController
import com.mytracker.app.core.database.LocalDataState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AuthViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val models = ViewModelStore()
    @Before fun setup() { Dispatchers.setMain(dispatcher) }
    @After fun cleanup() { models.clear(); Dispatchers.resetMain() }

    private fun model(repo: FakeAuth, local: LocalDataController = FakeLocalData()): AuthViewModel =
        AuthViewModel(localFactory = { local }) { repo }.also { models.put("auth", it) }

    @Test fun pendingChangesRequireExplicitDiscardBeforeAuthLogout() = runTest(dispatcher) {
        val repo = FakeAuth()
        val local = FakeLocalData().apply { pending = 2 }
        val model = model(repo, local)
        advanceUntilIdle()
        model.submit("person@example.com", "password", "")
        advanceUntilIdle()
        model.signOut()
        advanceUntilIdle()
        assertEquals(2, model.state.value.logoutPendingCount)
        assertEquals(0, repo.signOuts)
        model.cancelSignOut()
        assertEquals(0, model.state.value.logoutPendingCount)
        assertEquals(2, local.pending)
        model.signOut()
        advanceUntilIdle()
        model.discardPendingAndSignOut()
        advanceUntilIdle()
        assertEquals(1, repo.signOuts)
        assertEquals(0, local.pending)
        assertNull(model.state.value.session.userId)
    }

    @Test fun authRefreshDuringLogoutDoesNotReopenClearedLocalAccount() = runTest(dispatcher) {
        val gate = CompletableDeferred<Unit>()
        val repo = FakeAuth().apply { signOutGate = gate }
        val local = FakeLocalData()
        val model = model(repo, local)
        advanceUntilIdle()
        model.submit("person@example.com", "password", "")
        advanceUntilIdle()
        model.signOut()
        runCurrent()
        repo.session.value = repo.session.value.copy(email = "refreshed@example.com")
        runCurrent()
        assertFalse(model.state.value.localData.ready)
        gate.complete(Unit)
        advanceUntilIdle()
        assertNull(model.state.value.session.userId)
    }

    @Test fun failedLocalCleanupKeepsSessionAndDoesNotCallServerLogout() = runTest(dispatcher) {
        val repo = FakeAuth()
        val local = FakeLocalData().apply { failCleanup = true }
        val model = model(repo, local)
        advanceUntilIdle()
        model.submit("person@example.com", "password", "")
        advanceUntilIdle()
        model.signOut()
        advanceUntilIdle()
        assertEquals(0, repo.signOuts)
        assertEquals("user-1", model.state.value.session.userId)
        assertTrue(model.state.value.message.orEmpty().contains("local data"))
    }

    @Test fun duplicateTapsSendOneRequestAndTrimEmailOnly() = runTest(dispatcher) {
        val repo = FakeAuth()
        val model = model(repo)
        advanceUntilIdle()
        model.submit(" person@example.com ", " password ", "")
        model.submit(" person@example.com ", " password ", "")
        advanceUntilIdle()
        assertEquals(1, repo.signIns)
        assertEquals("person@example.com", repo.lastEmail)
        assertEquals(" password ", repo.lastPassword)
        assertEquals("user-1", model.state.value.session.userId)
        assertFalse(model.state.value.busy)
    }

    @Test fun failedSignInKeepsUserOutsideShellAndShowsSafeError() = runTest(dispatcher) {
        val repo = FakeAuth().apply { failure = AuthProblem("Email or password is incorrect.") }
        val model = model(repo)
        advanceUntilIdle()
        model.submit("person@example.com", "password", "")
        advanceUntilIdle()
        assertNull(model.state.value.session.userId)
        assertTrue(model.state.value.isError)
        assertEquals("Email or password is incorrect.", model.state.value.message)
        assertFalse(model.state.value.busy)
    }

    @Test fun emailLinkWaitsForRestorationAndKeepsRecoveryGateAcrossStateUpdates() = runTest(dispatcher) {
        val gate = CompletableDeferred<Unit>()
        val repo = FakeAuth().apply { restoreGate = gate }
        val model = model(repo)
        model.acceptLink("recovery-link")
        runCurrent()
        assertTrue(model.state.value.processingLink)
        assertEquals(0, repo.links)
        gate.complete(Unit)
        advanceUntilIdle()
        assertEquals(1, repo.links)
        assertEquals(AuthPage.NewPassword, model.state.value.page)
        model.navigate(AuthPage.SignIn)
        assertEquals(AuthPage.NewPassword, model.state.value.page)
        model.submit("", "newpassword", "newpassword")
        advanceUntilIdle()
        assertFalse(model.state.value.session.needsNewPassword)
    }

    @Test fun cancellationIsNotDisplayedAsAnAccountFailure() = runTest(dispatcher) {
        val repo = FakeAuth().apply { failure = CancellationException() }
        val model = model(repo)
        advanceUntilIdle()
        model.submit("person@example.com", "password", "")
        advanceUntilIdle()
        assertNull(model.state.value.message)
        assertFalse(model.state.value.busy)
    }

    @Test fun offlineLogoutClearsShellAndExplainsRevocationLimit() = runTest(dispatcher) {
        val repo = FakeAuth().apply { revoked = false }
        val model = model(repo)
        advanceUntilIdle()
        model.submit("person@example.com", "password", "")
        advanceUntilIdle()
        model.signOut()
        advanceUntilIdle()
        assertNull(model.state.value.session.userId)
        assertTrue(model.state.value.message.orEmpty().contains("server could not be reached"))
    }

    @Test fun registrationNoticeDoesNotClaimAccountExists() = runTest(dispatcher) {
        val model = model(FakeAuth())
        advanceUntilIdle()
        model.navigate(AuthPage.Register)
        model.submit("person@example.com", "password123", "password123")
        advanceUntilIdle()
        assertNull(model.state.value.session.userId)
        assertTrue(model.state.value.message.orEmpty().contains("Check your email"))
    }

    @Test fun deleteRequiresConfirmationFreshLoginAndCleanQueues() = runTest(dispatcher) {
        val repo = FakeAuth()
        val local = FakeLocalData()
        val model = model(repo, local)
        advanceUntilIdle()
        model.submit("person@example.com", "password", "")
        advanceUntilIdle()
        model.deleteAccount("password", "no")
        advanceUntilIdle()
        assertEquals(1, repo.signIns)
        local.pending = 1
        model.deleteAccount("password", "DELETE")
        advanceUntilIdle()
        assertEquals(0, repo.deletions)
        local.pending = 0
        repo.failure = AuthProblem("Invalid password")
        model.deleteAccount("incorrect", "DELETE")
        advanceUntilIdle()
        assertEquals(0, repo.deletions)
        repo.failure = null
        repo.transferRequired = true
        model.deleteAccount("password", "DELETE")
        advanceUntilIdle()
        assertEquals(0, repo.signOuts)
        assertTrue(model.state.value.localData.ready)
        repo.transferRequired = false
        model.deleteAccount("password", "DELETE")
        model.deleteAccount("password", "DELETE")
        advanceUntilIdle()
        assertEquals(1, repo.deletions)
        assertEquals(1, repo.signOuts)
        assertNull(model.state.value.session.userId)
    }

    private class FakeAuth : AuthRepository, AccountApi {
        var deletions = 0
        var transferRequired = false
        override suspend fun profile(account: String, update: Profile?) = update ?: Profile()
        override suspend fun deleteAccount(account: String) {
            if (transferRequired) throw AuthProblem("Transfer first")
            deletions++
        }
        override val session = MutableStateFlow(AuthSession())
        var restoreGate: CompletableDeferred<Unit>? = null
        var signIns = 0
        var links = 0
        var lastEmail = ""
        var lastPassword = ""
        var failure: Exception? = null
        var revoked = true
        var signOuts = 0
        var signOutGate: CompletableDeferred<Unit>? = null
        override suspend fun restore() { restoreGate?.await(); session.value = AuthSession(loading = false) }
        override suspend fun signIn(email: String, password: String) {
            signIns++; lastEmail = email; lastPassword = password
            failure?.let { throw it }
            session.value = AuthSession(loading = false, userId = "user-1", email = email)
        }
        override suspend fun register(email: String, password: String) = Unit
        override suspend fun recover(email: String) = Unit
        override suspend fun acceptLink(link: String) {
            links++
            session.value = AuthSession(loading = false, userId = "user-1", needsNewPassword = true)
        }
        override suspend fun updatePassword(password: String) { session.value = session.value.copy(needsNewPassword = false) }
        override suspend fun signOut(): Boolean {
            signOuts++; signOutGate?.await()
            session.value = AuthSession(loading = false)
            return revoked
        }
        override suspend fun close() = Unit
    }

    private class FakeLocalData : LocalDataController, AccountSettings {
        override suspend fun cacheProfile(account: String, profile: Profile) = Unit
        override suspend fun display(account: String, appearance: Appearance, privacy: Boolean) = Unit
        override suspend fun deleteAccount(account: String, deleteRemote: suspend () -> Unit): Int {
            if (pending > 0) return pending
            deleteRemote()
            return prepareLogout(account, false)
        }
        override val state = MutableStateFlow(LocalDataState())
        var pending = 0
        var failCleanup = false
        override suspend fun switchAccount(accountId: String?) { state.value = LocalDataState(accountId, accountId != null) }
        override suspend fun setStartDestination(accountId: String, destination: String) = Unit
        override suspend fun prepareLogout(accountId: String, discardPending: Boolean): Int {
            if (failCleanup) error("Disk unavailable")
            if (pending > 0 && !discardPending) return pending
            pending = 0
            state.value = LocalDataState()
            return 0
        }
        override suspend fun close() = Unit
    }
}
