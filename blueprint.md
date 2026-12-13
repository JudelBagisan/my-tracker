# My Tracker — Product and Feature-by-Feature Development Blueprint

Build 19 covers F28 and the signed F29 review candidate. See [privacy and deletion](docs/privacy.md), [release checks](docs/release-19.md) and [progress](docs/progress.md).
Prepared: November 30, 2026 · Default timezone: Asia/Manila

## 1. Product objective

Build a native Android app that helps users record daily expenses, understand spending, schedule activities, receive reminders, and collaborate through shared expense books and calendars.

The app must support offline entry and synchronize when connectivity returns. Development must work without Android Studio, a local emulator, or a local virtual machine. Build APKs with the approved local command-line tools while GitHub billing blocks hosted builds, and test them on a physical Android phone.

### Confirmed decisions

- Kotlin, Jetpack Compose, and Material 3.
- Supabase PostgreSQL and Supabase Auth.
- ViewModel, Coroutines, and Flow/StateFlow.
- AlarmManager and Android notifications for reminders.
- WorkManager for deferred synchronization.
- Offline entry, with Room added as the local database.
- Shared viewing and editing, with explicit access roles.
- Local command-line APK builds while GitHub billing blocks cloud builds; Redmi 10C / Android 13 for phone testing.
- Green and white interface, modern layout, and minimal animation.

### Proposed defaults that can change before the relevant feature

- Email/password authentication, email verification, and password recovery.
- PHP only; money stored as integer centavos.
- Whole-number quantities initially, defaulting to one.
- Monday-start weeks and Asia/Manila as the initial timezone.
- Owner, editor, and viewer roles.
- Sharing by an expiring invitation link/code that the owner distributes manually.
- Device-local reminder enablement, with per-user preferences; shared events never silently enable another person's notifications.
- Confirmed Android minimum: API 26; compile/target API 36.

These defaults do not authorize paid subscriptions, automatic emails to other people, or production deployment. Implementation progress is tracked in `docs/progress.md`.

## 2. Work in small sessions

The feature cards below are the implementation backlog. **Do one card per session by default, then stop and report.** The user can request a larger batch. The latest December 13 batch covers F28 and F29.

Small tasks reduce repeated context and unnecessary work, but do not guarantee staying below a service usage limit. Build failures, integration issues, and device debugging may require a continuation session.

### Session procedure

1. Read applicable `AGENTS.md`, the chosen card, the relevant architecture rules, and the latest progress handoff.
2. Load only the relevant `.agents` skills. Do not load every skill or reread unrelated source files.
3. Confirm dependencies are complete. Inspect the current repository before changing it.
4. Implement the selected scope. Preserve unrelated user changes.
5. Run checks appropriate to that scope. Do not repeat broad checks without a new reason.
6. Record what passed, what remains unverified, and the exact continuation point.
7. Update the card status and stop. Do not mark a feature complete if a required check is still pending.

If a card is larger than one focused session, divide it into named substeps, such as F11a and F11b, before continuing. Do not remove acceptance criteria just to finish a card.

### Progress records

Create `docs/progress.md` when implementation begins. Keep it concise and update it after every session:

```text
Feature ID and status:
Branch/commit, if applicable:
Implemented:
Files changed:
Checks run and results:
Cloud build link / APK, if available:
Device checks still pending:
Decisions or deviations from blueprint:
Blocker, if any:
Exact next action:
```

Use `pending`, `in_progress`, `awaiting_device_check`, `blocked`, or `done`. Keep decisions that affect future work in `docs/decisions.md`. Do not copy entire tool logs into handoff files.

### Reusable session prompt

```text
Read blueprint.md and docs/progress.md if present. Implement only feature FXX.
Use the applicable .agents skills and repository instructions.
Inspect the current code and confirm dependencies first.
Keep changes within this feature. Split it into smaller substeps if necessary.
Run relevant checks, update the feature status and progress handoff, then stop.
Do not start the next feature. Clearly separate verified work from pending
cloud-build or physical-device checks.
```

For a continuation:

```text
Continue feature FXX from docs/progress.md. Inspect the recorded changes and
finish only the remaining scope. Do not restart completed work or repeat
passed checks unless new changes justify it. Update the handoff, then stop.
```

## 3. Skills to apply

Skills are project instructions, not runtime app dependencies. Follow the actual files available at implementation time; do not install unrelated skills automatically.

