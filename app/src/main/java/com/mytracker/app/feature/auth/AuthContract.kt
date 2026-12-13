package com.mytracker.app.feature.auth

import java.net.URI
import java.net.URLDecoder
import kotlinx.coroutines.flow.StateFlow

enum class AuthPage { SignIn, Register, ForgotPassword, NewPassword }

data class AuthSession(
    val loading: Boolean = true,
    val userId: String? = null,
    val email: String? = null,
    val needsNewPassword: Boolean = false,
    val refreshFailed: Boolean = false,
)

interface AccountApi {
    suspend fun profile(account: String, update: com.mytracker.app.core.database.Profile? = null): com.mytracker.app.core.database.Profile
    suspend fun deleteAccount(account: String)
}

interface AuthRepository {
    val session: StateFlow<AuthSession>
    suspend fun restore()
    suspend fun signIn(email: String, password: String)
    suspend fun register(email: String, password: String)
    suspend fun recover(email: String)
    suspend fun acceptLink(link: String)
    suspend fun updatePassword(password: String)
    suspend fun signOut(): Boolean
    suspend fun close()
}

class AuthProblem(val userMessage: String) : Exception()

data class AuthCallback(val code: String, val path: String) {
    companion object {
        fun parse(link: String, applicationId: String): AuthCallback {
            val uri = try { URI(link) } catch (_: Exception) { invalidLink() }
            if (uri.scheme != applicationId || uri.rawAuthority != "auth" ||
                uri.path !in setOf("/confirm", "/recovery") || uri.fragment != null
            ) invalidLink()
            val parameters = try {
                uri.rawQuery.orEmpty().split('&').filter { it.isNotEmpty() }.map {
                    val pair = it.split('=', limit = 2)
                    URLDecoder.decode(pair[0], "UTF-8") to
                        URLDecoder.decode(pair.getOrElse(1) { "" }, "UTF-8")
                }
            } catch (_: IllegalArgumentException) { invalidLink() }
            if (parameters.any { it.first == "error" || it.first == "error_code" }) invalidLink()
            val codes = parameters.filter { it.first == "code" }
            if (codes.size != 1 || codes.single().second.isBlank() || codes.single().second.length > 4096) invalidLink()
            return AuthCallback(codes.single().second, uri.path)
        }

        private fun invalidLink(): Nothing = throw AuthProblem(
            "This email link is invalid or expired. Request a new link and open it on this phone.",
        )
    }
}

internal fun validateAuthInput(page: AuthPage, email: String, password: String, confirmation: String): String? = when {
    page != AuthPage.NewPassword && !email.trim().matches(Regex("[^\\s@]+@[^\\s@]+\\.[^\\s@]+")) ->
        "Enter a valid email address."
    page == AuthPage.SignIn && password.isEmpty() -> "Enter your password."
    page in setOf(AuthPage.Register, AuthPage.NewPassword) && password.length < 8 ->
        "Use a password with at least 8 characters."
    page in setOf(AuthPage.Register, AuthPage.NewPassword) && password != confirmation ->
        "The passwords do not match."
    else -> null
}
