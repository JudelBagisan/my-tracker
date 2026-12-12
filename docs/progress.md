# Progress handoff

Updated: December 12, 2026 (Asia/Manila).

**F03 accepted; F04 complete; F05 awaiting device check.** F01 uses the approved local-build alternative. Detailed F02 accessibility observations remain unreported; the core shell and authentication phone sequence have overall user acceptance.

## UI/UX redesign delivered; awaiting review

- User explicitly paused feature implementation to address excessive text, missing action icons and weak hierarchy, and requested pop-ups/modals where useful. Applied UI/UX Pro Max and Kotlin Patterns. F10 remains pending.
- Redesigned Home, authentication, settings, placeholders, expense list/details/form and filters. Added typography hierarchy, green light/dark surfaces, outlined action icons and shorter copy. Payment/note/book are optional details; duplicate/delete use an actions menu; filters use a staged modal sheet with Apply/Reset/Close; start-screen selection uses a dialog. Data/auth/storage contracts are unchanged.
- **54 tests passed**, zero failures/errors/skips: the existing 51 regression checks plus 3 visual/interaction cases. These verify unapplied filter dismissal, Apply, large-text settings selection and landscape action reachability. Existing create/edit/delete/Undo tests pass against the redesigned controls.
- Native host renders were inspected for expense list (light/dark), filters, detail, form, 375dp Home/settings at 2× text and landscape Home. Images: ignored `app/build/ui-review/`. These are isolated screen renders with synthetic test data, not physical phone screenshots; modal-window captures do not composite the underlying app window.
- Initial run failed only the three new screenshot captures because Compose's host window redraw timed out. Native Canvas capture fixed that harness issue; no behavior assertions were removed. Final log: `.tools/local-build-ui-redesign-resumed.log`.
- Lint: **zero errors, 35 warnings** (16 dependency advisories, 18 unused resources, 1 modifier-parameter convention). Main text/hero contrast pairs measured 7.02:1–15.95:1 in light mode and 8.03:1–13.00:1 in dark mode. APK assembly and existing-key signing passed.
- Phone review remains pending for keyboard, TalkBack, system appearance, update preservation and actual large-text behavior. See `docs/ui-redesign.md`. Keep feature development paused until the user resumes it.

## F08/F09 implemented together; awaiting phone checks

- User explicitly requested two features. Applied local Kotlin Patterns and Coroutines/Flow skills. Implemented edit/duplicate/delete/Undo and local date views/filters, stopping before F10. Details and phone script: `docs/expense-edit-filter.md`.
- Room v3 adds nullable deletion markers without destructive migration. Edits retain identity; duplicates allocate new purchase/item IDs. Delete/Undo preserve ordered pending history and cached server revision. Retries reuse operation IDs; account closure clears temporary state.
- Day/week/month/year/custom views, search, book/category/payment/contributor/amount filters, stable sorting and 20-row pagination. Category filters use matching-item subtotals; aggregates cover all results. Paging uses the loaded snapshot, not SQL paging. Only personal-owner contributors are available until sharing.
- **51 tests passed**, zero failures/errors/skips: 8 account storage, 7 expense storage, 10 money/model, 3 auth contract, 9 auth ViewModel, 9 expense controller, 4 filter tests and 1 extended Compose interaction. Covers v1/v2 upgrades, edit/delete/restore/restart/history, duplicate identities, retry failures, leap dates/week boundaries, combined filters, subtotals and pagination.
- Lint: **zero errors, 18 warnings** (16 dependency advisories, 2 unused resources) and 1 state-autoboxing hint. Signed build 8 assembled successfully. Log: `.tools/local-build-expense-edit-filter.log`.
- No cloud schema/configuration changes. F05–F09 phone acceptance remains unreported. F10/F11 must chain server revisions through queued operations instead of blindly replaying their original base revisions.

## F07 implemented; awaiting phone checks

- User requested F07. Added native Compose entry/list/details, date/book/payment selectors, exact live totals, validation, pending labels, ViewModel-owned draft state and duplicate-save protection.
- Authenticated Postgrest setup calls the existing F04 RPC only when the local expense book is missing; validated server identities are cached without outbox edits. See `docs/expense-entry.md`.
- Final verification passed **43 tests**, no skips: 8 account storage, 5 expense storage, 10 money/model, 3 auth contract, 9 auth ViewModel, 7 expense controller and 1 Compose interaction test. Lint has zero errors and 18 warnings (16 dependency advisories, 2 unused resources). Final log: `.tools/local-build-expense-entry-resumed.log`. This includes the account-handle acquisition guard after the interrupted run.
- No cloud schema changes or expense synchronization. F05/F06 phone checks remain unreported. F08/F09 subsequently proceeded at the user's request.

## F06b/F06c delivered; phone update check pending

- User explicitly requested continuing through C. Applied Kotlin/Flow and Supabase/Postgres skills. Scope and contracts: `docs/expense-persistence.md`.
- Added Room v2 with additive auto-migration, account-bound expense read/save methods, atomic purchase/item/category/outbox writes and composite category/book foreign keys. Four new storage tests cover v1 preservation, retry/reopen/logout/account switching, rollback and wrong-book categories.
- Applied hosted migrations `20261207174235_expense_models.sql` and `20261207174749_expense_name_validation.sql`. All 38 rollback-only SQL assertions passed. No schema/RLS advisory issues; existing Auth warning and informational unused-index notices documented.
- First Android run failed two tests (optional indices in the v1 fixture; deferred category FK behavior). Corrected the fixture and made the category FK immediate. Final build 6 passed all **34 tests**, zero skipped, lint **zero errors / 17 warnings**, assembly and existing-key signature verification. Final log: `.tools/local-build-expense-storage-final.log`.
- F05/F06 phone checks remain unreported; F07 proceeded at the user's explicit request.