| Skill | Use |
|---|---|
| [.agents/skills/kotlin-patterns/SKILL.md](.agents/skills/kotlin-patterns/SKILL.md) | Kotlin structure, immutable models, null safety, and Gradle Kotlin DSL |
| [.agents/skills/kotlin-coroutines-flows/SKILL.md](.agents/skills/kotlin-coroutines-flows/SKILL.md) | ViewModel state, coroutine cancellation, Flow, synchronization, and async tests |
| [.agents/skills/supabase/SKILL.md](.agents/skills/supabase/SKILL.md) | Supabase Auth, API access, migrations, security, and cloud troubleshooting |
| [.agents/skills/supabase-postgres-best-practices/SKILL.md](.agents/skills/supabase-postgres-best-practices/SKILL.md) | Database schema, constraints, indexes, RLS, SQL, and database tests |
| [.agents/skills/design-mobile-apps/SKILL.md](.agents/skills/design-mobile-apps/SKILL.md) | Optional Sleek mockups before UI implementation |

The Sleek skill targets generated designs and React Native/HTML implementation workflows. This project remains Kotlin/Compose. Use any generated designs as visual references and implement them with native Compose components. Sleek access is optional and must not block the application foundation. Follow the skill's design references if generating mockups; do not start a paid design workflow implicitly.

## 4. Architecture

### Technology choices

| Layer | Technology |
|---|---|
| UI | Jetpack Compose + Material 3 |
| State | ViewModel + immutable StateFlow |
| Async work | Structured Kotlin Coroutines and Flow |
| Local records | Room / SQLite |
| Preferences | DataStore |
| Cloud | Supabase PostgreSQL, Auth, and authenticated Data API/RPC |
| Client | Supabase Kotlin client; verify and pin compatible versions |
| Reminders | AlarmManager + notification channels |
| Deferred sync | WorkManager |
| Builds | Gradle Wrapper + GitHub Actions |
| Tests | JVM tests, coroutine tests, database authorization tests, selected Android device tests |

The Supabase Kotlin client is community-maintained. Pin the Android Gradle plugin, Kotlin, Compose dependencies, JDK, Supabase client, and CI tooling to a tested compatible set. Do not copy version numbers from skill examples without verification.

### Data flow

```text
Compose screens
    ↕ user actions / immutable screen state
ViewModels
    ↕
Repositories and focused domain operations
    ↕
Room records + durable pending-operation queue
    ↕ authenticated synchronization
Supabase API / transactional RPC → PostgreSQL + RLS

Local activity records → reminder reconciler → AlarmManager → notification
WorkManager → synchronization worker
```

Room is the source read by the UI. Supabase is authoritative for shared permissions and accepted cloud revisions. Compose screens must not directly perform database writes or network calls.

Use `viewModelScope`, lifecycle-aware Flow collection, explicit loading/error states, and proper cancellation propagation. Avoid `GlobalScope`. Start with a single app module organized by feature; add modules only when a concrete need appears.

Suggested layout:

```text
app/src/main/java/<package>/
  core/{model,database,network,sync,notifications,designsystem}
  feature/{auth,home,expenses,insights,calendar,sharing,settings}
supabase/migrations/
docs/{progress.md,decisions.md,device-checks.md}
.github/workflows/
```

### Lightweight development workflow

1. Edit locally using Codex or VS Code.
2. Push an authorized development branch or manually trigger the configured workflow.
3. GitHub Actions installs the pinned build toolchain, checks code, and builds an APK.
4. Download the APK and install it on the physical Android phone.
5. Record device checks. Optional Android Platform Tools provide `adb` installation and logs.

Keep the signing identity stable so builds update the existing installation. Store signing credentials in CI secrets. Cloud CI usage may have quotas; use caching and controlled workflow triggers. Use hosted development Supabase for integration checks, with a separate production environment before release. No local Docker stack is required by this plan.

## 5. Product behavior

### Navigation and visual design

Five main destinations: **Home, Expenses, Calendar, Insights, Shared**. Settings is available from the profile button. Quick-add actions are visible on Home and within the appropriate feature.

| Design token | Value / behavior |
|---|---|
| Primary | `#166534` |
| Soft green | `#DCFCE7` |
| Background | `#F8FAF8` |
| Surface | `#FFFFFF` |
| Text | `#17251B` |
| Error | `#B3261E` |
| Layout | Readable totals, generous spacing, rounded cards, restrained shadows |
| Motion | Short transitions; respect reduced-motion settings |
| Accessibility | Scalable text, sufficient contrast, large touch targets, labeled icons and charts |

Every data screen needs empty, loading, error, offline, and pending-sync states. A permission error must not appear as an empty dataset. Shared totals must visibly identify the selected book/calendar.

### Expenses

Flow: log in → Expenses → select book and date → add item rows → review grand total → save locally → synchronize → refresh reports.

An expense represents one purchase, with one or more items:

