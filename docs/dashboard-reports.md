# Home dashboard and spending reports

Build 12 covers F14 and F15. The new Home screen uses your signed-in account's local expense data. The Insights screen and its charts are planned for F16. Calendar stays in navigation, with upcoming activities reserved for the scheduling features.

## Using Home

- Tap the **month** or **Today** total to open that period in Expenses. **View all** opens the full purchase list. These shortcuts keep the selected expense book and clear other list filters so the figures agree. Returning through the bottom navigation alone preserves existing filters.
- **Add expense** starts a purchase for the selected book. When a draft exists, **Resume draft** keeps its items, note and date. Opening another purchase prompts you to finish or discard the draft in Expenses.
- **Recent expenses** shows up to four purchases by purchase date, then ID for ties. Tap one for the full record. A multi-item row shows the first item and the number of remaining items. Its amount is the purchase total.
- The status control shows queued changes, sync progress, offline state or conflicts. Tap to request sync or open Expenses for review. Pending counts refer to queued operations. A single purchase may have several changes. The totals include its latest local version once. Deletions stay excluded, even while waiting for upload.
- Sign in online for first-time setup. A new installation may show partial totals while catching up. Use the sync controls and [download recovery instructions](expense-sync.md) if history is incomplete.

## Calculation rules

The Android app already has complete purchase snapshots in its account-specific Room database after catch-up. The report uses those rows before screen pagination. No new server query, permission, migration or stored aggregate is required on Supabase.

| Subject | Rule |
|---|---|
| Scope | Use one personal expense book from verified account storage. Require matching ownership and book kind. With no explicit selection, require exactly one eligible book. Exclude foreign contributors. Sharing will need explicit membership and personal-book identification when implemented. |
| Dates | Use recorded purchase dates. Today and the current calendar month follow Asia/Manila. Weeks begin on Monday. An inclusive date picker end becomes the following exclusive date for matching. A calendar month includes any future-dated purchases recorded within that month. |
| Money | Multiply whole quantity by PHP unit centavos with checked arithmetic. Sum purchases as arbitrary-precision integer centavos. Format only for display. |
| Filtering | Apply the same book, contributor, payment, search, category and amount rules as Expenses. Text search selects purchases by note or item name. With a category selected, amount limits and rankings use only the matching lines. |
| Categories | Group by category ID, including a separate uncategorized group. Split mixed purchases by line total. |
| Top items | Normalize free text using Unicode NFC, trim surrounding whitespace, collapse internal whitespace and lowercase with Locale.ROOT. Aggregate quantity and cost. Rank by cost, then normalized name. Similar names may describe different products. |
| Largest purchase | Highest matching total, then latest date, then ascending purchase ID. Empty results have no winner. |
| Comparisons | Compare with the previous calendar month or year, previous day or week, or immediately preceding custom range of equal length. Keep all non-date filters. All-time has no comparison. |
| Percentage | Divide the centavo difference by prior spending and multiply by 100. Round to two decimals, half up. For zero or absent prior spending keep the absolute change and omit the percentage. |
| Trends | Daily totals are ordered by date. Days without matches are absent and can be shown as zero inside a chosen period. |

The dashboard observes [lifecycle-aware Compose state](https://developer.android.com/develop/ui/compose/state) and calculates on a background dispatcher. It checks the reporting date at midnight and on foreground return. The offline indicator uses [Android network status](https://developer.android.com/develop/connectivity/network-ops/reading-network-state). A validated network alone cannot establish whether a purchase reached the server.

## Redmi 10C checks

1. Install build 12 over the existing app without clearing storage. Open Home. Check this month's total and today's total against the lists opened by each amount.
2. Record a test purchase of two items at ₱80 each plus one at ₱30. Verify that each applicable total increases by ₱190.00. Tap the new row and check its item list.
3. Open an unfinished purchase, return Home and choose **Resume draft**. Verify its values survive. Check **View all** after filtering Expenses by category or date.
4. Go offline after initial setup. Edit or delete a purchase and try Undo. Check pending indicators, reconnect, then verify the purchase is counted once after sync.
5. Check the Home screen in dark mode, landscape, large text and TalkBack. Verify the total links, recent purchases and add button remain reachable. Review conflicts in Expenses if prompted.
