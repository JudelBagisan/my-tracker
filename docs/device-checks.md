# Device checks

## Build 19 · Android 13 review pending

No device was attached during the candidate build. Follow the [release checklist](release-19.md) before marking any of these complete.

| Check | Result |
|---|---|
| Update build 18 without uninstalling and verify data after restart | Pending |
| Clean install in a separate profile and email authentication | Pending |
| Time zone, theme, screenshot protection and notification settings | Pending |
| Secure password dialog, keyboard, cancel and unsynced-work protection | Pending |
| Transfer and account deletion with disposable identities | Pending |
| Offline recovery, collaboration, export and account isolation | Pending |
| Alarm delivery, reboot, TalkBack, rotation and 200% text | Pending |

## Earlier builds

Device: Redmi 10C · Android 13 (confirmed by user).

Local builds 1 (`0.1.1-dev`) and 2 (`0.1.2-dev`) passed compilation, lint, and signature verification on December 6, 2026. The user replied “Yes it work” to the install/update test and asked to continue. This records a user-reported basic install/update/shell pass, not agent-observed testing of every item below.

| Check | Build/run | Result |
|---|---|---|
| First install and launch | Builds 1/2 | User reports working |
| Relaunch | Pending | Not tested |
| Rotation and larger text | Pending | Not tested |
| Second build updates without uninstall | Builds 1/2 | User reports working in response to the update check |
| Displayed version changes after update | Pending | Not tested |

## F02 theme and navigation

The source compiles and passes lint. The user reports that the shell works; detailed individual results remain unreported.

| Check | Build/run | Result |
|---|---|---|
| All five destinations open and selection is visible | Pending | Not tested |
| Home shortcuts open Expenses and Calendar | Pending | Not tested |
| Settings opens from each tab; Back returns to that tab | Pending | Not tested |
| System Back returns a non-Home tab to Home, then exits normally | Pending | Not tested |
| Rotation restores selected tab/settings and each screen's scroll position | Pending | Not tested |
| Font scale 1.3x or greater uses the section picker with all destinations reachable | Pending | Not tested |
| Largest phone text size and landscape remain scrollable | Pending | Not tested |
| TalkBack announces tab names, selected state, settings, and back controls | Pending | Not tested |
| Light app surfaces and system-bar icons remain readable with system dark mode on | Pending | Not tested |
| Placeholder screens make no false claims of saved data or working entry forms | Pending | Not tested |

## F03 authentication

Accepted by the user on December 6, 2026: “im done checking it works perfectly”. This closes F03's requested phone sequence as user-reported acceptance. No screenshots, logs, or agent-observed runtime test were supplied. The table below preserves the requested checklist; individual case-by-case observations were not supplied separately.

| Check | Build/run | Result |
|---|---|---|
| Build 3 updates build 2 without uninstalling | 3 | Covered by overall user acceptance; no separate result |
| Registration sends confirmation email; same-phone link opens the shell | 3 | Covered by overall user acceptance; no separate result |
| Invalid password stays outside the shell with an actionable error | 3 | Covered by overall user acceptance; no separate result |
| Force-close/reopen restores the session via Android Keystore | 3 | Covered by overall user acceptance; no separate result |
| Password reset email opens the new-password screen on cold/warm launch | 3 | Covered by overall user acceptance; no separate result |
| Recovery screen survives process restart until password is changed | 3 | Covered by overall user acceptance; no separate result |
| New password works after logout; old password fails | 3 | Covered by overall user acceptance; no separate result |
| Used/expired links show an error and do not replace a valid session | 3 | Covered by overall user acceptance; no separate result |
| Network failure is clear; offline logout clears local access | 3 | Covered by overall user acceptance; no separate result |
| Account screens remain usable with rotation, large text, keyboard and TalkBack | 3 | Overall acceptance; detailed accessibility audit still unreported |

## F05 local persistence

Build 4 adds account-specific start-screen preferences and local storage infrastructure. The phone checks below are pending; use [local-storage.md](local-storage.md) for the sequence. Expense entry and synchronization are not available in this build.

| Check | Build/run | Result |
|---|---|---|
| Update over build 3; existing login remains usable | 4 | Pending phone test |
| Choose Calendar in Settings, fully close/reopen, and start on Calendar | 4 | Pending phone test |
| Start-screen preference survives reopening offline with a recently valid session | 4 | Pending phone test |
| Two accounts keep different start screens and do not show each other's preference/email | 4 | Pending phone test |
| Logout and Settings/Back still work | 4 | Pending phone test |
| Start-screen choices remain accessible with large text and rotation | 4 | Pending phone test |

Pending-record durability, discard confirmation, stale repository handles and transaction rollback are covered by automated fixtures; there is no user-facing record-entry screen yet to exercise those paths on the phone.

## F06 Room upgrade — build 6

All 34 Android tests and 38 cloud SQL assertions passed. Physical-phone checks remain pending:

| Check | Build/run | Result |
|---|---|---|
| Install over existing build without uninstalling | 6 | Pending phone test |
| Reopen with existing account and start-screen preference | 6 | Pending phone test |
| Settings, account switching and logout remain usable | 6 | Pending phone test |

The v1→v2 data/outbox migration is verified by an automated file-backed SQLite fixture. Expense entry remains F07, so no user-entered expense test is claimed yet.

## F07 entry — build 7

Build 7 passed all 43 automated tests, lint with zero errors, assembly and signing. Phone acceptance remains pending; see [expense-entry.md](expense-entry.md) for exact inputs and expected totals.

