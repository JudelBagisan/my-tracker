# Reminder recovery and invitations · Build 16

Install build 16 over the existing app. Open My Tracker once. Existing local reminders stay on this phone. See [Calendar and reminder settings](calendar-reminders.md) to create one.

## What happens to an alert

| Change | Expected behavior |
| --- | --- |
| Phone restarts, app updates, clock or time zone changes | A local WorkManager job checks future reminders. Timed activities keep their instant. All-day reminders follow the selected Manila clock time. |
| You change notification or exact alarm access | Return to My Tracker for a fresh check. With notifications blocked, alerts cannot appear. Without exact access, Android can deliver an approximate alarm later. |
| Another device moves an activity | After sync, this phone recalculates the alert using its own offset. A new installation starts with alerts off. |
| An activity is canceled, completed or deleted | Its alarm and preference are cleared. Turning it back into a scheduled activity requires a new opt-in. |
| Two devices make competing edits | Alerts pause until you resolve the conflict. Keeping a copy of a remotely deleted event creates a new activity. Enable its reminder separately. |
| The trigger has already passed | Recovery skips missed alerts. Android may still deliver an approximate alarm already in progress. Delivery checks the current activity, time, account and previous delivery. |
| You sign out or change accounts | The old account's alarms and preferences are cleared. Sync pending edits before signing out. |

Recovery runs offline. Changes from other devices take effect only after download. Background work may be delayed, especially under battery restrictions. After force-stop, reopen My Tracker before relying on future reminders. Android's [alarm guide](https://developer.android.com/develop/background-work/services/alarms) explains reboot and permission behavior. [Android 15 changes](https://developer.android.com/about/versions/15/behavior-changes-all#stopped-state) also cover pending intents when a package is stopped.

## Redmi 10C checks

These Android 13 checks are pending. Use disposable activities and record the expected time, actual time, notification access, exact alarm access and any battery restrictions.

1. Enable notifications and exact alarms. Set an alert at least 15 minutes ahead. Restart, unlock the phone and keep My Tracker closed. Expect one notification. Tap it to verify the activity.
2. Schedule another alert. Reopen the app several times and switch the device time zone and back. Verify the Manila trigger stays the same and the alert appears once.
3. Disable notifications and return to the app. Verify the blocked status. Restore access and reopen before the trigger. Repeat with exact access off and check for approximate timing.
4. Move a future reminder, then cancel the event. Check both original and revised times for stale notifications. Repeat through sync from another installation if available. Confirm a conflict pauses alerts.
5. Force-stop the app and relaunch while the trigger is still in the future. Verify delivery resumes. Check that signing out after syncing removes future alerts.

## Invitation API for developers

F23 is deployed to the development database. F24 will grant collection access by role. F25 will add the sharing screens. Current expense and calendar access remains owner-only. No messages are sent.

Call the public RPCs with a signed-in user's session. Only acceptance is available to a non-owner. The server derives the acting account from the session.

| Function | Result |
| --- | --- |
| `create_invitation(p_collection, p_role, p_days = 7)` | ID, collection ID, role, expiration and the only copy of the code returned to the issuer. Roles are editor or viewer. Validity is 1–30 days. |
| `list_invitations(p_collection)` | Active codes' IDs, roles and timestamps. No tokens or hashes. |
| `revoke_invitation(p_collection, p_invitation)` | Disables an unused, active code for this collection. |
| `accept_invitation(p_token)` | Collection ID and role. The first eligible signed-in account to redeem the code becomes a member. |
| `list_members(p_collection)` | User IDs, display names, roles and join times. |
| `set_member_role(p_collection, p_user, p_role)` | Changes an existing collaborator between viewer and editor. |
| `remove_member(p_collection, p_user)` | Removes a collaborator. Previously used codes stay consumed. |

Treat the 64-character code as a bearer secret. Anyone eligible who obtains it can redeem it. Keep it out of logs, analytics and public URLs. The database stores its SHA-256 digest. Owner operations and acceptance lock the collection before touching invitations. Acceptance rechecks expiry and consumption, then inserts membership, consumes the code and records the actor in one transaction. Ownership cannot be transferred through these methods. Audit rows retain IDs, actions, roles and timestamps while the collection exists.

Run [rollback checks](../supabase/tests/membership_invitations.sql) against the development schema. The [two-client suite](../supabase/tests/expense_concurrency.cjs) requires a fresh disposable PostgreSQL cluster. Use `node scripts/check-database-api.mjs` to verify anonymous denial.
