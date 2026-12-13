# Calendar and reminders · Build 16

Install the signed APK over build 15. Keep app data intact. Your activities continue to sync with your personal account. Reminders belong to the current installation and account. They start off on other devices.

## Calendar

- Year shows the number of matching activities in each month. Tap a month for a Monday-first grid. Dots mark matching activities, capped at three dots per day. Screen readers get the full count. Tap any date for its agenda. Arrows step through the selected view. Today returns to the current day.
- The active filters apply in all four views. Overnight activities mark every day they touch. A midnight end belongs to the day that just ended. The annual count includes each activity once per month it touches.
- Home lists up to three upcoming scheduled activities. All-day entries remain through the day. Timed entries leave the list once their start passes. This list follows Manila time independently of Calendar filters. Tapping a row opens the matching activity. An unfinished activity draft requires a choice before replacement.

## Local reminders

1. In Calendar, add or edit a scheduled activity and switch on **Remind me**. On Android 13, allow notifications if prompted. With notifications blocked, you can save without an alert or open notification settings and try again.
2. Select the start time, 5, 15 or 30 minutes before, one day before, or a custom number of minutes. All-day entries start from a clock time you select in Manila, initially 9 AM. A one-day offset means 24 hours. Choose a future alert time.
3. If exact alarms are unavailable, use approximate timing or open **Allow exact alarms**, grant access and return to the editor. Save to schedule the alert. Check its timing in the activity details.
4. Tap the notification to open the activity. The app checks the account and activity before opening details. A phone without internet can post a reminder from its local records.

The Android [notification permission guide](https://developer.android.com/develop/ui/compose/notifications/notification-permission) covers notification access. The [alarm scheduling guide](https://developer.android.com/develop/background-work/services/alarms) explains exact-alarm access and delays with inexact scheduling.

Local saves replace or cancel the event alarm. A delivery checks the saved time, activity status and previous delivery before posting. Changing a reminder alone does not enqueue an activity edit. Signing out removes local reminders. A later sign-in can restore synced activities, with reminders off. Build 16 automatically checks future alerts after system changes and calendar downloads. See [recovery behavior and checks](reminder-recovery-membership.md). Do not rely on these reminders for critical deadlines.

## Redmi 10C checks

- Update in place. Verify existing purchases, calendar activities and pending edits. Open Year, select February 2028 and tap the 29th. Check an overnight plan across New Year, an empty day, active filters, large text and TalkBack.
- Create an upcoming activity without a reminder. Confirm there is no notification prompt. Open it from Home. Edit it, enable a reminder, deny permission and verify the explanation. Use Android notification settings to allow alerts.
- Schedule a disposable activity a few minutes ahead. Test exact access enabled, then test approximate timing separately. Check both foreground and locked-screen delivery, including offline delivery. Tap each alert and verify the correct activity opens. Record the actual delivery time.
- Test a custom offset and an all-day clock time. Edit, disable, cancel or delete a test activity before delivery and check that the old alarm stays silent. Check another signed-in installation for unwanted reminders. Only test sign-out after syncing or with disposable data.

Phone delivery and device-specific battery restrictions require physical testing.
