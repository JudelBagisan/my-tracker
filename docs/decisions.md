# Decisions

## F07 — December 8, 2026

- Extend the existing native Compose design system. No external design service or UI framework change.
- Install Postgrest 3.2.6 alongside the existing matching Auth client. Initialize personal collections only when no cached expense book exists; validate account ownership and returned identity before caching without an outbox write. Never create replacement personal IDs locally.
- First book initialization requires internet; subsequent purchase create/read uses Room. Expense upload remains unavailable and pending labels say so explicitly. No database schema change is needed for F07.
- Keep draft state in an account-bound controller owned by AuthViewModel. Rotation/tab changes retain it; process death/logout does not. Saved records remain durable. Async account changes cancel work and suppress late UI results.
- Save is guarded synchronously against duplicate taps; failed retries keep the operation ID. New field edits rotate the operation ID. Reuse F06 transactions and idempotency checks.
- Form fields use stacked layouts and a lazy list for large text/keyboard reachability. F07 entry is uncategorized; date/book/payment selectors and optional notes are included. Future editing/filter/report cards retain their scope.

## F06b/F06c — December 8, 2026

- User explicitly authorized continuing through C in one session. Added Room v2 via additive auto-migration; retained v1 exported schema and verified existing data/outbox preservation.
- Reuse collection-scoped pending operations with versioned expense payloads. Retain the whole book while any pending operation exists. Save purchase/items/category snapshots/outbox atomically; category name changes need a future explicit operation.
- Use immediate local category foreign keys after a deferred-constraint rollback test exposed an invalid row remaining visible in the host runtime. Final transaction and logout cascade tests pass.
- Cloud rows use owner-only RLS through expense books, narrow column grants, generated line totals and deferred whole-purchase checks. Header/items must be written in one transaction; network RPC, deduplication and conflict checks remain F10. Parent updates serialize item edits and advance parent revisions; concurrent-request stress testing remains part of F10.
- Follow-up whitespace constraint migration was added without changing applied migration history. No SDK upgrade, user-data backfill, sharing rules or app-side cloud writes were added.

## F06a — December 8, 2026

- Split F06 into domain/calculation, Room persistence/migration, and cloud schema/security substeps to honor small development sessions. Preserve all parent-card acceptance criteria. F05 phone checks remain unconfirmed; independent calculation work proceeds without asserting device acceptance.
- Use integer centavos and checked arithmetic. Reject more than two decimal places instead of silently rounding. Whole quantities default to one; accept 1–10,000. Allow zero-price items, but no negative expenses/refunds.
- Limit unit price to PHP 999,999.99, purchase total to PHP 9,999,999,999.99, and each purchase to 100 items. Keep these limits aligned in future Room and PostgreSQL enforcement.
- Domain snapshots defensively copy items, derive totals, reject duplicate IDs and foreign-book category references. Database existence, account authorization and transaction enforcement remain F06b/F06c responsibilities. See `docs/expense-models.md`.

## F01 — November 30, 2026

- Work only on the build foundation; F02 and later remain pending.
- Test phone confirmed by user: Redmi 10C running Android 13.
- Start with API 26 minimum, API 36 compile/target. The test phone is supported.
- Use the verified AGP 8.13.2 / Gradle 8.13 / JDK 17 baseline with Kotlin 2.2.21, Activity 1.11.0, and Compose BOM 2025.12.00. These are intentionally pinned stable versions, not a claim to be the newest releases.
- Use provisional namespace `com.mytracker.app` and development application ID `com.mytracker.app.dev`. Confirm production identity before distribution outside testing.
- Use manual cloud APK delivery and pull-request verification to limit CI usage.
- Persistent development signing is required to distribute APKs. Verification builds never distribute an ephemeral-key APK.
- Generate signing material locally with Node/OpenSSL, without Java or Android Studio. Keep it ignored and out of logs. Production signing is separate.
- No Supabase setup or secrets are needed for F01.
- Cloud compilation and phone installation must pass before marking F01 done.

## F02 preparation — November 30, 2026

