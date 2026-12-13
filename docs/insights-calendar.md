# Insights and personal activities

For the current calendar, see [build 14 sync and agendas](activity-sync-agenda.md). The instructions below describe build 13.

Build 13 implements F16 and F17. Install it over your existing development app. **Stay signed in to keep activities.** They are stored on this phone until activity synchronization is added in F18. Clearing app data, uninstalling or confirming “Discard and sign out” removes them.

## Insights

Open Insights to see spending in the current Manila month. Use the arrows to change the day, week, month or year. Tap the date or filter icon to choose a period, custom range, all time, item or note search, category, payment, contributor or amount bounds. Changes take effect on Apply. The report has its own filter state so browsing a report leaves the Expenses list alone.

The selected personal book, period and active filters describe the entire report. The [report rules](dashboard-reports.md) include pending purchases and use only matching lines when filtering by category. The five largest purchases use matching total, then newest date and finally ID to break ties. Top items combine normalized names. Comparison amounts use the preceding period. A zero baseline has no percentage.

Daily bars include zero-spending dates. Yearly reports use 12 calendar months. Long custom and all-time views group consecutive days into at most 31 bars, with a shorter last interval when needed. All time spans the first to last matching purchase. **Show values** lists each interval and exact peso amount. Categories include text and exact amounts. Only visual lengths use floating point.

## Calendar

Connect once to initialize your personal calendar. After that, use **Add activity** even offline. A timed event starts at the selected local time in the chosen zone, initially Asia/Manila. An optional end must be later and can fall on another day. Changing zones keeps the clock reading. Skipped or ambiguous local times during daylight-saving changes require a different time. An all-day activity stores one calendar date independent of any time zone. Tap a saved activity for details, editing, status or deletion.

Room v5 adds activities and a separate queue of immutable edits. Each save checks ownership and revision, then writes the event and its operation together. Deleting hides the event and retains a queued deletion. A repeated operation with the same payload is safe. Expense sync does not consume this queue. Settings warns before deleting unsynced changes. The Supabase table allows only owner reads of active events in personal calendars. F18 will need a revision-checked write endpoint and ordered replay, including a way to chain edits made before a create is acknowledged. Reminder preferences stay separate.

## Redmi 10C checks

1. Install as an update. Check existing purchases and the pending expense queue. Connect once, then turn on airplane mode.
2. Compare the same month in Expenses and Insights. Try a mixed-category purchase. Filter by one category and check totals, the largest purchase and the trend values against its matching lines. Move across December and January. Check an empty month and a previous month with zero spending.
3. With TalkBack and large text, open **Show values** and read several amounts. Check the date range, category list and ranked purchases in light and dark mode. Rotate the phone and switch tabs.
4. Add an all-day activity and a timed activity with a location and notes. Try an end before the start, then use an end on the next day. Change the time zone and save. Reopen the app offline and verify both dates, the zone and the end time.
5. Edit the title and status. Cancel a deletion, then delete a disposable activity and restart. Verify the deleted activity stays hidden. Open sign-out and choose **Stay signed in**. Reconnecting uploads pending purchases only.

Phone checks remain unconfirmed. Calendar sync, day and week views, calendar grids, sharing and reminders are later features.
