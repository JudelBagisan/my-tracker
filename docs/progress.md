# Progress handoff

Updated: December 8, 2026 (Asia/Manila).

**F03 accepted; F04 complete; F05 awaiting device check.** F01 uses the approved local-build alternative. Detailed F02 accessibility observations remain unreported; the core shell and authentication phone sequence have overall user acceptance.

## F06b/F06c delivered; phone update check pending

- User explicitly requested continuing through C. Applied Kotlin/Flow and Supabase/Postgres skills. Scope and contracts: `docs/expense-persistence.md`.
- Added Room v2 with additive auto-migration, account-bound expense read/save methods, atomic purchase/item/category/outbox writes and composite category/book foreign keys. Four new storage tests cover v1 preservation, retry/reopen/logout/account switching, rollback and wrong-book categories.
- Applied hosted migrations `20261207174235_expense_models.sql` and `20261207174749_expense_name_validation.sql`. All 38 rollback-only SQL assertions passed. No schema/RLS advisory issues; existing Auth warning and informational unused-index notices documented.
- First Android run failed two tests (optional indices in the v1 fixture; deferred category FK behavior). Corrected the fixture and made the category FK immediate. Final build 6 passed all **34 tests**, zero skipped, lint **zero errors / 17 warnings**, assembly and existing-key signature verification. Final log: `.tools/local-build-expense-storage-final.log`.
- F05 phone checks remain unreported. Do not start F07 in this session.

## Completed F06a domain layer

- F06 split into F06a domain/calculations, F06b Room persistence/migration, F06c cloud schema/security. Original acceptance criteria retained. User requested continued development; F05 phone checks have not been reported and are not marked passed.
- Applied `.agents/skills/kotlin-patterns`. Added `core/expense/ExpenseModels.kt` and ten tests in `ExpenseModelsTest.kt`.
- Exact PHP centavos, strict decimal input with no rounding, checked arithmetic, bounded whole quantities and totals, immutable purchase snapshots, canonical IDs, same-book category checks and explicit date/name/note limits. Contract: `docs/expense-models.md`.
- **F06a done.** Build 5 passed all **30 tests** (10 expense domain, 8 storage, 9 auth ViewModel, 3 auth contract), lint with zero errors and 17 warnings, APK assembly and signature verification. Final log: `.tools/local-build-expense-models.log`.
- F06a had no Room schema or Supabase changes; persistence and server enforcement were subsequently completed in F06b/F06c above. Expense UI and synchronization remain future work.

## F05 delivered

- Room 2.8.5, DataStore 1.2.1, KSP 2.2.21-2.0.5, Robolectric 4.16; generated schema under `app/schemas/`. Scope and tests documented in `docs/local-storage.md`.
- One account-bound database/repository session at a time, stable pending-operation IDs and transactional writes, isolated start-screen preference, pending-change logout confirmation and cancellation hooks.
- Applied `.agents/skills/kotlin-patterns` and `.agents/skills/kotlin-coroutines-flows`.
- Build 4 passed **20 tests** (8 real Room/DataStore storage tests, 9 authentication ViewModel tests, 3 authentication contract tests), no skips; lint zero errors (15 dependency-version advisories, 2 unused-resource warnings); APK assembly and v2 signature verification. Final log: `.tools/local-build-storage-final.log`.
- Fixed the setter's inferred return type and shortened test names to keep Robolectric's Windows SQLite paths below native path limits. The final successful run includes those fixes and logout-state handling.
- Pending: user phone checks for update, start-screen persistence, account isolation, logout and accessibility. No phone runtime observation is claimed.

## Current app

- Latest verified APK: `dist/my-tracker-dev-6.apk`, version `0.1.6-dev`, code 6, package `com.mytracker.app.dev`, min API 26 / target 36. Install over the existing app without uninstalling; the signing identity is unchanged. No visible expense UI in this build.
- APK SHA-256: `9fdce5fd1e7d72e944b94951e9ce801e407a3b52f6c51aef4d8b3896809018fa` (generated checksum file).
- User reported completing the authentication checks successfully and explicitly requested the next implementation. See `docs/device-checks.md` for evidence boundaries.
- Build 4 retains registration, login, PKCE email confirmation/password recovery and encrypted sessions, adding local storage and Settings → Start screen. Pending-change confirmation is covered by automated fixtures because record-entry screens are not implemented yet.
- The shell still labels expense entry, calendar records, insights and sharing as coming soon.
- F05 makes no Supabase schema/configuration/data changes. Build 4 does not call F04's setup RPC yet. Expired authentication restored offline may still require reconnecting; local data is preserved.