- User requested continued development and confirmed `https://github.com/JudelBagisan/my-tracker` is an existing private repository.
- Unauthenticated API access and the available Git credentials cannot read the private repository. GitHub integration access is not available in the current session.
- Prepare independent theme/navigation source while F01 cloud/device checks remain pending; neither F01 nor F02 is marked complete. F03 remains untouched.
- Initialized a local Git repository on `main` and set `origin`. There are no commits/pushes; inspect the remote history once authenticated before integrating local files.
- Local Git commands may need a command-scoped `-c safe.directory='D:/COMMI/App Development'` because the sandbox and desktop user have different ownership. No global trust configuration was changed.
- Keep shell navigation state in `rememberSaveable` and preserve each screen's saved scroll state. No new dependency or coroutine layer is needed for UI-only navigation.
- Use Material 3's bottom navigation at normal font sizes. At font scale 1.3 or above, or widths below 360dp, use a labeled, scrollable destination chooser so labels are not squeezed into five narrow tabs.
- No custom motion, sample finances, fake login, or inert save buttons. Only navigation is interactive; future features are labeled coming soon.
- Use shared semantic colors, spacing, cards, buttons, text fields, and state-card components. A full visual/device review is outstanding.

## GitHub access follow-up

- GitHub reports `JudelBagisan/my-tracker` as public and initially empty. The user explicitly chose to keep it public.
- The previously saved Git credential has read-only repository access. Separate GitHub CLI browser sign-in is now complete as `JudelBagisan`, with repository owner permissions.
- The portable CLI and its project-specific configuration are under ignored `.tools/`. Existing global Git authentication settings are not replaced.
- Public source publication remains subject to excluding all signing files, credentials, and local tooling. The development signing identity stays in repository secrets for cloud builds.
- The user explicitly approved sending the existing development keystore/password to GitHub Actions secrets. Both secrets are configured; credential values were never printed or committed.
- Initial source commit `2d94967` is published. Verification run `46428266499` did not start because GitHub reports an account billing lock.
- The user chose to resolve GitHub billing instead of downloading local Java/Android build tools. Do not install a local toolchain or repeatedly rerun workflows without a change in that condition.

## Local build — user-authorized fallback

- After another hosted run was blocked, the user explicitly requested "build locally."
- Installed checksum-verified Temurin JDK 17.0.17+10 and Android command-line tools 19.0 under ignored `.tools/`.
- SDK packages: Android API 36 platform revision 2, build-tools 35.0.0, platform-tools 37.0.3. SDK licenses were accepted as part of installation.
- Google full-file transfers stalled; the command-line-tools archive was retrieved using byte ranges and checked against the full official archive checksum before extraction.
- No Android Studio, emulator, VM, or system-wide PATH/JAVA_HOME configuration was installed.
- Added `scripts/build-local.ps1` to temporarily configure the toolchain and signing environment, limit Gradle to two workers, verify the APK signature, and place deliverables in ignored `dist/`.
- Retain the same development signing identity used by GitHub Actions. Keep version codes increasing when switching between local and cloud builds.

## Successful local build — December 6, 2026

- Fixed Android 8.0 compatibility by moving `windowLightNavigationBar` into a version-qualified `values-v27` theme and providing a dark navigation-bar fallback for API 26.
- Updated narrow-window detection to `LocalWindowInfo.containerSize` instead of deprecated configuration sizing.
- Added explicit exclusions for system cloud backup/device transfer, retaining the app's existing no-backup policy. User-requested exports remain a later feature.
- Local Kotlin compilation, Android lint, APK assembly, and v2 signature verification passed. Lint has zero errors and six dependency-version advisories; pinned compatible dependencies remain unchanged.
- The JVM test task reports `NO-SOURCE`: there are no business-logic unit tests in the shell yet. No runtime/device testing is implied by build success.
- Build 1 uses `com.mytracker.app.dev`, version code 1, min SDK 26, target SDK 36. A second build is prepared for the required install-over-existing update test.

## F03 authentication — December 6, 2026

