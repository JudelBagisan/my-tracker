# Offline collaboration and CSV · Build 18

Install build 18 over the existing app. Open **Shared** while connected and wait for the first download of your books and calendars. Existing personal records and local reminders stay on the phone.

## Work offline

- An owner or editor can add, change or delete expenses and activities after the collection downloads. Save before closing the app. Changes appear in the local total and carry a pending count. Unsaved forms are temporary.
- Before the first upload attempt, saving the same record again replaces the pending edit. Deleting a new entry before upload cancels it. After an upload starts, that edit stays locked until the server confirms it or you review a conflict.
- When connected, the app checks membership and uploads queued changes through WorkManager. Android may defer background work. Tap **Refresh** to request a new pass. Creating a collection, joining, inviting and managing access still require a connection.
- If two people change the same record, open **Review**. Compare **This phone** and **Shared**, choose one and confirm. **Use shared** discards the phone edit. **Use phone** retries against the revision shown. A newer edit can trigger another review. When the record was deleted elsewhere, **Recover** keeps the phone changes privately.
- If you become a viewer, pending writes leave the upload queue. When access is removed, the app clears that collection's local rows when it detects the change. Look under **Shared → Private draft** for recoverable edits. Select text to copy it before deleting the draft. A rejected deletion is recorded as a request. Recovery keeps locally changed fields, not a copy of the shared ledger. Signing out with pending edits or recovery drafts requires explicit discard.
- A disconnected phone may retain previously downloaded records until it reconnects. Copies that someone has already exported cannot be recalled. Shared activities do not schedule device reminders. The personal reminder database and alarms stay separate.

## Preview and share

Tap the export icon in **Expenses**, **Calendar**, or an open shared collection. Review the date range, count, sample rows and expense total. Scroll the sample sideways to see all columns. Tap **Share CSV** and choose a recipient or file app. Canceling leaves records and sync status unchanged.

| Source | Included data |
| --- | --- |
| Expenses | All matching purchases across every page. One row per matching item. Sum the line total column for the PHP total. A category filter excludes other items on the purchase. |
| Calendar | The displayed day, Monday-first week, month or year with active filters. An overnight activity appears once when it overlaps the period. Times are in Asia/Manila and the originating zone has its own column. |
| Shared | The selected book or calendar only. The export covers the whole collection, including pending local edits. Resolve conflicts before exporting. |

CSV files include notes and sync status. The app escapes quotes, separators and line breaks, uses UTF-8 with a byte order mark, and prefixes formula-like text with an apostrophe. Recipient spreadsheet behavior can vary. Review sensitive details before sharing.

Android receives a temporary read grant for the selected report. The app keeps up to three reports in memory for at most ten minutes. An app restart or account change can invalidate the link earlier. Open or save the file promptly in the receiving app.

## Redmi 10C and two-account checks

1. Update in place and verify a personal expense, pending edit and reminder. Sync a shared book and calendar to two accounts.
2. Enable airplane mode on the editor phone. Save an expense and activity, restart My Tracker, and check the pending entries and totals. Change the same existing record on the other account. Reconnect, refresh and verify both conflict choices with separate test records.
3. With the editor offline, save changes to a book. Remove the editor from that book on the owner phone. Reconnect and refresh. Verify the book disappears, the owner sees no rejected upload, the private changes remain recoverable, and the unrelated calendar stays available.
4. Export filtered expenses spanning two pages. Include a category on just one item of a mixed purchase. Check the spreadsheet sum against the preview. Try commas, quotes, multiline notes and an item named `=1+1`. Confirm it opens as text.
5. Export a week with a filtered overnight event. Check dates and event count. Cancel the preview and the Android chooser separately. Confirm nothing was sent and no records changed. Then test an actual file save with disposable data.

## Developer notes

Room v8 adds separate collection metadata, latest record snapshots, pending operations and recovered edits. A collection cursor and its page commit together. A sent operation keeps its ID across retries, including an interrupted response. The server rechecks membership and revision under its collection lock. Account switching closes old repository handles. Personal Home, Expenses and Calendar queries do not read the shared tables.

See the [Android sharing guide](https://developer.android.com/training/sharing/send) for Sharesheet and URI grants and [OWASP CSV injection guidance](https://owasp.org/www-community/attacks/CSV_Injection) for spreadsheet risks.
