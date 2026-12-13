# Progress handoff

Updated: December 13, 2026 (Asia/Manila).

**F28 implemented. F29 signed candidate ready for device verification.** See the [review checklist](release-19.md) and [privacy guide](privacy.md).

## F28 and F29 · Build 19

- Applied Kotlin Patterns, Kotlin Coroutines/Flow, UI/UX Pro Max, Supabase and Postgres Best Practices. Profile edits require connectivity. Room v8 and account-specific DataStore support offline entry and preferences. Settings now shows theme, screen privacy, reminder timing and combined pending work. Calendar views and activity CSV boundaries follow the profile zone. All-day reminders still use Manila time.
- Owner decision confirmed. Transfer each collection with other members to an existing editor before deletion. Revoke unused invitations on transfer. A fresh password sign-in, typed confirmation and an empty local queue are required in the app. The database checks the actor, recent password session and memberships. It deletes collections owned alone. Remaining collections retain records and opaque actor IDs without the deleted profile.
- Applied `20261213114404_account_lifecycle.sql` and `20261213115544_account_expense_cleanup.sql` to development. Both normalized digests match hosted history. A populated personal expense exposed a category foreign-key ordering failure. The second migration defers that check until transaction end. Regression fixtures force validation before rollback.
- Hosted synthetic lifecycle and collaboration checks passed. All 24 anonymous API requests were denied. The disposable database suite passed with a longer local test timeout during concurrent Android compilation. Advisor findings were disabled leaked-password protection and an unused index. No plan changes, real deletions or transfers.
- 130 Android tests passed with zero failures, errors or skips. Lint reported zero errors and 36 debug / 36 candidate warnings. Reviewed the large-text Settings, standalone deletion form, Insights and shared screens. The signed build is non-debuggable and uses the existing development identity. Robolectric timed out on the full secure password dialog. The isolated form covers password, confirmation and cancel, while the Settings integration covers the blocked dialog. Verify the entire flow on disposable identities on hardware. No physical Android device was attached.


## F26 and F27 · Build 18

- Used Kotlin Patterns, Kotlin Coroutines/Flow, Supabase and UI/UX Pro Max. Room v8 stores shared records, pending operations and recovery drafts per account. The connected worker refreshes membership before sending writes and retries interrupted requests by operation ID. Conflict choices check the displayed revision. On removal, the device clears shared records and preserves private changes for recovery. A disconnected phone learns about revocation on its next sync.
- Personal expense exports include all pages of filtered line items. Calendar exports honor active filters, Manila calendar boundaries and overnight overlaps. Shared exports cover the selected collection. The preview and the temporary read-only Android share use the same report snapshot. Shared calendar activities remain separate from personal alarms.
- Hosted rollback checks passed for role permissions, reports, history, attribution and revocation. No server migration was required. No real reports or invitations were sent.
- **124 Android tests passed**, zero failures, errors or skips. Lint found zero errors and 36 warnings. Verified upgrades from Room v1–7, interrupted responses, offline conflicts, access loss with an open draft, CSV safety, canceled preview and provider reads. Reviewed calendar, expense and both shared-role renders. The initial build stopped after tests. The completed build and signature checks are logged in `.tools/offline18-finish.log`. No physical device was connected.

## F24 and F25 · Build 17

