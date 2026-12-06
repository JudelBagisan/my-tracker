package com.mytracker.app.feature.auth

import androidx.lifecycle.ViewModelStore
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

    private fun model(repo: FakeAuth): AuthViewModel = AuthViewModel { repo }.also { models.put("auth", it) }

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

    private class FakeAuth : AuthRepository {
        override val session = MutableStateFlow(AuthSession())
        var restoreGate: CompletableDeferred<Unit>? = null
        var signIns = 0
        var links = 0
        var lastEmail = ""
        var lastPassword = ""
        var failure: Exception? = null
        var revoked = true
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
        override suspend fun signOut(): Boolean { session.value = AuthSession(loading = false); return revoked }
        override suspend fun close() = Unit
    }
}