## Completed F06a domain layer

- F06 split into F06a domain/calculations, F06b Room persistence/migration, F06c cloud schema/security. Original acceptance criteria retained. User requested continued development; F05 phone checks have not been reported and are not marked passed.
- Applied `.agents/skills/kotlin-patterns`. Added `core/expense/ExpenseModels.kt` and ten tests in `ExpenseModelsTest.kt`.
- Exact PHP centavos, strict decimal input with no rounding, checked arithmetic, bounded whole quantities and totals, immutable purchase snapshots, canonical IDs, same-book category checks and explicit date/name/note limits. Contract: `docs/expense-models.md`.
- **F06a done.** Build 5 passed all **30 tests** (10 expense domain, 8 storage, 9 auth ViewModel, 3 auth contract), lint with zero errors and 17 warnings, APK assembly and signature verification. Final log: `.tools/local-build-expense-models.log`.
- F06a had no Room schema or Supabase changes; persistence and server enforcement were subsequently completed in F06b/F06c above. Expense synchronization remains future work.

## F05 delivered

- Room 2.8.5, DataStore 1.2.1, KSP 2.2.21-2.0.5, Robolectric 4.16; generated schema under `app/schemas/`. Scope and tests documented in `docs/local-storage.md`.
- One account-bound database/repository session at a time, stable pending-operation IDs and transactional writes, isolated start-screen preference, pending-change logout confirmation and cancellation hooks.
- Applied `.agents/skills/kotlin-patterns` and `.agents/skills/kotlin-coroutines-flows`.
- Build 4 passed **20 tests** (8 real Room/DataStore storage tests, 9 authentication ViewModel tests, 3 authentication contract tests), no skips; lint zero errors (15 dependency-version advisories, 2 unused-resource warnings); APK assembly and v2 signature verification. Final log: `.tools/local-build-storage-final.log`.
- Fixed the setter's inferred return type and shortened test names to keep Robolectric's Windows SQLite paths below native path limits. The final successful run includes those fixes and logout-state handling.
- Pending: user phone checks for update, start-screen persistence, account isolation, logout and accessibility. No phone runtime observation is claimed.

## Current app

- Latest verified APK: `dist/my-tracker-dev-9.apk`, version `0.1.9-dev`, code 9, package `com.mytracker.app.dev`, min API 26 / target 36. Assembly and v2 signature verification passed. Install over the existing app without uninstalling; the signing identity is unchanged.
- APK SHA-256: `8bdc7004ea5d7b2600dad8eff4c84ddd49987cbc603d1ca0c10600006e8ea379` (matches the generated checksum file).
- User reported completing the authentication checks successfully and explicitly requested the next implementation. See `docs/device-checks.md` for evidence boundaries.
- Build 9 redesigns the existing interface while retaining authentication, preferences and local expense editing, duplication, deletion/Undo and filtered views. Pending-change logout confirmation can be checked with user-entered test purchases.
- Calendar records, insights, sharing and cloud expense synchronization remain unavailable.
- F07 makes no Supabase schema/configuration changes. The app initializes personal collections through F04's authenticated RPC when needed. Expired authentication restored offline may still require reconnecting; local data is preserved.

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

Review the user's build 9 UI feedback and phone checks. **Feature development is temporarily paused at the user's request.** When the user resumes the backlog, the next implementation is F10: server synchronization contract, optionally split into write/pull substeps. Preserve stable retry IDs, atomic whole-purchase writes, revision checks, deletion history and durable pull pagination. The existing offline-auth restoration limitation still applies. No expense synchronization endpoint exists yet; F10–F13 remain pending.

Keep the backend IDs stable. Do not use a collection's default name as identity, create new personal IDs every login, or bypass RLS with an elevated key. Plan cloud repository integration against the RPC contract in `docs/database-foundation.md`.

The next distributed Android build number must be **10 or greater**, using the existing signing identity. User accepted build 3; do not reopen F03 acceptance.

## Environment and access

- Workspace `D:/COMMI/App Development`; source repo `https://github.com/JudelBagisan/my-tracker` is public by explicit user choice.
- Java 17.0.17+10, Android API 36/build-tools 35.0.0, Gradle 8.13 cache, and checksum-verified Supabase CLI 3.5.0 are workspace-local under ignored `.tools/`. No Android Studio, emulator, Docker, or VM.
- Generate new migration filenames with the CLI after checking command help. Hosted migration tool applies DDL; align local files to the returned history version. Never edit applied migration semantics or reset the hosted project.
- Local APK command: `scripts/build-local.ps1 -BuildNumber <next number>`. Ignored `supabase.local.properties` supplies public settings; `.signing/` holds the existing development identity. Public build settings are GitHub variables and signing credentials are GitHub secrets.
- GitHub CLI `.tools/gh/bin/gh.exe`, project-specific `GH_CONFIG_DIR=.tools/github-config`, authenticated as JudelBagisan. Old global Git credentials belong to another account; use command-scoped auth without logging tokens or replacing global credentials.
- Git needs `-c safe.directory='D:/COMMI/App Development'` because of ownership differences.
- Cloud runs were blocked by GitHub billing. Do not retry without changed circumstances. F05 was built locally; no hosted build was requested.
- Never commit `.tools/`, `.signing/`, local properties, CLI temp files, credentials, or APKs.
