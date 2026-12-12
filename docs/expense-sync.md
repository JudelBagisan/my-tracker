# Expense sync and uploads

F10 adds the owner-only server contract. F11 sends queued changes from Android. F12 will download history to the app, and F13 will add conflict resolution.

## What the phone does

- After the personal book has been initialized online, an authenticated owner can create, edit, duplicate, delete or undo purchases offline. Purchases and the upload queue commit in the same Room transaction.
- Build 10 also schedules existing queued purchases from older app versions when their account is opened. They upload to the configured Supabase project when Android allows connected work. The queue may include earlier versions of a purchase and deletions.
- Expenses shows the upload count. Tap the status for details. Use **Retry upload** there or in Settings. Refresh reloads the local list and requests another upload when changes are pending.
- Signing out clears local data. The app warns first. Uploaded copies stay on the server. This version cannot download them again. Unexpected session loss closes local access and keeps purchase books in that account's private database until the same account signs in.
- A changed server revision pauses the queue. The local copy and the unacknowledged operations stay intact. Repeatedly retrying cannot overwrite the server copy. Reconciliation comes in F13.

## Server protocol

Migration `20261212135955_expense_sync_contract.sql` supersedes F06's direct authenticated expense writes. Read policies remain active. The public functions use invoker rights and call private functions with fixed search paths. The private writer needs narrowly controlled access to replace items, set deletion markers and create receipts without letting clients directly write those tables. Both private entry points require a JWT subject, ownership of an active expense book and its owner membership. Private change rows have RLS with no client policy and no direct client privileges.

Use `apply_expense(p_operation uuid, p_change jsonb)` with the stable queued operation UUID and the local version 1 payload. The client supplies a book ID, purchase ID, expected revision and action. An upsert also includes the ISO date, PHP currency, payment method, note and ordered items with integer centavos, quantity and optional category ID/name.

- A null revision creates an absent purchase. Editing, restoring and deleting require the current server revision. The database validates the complete purchase and returns its final revision, including any child-trigger increments.
- An applied result includes status, book ID, purchase ID, operation ID, revision and cursor. A retry with the same book, operation and JSON returns the original receipt. Changed data for that identity is rejected. Validation errors roll back all changes. Stale requests return a conflict. Unauthorized requests fail with permission denied.
- The writer locks the book and owner membership through commit before looking up the receipt or assigning the next per-book cursor. Different books can progress independently. The primary key supports ordered pagination. Gaps from out-of-order commits cannot arise from a wall clock or a sequence allocated before a lock.
- `pull_expenses(p_book uuid, p_after bigint, p_limit integer)` returns an array of complete historical snapshots, oldest cursor first. Start at 0 and use pages of 1–100. Persist the last applied cursor per book only after safely applying the page. An empty array means caught up at that snapshot. A concurrent commit is visible on the next request. Restart from 0 for a full replay.
- No expiration of receipts, snapshots or tombstones is enabled. Deleted purchases and their earlier values remain in the owner's history. Before adding retention, define a minimum cursor and a replacement full snapshot, and preserve retry identity across compaction.

## Android delivery

WorkManager uses unique account-specific connected work with exponential backoff starting at 30 seconds. A transient or unavailable-server failure allows up to five attempts per request. Authentication, validation and conflicts stop that run. Manual retry replaces queued work. A new account opening checks for unfinished changes. Each batch processes at most 25 operations and schedules a continuation if needed. Work inputs contain the account ID only. The authenticated client and Room/DataStore session are shared for the process to avoid competing token refresh and database handles.

The worker reads the oldest immutable operation, releases storage during the request, verifies the response and account, then acknowledges in a transaction. It updates only the purchase's server revision, removes only the matching head, and gives the next mutation for that purchase its returned revision. A newer local edit or tombstone is preserved. An interruption before acknowledgement replays the original request. Only expense operations are supported. The first unaccepted operation pauses subsequent work, including unrelated purchases. Pending status comes from Room. Work-phase details are process-local.

## Verification and limits

- `supabase/tests/expense_sync_contract.sql` runs authenticated checks with generated identities in one rollback-only transaction. The earlier `expense_models.sql` direct-write fixture describes the pre-F10 schema and must be run before this migration.
- `supabase/tests/expense_concurrency.cjs` requires a fresh, disposable PostgreSQL server bound to loopback, the Node pg client, and PGUSER, PGPASSWORD and PGPORT. It creates a local test-only Auth stub and applies the actual repository migrations. Never target an existing database.
- `node scripts/check-database-api.mjs` checks anonymous denial against the configured Data API without a user token.
- Android tests use file-backed Room and a simulated remote for lost responses, queue ordering, retries, cancellation and session changes. These checks do not exercise Android's real background scheduling or an authenticated phone request.

## Redmi 10C review

1. Install build 10 over the existing app, keeping its data. Existing pending purchases are eligible for automatic upload. Open online with the intended account.
2. Turn on airplane mode after book initialization. Create a test purchase, edit it twice, delete it and undo the deletion. Check the queue count in Settings.
3. Reopen the app, reconnect, and allow Android to run the upload. Check that the count returns to zero and only one current purchase is visible. Try manual retry if the device delays background work.
4. Check that interrupted uploads resume without duplicate purchases. Verify uploaded totals and deletion history in the owner account. Avoid clearing storage or signing out to test download until F12.
5. Report the upload status and Android version if anything remains queued. Never share passwords or access tokens.
