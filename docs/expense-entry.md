# Local expense entry — F07

December 8, 2026. Uses the existing green/white Material 3 components, Kotlin patterns, Coroutines/Flow and Supabase skills. Sleek is not used: this feature extends native Compose screens rather than converting a React Native/HTML design.

## Flow

Open Expenses → Add expense. Select an expense book and calendar date, enter item names, unit prices in PHP and whole quantities, add/remove draft rows, optionally choose payment method and enter a note, then save. Item and grand totals use F06's exact centavo calculations. Validation errors keep the draft. Saved entries appear newest date first, with item count, total and pending status. Tap one for itemized details. Cancel/Back from an unsaved form offers discard confirmation.

Drafts live in the authentication ViewModel's expense controller, surviving rotation and tab changes. They are cleared when account storage closes; they are not durable across process death. The form says this explicitly. Saved purchases persist in Room. A synchronous saving flag prevents double taps; a stable operation ID is reused when a failed save is retried. Editing a draft creates a fresh operation ID. Successful saves clear the draft and show the saved purchase without requiring a network request or a second database read.

The controller is rebound when account storage becomes ready and cleared on account change/storage closure. Async results are guarded by a binding generation, and previous jobs are canceled. The repository's account-bound handles provide a second boundary. Password recovery screens do not initialize expense data.

Account-handle acquisition is deferred into the guarded load. If storage closes between a ready-state emission and handle creation, the feature shows a retryable error rather than terminating the authentication-state observer.

## Personal book setup

The existing authenticated Supabase client now also installs the matching pinned Postgrest module (3.2.6). When no local expense book exists, it calls `initialize_personal_collections()` without arguments using the signed-in session. The response must contain distinct personal expense-book/calendar IDs belonging to that account, with no tombstones. Valid rows are cached without creating outbox operations; existing local collection edits are preserved.

First-time setup requires internet. Once the book is cached, saving/listing expenses uses local storage and does not call the network. A setup failure shows a retry message rather than inventing offline personal identities or silently presenting an empty account. Existing auth limitations still apply: an expired session restored offline may require reconnecting before the shell opens. No access tokens are copied into feature state, logs or Room.

Only personal-book setup reaches the cloud in F07. Expenses are not uploaded. Pending labels mean saved on this phone, not synchronized. Signing out with pending changes requires explicit discard; doing so deletes those local purchases. Users should keep the app installed and stay signed in to retain them until synchronization is implemented.

## Scope boundaries

- F07 provides local create/read with uncategorized item entry. Category assignment, richer filters and category editing are separate follow-up work.
- Expense edit, duplicate and delete shipped in F08; period filters shipped in F09. See [the combined update](expense-edit-filter.md). Charts remain a later card.
- List totals are per purchase; there is no misleading all-time/monthly aggregate.
- Dates are `LocalDate`. The Material date picker's UTC midnight representation is converted in UTC, avoiding date shifts from device timezone offsets; new drafts default to the date in Asia/Manila.
- No new Supabase schema or permission changes are introduced.

## Verification and phone sequence

All **43 automated tests passed** on December 8, 2026, with no skips. Lint has zero errors and 18 warnings. Coverage includes duplicate taps, retry identity, invalid input, account switching, handle-acquisition races, setup failures, remote ownership validation, and actual Room persistence/reopen without a network source. The host Compose interaction test successfully entered a purchase, checked its total, saved it and opened details/list. Final build evidence is recorded in `docs/progress.md`.

On Redmi 10C / Android 13:

1. Install build 7 over the current app without uninstalling. Open while online so the personal book can initialize.
2. Open Expenses. Add Rice at PHP 12.35 × 2 and Fare at PHP 15.00 × 1; choose a date. Confirm total PHP 39.70.
3. Turn internet off, save, and confirm exactly one entry plus its two item details and pending label. Try tapping Save quickly twice.
4. Fully close/reopen with a recently valid session and verify the purchase remains. Reconnect if authentication needs a refresh.
5. Try blank names, fractional quantities and prices with three decimal places. They must not save and the draft must remain editable.
6. Rotate mid-draft, switch tabs and return, open the date picker, use large text/keyboard, and confirm Save/Cancel are reachable.
7. Check logout's pending-change warning. Choose Stay signed in to retain data. Testing Discard and sign out intentionally deletes the local test purchase.

Physical-phone verification and real authenticated HTTP book initialization remain user checks; host fixtures are not a claim that those passed.