- Purchase: date, expense book, optional payment method, optional notes.
- Item: name, unit price in PHP, quantity, category, calculated item total.
- Grand total: sum of all item totals.

Example: two meals at PHP 80 plus one drink at PHP 30 = PHP 190.

Use integer centavos with checked multiplication/addition. Reject invalid quantities, malformed amounts, and overflow. Define explicit maximum values during implementation. Do not use floating-point arithmetic for money. Store currency explicitly as PHP. Whole-number quantity is the proposed initial scope.

Support add/edit/delete/duplicate; daily, weekly, monthly, yearly, and custom-range views; search; and filters for category, amount, payment method, book, and contributor. A category-filtered total represents matching item totals, not the entire mixed-category purchase. Label that distinction in the interface.

Reports include period totals, spending trends, category breakdowns, biggest purchase, and top items. Treat similarly named free-text items carefully: initial grouping uses a documented normalized name, while categories provide the more reliable comparison.

Shared books show collective recorded spending. Debt splitting and who-owes-whom calculations are outside the first release. Personal summaries exclude shared books unless the user selects them.

### Activities and reminders

Flow: log in → Calendar → select date → add activity → set reminder preference → save locally → schedule reminder → synchronize.

Fields: title, calendar, date, start time, optional end time, all-day toggle, optional notes/location, and scheduled/completed/canceled status.

Provide day, week, month, and year views. Day view includes an hourly agenda. Filter by calendar, status, creator, and date range. Year view is a compact month overview that drills into dates rather than a dense list of every event.

Reminder options: at start, 5/15/30 minutes before, one day before, or a custom offset. Event title/time is shared; each member controls their own reminders. Enablement on a new device is explicit to avoid surprising duplicate notifications.

Use dates for all-day events and expense purchase dates. For timed activities, store an absolute timestamp and an IANA timezone. Specify a local reminder time for all-day activities. Group reports by the selected reporting timezone and use half-open time ranges to avoid boundary duplication.

### Shared access

Share expense books and calendars separately. Do not share the user's entire account. The owner creates an expiring invitation for a chosen role and distributes its link/code. The recipient signs in and accepts it. Invitation acceptance is validated server-side, single-use, and protected against role escalation.

| Role | Allowed actions |
|---|---|
| Owner | Read/write records, manage members, revoke invitations, delete collection |
| Editor | Read, create, edit, and delete collection records |
| Viewer | Read records and reports |

Record creator/editor attribution and a limited revision history. Membership management remains online-only. Joining a calendar does not automatically enable reminders.

## 6. Data and security design

### Planned entities

| Entity | Purpose |
|---|---|
| `profiles` | Auth-linked display name and timezone; no passwords |
| `collections` | Typed expense books/calendars, owner, metadata |
| `memberships` | User, collection, and role; unique membership |
| `invitations` | Collection, role, token hash, expiry, acceptance/revocation |
| `categories` | Expense categories scoped to a book |
| `expenses` | Purchase date, book, payment method, notes, creator, revision |
| `expense_items` | Parent expense, name, unit-price centavos, quantity, category |
| `activities` | Calendar, title, date/time fields, timezone, status, revision |
| `reminder_preferences` | Per-user activity reminder preference |
| `record_history` | Scoped change attribution and conflict support |
| Local-only sync records | Outbox, pull cursor, conflicts, device reminder IDs, sync status |

Use UUID identifiers suitable for offline creation. Use `bigint` for money, constrained positive integers for quantity, `date` for calendar dates, and `timestamptz` for instants. Add server-assigned revisions and deletion markers to synchronized records.

Enforce collection type and parent-child consistency. An expense item must not reference a category from another book. Keep related changes transactional. Compute authoritative totals from validated items rather than trusting a client-supplied total.

Index collection/date queries, membership checks, foreign keys, and synchronization lookup paths. Paginate detailed lists. Aggregate reports must include the full selected period, not just the loaded page of rows.

### Authorization requirements

- Enable RLS on every exposed application table, with explicit API grants where required.
- Enforce ownership/membership for reads and all writes; authentication alone is insufficient.
- Prevent clients from assigning ownership, moving records into unauthorized collections, or promoting their role.
- Child items and reports inherit collection access. Reports must not bypass RLS.
- Use security-invoker database code by default. Review any necessary privileged function separately.
- Avoid recursive membership policies; test the actual role-check implementation.
- Never authorize from user-editable metadata or embed service-role/database secrets in the APK.
- Keep session storage app-private and protect sensitive persisted credentials using appropriate Android facilities.
- Isolate account-specific local data. On logout, cancel account work/reminders and clear protected caches, handling unsynced changes explicitly first.
- Use checked-in migrations and a disposable hosted development environment. Follow current Supabase skill/CLI guidance for creating and applying migrations.