- User reports the basic installation/update and shell work, then explicitly requested continuing. F01 accepts the chosen local-build alternative; detailed F02 accessibility checks remain tracked.
- Applied the local `kotlin-patterns`, `kotlin-coroutines-flows`, and `supabase` skills. Selected F03 only; application data and RLS schema work remain F04.
- User connected Supabase and supplied the My-Tracker project URL and publishable key. Read-only Auth settings return HTTP 200, email enabled, registration enabled, and confirmation required.
- User reports both development redirect URLs are saved and will test using their Supabase team-member email. Delivery/confirmation/recovery still require phone acceptance; custom SMTP is needed before testing with arbitrary recipients.
- Pin Supabase Kotlin 3.2.6 and its compatible Ktor/coroutines versions. Current Supabase v4 alpha introduces a namespace migration; avoid combining that migration with this feature.
- Implement PKCE links bound to the requesting phone, encrypted Android Keystore session/verifier storage, lifecycle-aware Flow collection, serialized operations, and local logout cleanup. Disable SDK logs and never persist passwords in saved UI state.
- Public build configuration is supplied from ignored local properties or environment variables. Reject privileged/legacy keys in the Android build. CI reads publishable settings from repository variables; signing credentials remain secrets.
- Tests cover input validation, malicious/ambiguous callback rejection, duplicate taps, queued links, recovery gating, cancellation, offline logout messaging, and registration notices. They do not establish live email delivery or Android Keystore behavior.

## F04 personal foundation — December 6, 2026

- User accepted F03's phone checks and requested the next feature. Implement F04 only, keeping development bounded by feature card.
- Applied the requested local Supabase and Supabase Postgres skills. Inspected the selected project's empty public schema and migration history before changes.
- Add profiles, typed personal collections, and owner memberships with explicit RLS and column grants. The initialization RPC has no user-ID input, uses invoker rights, and preserves prior edits on retries. No security-definer code or signup trigger is needed.
- Do not backfill existing users or change the accepted APK during this database-only card. The future authenticated data repository will invoke the RPC and persist the returned IDs; local persistence comes next in F05.
- Use a checksum-verified workspace-local CLI to create the migration, the hosted migration tool to apply DDL atomically, and align the local filename to hosted version 20261206124859. Local and hosted normalized SQL digests match (`a3eb79e9a387d72e1c3ef34c60273984`). No Docker or paid development branch was required.
- All 51 role/constraint/RLS assertions passed with rollback-only fixtures, plus four anonymous Data API checks. Auth user count remains 2 and all new tables are empty after cleanup.
- Database security/performance advisors are clear. The pre-existing Auth leaked-password protection warning is documented for production hardening; no paid plan or Auth policy changes were made.

## F05 local persistence — December 7, 2026

- Applied the local Kotlin Patterns and Coroutines/Flow skills. Scope remains local storage infrastructure; Supabase schema, data and Auth settings are unchanged.
- Use one Room database and DataStore preference file per canonical account UUID, with hashed filenames, and bind repository handles to an active account session. Invalidate old handles under the same mutex used for writes and logout.
- Keep collection metadata and a versioned, durable outbox in Room schema 1. Export its schema; do not enable destructive fallback. Save records/operations atomically and require stable operation IDs for retries. No worker or cloud protocol is implemented in F05.
- Persist a real Settings preference: the preferred start screen, applied on the next fresh opening. Keep this non-sensitive preference after logout; clear record caches after successful explicit logout.
- On unexpected session loss, preserve pending records for that same account and clear unreferenced cache rows. Explicit discard is required before logout can remove pending changes. Register future account-work cancellation through cleanup hooks.
- Require a real local-data dependency in the Android AuthViewModel factory; test doubles live only in test sources. Mask the shell until local storage belongs to the current authenticated account. Ignore refresh-driven reopening during logout.
- Pin Room 2.8.5, DataStore 1.2.1 and KSP 2.2.21-2.0.5 to the existing Kotlin/AGP toolchain. Use Robolectric 4.16 to exercise generated Room code and file-backed DataStore on the host, without an emulator or a new KMP module.
- Host tests use short method names: Robolectric embeds them in temporary native SQLite paths, and Windows path/journal limits caused three initial fixture-open failures. Assertions and production database paths were not weakened to work around this.
- Existing auth behavior may require a connection to restore an expired session; local durability does not bypass authentication. Expense UI, account-specific exports and cloud delivery remain later cards.