- Used Kotlin Patterns, Kotlin Coroutines/Flow, UI/UX Pro Max, Supabase and Supabase Postgres Best Practices. The Shared tab loads one online collection into account-scoped memory. Create an expense book or calendar, join by code, grant or change access, record expenses and activities, and expand a record for attribution. Viewers see read-only screens. Personal Room data and totals stay separate.
- Applied `20261213093848_collaborative_access.sql` to the development project. Normalized local and hosted migration MD5 matched at `9b60e3ea15ae0ccd60c55e0fb19c45e4`. A local policy recursion failure led to a private lookup of the caller's memberships before deployment. Local and hosted rollback tests passed for roles, category and item visibility, totals, history, attribution, stale revisions, invitations and revocation. Two local clients tested concurrent acceptance and an editor write waiting on removal. All 21 anonymous API checks returned 401.
- The security advisor reports the existing disabled leaked-password protection. The performance advisor lists three unused indexes. No real invitation was issued. Shared records retain author IDs after a collaborator leaves.
- **113 Android tests passed**, zero failures, errors or skips. Lint reported zero errors and 36 warnings. Verified the APK signature and checksum. The initial viewer screen test timed out with the Robolectric main looper paused. Reviewed both role renders under `app/build/ui-review/shared-*.png`. The final run is recorded in `.tools/shared17-final.log`. No physical phone was attached. Authenticated end-to-end checks with two real app accounts remain pending.

## F22 and F23 · Build 16

- Used the local Kotlin Patterns, Coroutines/Flow, Supabase and Supabase Postgres Best Practices skills. Device-local recovery checks saved alerts after restart, app replacement, clock or zone changes, exact alarm grants and resume. Sync checks affected activity IDs. Conflicts pause alerts and cancellation clears them. Room remains at v7.
- **107 Android tests passed** with zero failures, errors or skips. Lint found zero errors and 36 warnings. Checked the signed APK manifest and checksum. Host tests exercised lost alarms, cold account changes, permissions, repeated recovery, clock rollback and remote edits. Build log in `.tools/recovery-membership.log`. No physical device was connected.
- Applied `20261213055150_membership_invitations.sql` to the development project. Normalized local and hosted migration MD5 matched at `2d481965d4384384b1b8572492aeaabe`. Rollback tests passed locally and on Supabase. Two concurrent local sessions redeemed a code with exactly one success and one acceptance audit row. All 16 anonymous HTTP checks returned 401. No real invitations were sent.
- Existing advisor findings for disabled leaked-password protection and a private table with no client policy remain. The performance advisor flagged three unused indexes. No new security finding. F23 leaves record access owner-only.

## F20 and F21 · Build 15

- Used the local Kotlin Patterns, Coroutines/Flow and UI/UX Pro Max skills. Checked the Android notification and alarm references linked in the guide.
- Month uses Monday-first cells with activity dots. Year shows counts by month. The four views share filters and date selection. Overnight events observe the same midnight boundary as Day and Week. Home shows up to three upcoming scheduled activities and opens their details.
- Room v7 stores per-installation reminder preferences. Setting an alert alone leaves the activity outbox untouched. Notification permission is requested on opt-in. AlarmManager uses exact access where available and offers approximate delivery otherwise. Alert taps check the account before opening the activity. No Supabase or signing changes.
- Delivery checks the last active account, local event, trigger and previous delivery. Local edits replace or clear alarms. Recovery after reboot, time changes, permission changes and remote schedule edits remains F22 work.
- **104 Android tests passed** with zero failures, errors or skips. Lint reported zero errors and 36 warnings. Verified upgrades from Room v1–6, month and year boundaries, Home navigation, reminder offsets, blocked notifications, exact and approximate scheduling, single delivery, account isolation and tap routing. Reviewed host renders for the 360 dp calendar, Home card and alert settings. The signed build log is in `.tools/calendar-15-final.log`.
- No Android phone was attached. Verify system prompts, real notification timing, the lock screen, cold-start taps and background limits on the Redmi 10C.

## F18 and F19 · Build 14