## F04 delivered and deployed

- Hosted development project: My-Tracker (`iuurlfqnqplygdalpgpa`). Public tables/migration history were empty before this change.
- Applied `supabase/migrations/20261206124859_personal_collection_foundation.sql` through the hosted migration tool. Local filename matches hosted history; normalized SQL MD5 matches on both sides: `a3eb79e9a387d72e1c3ef34c60273984`.
- Tables: `profiles`, `collections`, `memberships`; owner-only RLS, narrow column grants, immutable ownership/type, server-assigned update revisions, valid timezones, indexed foreign keys.
- `initialize_personal_collections()` is a security-invoker RPC that atomically creates/repairs one personal expense book/calendar and their owner memberships. It derives the user from the JWT, takes no user ID, and preserves identifiers/edits on retry.
- Private trigger helpers have fixed search paths and revoked client execution. No security-definer function, application-data schema, sharing policy or signup trigger was added.
- Existing user accounts were not backfilled or modified. The future authenticated data repository must call the RPC and persist returned IDs; F05 prepares account-isolated local storage first.
- Skills applied: `.agents/skills/supabase` and `.agents/skills/supabase-postgres-best-practices`.

## F04 verification

- `supabase/tests/personal_collection_foundation.sql`: **51 assertions passed** under actual authenticated/anonymous database roles with two generated JWT subjects. Full transaction rolled back.
- Covers both directions of user isolation, foreign writes, membership/ownership escalation, server-field tampering, validation, idempotency, missing subject and anonymous denial, and invoker/RLS configuration.
- `node scripts/check-database-api.mjs`: **4 checks passed** against the real Data API; anonymous table/RPC access returned HTTP 401 and SQLSTATE 42501.
- Post-test counts: original Auth users **2**; profiles **0**, collections **0**, memberships **0**. All test fixtures are gone.
- Performance advisor: no findings. Security advisor: no schema/RLS findings; one existing Auth warning for disabled leaked-password protection. Its remediation link and plan limitation are in `docs/database-foundation.md`. No plan upgrade was authorized or made.
- No authenticated HTTP integration, concurrent-request stress test, or new Android runtime test is claimed for this database-only feature. Existing Android code was unchanged, so Gradle was not rerun.

## Next action and feature

Record the build 6 update/reopen and F05 preference/account-switch phone results when supplied. Next implementation is **F07: add and view local expenses**. Reuse F06 domain/repository methods and stable operation IDs. The app still needs authenticated personal-book initialization against F04's RPC before real entry; persist the returned IDs rather than inventing a replacement personal book on every login. The existing offline-auth restoration limitation still applies. No synchronization endpoint exists yet; F10–F13 remain pending.

Keep the backend IDs stable. Do not use a collection's default name as identity, create new personal IDs every login, or bypass RLS with an elevated key. Plan cloud repository integration against the RPC contract in `docs/database-foundation.md`.

The next distributed Android build number must be **7 or greater**, using the existing signing identity. User accepted build 3; do not reopen F03 acceptance.

## Environment and access

- Workspace `D:/COMMI/App Development`; source repo `https://github.com/JudelBagisan/my-tracker` is public by explicit user choice.
- Java 17.0.17+10, Android API 36/build-tools 35.0.0, Gradle 8.13 cache, and checksum-verified Supabase CLI 3.5.0 are workspace-local under ignored `.tools/`. No Android Studio, emulator, Docker, or VM.
- Generate new migration filenames with the CLI after checking command help. Hosted migration tool applies DDL; align local files to the returned history version. Never edit applied migration semantics or reset the hosted project.
- Local APK command: `scripts/build-local.ps1 -BuildNumber <next number>`. Ignored `supabase.local.properties` supplies public settings; `.signing/` holds the existing development identity. Public build settings are GitHub variables and signing credentials are GitHub secrets.
- GitHub CLI `.tools/gh/bin/gh.exe`, project-specific `GH_CONFIG_DIR=.tools/github-config`, authenticated as JudelBagisan. Old global Git credentials belong to another account; use command-scoped auth without logging tokens or replacing global credentials.
- Git needs `-c safe.directory='D:/COMMI/App Development'` because of ownership differences.
- Cloud runs were blocked by GitHub billing. Do not retry without changed circumstances. F05 was built locally; no hosted build was requested.
- Never commit `.tools/`, `.signing/`, local properties, CLI temp files, credentials, or APKs.
