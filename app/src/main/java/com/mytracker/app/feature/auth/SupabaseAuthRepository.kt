package com.mytracker.app.feature.auth

import com.mytracker.app.BuildConfig
import com.mytracker.app.feature.expenses.PersonalCollectionSource
import com.mytracker.app.feature.expenses.decodePersonalCollections
import io.github.jan.supabase.postgrest.Postgrest
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.FlowType
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.exception.AuthRestException
import io.github.jan.supabase.auth.providers.builtin.Email
import io.github.jan.supabase.auth.status.SessionStatus
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.exceptions.RestException
import io.github.jan.supabase.logging.LogLevel
import io.ktor.client.engine.okhttp.OkHttp
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.mytracker.app.core.sync.UploadRemote
import com.mytracker.app.core.sync.DownloadRemote
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.*

class SupabaseAuthRepository(
    private val store: EncryptedAuthStore,
    private val scope: CoroutineScope,
) : AccountApi, AuthRepository, PersonalCollectionSource, UploadRemote, DownloadRemote {
    private val client = if (BuildConfig.SUPABASE_URL.isNotBlank() && BuildConfig.SUPABASE_PUBLISHABLE_KEY.isNotBlank()) {
        createSupabaseClient(BuildConfig.SUPABASE_URL, BuildConfig.SUPABASE_PUBLISHABLE_KEY) {
            defaultLogLevel = LogLevel.NONE
            httpEngine = OkHttp.create {
                config { callTimeout(30, java.util.concurrent.TimeUnit.SECONDS) }
            }
            install(Auth) {
                flowType = FlowType.PKCE
                sessionManager = store
                codeVerifierCache = store
                autoLoadFromStorage = false
            }
            install(Postgrest)
        }
    } else null
    private val mutableSession = MutableStateFlow(AuthSession())
    override val session = mutableSession.asStateFlow()
    private var observer: Job? = null
    private var recoveryUser: String? = null
    private val auth get() = client?.auth ?: throw AuthProblem(
        "Account setup is missing from this build. Install a configured My Tracker build.",
    )

    private val initialization = Mutex()
    private var restored = false

    override suspend fun restore() = initialization.withLock {
        if (restored) return@withLock
        try {
            auth.awaitInitialization()
            recoveryUser = store.read("recovery_user")
            observeSession()
            auth.loadFromStorage()
            restored = true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            mutableSession.value = AuthSession(loading = false)
            throw friendlyError(error)
        }
    }

    fun canUpload(account: String): Boolean {
        val active = session.value
        return active.userId == account && !active.loading && !active.needsNewPassword &&
            !active.refreshFailed && auth.currentUserOrNull()?.id == account
    }

    override suspend fun profile(account: String, update: com.mytracker.app.core.database.Profile?): com.mytracker.app.core.database.Profile {
        val result = sharedRpc(account, "account_profile", buildJsonObject {
            update?.let { put("p_name", it.name); put("p_zone", it.zone) }
        }).jsonObject
        return com.mytracker.app.core.database.Profile(result.getValue("name").jsonPrimitive.content,
            java.time.ZoneId.of(result.getValue("zone").jsonPrimitive.content).id)
    }

    override suspend fun deleteAccount(account: String) {
        val result = sharedRpc(account, "delete_my_account", buildJsonObject { put("p_confirm_user", account) })
        when (result.jsonPrimitive.content) {
            "deleted" -> Unit
            "transfer_required" -> throw AuthProblem("Open Shared → Members and transfer each collection with other members to an editor first.")
            else -> throw AuthProblem("Sign in again with your password to delete this account.")
        }
    }

    internal suspend fun sharedRpc(account: String, name: String, args: JsonObject): JsonElement {
        check(canUpload(account))
        val data = checkNotNull(client).postgrest.rpc(name, args).data
        check(canUpload(account))
        return if (data.isBlank()) JsonNull else Json.parseToJsonElement(data)
    }

    override suspend fun apply(account: String, operation: String, payload: JsonObject): JsonObject {
        check(canUpload(account))
        val arguments = buildJsonObject { put("p_operation", operation); put("p_change", payload) }
        val response = checkNotNull(client).postgrest.rpc("apply_expense", arguments).data
        check(canUpload(account))
        return Json.parseToJsonElement(response).jsonObject
    }

    override suspend fun pull(account: String, book: String, after: Long, limit: Int): JsonArray {
        check(canUpload(account))
        val args = buildJsonObject {
            put("p_book", book)
            put("p_after", after)
            put("p_limit", limit)
        }
        val response = checkNotNull(client).postgrest.rpc("pull_expenses", args).data
        check(canUpload(account))
        return Json.parseToJsonElement(response).jsonArray
    }

    internal suspend fun applyActivity(account: String, operation: String, payload: JsonObject): JsonObject {
        check(canUpload(account))
        val args = buildJsonObject { put("p_operation", operation); put("p_change", payload) }
        val result = checkNotNull(client).postgrest.rpc("apply_activity", args).data
        check(canUpload(account))
        return Json.parseToJsonElement(result).jsonObject
    }

    internal suspend fun pullActivities(account: String, calendar: String, after: Long, limit: Int): JsonArray {
        check(canUpload(account))
        val args = buildJsonObject { put("p_calendar", calendar); put("p_after", after); put("p_limit", limit) }
        val result = checkNotNull(client).postgrest.rpc("pull_activities", args).data
        check(canUpload(account))
        return Json.parseToJsonElement(result).jsonArray
    }

    private fun observeSession() {
        if (observer != null) return
        observer = scope.launch {
            auth.sessionStatus.collect { status ->
                mutableSession.value = when (status) {
                    SessionStatus.Initializing -> AuthSession()
                    is SessionStatus.NotAuthenticated -> AuthSession(loading = false)
                    is SessionStatus.Authenticated -> AuthSession(
                        loading = false,
                        userId = status.session.user?.id,
                        email = status.session.user?.email,
                        needsNewPassword = recoveryUser != null && recoveryUser == status.session.user?.id,
                    )
                    is SessionStatus.RefreshFailure -> mutableSession.value.copy(loading = false, refreshFailed = true)
                }
            }
        }
    }

    override suspend fun signIn(email: String, password: String) = request {
        clearRecovery()
        auth.signInWith(Email) { this.email = email; this.password = password }
    }

    override suspend fun register(email: String, password: String) = request {
        store.write("pending_path", "/confirm")
        auth.signUpWith(Email, redirectUrl = redirect("/confirm")) {
            this.email = email
            this.password = password
        }
        Unit
    }

    override suspend fun recover(email: String) = request {
        store.write("pending_path", "/recovery")
        auth.resetPasswordForEmail(email, redirectUrl = redirect("/recovery"))
    }

    override suspend fun acceptLink(link: String) = request {
        val callback = AuthCallback.parse(link, BuildConfig.APPLICATION_ID)
        if (store.read("pending_path") != callback.path || store.loadCodeVerifier() == null) {
            throw AuthProblem("Request a fresh email link in this app, then open the newest link on this phone.")
        }
        // Exchange first: never trust a URI's claim that it represents a recovery session.
        val session = auth.exchangeCodeForSession(callback.code, saveSession = false)
        recoveryUser = if (callback.path == "/recovery") session.user?.id else null
        store.write("recovery_user", recoveryUser)
        auth.importSession(session)
        store.write("pending_path", null)
    }

    override suspend fun updatePassword(password: String) = request {
        check(mutableSession.value.needsNewPassword)
        auth.updateUser { this.password = password }
        clearRecovery()
        mutableSession.update { it.copy(needsNewPassword = false) }
    }

    override suspend fun signOut(): Boolean {
        var revoked = true
        try {
            auth.signOut()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            revoked = false
        } finally {
            // Finish local logout even if the screen closes during the network request.
            withContext(NonCancellable) {
                auth.clearSession()
                clearRecovery()
                store.write("pending_path", null)
                mutableSession.value = AuthSession(loading = false)
            }
        }
        // Tell the user when logout was local only because server revocation failed.
        return revoked
    }

    private suspend fun clearRecovery() {
        store.write("recovery_user", null)
        recoveryUser = null
    }

    override suspend fun close() {
        observer?.cancel()
        client?.close()
    }

    override suspend fun initializeCollections(accountId: String): List<com.mytracker.app.core.database.LocalCollection> {
        check(session.value.userId == accountId && !session.value.needsNewPassword)
        val data = checkNotNull(client).postgrest.rpc("initialize_personal_collections").data
        check(session.value.userId == accountId && !session.value.needsNewPassword)
        return decodePersonalCollections(data, accountId)
    }

    private fun redirect(path: String) = "${BuildConfig.APPLICATION_ID}://auth$path"

    private suspend fun request(block: suspend () -> Unit) {
        try { block() } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) { throw friendlyError(error) }
    }
}

internal fun friendlyError(error: Exception): AuthProblem {
    if (error is AuthProblem) return error
    val message = when {
        error is IOException -> "Could not connect. Check your internet connection and try again."
        error is AuthRestException -> when (error.error) {
            "invalid_credentials" -> "Email or password is incorrect."
            "email_not_confirmed" -> "Verify your email before signing in. Open the newest confirmation email on this phone."
            "over_email_send_rate_limit", "over_request_rate_limit" -> "Too many requests. Wait a few minutes before trying again."
            "email_address_not_authorized" -> "Email delivery is restricted for this test project. Use an authorized test email or ask the app owner to configure email delivery."
            "weak_password" -> "Choose a stronger password with at least 8 characters."
            "same_password" -> "Choose a different password from your current password."
            "otp_expired", "flow_state_expired", "flow_state_not_found", "bad_code_verifier" ->
                "This link has expired or was already used. Request a new link on this phone."
            "user_already_exists", "email_exists" -> "Unable to create this account. Try signing in or resetting your password."
            else -> "The account request could not be completed. Try again shortly."
        }
        error is RestException && error.statusCode == 429 -> "Too many requests. Please wait before trying again."
        else -> "The account request could not be completed. Check your connection and try again."
    }
    return AuthProblem(message)
}