### Offline and conflict rules

1. Save a local record and its pending operation in one Room transaction.
2. Give operations stable IDs. Retry safely without duplicate records, item rows, or history entries.
3. Server writes validate current membership and the expected revision in one transaction.
4. Apply expense header and item changes atomically.
5. Reject stale updates as conflicts; do not silently overwrite another edit.
6. Preserve the local draft and server version; offer keep-server, reapply-local, or manual reconciliation. Reapplying must check the latest server revision again.
7. Synchronize deletes with tombstones. Define retention and a full-resync fallback before purging them.
8. Use a durable server-side change cursor or another proven pull protocol. A naive client-clock `updated_at > last_sync` query must not miss concurrent commits.
9. Refresh membership as part of synchronization. If access is revoked, reject queued writes and clear shared cached data when detected. Offer a private draft export/recovery path where appropriate.
10. A disconnected device may retain information already downloaded. Revocation cannot instantly erase offline copies or previously exported reports.
11. Reconcile edits/deletes with local reminders after applying activity changes.

Synchronization happens on app opening, explicit refresh, and eligible WorkManager runs. Background work is subject to Android scheduling and is not an instant-delivery guarantee. Realtime can later accelerate refresh, but must not replace durable catch-up synchronization.

### Reminder reliability rules

- Schedule locally; do not depend on a network call at notification time.
- Request notification permission when the user first enables reminders.
- Check exact-alarm access if precision is necessary; show an honest approximate-timing fallback if unavailable.
- Reschedule after reboot, relevant clock/timezone changes, and permission changes.
- Cancel or replace alarms when an event is edited, completed, canceled, or deleted.
- Use stable per-device alarm identities and prevent duplicate deliveries.
- Notification taps open the correct activity in the correct account context.
- Test blocked permissions, reboot, idle mode, and manufacturer restrictions on the test phone.
- A remote event must synchronize to a phone before that phone can schedule its reminder. Near-instant remote updates while closed require a later push-notification feature.

## 7. Feature-by-feature implementation cards

Cards start **pending** and their status is updated as work proceeds. Dependencies refer to completed cards. Each card ends with its own handoff; none authorizes automatically continuing through the backlog.

### F01 — Reproducible cloud APK build

- Status: done (user-approved local-build alternative)
- Build environment: local command-line builds replace cloud execution at the user's request. Builds 1 and 2 compile and verify with the same signer; the user reports installation/update work. Cloud execution remains blocked by GitHub billing and is deferred.
- Depends on: none.
- Scope: minimal Kotlin/Compose app, pinned toolchain, Gradle Wrapper, private-source workflow as appropriate, CI checks, downloadable APK, stable signing setup.
- Acceptance: reproducible local build, installation/launch, and update over the existing app. Cloud execution is a separate deferred environment check.
- Stop: working build foundation. No authentication or feature screens.

### F02 — Theme and navigation shell

- Status: awaiting_device_check
- Depends on: F01. User reports the shell works and explicitly requested continuing development. Detailed rotation, large-text, and TalkBack checks remain in docs/device-checks.md; F03 implementation proceeds under that instruction.
- Scope: design tokens, reusable buttons/cards/fields, five destinations, settings entry, placeholder states.
- Acceptance: navigation works on the phone; large text remains usable; green/white styling and touch targets are reviewed.
- Stop: UI shell. No database integration or fabricated working features.

### F03 — Authentication

- Status: done
- Acceptance: user reports completing the phone checks successfully on build 3. This is user-reported acceptance, not agent-observed device testing. Automated build, lint, signing, and 9 JVM tests also passed.
- Depends on: F02; hosted development Supabase access.
- Scope: registration, verification, login, session restoration, password recovery/deep links, and logout interface. Complete the recovery delivery configuration needed for test accounts.
- Acceptance: verified test account can log in, restart the app, recover access, and log out; invalid/expired links and network errors are clear.
- Stop: authenticated shell. No expense or sharing implementation.

### F04 — Personal collection database foundation

- Status: done
- Implemented: hosted migration `20261206124859_personal_collection_foundation`, profiles, typed collections, owner memberships, restricted grants/RLS, and invoker-only idempotent setup RPC. All 51 rollback-only database checks and four anonymous Data API checks passed. See docs/database-foundation.md.
- Delivery: database-only; APK build 3 is unchanged. The setup RPC is ready for the future authenticated data repository, and is not called by build 3. No existing accounts were backfilled or modified.
- Depends on: F03.
- Scope: profiles, typed collections, initial membership model, safe/idempotent personal-book and calendar initialization, RLS, grants, and migrations. Only owner access is enabled initially.
- Acceptance: two test users cannot read or modify each other's collections; repeat initialization creates no duplicates; ownership cannot be reassigned by a client.
- Stop: secure personal foundation. F23 adds invitations. F24 enables collaborator permissions.

