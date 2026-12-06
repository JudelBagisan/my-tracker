# Authentication setup and acceptance

F03 uses Supabase email/password authentication. It stops at the authenticated navigation shell. No application tables, profiles, expenses, or sharing permissions are created by this feature.

Status: the user accepted build 3's phone checks on December 6, 2026. The sequence below is retained for regression testing. F04 subsequently added the separate database foundation documented in `database-foundation.md`.

## Project configuration

The selected project is **My-Tracker** (`iuurlfqnqplygdalpgpa`). A read-only request to its Auth settings endpoint on December 6, 2026 returned HTTP 200, email enabled, registration enabled, and email auto-confirm disabled.

For local builds, copy `supabase.local.properties.example` to `supabase.local.properties` and fill in `SUPABASE_URL` and `SUPABASE_PUBLISHABLE_KEY`. The local file is ignored by Git. The same environment variables take precedence for CI. The Gradle configuration permits HTTPS hosted Supabase URLs and `sb_publishable_` keys only. An installable build fails early when either value is missing.

Publishable keys are designed to be embedded in clients; they are not authorization for user data. Never put a database password, secret key, service-role key, or access token in the app. F04 must add and test RLS before exposing application data.

For GitHub Actions, set repository **variables** named `SUPABASE_URL` and `SUPABASE_PUBLISHABLE_KEY`; these are separate from the existing signing secrets. Do not restart hosted builds until the billing lock is resolved. A future cloud version code must exceed the last installed local version.

## Redirect and email settings

In [Auth URL configuration](https://supabase.com/dashboard/project/iuurlfqnqplygdalpgpa/auth/url-configuration), allow these exact URLs:

- `com.mytracker.app.dev://auth/confirm`
- `com.mytracker.app.dev://auth/recovery`

The user confirmed both were saved on December 6, 2026. This is user-reported configuration, not an independently inspected management setting. Email confirmation remains enabled. The release application ID has no `.dev`; its redirect URLs and verified domain links belong to production setup.

For this development test, the user will use their Supabase account email. Supabase's built-in mail delivery restricts recipients to project team members and has low sending limits. Use custom SMTP before broader testing. Do not disable verification to work around delivery restrictions. Keep the email templates' confirmation URLs intact; disable SMTP link tracking if a custom provider rewrites them.

## Phone test: build 3

Install `dist/my-tracker-dev-3.apk` over build 2 without uninstalling. Use your own test password; do not send it through chat.

1. Create an account using your Supabase account email and matching passwords of at least 8 characters. The app should show a check-email notice.
2. Open the newest confirmation email **on the same phone that requested it**. The link should return to My Tracker and open the shell. If opening on a computer, completing confirmation may consume the one-use link; request a new link on the phone if needed.
3. Open Settings; verify the account email and version. Close the app, remove it from Recents, and reopen. The session should restore.
4. Sign out. Try an incorrect password and confirm the app stays at sign-in with a clear error. Sign in with the correct password.
5. Sign out and select Forgot password. Send a reset link. Open the newest email on this phone. The app must show **Choose a new password**, not the dashboard.
6. Close/reopen while on the new-password screen. It should still require the new password. Save matching new passwords, sign out, and sign in using the new password.
7. Reopen the used recovery link. It should show an invalid/expired-link message without replacing a valid session or accepting the link again.
8. Try sign-in without internet. Confirm an actionable error and no false success. After a valid sign-in, try logout offline; local logout should complete even if server revocation cannot be confirmed.
9. Rotate the phone, enlarge text, and use TalkBack on all account screens. Fields/actions should remain reachable above the keyboard. Password fields intentionally clear on activity recreation because they are never stored in Android saved state.

Record observations in `docs/device-checks.md`. JVM tests and APK signature checks cannot establish that Android Keystore or an email app's links work on the phone.

## Implementation and limits

- Supabase Kotlin **3.2.6**, Ktor **3.3.1**, coroutines **1.10.2**, lifecycle **2.9.4** are pinned to match Kotlin 2.2.21. The newer Supabase v4 is currently an alpha with a namespace migration; adopting it is a separate change.
- ViewModel owns UI operations, serialized by a mutex. Duplicate form taps are ignored; email intents queue behind restoration. Cancellation propagates instead of becoming a displayed error.
- Session tokens and PKCE verifiers use AES-GCM with an Android Keystore key. Storage happens off the main thread, checks durable writes, and is excluded from backup/transfer. Lost or invalidated keys require signing in again. Passwords remain in UI memory only.
- Only the expected application scheme, exact host/path, and one code are accepted. The exchange also requires the device's persisted PKCE verifier and matching pending flow. Recovery intent is persisted against the recovered user ID before importing the session.
- SDK logging is disabled to avoid session data in logs. Server errors are mapped to fixed messages rather than displayed verbatim.
- Logout revokes the current server session when reachable and clears local credentials even if the UI closes. Offline logout cannot claim successful server revocation.
- Expired sessions may require reconnecting. Offline expense data, account-specific caches, and synchronization are later cards; they are not implemented by F03.

References: [Supabase password auth](https://supabase.com/docs/guides/auth/passwords), [native mobile links](https://supabase.com/docs/guides/auth/native-mobile-deep-linking), [SMTP restrictions](https://supabase.com/docs/guides/auth/auth-smtp), [pinned SDK source](https://github.com/supabase-community/supabase-kt/tree/3.2.6).
