# Local persistence and account isolation — F05

F05 introduces Room storage, an account-bound repository, a durable outbox foundation, DataStore preferences, and logout cleanup. It does not implement expense-entry screens, background workers, cloud synchronization, or calls to F04's setup RPC.

## Storage and account lifetime

Each authenticated account gets its own Room database and DataStore preferences file in app-private storage. Filenames use a SHA-256 hash of the canonical account UUID. The database contains collection metadata and pending operations; expense/item models arrive in F06. There are no fabricated default collections: future cloud integration must persist the actual IDs returned by `initialize_personal_collections()`.

`AccountStorage` owns one active session. Repository handles are bound to that exact session, and every read/write checks the handle under the same mutex used for account changes. Changing accounts invalidates old handles before opening the next database. The UI also checks that ready local data belongs to the current authenticated account before rendering the shell. A storage error shows a retry screen rather than an empty dataset.

SQLite records are app-private, not encrypted by this feature. Existing Android backup/device-transfer exclusions cover both databases and preferences. Authentication tokens remain in the separate Android Keystore-backed store. No passwords or tokens are stored in Room or DataStore. DataStore stores only the account's preferred start destination, and that non-sensitive preference is retained after logout.

The Room schema is exported under `app/schemas/` for future migrations. There is no destructive migration fallback. Future schema changes must add a tested migration rather than deleting the user's database.

## Durable record/outbox writes

`AccountRepository.saveCollection` validates ownership, UUIDs, collection type, name and base revision. A Room transaction writes the record and its pending operation together. A failed outbox insert rolls back the record update. The queue has a monotonic local sequence, a unique stable operation ID, a record foreign key, a versioned payload and a creation time.

Callers must retain the same operation ID when retrying the same pending edit. Matching retries do not duplicate queue rows or revert later local edits. Reusing an operation ID for different data is rejected. Local revision numbers are incremented by the repository with overflow checks; they are not a cloud synchronization cursor.

There is deliberately no worker or acknowledgement/dequeue API yet. F10–F13 must implement the server contract, authenticated delivery, server-side idempotency, retries, acknowledgements and conflict handling. The current payload is a versioned local contract for collection metadata, not an implemented server mutation endpoint. Do not send it directly to F04's initialization RPC.

## Logout and unexpected session loss

- Explicit logout checks the queue while holding the same account lock as writes. If pending operations exist, no data or credentials are cleared until the user chooses **Discard and sign out**. **Stay signed in** preserves both.
- Once allowed, cleanup hooks cancel account work, a Room transaction clears records/outbox, observers stop, the database closes, and old handles become unusable. Authentication logout follows. A local cleanup failure keeps the account signed in and shows an error.
- Authentication refresh events cannot reopen storage while explicit logout is in progress.
- Unexpected session loss or switching accounts clears synchronized cache rows and closes the old account. Records still referenced by pending operations are preserved for that same account's next sign-in. They are never shown to another account.
- Closing/recreating the app is not logout; durable records and pending changes remain.

`AccountCleanupHook` is the integration point for future account-tagged workers and reminders. It currently has no registered background tasks. Hooks must not re-enter the storage controller while cancellation is underway.

Offline storage does not authorize a new account login. Existing authentication behavior still applies: an expired session restored while offline may require reconnecting before the shell opens. Account-specific data remains on disk and is not discarded by that network failure.

## Visible change and phone checks

Build 4 adds **Settings → Start screen** with Home, Expenses, Calendar, Insights and Shared choices. The selection takes effect the next time the app starts; it does not change the current tab. Settings also shows the pending operation count and states that cloud synchronization is not available yet. No real pending records can be created from the current placeholder feature screens.

1. Install build 4 over build 3 without uninstalling. Confirm existing sign-in still works.
2. Choose Calendar as the start screen. Fully close/remove the app from Recents, then reopen; Calendar should open. Repeat while temporarily offline with a recently valid session.
3. Sign out and sign into another test account. Its start screen should default to Home. Give that account a different preference, then switch back; each account should retain only its own preference.
4. Check Settings/Back, rotation and large text. Start-screen choices must stay readable and reachable.
5. Confirm ordinary logout still works and no previous account email or preference appears in the next account's shell.

The unsynced-discard branch and record persistence are tested using local fixtures, since expense entry is a later feature. Phone checks do not require fabricated financial data or hidden developer controls.

## Verification scope

Verified December 7, 2026: `scripts/build-local.ps1 -BuildNumber 4` passed lint (zero errors; 15 dependency-version advisories and 2 unused-resource warnings), all **20 tests** (8 storage, 9 authentication ViewModel, 3 authentication contract), APK assembly and v2 signing. No tests were skipped. Final local log: `.tools/local-build-storage-final.log`.

APK: `dist/my-tracker-dev-4.apk`, version `0.1.4-dev`, code 4, package `com.mytracker.app.dev`, minimum API 26 / target 36. The signing certificate matches builds 1–3, allowing an update without uninstalling. SHA-256: `1a1648be5710cace7c134e4fa3160734d8f534a1bd15f584c845dffa6fa22b67`.

The automated suite uses real generated Room DAOs/SQLite and file-backed DataStore through Robolectric on the host, without an Android emulator. It covers reopening, account switching/stale handles, preference isolation, pending-operation retry behavior, logout/discard, session loss/cleanup hooks, and a foreign-key failure after a record update to verify transaction rollback. ViewModel tests separately cover pending-change confirmation, cleanup failures, and refresh-during-logout ordering.

Android phone behavior is still an additional acceptance check. No Supabase schema, authentication configuration or project data changes are needed for F05.

Pinned versions: Room 2.8.5, DataStore 1.2.1, KSP 2.2.21-2.0.5 (matching Kotlin 2.2.21), Robolectric 4.16 for host tests. References: [Room releases](https://developer.android.com/jetpack/androidx/releases/room), [DataStore](https://developer.android.com/topic/libraries/architecture/datastore), [KSP releases](https://github.com/google/ksp/releases), [Robolectric configuration](https://robolectric.org/configuring/).
