# Expense editing and filtered views — F08/F09

Implemented December 11, 2026 using the local Kotlin Patterns and Coroutines/Flow skills. The user requested two features together, overriding the usual single-card session scope. Phone acceptance remains pending.

## Editing and deletion

- Open an expense to edit it, duplicate it or request deletion. Edits retain the purchase and item identities; duplicates receive new purchase/item identities and remain unsaved drafts until Save is tapped. Duplicates initially retain the original date, payment, note and categories.
- Edit quantities, prices, names, date, note, payment and categories. Totals always use exact integer centavos. Existing purchases cannot move between books; a duplicate can select another book, clearing its previous categories.
- Category choices include Food, Transport, Bills, Shopping, Health, Other, Uncategorized and existing categories. Presets have deterministic book-scoped identifiers. Creating arbitrary category names is not included.
- Delete requires confirmation. The latest deletion can be undone until another successful deletion, account closure or app process death. Undo is an in-memory opportunity, not a recycle bin. Rotation retains it through the ViewModel.
- Room schema 3 adds nullable `deletedAt` via additive migrations from v1/v2. Deleted rows and their items remain in the database but disappear from lists. Every edit/delete/undo is atomic with a durable outbox operation. Retrying an unchanged request reuses its operation identity.
- Unsynced create → edit → delete retains all operations in sequence. Undo queues another upsert with the original purchase identity. No pending history is compacted or acknowledged yet. Cached server revision is preserved through local mutations. F10/F11 must chain acknowledged server revisions across queued operations for the same purchase; replaying their captured base revision unchanged would create conflicts.

## Views and filters

- All, day, Monday–Sunday week, calendar month, calendar year and inclusive custom dates. Dates use ISO `YYYY-MM-DD`; the initial anchor uses Asia/Manila. Invalid dates or reversed ranges show an error, not a zero-result total.
- Combine purchase-level item/note search with book, category, payment, contributor and inclusive PHP amount bounds. Search is case-insensitive. Current personal records have only the signed-in account as contributor; this does not enable sharing.
- Selecting a category sums only matching items. Amount filtering and amount sorting use that subtotal. Cards retain the whole-purchase total with a separate matching-items total. Text search matches a purchase; it does not reduce category subtotals further.
- Sort by newest/oldest date or highest/lowest applicable total. UUID provides a stable tiebreaker. Results show 20 purchases per page; the aggregate/count covers all matching records, not just the displayed page. Aggregates use arbitrary-precision integer arithmetic.
- Pagination currently slices the loaded local snapshot. It is not database-level pagination: loading/filtering very large histories will need a Room query/paging implementation. Filter settings survive rotation through the ViewModel but reset when the account closes or process restarts.
- Cloud sync, shared editing, charts and calendar scheduling remain later features. Offline entry still requires an authenticated local session and an already initialized personal book.

## Phone checks — build 8

Install over the existing app without uninstalling or clearing storage. Preserve any real purchases; use clearly named test purchases for deletion checks.

1. Confirm prior expenses and start-screen preference survive the upgrade. Initialize the personal book online if needed, then test offline while the session is valid.
2. Add Rice at PHP 12.35 × 2 (Food) and Fare at PHP 15.00 × 1 (Transport): total **39.70**. Edit Rice quantity to 3: total **52.05**. Close/reopen and confirm it persists.
3. Duplicate this purchase, change its date, save once and confirm both records exist. Editing the duplicate must leave the original unchanged.
4. Delete the duplicate: first choose Keep expense, then confirm deletion. Undo restores it. Delete again and close/reopen: it stays absent; the session-only Undo button is gone. Pending-operation count may remain higher than visible purchases because history is retained for future sync.
5. Filter the original by Food: matching items total **37.05**, purchase total **52.05**. Set both amount limits to 37.05; it remains visible. Switch to Transport: matching total is **15.00** after clearing the amount bounds.
6. Check day/week/month/year/custom views. A week containing January 1, 2026 spans December 29, 2025–January 4, 2026. February 2024 includes the 29th. Custom start and end dates are both included.
7. Combine search, payment and category; verify a missing name gives a clear empty result. A reversed amount/date range must show an error. Clear filters restores the list. Use more than 20 test purchases to check paging and all-results totals.
8. Check keyboard scrolling, rotation and large font sizes on the Redmi 10C. Confirm account switching removes old drafts/filters/Undo and never displays the previous account's records. Avoid discarding pending real data at logout.

Automated validation results and APK identity are recorded in `progress.md`; these checks do not substitute for phone acceptance.
