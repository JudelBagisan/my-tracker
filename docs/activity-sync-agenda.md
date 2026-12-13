# Calendar sync and agenda · Build 14

Install the signed update over build 13 without uninstalling. Open the app online using the same account. Existing activities and queued edits upload automatically. **Do not discard pending changes when signing out.** A later online sign-in can restore only activities and purchases already synced.

## Day and week views

- Open Calendar. Switch between Day and Week, use the arrows, tap a date to jump or choose Today. Weeks start on Monday. Tap a day heading in Week to open that date in Day. Add activity starts on the selected date.
- All-day plans keep their calendar dates. The agenda shows timed activities in Manila time. Activity details and editing retain the original time zone. Occupied hours group the daily timeline. An event ending exactly at midnight appears only on the preceding day. Events continuing past midnight appear on each affected day.
- Overlapping activities stack with a text label. An event without an end marks a single point in time. Back-to-back activities do not overlap. The filter icon opens title, location and notes search plus status and time filters. Applying keeps those filters across views. Tap the active summary to clear them. Canceled activities stay visible with their status unless filtered out.

## Sync and review

- The existing connected WorkManager job runs on account opening, foreground return, edits and manual refresh. Tap the refresh icon on Calendar to request another pass. Changes from a second device arrive on the next successful pull. This version has no live subscription.
- Room v6 adds a per-calendar cursor and a record of competing versions. Local operations from v5 stay in order. Each acknowledged edit advances the base revision of the next edit to that activity. The worker checks account and receipt identity and retries transient failures with backoff. Network calls run outside Room transactions.
- Only the authenticated personal calendar owner can call the sync operations. The server locks the calendar before allocating a cursor. It commits an immutable snapshot with each successful write, including cancellations and deletions. A retry with the same operation ID and payload returns the original receipt. Direct client table writes stay disabled. Reminder preferences are excluded.
- A download and its cursor commit together. A pending edit competing with a newer revision stays local until review. Review appears even when the activity is outside the visible dates or hidden by a filter. Other activities can continue syncing. Compare the two versions and confirm which to keep. Keeping a phone edit after cloud deletion creates a separate activity. The deleted ID stays deleted. A stale editor offers to save as new.
- Activity sync is for installations signed in to the same account. Shared calendars, push updates and notification scheduling are outside this batch.

## Redmi 10C checks

1. Update over build 13 with an existing all-day plan and timed appointment. Open online, tap refresh and wait for pending changes to clear. Verify that existing expenses still sync.
2. On a second installation using the same account, refresh and compare both activities. Edit the status to Canceled on one phone and refresh on the other. Delete a disposable event and confirm it stays hidden after both apps restart.
3. Edit the same event offline on both devices. Reconnect the first, sync it, then reconnect the second. Compare both versions and cancel the choice once before confirming. Check both phones after refreshing. Repeat with a delete against an offline edit and test saving as a new copy.
4. Create a shift from 11:30 PM on December 31 to 12:30 AM on January 1 and an overlapping call. Verify both day views and the week across New Year. Change the shift end to midnight and check that January 1 no longer includes it.
5. Filter by status, all-day or timed, and a location. Switch views, open a date and clear the active summary. Check large text, TalkBack and rotation.

Host-side tests do not confirm physical phone behavior. No phone was attached during development.