- Used the local Kotlin Patterns, Coroutines/Flow, UI/UX Pro Max, Supabase and Supabase Postgres Best Practices skills.
- Room v6 preserves v5 activities and queued edits. The existing account-bound worker runs separate expense and activity sync passes. Receipts rebase only the next edit to the same event. Ordered downloads and conflict snapshots survive restart. A confirmed phone copy after a remote deletion gets a new ID.
- Calendar has Day, Week, date navigation, Today, status and text filters, all-day plans and hourly groups in Manila time. Overlaps and overnight continuations have explicit labels. Review remains available outside the current dates and filters.
- Applied `20261213034244_activity_sync_contract.sql` to the hosted development project. Local and hosted normalized migration MD5 match at `a24414faa88acec80d67b15263d1cdbb`. Rollback-only tests passed locally and on Supabase. Two local PostgreSQL clients verified write races, retry receipts, cancellation and deletion. The nine anonymous API checks all returned 401. No new advisor security issue was reported. Existing leaked-password protection and private expense history policy findings remain.
- **93 Android tests passed**, zero failures, errors or skips. This includes two Room replicas with a simulated remote, an upgrade from build 13 with pending changes, conflict confirmation, overnight boundaries, filtering and week drill-down. The filter dialog timed out in a host UI test. The replacement bottom sheet passed the same search sequence. Inspected the synthetic day and week renders in `app/build/ui-review/`. Lint reported zero errors and 36 warnings. Build log in `.tools/agenda-check.log`.
- No Android device was connected. Actual two-device sync over authenticated HTTP, background execution on the Redmi 10C and physical accessibility checks are pending.

## F16 and F17 · Build 13

- Used UI/UX Pro Max, Kotlin Patterns, Coroutines/Flow, Supabase and Supabase Postgres Best Practices. See the [usage notes and phone checklist](insights-calendar.md).
- Insights uses the existing personal-book rules. Exact amounts feed the trend, accessible values, category breakdown and five largest purchases. A compact header keeps the period and filters available while scrolling.
- Calendar supports add, detail, edit, status and confirmed deletion. Room v5 stores floating dates or instants with a time zone. A separate transactional outbox keeps activity operations away from the expense uploader. Signing out with unsynced changes requires explicit discard.
- Applied `20261213031416_activity_storage.sql` to the development project. Hosted and local normalized SQL MD5 match at `da7120aeb64e4ac07970e529d87b3740`. Local and hosted rollback checks passed for time validation, calendar identity, direct write denial, owner isolation, revisions and tombstones. Seven anonymous API requests returned 401. The disposable PostgreSQL run also passed expense concurrency tests.
- The Supabase advisors reported no new activity security issues. Existing findings include leaked password protection being disabled and the private expense changes table having no client policies. Calendar indexes are new and have little traffic.
- **84 Android tests passed**, none failed, errored or skipped. Lint reported zero errors and 36 warnings. Room tests cover upgrades from versions 1–4, restart, sign-out and account isolation. Inspected synthetic screenshots in light and large-text dark themes. The time-zone search dialog timed out in the new UI test, so search now has a dedicated screen. The same date, time, Tokyo search, edit and deletion sequence passed. Final log in `.tools/calendar-picker.log`. No Android device was connected.

## F14 and F15 dashboard and spending reports

- Applied Kotlin Patterns, Coroutines/Flow and UI/UX Pro Max. The requested batch stops before F16. See [the calculation rules and phone checklist](dashboard-reports.md).
- Home shows the selected personal book's current month, today and four recent purchases. Tap a total for the matching list, a row for details or the add button to create a purchase or resume a draft. The date follows Manila time. The status control shows sync, conflicts, offline state and queued operations.
- SpendingReport uses the complete accessible local snapshot with shared filter logic, daily totals, category and normalized item groupings, biggest purchase, previous periods and zero-safe comparisons. No changes to Supabase, Room schema or signing identity.
- **78 Android tests passed**, zero failed, errored or skipped. Six new spending tests check independently calculated values, boundaries, zero baselines, normalized names, scope and paging. Two more tests cover Home actions and draft preservation. Lint reported zero errors and 36 warnings (17 version advisories, 18 unused resources and one modifier convention).
- Inspected the Home renders with synthetic purchases in light and dark themes, 2× text and landscape. The isolated Compose previews under `app/build/ui-review/` exclude system and app bars. Actual Redmi 10C appearance, TalkBack, network transitions and date rollover await phone checks. Build log in `.tools/home-reports.log`.

