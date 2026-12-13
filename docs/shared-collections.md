# Shared collections · Build 17

Install build 17 over the existing app. Open **Shared** while online. Personal expenses, activities, reminders and Home totals stay separate. Each shared collection starts empty.

## Share a book or calendar

1. Tap **Create**, choose **Expense book** or **Calendar**, enter a name and create it. Choose a distinct name so members can recognize the collection.
2. Tap **Members → Invite someone**. Choose **Viewer** for read-only access or **Editor** to allow adding, changing and deleting records for everyone. Only the owner can manage access.
3. Tap **Create → Copy code** before closing the dialog. Send the code privately yourself. My Tracker sends no messages. The first eligible signed-in person who uses it can join. It expires after seven days.
4. The recipient signs in, opens **Shared → Join**, pastes the full code and taps **Join**. Repeat with a separate code for each person and each collection.
5. To cancel an unused code, open **Members** and revoke it. Once a code has been used, change access or remove the member there instead.

## Working together

- Open a collection to see its role and all-time expense total or activity count. Tap an entry for details and creator and last editor. A short account identifier distinguishes people when a display name is unavailable.
- Owners and editors can tap **Add** or expand an entry to edit or delete it. Edits replace the full purchase or activity. Confirming a deletion affects everyone. The viewer screen shows **Read only**.
- Tap **Refresh** to see other people's changes. If an edit conflicts, copy any text you want to keep, close the draft, refresh and edit the latest record. The server checks the current revision on every write. If a request was interrupted, refresh before repeating it.
- Shared work currently requires a connection. A previously displayed view can remain on screen until the next access check. Drafts stay in memory and can be lost on process death or account changes. Shared calendar entries do not set device alerts. Offline shared work and revocation cleanup are F26.
- Invitations grant access to the collection's history as well as its current records. Use a new collection when a different group should have access. Personal books and calendars cannot be invited into.

## Two-account phone checks

Use test data and two separately authenticated accounts. If using one phone, sync all personal changes before signing out. The built-in Supabase email service may restrict which accounts can receive sign-up emails.

1. On the Redmi 10C, verify that build 17 preserves your personal totals, schedule and existing local alerts. Create a shared book and calendar. Add a purchase of two items at ₱155.50 each. Verify ₱311.00 in the shared book and unchanged personal totals.
2. Join the book as a viewer with the second account. Verify the calendar is absent, the total is correct and Add, Edit, Delete and Members are absent. Try the same code again and verify it fails.
3. Promote the viewer to editor. Refresh and change the quantity to three. The owner should see ₱466.50 after refreshing, with different creator and editor labels. Try editing the same revision on both devices and verify the second save reports a conflict.
4. Invite the second account to the calendar. Check timed and all-day entries, edit and delete, and confirm no reminder turns on automatically.
5. Revoke an unused code. Remove the editor from just the book and refresh on the second account. Confirm the book is gone, calendar access remains, and the removed account cannot save to the book.

## Implementation and tests

- The app calls `create_shared_collection(p_id, p_kind, p_name)` and `shared_collections()` with the current user's session. [Invitation RPCs](reminder-recovery-membership.md#invitation-api-for-developers) apply only to shared collections.
- Record writes check collection type, current membership and expected revision under the collection lock. Snapshots include server-derived author IDs. The client pages through one history at a time and replaces older revisions before computing totals. It keeps this data out of the personal Room database and personal upload queue.
- [Role and isolation tests](../supabase/tests/collaborative_access.sql) and [invitation tests](../supabase/tests/membership_invitations.sql) create temporary authenticated fixtures and roll back. Run [concurrency tests](../supabase/tests/expense_concurrency.cjs) only on a disposable local database. `node scripts/check-database-api.mjs` checks anonymous denial.
