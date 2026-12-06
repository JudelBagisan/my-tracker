# Progress handoff

Updated: December 6, 2026 (Asia/Manila).

Feature status: **F01 done via the user-approved local-build alternative; F02 detailed accessibility checks outstanding; F03 awaiting_device_check.** F04 and later remain pending. The user reported the basic install/update/shell work and explicitly requested continuing development.

## Delivered in F03

- Registration, confirmation links, email/password sign-in, session restoration, password recovery/new-password screens, and Settings logout.
- The shell is gated by authentication. Expense entry, calendar data, graphs, and sharing are still coming-soon features.
- Supabase project My-Tracker (`iuurlfqnqplygdalpgpa`) is configured using the supplied publishable key, stored in ignored local properties. A read-only Auth settings request returned HTTP 200: email/sign-up enabled, email confirmation required.
- User reports both development redirect URLs saved and will test with their Supabase account email. Live delivery and link behavior have not been verified.
- Android Keystore AES-GCM session/verifier persistence; no passwords in saved UI state; SDK logging disabled; backups and device transfer excluded.
- PKCE callback validation, saved recovery gate, lifecycle-aware state collection, duplicate-tap protection, queued email intents, cancellation handling, and local logout even if server revocation fails.
- Public Supabase build settings are configured as GitHub repository variables. Signing credentials remain in the existing encrypted Actions secrets. No cloud run was triggered.
- Skills applied: local kotlin-patterns, kotlin-coroutines-flows, and supabase. No schema work in this card.

## Verification

- Final local build: **BUILD SUCCESSFUL in 1m 57s**. Log: `.tools/local-build-auth-final.log` (ignored).
- `lintDebug`: zero errors; 12 dependency/toolchain-version advisories. Compatible pinned versions retained. Intent-filter warnings resolved; SharedPreferences KTX suggestion intentionally suppressed because durability checks need the Boolean commit result.
- `testDebugUnitTest`: **9 tests, 0 failures, 0 errors** (3 contract tests, 6 ViewModel tests). These exercise actual validation/state behavior with a fake repository, not live Supabase or Android Keystore.
- `assembleDebug` and APK v2 signature verification passed. APK metadata independently checked with aapt2.
- Package `com.mytracker.app.dev`, version `0.1.3-dev`, version code **3**, min API 26, target API 36.
- Same signer as builds 1/2: SHA-256 `780215032ee21d8e3711de9505eee134260f5a9e72bc50a715179cc48108c216`.
- APK SHA-256: `f864f1811c2fa2de3eee541bd6c02c71a0bdf3d60cb3194dd4997cc802173b79`.
- No agent-observed phone runtime or live email/password-recovery acceptance is claimed.

## Deliverables and next action

- `dist/my-tracker-dev-3.apk` and `.sha256`: install over build 2 without uninstalling.
- `docs/auth-setup.md`: project configuration, implementation limits, and step-by-step phone acceptance.
- `docs/device-checks.md`: record confirmation, login, process restart, recovery, logout, invalid links, offline errors, and accessibility results.
- `app/build/reports/tests/testDebugUnitTest/index.html` and `app/build/reports/lint-results-debug.html`: local reports.

Have the user run the F03 phone sequence with their Supabase account email. Use their own password and do not ask them to share it. The built-in email service has limited recipients/rate limits; custom SMTP is needed before broader testing. Keep verification enabled. If an auth error is reported, apply the Supabase skill's monitoring/debugging documentation requirement before diagnosis.

Do not mark F03 done until its live phone/email acceptance passes. Next feature is F04: personal collection database foundation, migrations, grants, and owner-only RLS. Load both Supabase and Postgres skills before that schema work. Next distributed local build number must be **4 or greater**.

## Development environment and access

- Workspace-local Java 17.0.17+10, Android SDK API 36/build-tools 35.0.0, Gradle 8.13 cache in ignored `.tools/`. No Android Studio or emulator.
- Build with `scripts/build-local.ps1 -BuildNumber <next number>`; requires configured Supabase local properties/environment and the existing ignored signing identity. See `docs/local-build.md`.
- Source repository `https://github.com/JudelBagisan/my-tracker` is public by explicit user choice. Never commit `.signing/`, `.tools/`, local properties, credentials, or generated APKs.
- Portable CLI `.tools/gh/bin/gh.exe`; `GH_CONFIG_DIR` must point to `.tools/github-config`, authenticated as JudelBagisan. Old global Git credentials belong to another account: use command-scoped auth and do not replace them or log tokens.
- Git may need command-scoped `-c safe.directory='D:/COMMI/App Development'` due to ownership differences.
- Cloud runs 46428266499 and 46429657919 failed before job steps due to GitHub billing. Do not retry until the condition changes. Future cloud version codes must exceed the installed local version.