## F12 and F13 personal sync

- Applied Kotlin Patterns, Coroutines/Flow, Supabase and UI/UX Pro Max to the requested two-card batch. See [the protocol and two-device script](expense-sync.md).
- Reused the F10 server contract. No hosted schema or Auth configuration changes. Local PostgreSQL checks passed for concurrent commits, cursor visibility, stale writes and retries using the repository migrations.
- Added an additive Room v4 migration, per-book resume positions and persistent cloud snapshots for conflicting purchases. The worker checks for changes on account opening, foreground return and manual refresh, including when nothing needs uploading. Full replay preserves pending work and ignores obsolete revisions.
- Expenses shows conflicts separately from filtered purchases. Compare both copies, edit the phone copy or confirm a choice. A stale form can be saved separately. A newer server change must pass revision checks before any replacement can be accepted.
- **70 Android tests passed** with zero failures, errors or skips. The nine additions cover the v3 upgrade, seven download and conflict scenarios, and Compose review and confirmation. The first run had two failures opening the Robolectric database before the conflict assertions ran. Shortening the Windows test fixture names fixed setup without removing assertions. Light and dark review renders were inspected in `app/build/ui-review/`.
- Six anonymous API checks passed. Lint reported zero errors and 36 warnings (17 dependency advisories, 18 unused resources and one modifier convention). The final signed build passed. See `.tools/f12-verified.log`. Actual two-device catch-up, background scheduling and physical UI checks remain pending.

## F10 and F11 expense uploads

