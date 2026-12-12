# Personal expense sync

Build 11 adds downloads and conflict review to build 10's upload queue. Only personal expense books are supported. Two installations must sign in to the same account.

## What the phone does

- Install over the existing app. Sign in online for initial setup. The app downloads synced purchases when you open or return to it. Use the refresh icon in **Expenses** or **Sync now** in Settings to request a check at any time.
- After setup, you can create, edit, duplicate, delete or undo purchases offline. Android runs connected work when permitted. The pending count tracks queued changes, so several edits to one purchase can increase it more than once.
- To recover missing purchases, tap the sync status in Expenses, choose **Full sync**, then **Start full sync**. This downloads the retained history again. It keeps purchases, pending operations and conflicts while restarting the download position. Replaying older history cannot restore an already deleted purchase.
- Sign-out clears account data on the phone after confirmation. Only purchases already uploaded to the cloud can be restored. Resolve conflicts and wait for sync before signing out or clearing app data. A lost session locks the account's local data until the same account signs in.

## Review competing changes

**Review changes** appears in Expenses when the same purchase has competing changes. It lists conflicts even if the purchase is deleted or outside the active filter. Open one to compare dates, totals, payment methods, items, categories and notes. Deletions show the last item details. Local totals continue to use the phone version until the choice is made.

- **Use cloud version** discards queued changes for this purchase and applies the displayed cloud copy, including a deletion. This sends no replacement write.
- **Use phone version** requests a revision-checked update, deletion or restoration. It can return to review if the server changed again.
- **Edit phone copy** opens the existing editor. Save your combined edits, review both copies again and choose the phone version to apply them. Closing the review or cancelling confirmation keeps both versions.
- An edit form opened before a remote change cannot replace that purchase. **Create separate copy** moves the draft to a new purchase with new item IDs. Review the draft before saving.

## Server protocol

Migration `20261212135955_expense_sync_contract.sql` supersedes F06's direct authenticated expense writes. Read policies remain active. The public functions use invoker rights and call private functions with fixed search paths. The private writer needs narrowly controlled access to replace items, set deletion markers and create receipts without letting clients directly write those tables. Both private entry points require a JWT subject, ownership of an active expense book and its owner membership. Private change rows have RLS with no client policy and no direct client privileges.

Use `apply_expense(p_operation uuid, p_change jsonb)` with the stable queued operation UUID and the local version 1 payload. The client supplies a book ID, purchase ID, expected revision and action. An upsert also includes the ISO date, PHP currency, payment method, note and ordered items with integer centavos, quantity and optional category ID/name.

- A null revision creates an absent purchase. Editing, restoring and deleting require the current server revision. The database validates the complete purchase and returns its final revision, including any child-trigger increments.
- An applied result includes status, book ID, purchase ID, operation ID, revision and cursor. A retry with the same book, operation and JSON returns the original receipt. Changed data for that identity is rejected. Validation errors roll back all changes. Stale requests return a conflict. Unauthorized requests fail with permission denied.
- The writer locks the book and owner membership through commit before looking up the receipt or assigning the next per-book cursor. Different books can progress independently. The primary key supports ordered pagination. Gaps from out-of-order commits cannot arise from a wall clock or a sequence allocated before a lock.
- `pull_expenses(p_book uuid, p_after bigint, p_limit integer)` returns an array of complete historical snapshots, oldest cursor first. Start at 0 and use pages of 1–100. Persist the last applied cursor per book only after safely applying the page. An empty array means caught up at that snapshot. A concurrent commit is visible on the next request. Restart from 0 for a full replay.
- No expiration of receipts, snapshots or tombstones is enabled. Deleted purchases and their earlier values remain in the owner's history. Before adding retention, define a minimum cursor and a replacement full snapshot, and preserve retry identity across compaction.

## Android delivery

WorkManager uses unique account-specific connected work with exponential backoff starting at 30 seconds. A transient failure allows up to five attempts per request. Manual retry replaces queued work. The authenticated client and Room session are shared by the Activity and worker. Account identity is checked before and after requests. Each server RPC checks active book membership. The worker retains its original class name so work queued by build 10 still runs after upgrade.

Room version 4 adds per-book download positions and per-purchase conflict snapshots through an additive migration. Both are deleted with the owning data on explicit logout. Room observations refresh open lists without replacing a form in progress.

1. Send up to 25 eligible operations in order. Retry unacknowledged writes with their original operation IDs before downloading, so a lost response cannot turn into a conflict with the device's own edit. Match the receipt before advancing that purchase's next queued revision.
2. Fetch up to eight pages of 25 changes per pass using the existing F10 RPC. Continue in another worker when needed. Validate the book, contiguous cursors, PHP domain constraints and revision. Commit the entire page and its last cursor in one Room transaction. Malformed pages cannot partly advance the cursor.
3. Skip acknowledged or older revisions. Apply newer snapshots and deletion markers to clean purchases. For a pending purchase, store the latest conflicting snapshot separately and leave its local row and queue intact. Subsequent uploads skip that purchase only.
4. Verify the reviewed local and cloud revisions again in a transaction. A phone choice collapses that purchase's superseded operations into a new UUID and uses the reviewed cloud revision as its expected revision. The server checks that revision atomically. A stale choice returns to review. A cloud choice never writes to the server.

This is catch-up on opening, reconnecting with queued work, or manual refresh. A phone left open with no queued work needs a refresh to see changes from another device. Sync phase labels are process-local. Rejected invalid payloads still require correction before later uploads can proceed.

## Verification and limits

- `supabase/tests/expense_sync_contract.sql` runs authenticated checks with generated identities in one rollback-only transaction. The earlier `expense_models.sql` direct-write fixture describes the pre-F10 schema and must be run before this migration.
- `supabase/tests/expense_concurrency.cjs` requires a fresh, disposable PostgreSQL server bound to loopback, the Node pg client, and PGUSER, PGPASSWORD and PGPORT. It creates a local test-only Auth stub and applies the actual repository migrations. Never target an existing database.
- `node scripts/check-database-api.mjs` checks anonymous denial against the configured Data API without a user token.
- Android tests use file-backed Room, simulated server responses and host-side Compose. The tests cover migration, restart, cursor rollback, deletion replay, interruption, lost receipts, stale decisions, manual retry, active forms and account switches. Physical device scheduling and authenticated multi-device requests need separate verification.

## Redmi 10C review

1. Install build 11 over the existing app and sign in online. Keep the existing installation and its data. Check that earlier purchases remain and pending uploads finish.
2. On a second installation with the same account, refresh Expenses. Compare the date, payment, category, quantity, total and note for a test purchase. Use a date filter that includes it.
3. On phone A, go offline and edit the test purchase. On phone B, edit the same purchase and wait until it syncs. Reconnect A and refresh. Open **Review changes**, cancel once and verify both copies remain after reopening.
4. Edit the phone copy and save it. Choose the phone version and confirm. Refresh B to verify the merged result. Repeat with B deleting a purchase while A edits offline. Choose the cloud deletion and run **Full sync** to verify it stays deleted.
5. Change B again while A has confirmation open. Refresh or reconnect A. A stale decision must never overwrite B silently. Check that an unrelated new purchase can sync during review.
6. Interrupt a download and reopen the app. Verify it resumes without duplicate purchases. Check that a different account cannot see the first account's data. Avoid signing out with unsynced changes.