### F05 — Local persistence and account isolation

- Status: awaiting_device_check
- Implemented: account-scoped Room storage, transactional record/outbox writes, DataStore start-screen preferences, stale-handle protection, and logout cleanup/unsynced-change confirmation. Build 4 passed all 20 tests, lint with zero errors, assembly and signature verification. Phone preference/account-switch checks remain pending; see docs/local-storage.md.
- Depends on: F04.
- Scope: Room setup, account-scoped repositories, outbox foundation, DataStore preferences, and logout cleanup hooks.
- Acceptance: data survives restart; account switching cannot reveal another account's cached records; local record/outbox writes are atomic.
- Stop: local storage infrastructure. No background network synchronization.

### F06 — Expense data and money calculations

- Status: awaiting_device_check
- Substeps (one per session): **F06a** domain models, exact arithmetic and validation; **F06b** Room entities, non-destructive migration, account-bound transactional persistence and local integrity tests; **F06c** cloud models, owner-only policies, constraints and database isolation tests. F06 remains incomplete until all three pass; F05 phone checks remain pending.
- F06a–c implementation and automated verification complete on December 8, 2026. Build 6 passed all 34 Android tests, lint with zero errors, assembly and signing. Hosted schema passed 38 rollback-only assertions. Phone update/reopen remains pending. See `docs/expense-models.md` and `docs/expense-persistence.md`.
- Depends on: F05.
- Scope: local/cloud expense and item models, categories, constraints, owner-only policies, exact arithmetic, validation, and transaction boundaries.
- Acceptance: money/quantity tests cover normal input, invalid input, rounding policy, maximum values, and overflow; cross-book category references fail.
- Stop: tested model and calculation layer. No complete expense UI.

### F07 — Add and view local expenses

- Status: awaiting_device_check
- Implemented: native Compose form/list/details, account-bound personal-book initialization, local saving with pending indicators and duplicate-tap protection. All 43 tests passed, including the host UI flow, retry/account-switch cases and offline Room reopen. See `docs/expense-entry.md`; prior F05/F06 phone checks remain unconfirmed.
- Depends on: F06.
- Scope: date/book selector, item rows, live totals, save action, local list/detail screens, and pending-sync indicator.
- Acceptance: a multi-item expense saves offline, totals correctly, survives restart, and appears once in the list; repeated tapping does not duplicate the save.
- Stop: local create/read flow.

### F08 — Edit, duplicate, and delete local expenses

- Status: awaiting_device_check
- Implemented: identity-preserving edits, new-identity duplicates, confirmed deletion and session-only Undo, Room v3 deletion markers and transactional queued operations. Retry, restart and v1/v2 migration checks passed in build 8. See `docs/expense-edit-filter.md`.
- Depends on: F07.
- Scope: editing item rows, duplicating a purchase as a new record, delete confirmation/undo behavior, and queued operations.
- Acceptance: edits recalculate totals; duplicate gets a new identity; delete does not lose required sync history; unsynced create-then-delete is handled consistently.
- Stop: complete local expense CRUD.

### F09 — Expense views and filters

- Status: awaiting_device_check
- Implemented: inclusive periods, combined filters, exact category subtotals, sorting and 20-row snapshot pagination. Personal-owner contributor selection is available; sharing remains future work. Database-level paging is deferred. All 51 Android tests passed with zero lint errors; phone checks remain pending.
- Depends on: F08.
- Scope: day/week/month/year/custom ranges, search, category/payment/amount/book/contributor filters, sorting, and paginated lists.
- Acceptance: date boundaries and combined filters are correct; mixed-category purchases show accurate matching subtotals; empty results are distinguishable from errors.
- Stop: local browsing. Charts wait for F16.

### F10 — Server synchronization contract

- Status: done
- Verified the deployed owner-only write and paginated pull endpoints with 20 rollback-only checks, anonymous API checks and concurrent local PostgreSQL transactions. See [the protocol](docs/expense-sync.md).
- Depends on: F06.
- Scope: expense transaction endpoint, operation deduplication, revision checks, deletion markers, and a durable paginated pull protocol. Use authenticated owner access initially.
- Acceptance: retries do not duplicate data; partial item writes roll back; stale writes are rejected; concurrent commits and pagination do not lose changes.
- Stop: verified server contract. If needed, split write protocol and pull protocol into F10a/F10b.