- The user resumed feature implementation for two cards. Applied the repository's Kotlin Patterns, Coroutines/Flow, Supabase and PostgreSQL skills. See [expense sync](expense-sync.md) for the contract, limits and Redmi 10C checks.
- Applied `20261212135955_expense_sync_contract.sql` to development Supabase and verified the local migration matches. The owner-only functions handle atomic purchase writes, replay-safe receipts, stale revisions, deletion history and ordered pages. Authenticated users can no longer bypass the protocol with direct writes.
- Passed **20 hosted SQL checks** in a rolled-back transaction and **6 anonymous Data API checks**. Overlapping transactions on disposable local PostgreSQL verified ordering, cursor visibility, duplicate requests and competing writes. No test accounts or purchases were left on the hosted project.
- The private history table deliberately denies direct access through [RLS without a client policy](https://supabase.com/docs/guides/database/database-linter?lint=0008_rls_enabled_no_policy). The advisor also flagged five [unused indexes](https://supabase.com/docs/guides/database/database-linter?lint=0005_unused_index) and the existing disabled [leaked-password protection](https://supabase.com/docs/guides/auth/password-security#password-strength-and-leaked-password-protection). Auth settings remain unchanged.
- Android uses WorkManager for connected, account-specific uploads. Each acknowledgement advances the next queued revision for that purchase. A conflict pauses the queue. Expenses and Settings show pending changes and allow manual retry.
- **61 Android tests passed**, with no failures, errors or skips. Lint reported zero errors and 37 warnings, including 17 version advisories, 18 unused resources, a modifier convention and a static context warning. The private UploadRuntime constructor receives only the application context. The final local run passed assembly and signature verification. Log in `.tools/local-build-sync-final.log`.
- Authenticated phone uploads and real background scheduling still need device verification. Existing pending changes upload on reconnect. Keep local data until F12 can restore cloud history.

## UI/UX redesign delivered; awaiting review

- User temporarily paused feature implementation to address excessive text, missing action icons and weak hierarchy, and requested pop-ups/modals where useful. Applied UI/UX Pro Max and Kotlin Patterns.
- Redesigned Home, authentication, settings, placeholders, expense list/details/form and filters. Added typography hierarchy, green light/dark surfaces, outlined action icons and shorter copy. Payment/note/book are optional details; duplicate/delete use an actions menu; filters use a staged modal sheet with Apply/Reset/Close; start-screen selection uses a dialog. Data/auth/storage contracts are unchanged.
- **54 tests passed**, zero failures/errors/skips: the existing 51 regression checks plus 3 visual/interaction cases. These verify unapplied filter dismissal, Apply, large-text settings selection and landscape action reachability. Existing create/edit/delete/Undo tests pass against the redesigned controls.
- Native host renders were inspected for expense list (light/dark), filters, detail, form, 375dp Home/settings at 2× text and landscape Home. Images: ignored `app/build/ui-review/`. These are isolated screen renders with synthetic test data, not physical phone screenshots; modal-window captures do not composite the underlying app window.
- Initial run failed only the three new screenshot captures because Compose's host window redraw timed out. Native Canvas capture fixed that harness issue; no behavior assertions were removed. Final log: `.tools/local-build-ui-redesign-resumed.log`.
- Lint: **zero errors, 35 warnings** (16 dependency advisories, 18 unused resources, 1 modifier-parameter convention). Main text/hero contrast pairs measured 7.02:1–15.95:1 in light mode and 8.03:1–13.00:1 in dark mode. APK assembly and existing-key signing passed.
- Phone review remains pending for keyboard, TalkBack, system appearance, update preservation and actual large-text behavior. See `docs/ui-redesign.md`.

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

- Latest verified APK is `dist/my-tracker-rc-19.apk`, version `0.1.19-rc`, code 19, package `com.mytracker.app.dev`, min API 26 / target 36. Assembly and v2 signature verification passed. Install over the existing app without uninstalling. The signing identity is unchanged.
- APK SHA-256 matches the generated checksum file at `90bdde70410c8b1af98724571f3caf10fa761be23474713b9d4a7a2ef153f1a6`.
- User reported completing the authentication checks successfully and explicitly requested the next implementation. See `docs/device-checks.md` for evidence boundaries.
- Build 18 supports offline collaboration and CSV export. Synced records can be restored on sign-in. Reminders are cleared on logout.
- The app initializes personal collections through F04's authenticated RPC when needed. Expired authentication restored offline may still require reconnecting. Local data is preserved on unexpected session loss.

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

Verify [build 19](release-19.md) on the Redmi and a clean test profile. Record update, account, offline, notification and accessibility outcomes. Keep production and store publication separate.

Keep the backend IDs stable. Do not use a collection's default name as identity, create new personal IDs every login, or bypass RLS with an elevated key. Plan cloud repository integration against the RPC contract in `docs/database-foundation.md`.

The next distributed Android build number must be **20 or greater**, using the existing signing identity. The user accepted build 3.

## Environment and access

- Workspace `D:/COMMI/App Development`; source repo `https://github.com/JudelBagisan/my-tracker` is public by explicit user choice.
- Java 17.0.17+10, Android API 36/build-tools 35.0.0, Gradle 8.13 cache, and checksum-verified Supabase CLI 3.5.0 are workspace-local under ignored `.tools/`. No Android Studio, emulator, Docker, or VM.
- Generate new migration filenames with the CLI after checking command help. Hosted migration tool applies DDL; align local files to the returned history version. Never edit applied migration semantics or reset the hosted project.
- Local APK command: `scripts/build-local.ps1 -BuildNumber <next number>`. Ignored `supabase.local.properties` supplies public settings; `.signing/` holds the existing development identity. Public build settings are GitHub variables and signing credentials are GitHub secrets.
- GitHub CLI `.tools/gh/bin/gh.exe`, project-specific `GH_CONFIG_DIR=.tools/github-config`, authenticated as JudelBagisan. Old global Git credentials belong to another account; use command-scoped auth without logging tokens or replacing global credentials.
- Git needs `-c safe.directory='D:/COMMI/App Development'` because of ownership differences.
- Cloud runs were blocked by GitHub billing. Do not retry without changed circumstances. F05 was built locally; no hosted build was requested.
- Never commit `.tools/`, `.signing/`, local properties, CLI temp files, credentials, or APKs.
