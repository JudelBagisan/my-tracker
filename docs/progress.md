# Progress handoff

Updated: December 6, 2026 (Asia/Manila).

**F03 accepted by the user; F04 complete. Next: F05 local persistence and account isolation.** F01 uses the approved local-build alternative. Detailed F02 accessibility observations remain unreported; the core shell and authentication phone sequence have overall user acceptance.

## Current app

- Latest distributed APK: `dist/my-tracker-dev-3.apk`, version `0.1.3-dev`, code 3, package `com.mytracker.app.dev`, min API 26 / target 36.
- User reported completing the authentication checks successfully and explicitly requested the next implementation. See `docs/device-checks.md` for evidence boundaries.
- Build 3 includes registration, login, PKCE email confirmation/password recovery, encrypted sessions, and logout. Its final build passed lint (zero errors; 12 version advisories), 9 JVM tests, assembly, and v2 signature verification.
- The shell still labels expense entry, calendar records, insights and sharing as coming soon.
- F04 is database-only: no new APK and no change to the accepted authentication code. Build 3 does not call the new setup RPC yet.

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

## Next feature: F05

Read the F05 card in `blueprint.md` and apply the Kotlin/Flow skills plus any relevant database skills. Implement Room, account-scoped repositories, a durable outbox foundation, DataStore preferences, and logout cleanup hooks. Verify restart persistence, account switching isolation, and atomic record/outbox changes. Stop before background network synchronization and expense-entry UI.

Keep the backend IDs stable. Do not use a collection's default name as identity, create new personal IDs every login, or bypass RLS with an elevated key. Plan cloud repository integration against the RPC contract in `docs/database-foundation.md`.

The next distributed Android build number must be **4 or greater**, using the existing signing identity. User accepted build 3; do not require another F03 sign-off before F05.

## Environment and access

- Workspace `D:/COMMI/App Development`; source repo `https://github.com/JudelBagisan/my-tracker` is public by explicit user choice.
- Java 17.0.17+10, Android API 36/build-tools 35.0.0, Gradle 8.13 cache, and checksum-verified Supabase CLI 3.5.0 are workspace-local under ignored `.tools/`. No Android Studio, emulator, Docker, or VM.
- Generate new migration filenames with the CLI after checking command help. Hosted migration tool applies DDL; align local files to the returned history version. Never edit applied migration semantics or reset the hosted project.
- Local APK command: `scripts/build-local.ps1 -BuildNumber <next number>`. Ignored `supabase.local.properties` supplies public settings; `.signing/` holds the existing development identity. Public build settings are GitHub variables and signing credentials are GitHub secrets.
- GitHub CLI `.tools/gh/bin/gh.exe`, project-specific `GH_CONFIG_DIR=.tools/github-config`, authenticated as JudelBagisan. Old global Git credentials belong to another account; use command-scoped auth without logging tokens or replacing global credentials.
- Git needs `-c safe.directory='D:/COMMI/App Development'` because of ownership differences.
- Cloud runs were blocked by GitHub billing. Do not retry without changed circumstances. No Actions run was started for F04.
- Never commit `.tools/`, `.signing/`, local properties, CLI temp files, credentials, or APKs.