## F08/F09 combined implementation — December 11, 2026

- The user explicitly requested two features in one session. Implement F08 and F09 together using the Kotlin Patterns and Coroutines/Flow skills; stop before F10.
- Preserve expense/item identity during edits; allocate new identities for duplicates. Keep drafts unsaved until explicit Save. Lock the book on edits and clear categories when moving a duplicate to another book.
- Add nullable local deletion markers in Room v3. Keep prior outbox operations and items until future server acknowledgement. Latest-delete Undo is session-only and queues a fresh upsert. Stable operation IDs protect mutation retries; cached server revision is retained.
- Period ranges are inclusive; weeks start Monday. Search selects purchases while category filters select item subtotals. Amount filters/sorting use the selected subtotal. Use arbitrary-precision centavos for totals across purchases.
- Paginate the loaded snapshot at 20 rows per page. Database-level paging is deferred for larger histories. Contributor selection currently only covers personal owner records; no sharing capability is claimed.
- No cloud schema/configuration changes or new dependencies. F05–F09 phone checks remain pending until reported; automated verification does not count as phone acceptance.

## UI/UX redesign — December 12, 2026

- User reported excessive text, missing icons and weak hierarchy, then explicitly requested a visual redesign instead of further features. The user also requested pop-ups/modals where useful. Pause feature work before F10.
- Apply UI/UX Pro Max's supplied mobile/accessibility rules and Kotlin Patterns. Python launchers are unavailable, so no generated search result is claimed; the documented direction also uses the local minimalism and Compose guidance directly.
- Introduce consistent typography, green light/dark surfaces and vector action icons. Reduce repeated prose and expose secondary options progressively. Keep data/auth/sync contracts unchanged.
- Use staged filters in a modal sheet, detail overflow actions, a start-screen chooser and existing confirmation dialogs. Preserve data-loss explanations and account safety confirmations.
- Test actual Compose flows and host-rendered layouts. Host screenshots are test fixtures, not phone acceptance; verify the Redmi 10C keyboard, TalkBack and updates separately.

## F10 and F11 — December 12, 2026

- The user resumed the backlog for two features. Implement the server protocol and Android uploads in this batch. Downloads and conflict resolution remain F12 and F13.
- Serialize authenticated writes on each owner book and membership. Keep a per-book history of immutable snapshots and operation fingerprints. An update cannot overwrite a later edit, and retrying an acknowledged operation returns its original revision and cursor. Retain receipts and tombstones until a full-replay replacement is defined.
- Public functions use invoker rights. The private routines validate the JWT subject and current owner membership. Direct expense writes are revoked to prevent bypassing version checks or the change feed. The private history intentionally denies all direct client access.
- Use one process-owned authentication and storage session for both the Activity and WorkManager. Scope requests and cancellation to the account. Use connected work, five attempts per transient failure sequence and manual retry. Preserve all local changes on conflict and block later operations until the head is accepted.
- Preserve purchase books under their own account after session loss while F12 is unavailable. Explicit sign-out still clears the protected cache and warns about the absence of downloads.
- The remote concurrency fixture was declined by automatic review. A separate, disposable local PostgreSQL instance ran the competing requests against the same migration instead. Hosted checks used rollback-only fixtures.

## F12 and F13 — December 13, 2026

- Keep the F10 endpoints and existing WorkManager identity. The personal book uses a Room v4 cursor stored with each committed page. Full sync restarts that cursor without removing purchases or pending changes. Retention remains unlimited.
- Replay unacknowledged writes before reading the feed. If the phone missed a response after a server commit, reusing its operation ID recovers the receipt before processing the corresponding snapshot.
- Separate a conflicting cloud version from the editable phone copy. Retain the outbox until an explicit decision and let other purchases proceed. Compare both local and cloud revisions again during resolution, then use F10 revision checks on every replacement write.
- Review uses a scrollable list and stacked version cards for small screens. The existing editor supports manual reconciliation. Confirm before discarding changes. Preserve a stale open draft by offering a separate copy.
- Check for updates at account opening, foreground return, queued work and user refresh. There is no persistent live subscription. This batch stops before F14.

## F14 and F15 — December 13, 2026