| Check | Build/run | Result |
|---|---|---|
| Update without uninstalling and initialize the personal book online | 7 | Pending phone test |
| Rice 12.35 × 2 plus Fare 15.00 × 1 totals PHP 39.70 | 7 | Pending phone test |
| Offline save appears once, opens itemized details and shows pending status | 7 | Pending phone test |
| Saved purchase survives close/reopen | 7 | Pending phone test |
| Invalid fields retain the draft and show a clear error | 7 | Pending phone test |
| Rotation/tab switch retain draft; date picker, keyboard and large text remain usable | 7 | Pending phone test |
| Stay signed in preserves pending expenses when logout is requested | 7 | Pending phone test |

## F08/F09 editing and filtering — build 8

All 51 automated tests passed; lint had zero errors, with assembly and existing-key signature verification successful. The extended Compose test exercises create, edit, cancel/confirm deletion, Undo, empty search and clear filters. File-backed fixtures verify both older Room versions upgrade without losing purchases or pending history. Physical phone acceptance remains pending. Follow [the exact test script](expense-edit-filter.md).

| Check | Build/run | Result |
|---|---|---|
| Update without uninstalling; existing expenses/preferences survive | 8 | Pending phone test |
| Edit totals and duplicate identity; persist after reopen | 8 | Pending phone test |
| Cancel/confirm deletion, Undo, and deletion persistence after process restart | 8 | Pending phone test |
| Category subtotal versus purchase total; combined search/payment/amount filters | 8 | Pending phone test |
| Inclusive period boundaries, empty/error distinction, sort and pagination | 8 | Pending phone test |
| Keyboard scrolling, rotation, large text, account isolation | 8 | Pending phone test |

## UI redesign — build 9

All 54 automated tests passed, lint reported zero errors, and the existing signing identity was verified. Native host screen renders were reviewed in light/dark mode, at 375dp with 2× text, and in landscape. See [design and review notes](ui-redesign.md). These do not establish phone acceptance.

| Check | Build/run | Result |
|---|---|---|
| Update preserves saved expenses and account preferences | 9 | Pending phone test |
| Text hierarchy, icons and screen density feel clear | 9 | Pending user review |
| Filters: Close discards edits; Apply commits; Reset and Clear work | 9 | Pending phone test |
| Optional form details, actions menu, delete/discard dialogs and Undo | 9 | Pending phone test |
| Start-screen chooser and password visibility control | 9 | Pending phone test |
| Light/dark appearance, keyboard, TalkBack and large text | 9 | Pending phone test |

## F10 and F11 — build 10

Follow the [Redmi 10C upload checks](expense-sync.md). Installing this update schedules existing queued changes for upload. This build cannot download cloud copies.

| Check | Result |
|---|---|
| Install over build 9, preserve purchases and upload previously queued changes | Pending phone test |
| Offline edits, delete and undo upload in order after reconnection | Pending phone test |
| Retry after interruption creates no duplicate purchase | Pending phone test |
| Upload status, manual retry and sign-out warning | Pending phone test |
| Account switch cancels the previous account’s work | Pending phone test |

## F12 and F13 — build 11

Use [the two-device script](expense-sync.md#redmi-10c-review) with one personal account and test purchases. Skip the second installation checks if only the Redmi 10C is available. Keep those results pending.

| Check | Result |
|---|---|
| Install over build 10 and preserve the offline queue | Pending phone test |
| Refresh downloads complete purchases on a second installation | Pending phone test |
| Offline changes sync on reconnect and a warm return checks for changes | Pending phone test |
| Interrupted sync resumes and a full replay respects deletions | Pending phone test |
| Competing edits and deletions survive restart and cancel | Pending phone test |
| Manual edits and confirmed choices converge across phones | Pending phone test |
| A newer edit during review requires another decision | Pending phone test |
| TalkBack, keyboard, large text and dark theme in review | Pending phone test |

## F14 and F15 — build 12

Follow the [Home checklist](dashboard-reports.md#redmi-10c-checks). F15 is a calculation layer. The Insights interface comes in F16.

| Check | Result |
|---|---|
| Update over build 11 and verify saved purchases remain | Pending phone test |
| Today and month totals open matching lists for the selected book | Pending phone test |
| Quick add, draft resume, View all and recent purchase details | Pending phone test |
| Pending edits, deletion, Undo, conflict review and reconnect | Pending phone test |
| Date changes at Manila midnight and after returning to the app | Pending phone test |
| Dark mode, landscape, large text and TalkBack | Pending phone test |

## F16 and F17 — build 13

Pending on the Redmi 10C. Use the [Insights and Calendar checklist](insights-calendar.md#redmi-10c-checks) to check chart values, large text, TalkBack, offline events, time zones, deletion and updating over build 12. Stay signed in to keep local activities.

## F18 and F19 — build 14

Pending on the Redmi 10C. Follow the [Calendar sync and agenda checklist](activity-sync-agenda.md#redmi-10c-checks), including an upgrade over build 13 and a second installation signed into the same account.

## F20 and F21 — build 15

Pending on the Redmi 10C. Use the [month, year, Home and reminder checklist](calendar-reminders.md#redmi-10c-checks). Record notification and alarm permission states, actual delivery times and tap results. F22 covers recovery.

## F22 and F23 — build 16

Pending on the Redmi 10C. Use the [recovery checklist](reminder-recovery-membership.md#redmi-10c-checks) for restart, permission changes, repeat launches and synced edits. F23 has server tests only. Sharing controls arrive in F25.

## F24 and F25 — build 17

Server role checks passed. Run the [two-account checklist](shared-collections.md#two-account-phone-checks) on Android. No phone results are recorded yet.

## F26 and F27 — build 18

Pending on physical devices. Use the [two-account and CSV checklist](offline-export.md#redmi-10c-and-two-account-checks). Record sync timing, recovery results, spreadsheet behavior, actual file opening and cancellation.
