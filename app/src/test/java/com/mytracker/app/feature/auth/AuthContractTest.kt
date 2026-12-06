package com.mytracker.app.feature.auth

import org.junit.Assert.*
import org.junit.Test

class AuthContractTest {
    private val scheme = "com.mytracker.app.dev"

    @Test fun acceptsOnlyExpectedCallbackWithOneCode() {
        assertEquals(AuthCallback("abc-123", "/recovery"), AuthCallback.parse("$scheme://auth/recovery?code=abc-123", scheme))
        assertEquals("/confirm", AuthCallback.parse("$scheme://auth/confirm?code=abc", scheme).path)
    }

    @Test fun rejectsForgedMalformedExpiredAndAmbiguousLinks() {
        listOf(
            "https://auth/recovery?code=abc", "$scheme://evil/recovery?code=abc",
            "$scheme://auth.evil/recovery?code=abc", "$scheme://auth:443/recovery?code=abc",
            "$scheme://user@auth/recovery?code=abc", "$scheme://auth/other?code=abc",
            "$scheme://auth/recovery?code=", "$scheme://auth/recovery?code=a&code=b",
            "$scheme://auth/recovery?error=expired&code=a", "$scheme://auth/recovery#access_token=abc",
            "$scheme://auth/recovery?code=%xx", "$scheme://auth/recovery",
        ).forEach { link ->
            assertThrows(link, AuthProblem::class.java) { AuthCallback.parse(link, scheme) }
        }
    }

    @Test fun enforcesMatchingNewPasswordsButDoesNotRejectExistingShortPasswordsAtLogin() {
        assertNotNull(validateAuthInput(AuthPage.Register, "person@example.com", "longpassword", "otherpassword"))
        assertNotNull(validateAuthInput(AuthPage.NewPassword, "", "short", "short"))
        assertNull(validateAuthInput(AuthPage.SignIn, "person@example.com", "old", ""))
        assertNull(validateAuthInput(AuthPage.NewPassword, "", "longpassword", "longpassword"))
        assertNotNull(validateAuthInput(AuthPage.ForgotPassword, "bad email", "", ""))
        assertNull(validateAuthInput(AuthPage.ForgotPassword, " person@example.com ", "", ""))
    }
}