- Use the signed-in account's personal book and active Room snapshot. Changes awaiting upload count once, with local deletions excluded. Keep the chosen book when navigating from Home and reset other filters for direct period links.
- Use one set of purchase and item filters for list totals and reports. Aggregate before paging. Report centavos use BigInteger, and percentage comparisons use BigDecimal with a nullable zero baseline. See [the calculation rules](dashboard-reports.md#calculation-rules).
- No new Supabase report endpoint or local schema change is needed. Continue treating a missing or ambiguous book as unavailable. Explicit membership and personal-book metadata will be needed for shared reporting.
- Keep the existing green Material 3 theme. Show a prominent monthly amount, a separate Today link, one add or resume action and four recent purchases. Display the sync state and distinguish queued changes from purchase counts. Keep charts and activities for their own features.

## F16 and F17 · December 13, 2026

- Insights reuses the full personal spending report. Charts and their value lists use the same centavo sums, with bounded grouping for long ranges.
- Calendar dates float for all-day entries. Timed events store instants and the selected time zone. A new ambiguous or skipped daylight-saving time requires correction.
- Room v5 keeps activity operations separate from the expense worker. They count towards sign-out data loss. The hosted schema initially grants owner reads only. F18 adds sync. See [behavior and checks](insights-calendar.md).

## F18 and F19 · December 13, 2026

- Reuse the account-bound worker and authenticated Supabase client. Each record type keeps its own pending operations, cursor, conflicts and visible status. A cloud deletion is permanent for that ID. Choosing to retain an offline edit creates a new activity.
- Use Monday weeks and Manila display time. Preserve floating dates and event zones. Stack overlaps with explicit labels and omit empty hourly groups. See [Calendar sync and agenda](activity-sync-agenda.md).

## F20 and F21 · December 13, 2026

- Keep Monday weeks and Manila dates in the month grid and annual counts. Count multi-day plans once per month. Home shows three upcoming scheduled activities regardless of the current agenda filter.
- Keep reminder preferences in account-specific Room storage on each installation. No cloud fields or migration. Default all-day alerts to 9 AM Manila with an editable clock. Require an explicit toggle before requesting notifications. Offer approximate timing if precise alarms are unavailable.
- See [Calendar and reminder behavior](calendar-reminders.md). F22 remains the recovery and reconciliation step.

## Toolchain reference links

- [AGP 8.13 compatibility and 8.13.2](https://developer.android.com/build/releases/agp-8-13-0-release-notes)
- [Compose December 2025 stable BOM](https://developer.android.com/blog/posts/whats-new-in-the-jetpack-compose-december-release)
- [Activity releases](https://developer.android.com/jetpack/androidx/releases/activity)
- [Gradle distribution checksums](https://gradle.org/release-checksums/)

## F22 and F23 · December 13, 2026

- Restore reminders from local preferences under the same account lock used for delivery and session changes. Only explicitly enabled activities can schedule an alarm. Pause alerts during unresolved sync conflicts and skip missed triggers.
- Use single-use bearer codes with a seven-day default. Store only the hash and lock the collection before membership changes. Keep audit attribution private. Collaborators gain record permissions in F24.
- See [recovery and invitation behavior](reminder-recovery-membership.md).

## F24 and F25 · December 13, 2026

- Only explicitly created shared collections can issue invitations. Personal identities and totals stay separate. The default invitation role is Viewer.
- Reuse the versioned write and history RPCs. Use server-authored creator and editor IDs and preserve them after membership changes. A membership check after acquiring the collection lock prevents a pending write from bypassing removal.
- The Shared tab loads one collection online into account-scoped memory. Offline work and cache cleanup are F26. See [shared collections](shared-collections.md).

## F26 and F27 · December 13, 2026

- Cache shared collections in separate tables in each account's Room database. Refresh roles before uploading, keep immutable operation IDs after the first attempt and offer explicit revision-checked conflict choices.
- Remove revoked collections and preserve only private changes for recovery. A disconnected phone cannot learn of revocation immediately. Shared records never schedule personal alarms.
- Export filtered snapshots through an in-memory read-only provider. Use a preview and the Android chooser. See [offline and export behavior](offline-export.md).