### F11 — Expense upload worker

- Status: awaiting_device_check
- Android queues authenticated connected uploads, advances revisions on matching receipts and exposes status and manual retry. Physical device verification remains open.
- Depends on: F08, F10.
- Scope: authenticated outbox processing, WorkManager constraints, bounded retries/backoff, manual retry, and sync status display.
- Acceptance: offline changes upload after reconnect; interruption/retry does not duplicate purchases; auth or validation failures do not retry forever; account switching stops old-account work.
- Stop: uploads and error states. No pull/conflict resolution UI.

### F12 — Expense download and catch-up

- Status: awaiting_device_check
- Build 11 commits each downloaded page and its cursor together. Expenses supports refresh and full replay.
- Depends on: F11.
- Scope: paginated pull, cursor persistence, local application of remote revisions/deletes, refresh on opening, and full-resync recovery.
- Acceptance: a second installation receives complete records; interruptions resume safely; remote deletes stay deleted; pending local edits are preserved as conflicts.
- Stop: bidirectional personal synchronization.

### F13 — Conflict resolution

- Status: awaiting_device_check
- Build 11 compares phone and cloud versions, allows manual edits and checks for stale choices.
- Depends on: F12.
- Scope: conflict list/details, local versus server comparison, resolution actions, and stale-resolution handling.
- Acceptance: concurrent edit/edit and edit/delete cases preserve local work; resolving a conflict does not overwrite a newer server change silently.
- Stop: explicit conflict resolution. Shared roles arrive later.

### F14 — Home dashboard

- Status: awaiting_device_check
- Home now links today's and this month's spending to Expenses and provides quick add, draft resume, recent purchases and sync status.
- Depends on: F09, F12.
- Scope: today/month totals, recent expenses, quick add, and synchronization status. Reserve the upcoming-activities area until activities exist.
- Acceptance: totals match expense data and selected books; shared spending is not silently included; unsynced records are represented consistently.
- Stop: expense-driven Home screen.

### F15 — Spending report calculations

- Status: done
- [Reporting rules](docs/dashboard-reports.md) cover complete personal-book data, category subtotals, normalized item names, daily totals, biggest purchase and previous-period comparisons.
- Depends on: F09, F12.
- Scope: period/category aggregates, biggest purchase, top items, date comparisons, and permission-preserving cloud report queries where needed.
- Acceptance: totals match independently checked fixtures across month/year boundaries; reports include the full period rather than one page; empty comparison periods do not divide by zero.
- Stop: tested reporting data. No charts yet.

### F16 — Insights interface

- Status: awaiting_device_check
- [Insights](docs/insights-calendar.md) includes period navigation, filters, an accessible trend, category totals, ranked purchases and top items.
- Depends on: F15.
- Scope: spending trend, category breakdown, largest expenses, period selector, accessible chart labels, and equivalent table/list summaries.
- Acceptance: charts agree with report values; filters remain visible; screen is usable with large text and without relying only on color.
- Stop: completed expense insights.

### F17 — Activity storage and local editing

- Status: awaiting_device_check
- [Personal calendar](docs/insights-calendar.md) includes local editing, date and time zone validation, Room v5, an activity outbox and owner-only cloud reads. F18 now syncs these activities. Confirmed discard still removes pending changes.
- Depends on: F05, F13.
- Scope: activity schema/RLS, Room models, date/time/all-day validation, and local add/detail/edit/delete/status screens.
- Acceptance: timed/all-day events survive restart; invalid end times are rejected; dates/timezones round-trip correctly; changes enter the outbox.
- Stop: local activities. No alarms yet.

### F18 — Activity synchronization

- Status: awaiting_device_check
- [Calendar sync](docs/activity-sync-agenda.md) uses owner-authorized writes, ordered replay, background retries and two-version review.
- Depends on: F17.
- Scope: extend the existing sync contract to activity records, deletes, and conflicts; keep reminder preferences separate from shared event content.
- Acceptance: two installations converge; concurrent changes use the existing conflict flow; canceled/deleted events are propagated without reappearing.
- Stop: synchronized activities.

### F19 — Day and week agenda

- Status: awaiting_device_check
- [Day and week views](docs/activity-sync-agenda.md) include date selection, Manila hourly groups, Monday weeks, overlapping and overnight events, all-day plans and filters.
- Depends on: F17.
- Scope: selected-date navigation, daily hourly timeline, weekly agenda, filters, overlaps, and all-day event area.
- Acceptance: cross-midnight/overlapping events are visible; filtered lists and dates agree; day selection opens the correct agenda.
- Stop: day/week views.

### F20 — Month/year calendar and Home activities

- Status: awaiting_device_check
- [Calendar views and Home](docs/calendar-reminders.md) include filtered event markers, year counts, date drill-down and the next three scheduled activities.
- Depends on: F19, F14.
- Scope: month grid, compact year overview, date drill-down, activity markers, and upcoming-activities Home card.
- Acceptance: month lengths, leap dates, year transitions, selected dates, and empty days render correctly; Home opens the selected activity.
- Stop: calendar views and Home integration.

### F21 — Basic local reminders

- Status: awaiting_device_check
- [Device reminders](docs/calendar-reminders.md) support preset and custom offsets, all-day clock times, notification access, exact and approximate alarms, and account-checked taps. Physical delivery is unconfirmed.
- Depends on: F17.
- Scope: reminder controls, local preferences, notification channel/permission flow, alarm scheduling, exact-access handling, and notification deep links.
- Acceptance: on the physical phone, enabled reminders appear and open the right event; denied access is explained; saving without a reminder requests no unnecessary permission.
- Stop: basic reminders. Recovery behavior is F22.

### F22 — Reminder reconciliation and recovery

- Status: awaiting_device_check
- [Recovery checks](docs/reminder-recovery-membership.md#redmi-10c-checks) cover reboot, permissions and sync. Phone delivery remains unconfirmed.
- Depends on: F18, F21.
- Scope: edit/delete/status reconciliation, reboot/time-change recovery, per-device opt-in, stable alarm identities, and account cleanup.
- Acceptance: no stale/duplicate alarms after updates; reboot recovery works; canceled events stop notifying; remote changes reconcile after sync; denied permissions and force-stop limitations are documented accurately.
- Stop: reminder reliability pass.

### F23 — Invitation and membership server workflow

- Status: done
- [Membership API](docs/reminder-recovery-membership.md#invitation-api-for-developers) deployed and tested on the development project. No invitations sent.
- Depends on: F04, F18.
- Scope: invite token hashing/expiry, authenticated acceptance, owner-managed roles/revocation, member listing, and audit attribution. No external invitations are sent automatically.
- Acceptance: expired/reused/revoked invites fail; editors cannot promote themselves or invite members; acceptance is atomic and cannot transfer collection ownership.
- Stop: membership APIs. Collaboration access is enabled and tested in F24.

### F24 — Collaborative authorization

- Status: done
- [Shared access](docs/shared-collections.md) passed local and hosted role tests. Personal collections remain private.
- Depends on: F23, F15.
- Scope: extend collection, expense-item, category, activity, history, and report policies for owner/editor/viewer roles.
- Acceptance: role matrix tests cover read/create/update/delete; unrelated users and viewers cannot write; reports and child records do not leak; membership policies do not recurse.
- Stop: tested server-side collaborative access.

### F25 — Shared screens and permission-aware controls

- Status: awaiting_device_check
- [Two-account checks](docs/shared-collections.md#two-account-phone-checks) cover online shared books, calendars, code redemption, attribution and access changes.
- Depends on: F24, F20.
- Scope: Shared tab, book/calendar selector, create/share controls, invitation acceptance, member management, role indicators, and creator/editor attribution.
- Acceptance: two accounts can join a collection and edit authorized records; viewers get a clear read-only UI; personal and shared totals stay distinct.
- Stop: shared UI. Offline revocation cases are F26.

### F26 — Shared offline behavior and revocation

- Status: awaiting_device_check
- [Offline sharing](docs/offline-export.md) includes local saves, membership refresh, conflict review, cache cleanup and private recovery.
- Depends on: F25, F13, F22.
- Scope: membership refresh in sync, offline shared edits, revoked-access cleanup, rejected-write recovery, and related reminder cleanup.
- Acceptance: two users editing offline enter conflict resolution where necessary; revoked editors cannot upload; shared caches are cleared when revocation is detected; private drafts are not silently lost.
- Stop: full collaborative offline flow. Record the unavoidable offline-copy limitation.

### F27 — CSV export and sharing reports

- Status: awaiting_device_check
- [CSV previews and sharing](docs/offline-export.md#preview-and-share) include filtered personal reports and selected shared collections.
- Depends on: F16, F26.
- Scope: filtered expense CSV and activity CSV, date/currency labels, export preview, safe spreadsheet cells, and Android share-sheet integration.
- Acceptance: exported totals match the chosen filters; correct records are included; CSV escaping and formula-like user input are handled safely; canceled sharing has no side effect.
- Stop: file exports. PDF and calendar `.ics` export are later enhancements.

### F28 — Settings and account lifecycle

- Status: implemented in build 19. Device review pending.
- Depends on: F26.
- Scope: profile/timezone/display preferences, reminder status, pending-change handling on logout, privacy settings, and account deletion workflow.
- Acceptance: logout never silently discards unsynced work; account data stays isolated; deletion policy for owned shared collections is explicit and tested; remaining members cannot see abandoned private profile data.
- Ownership rule: transfer to an existing editor before deletion when any other member remains. Delete owned collections with no other members. Preserve records and remove the departing profile in transferred collections.

### F29 — Release verification and signed build

- Status: signed development candidate prepared. Phone installation, update and integration checks remain open.
- Depends on: F27, F28.
- Scope: remaining integration/device checks, accessible UI review, database upgrade checks, clean-install/update checks, privacy documentation, and signed release APK preparation.
- Acceptance: required checks below are recorded; no unresolved high-impact data loss or authorization issue; release APK installs and upgrades correctly.
- Stop: reviewable release candidate. Publishing to a store or changing production is a separate action.

## 8. Release acceptance checklist

See [build 19 evidence](docs/release-19.md#acceptance-evidence) for automated coverage and outstanding hardware checks.

- [ ] First registration, verification, login, recovery, session restoration, and logout work.
- [ ] Expense totals use exact arithmetic and match daily/weekly/monthly/yearly reports.
- [ ] Multi-item expenses save atomically and never duplicate after retry.
- [ ] Offline changes survive process death/restart and synchronize after reconnect.
- [ ] Conflicts preserve both versions and resolve without silent overwrites.
- [ ] Deletions remain deleted across installations and full resyncs.
- [ ] Two accounts can collaborate only within authorized collections.
- [ ] Viewer, editor, owner, unrelated-user, and revoked-user access tests pass.
- [ ] Daily/hourly, weekly, monthly, and yearly activity views are correct.
- [ ] Reminder permissions, edit/delete cancellation, reboot recovery, and deep links are tested on the actual phone.
- [ ] Shared event updates and device reminder opt-in behave as documented.
- [ ] Account switching does not leak data or deliver another account's reminders.
- [ ] Reports and exports honor selected filters and access boundaries.
- [ ] Large text, empty/error/offline states, and chart accessibility are reviewed.
- [x] Existing local database upgrades preserve records and pending changes.
- [ ] CI signing secrets and server-side credentials are absent from source/APKs/logs.
- [x] Build/install/update steps and unresolved device limitations are documented.

## 9. Enhancements after the first release

Do not add these to a feature card unless explicitly selected:

1. Monthly/category budgets and budget alerts.
2. Recurring bills and activities, including recurrence exceptions and month-end rules.
3. Mark a bill paid and create a linked expense without double-counting it.
4. Biometric app lock and notification-content privacy controls.
5. Receipt photos with private storage and offline upload handling.
6. PDF reports and `.ics` calendar export.
7. Push-assisted remote update notifications; keep durable sync as the recovery mechanism.
8. Fractional quantities with an explicit decimal and rounding policy.
9. Income, wallets, transfers, and shared debt settlement as separate accounting features.

## 10. References and implementation-time verification

This blueprint does not freeze current SDK versions, platform policies, or service pricing. Verify relevant current documentation when implementing each feature, especially Supabase changes, Android alarm permissions, and CI setup.

- [Android command-line builds](https://developer.android.com/build/building-cmdline)
- [Android command-line tools](https://developer.android.com/tools)
- [Android architecture recommendations](https://developer.android.com/topic/architecture/recommendations)
- [Alarm scheduling](https://developer.android.com/develop/background-work/services/alarms)
- [Notification permissions](https://developer.android.com/develop/ui/compose/notifications/notification-permission)
- [Supabase Kotlin client](https://supabase.com/docs/reference/kotlin/introduction)
- [Supabase Row Level Security](https://supabase.com/docs/guides/database/postgres/row-level-security)
- [Supabase password authentication](https://supabase.com/docs/guides/auth/passwords)
- [Supabase changelog](https://supabase.com/changelog)
- [GitHub-hosted runners](https://docs.github.com/en/actions/concepts/runners/github-hosted-runners)

## 11. First implementation session (historical)

F01 source is published to `JudelBagisan/my-tracker` (public by user choice), GitHub owner access is configured, and signing secrets are set. After cloud builds were blocked, the user authorized local command-line tools. The local build now passes compilation, lint, and signature verification. Install the APK on the Redmi 10C running Android 13, check F02 navigation/accessibility, then install the higher-version APK without uninstalling to finish F01 acceptance. Do not mark phone checks passed until observed or reported by the user; authentication and expense features remain pending.
