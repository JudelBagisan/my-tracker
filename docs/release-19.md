# Build 19 release review

**Phone verification pending.** This candidate uses the development Supabase project and development certificate. It has no store listing or production configuration. No real accounts were deleted or transferred in verification.

## Verified build

- `com.mytracker.app.dev`, version `0.1.19-rc`, code 19, minimum API 26, target 36. Android debugging is off. The signing certificate matches build 18.
- APK SHA-256 is `90bdde70410c8b1af98724571f3caf10fa761be23474713b9d4a7a2ef153f1a6`.
- All 130 Android tests passed. Both debug and candidate lint reported zero errors and 36 warnings. The local credential check found no matches in the APK scan or the reviewed project files and build logs. The check covers known credential patterns and the local signing password.
- The secure password dialog timed out under Robolectric. The password, typed confirmation, cancel action and dark layout passed in an isolated 320 dp form test. The pending-work dialog passed through Settings at 200% text size. Check the complete protected dialog on Android, including keyboard scrolling and cancellation, before using it on real data.

## Install on the Redmi 10C

1. Use **Settings → Sync now** on build 18. Check the pending count and save anything important. Keep the app installed. Never clear app storage to work around an update failure.
2. Compare the file's SHA-256 with `dist/my-tracker-rc-19.apk.sha256`. Transfer `dist/my-tracker-rc-19.apk` to the phone, open it and choose **Update**. If Android rejects it, record the message and installed version.
3. Check **Settings** for `0.1.19-rc`. Confirm the signed-in account, purchases, calendar, pending edits, start screen and reminder choices survived. Restart the phone and check again.
4. For a clean install use a separate Android profile or spare phone with disposable accounts. Never uninstall the primary copy for this test. Test registration, email confirmation and recovery links before entering data.
5. Record the phone model, Android version, build and results in [device checks](device-checks.md). The earlier install and authentication reports only apply to those earlier builds.

For an authorized USB debugging connection, `.tools/android-sdk/platform-tools/adb.exe install -r dist/my-tracker-rc-19.apk` performs the update. The command-line [build instructions](local-build.md) include the signing checks. See Android's [signing guide](https://developer.android.com/studio/publish/app-signing) and [build variants](https://developer.android.com/build/build-variants).

## Acceptance evidence

| # | Area | Evidence and outstanding work |
|---|---|---|
| 1 | Sign-in and recovery | Auth validation, session and logout tests. Repeat the complete email flow on build 19. |
| 2 | Totals and periods | Expense arithmetic, filters and spending report tests. |
| 3 | Atomic purchases | Room transaction and replay tests plus PostgreSQL concurrent duplicates. |
| 4 | Offline restart | Database reopen and queue tests. Repeat with force-stop, airplane mode and reconnect on the phone. |
| 5 | Conflict safety | Personal and shared competing edits, revision checks and recovery tests. |
| 6 | Tombstones | Replay, cancellation, removal and download tests. Repeat full resync between devices. |
| 7 | Collection isolation | Hosted synthetic memberships and shared-record isolation. Repeat the [two-account flow](offline-export.md). |
| 8 | Authorization | Owner, editor, viewer, unrelated and revoked access, concurrent acceptance, transfer, deletion and anonymous denial checks. |
| 9 | Calendar | Agenda, overnight boundaries, month and year markers, time zones and upcoming events. |
| 10 | Reminders | Automated storage, delivery and cancellation coverage. [Phone permissions, reboot, battery restrictions and deep links](calendar-reminders.md) remain open. |
| 11 | Shared events | Collaboration tests cover shared activities. These remain separate from personal alarms. Shared alarm opt-in is unavailable. Verify no unexpected alerts. |
| 12 | Account switching | Account databases, preferences, pending-work guard, reminder ownership and temporary export grants tested. Verify device notifications after switching. |
| 13 | Reports and exports | Filtered purchases, calendar boundaries, CSV escaping and provider access tested. Check the receiving app with sample data. |
| 14 | Accessibility | Compose large-text and offline screens, errors and chart values reviewed. Verify TalkBack, dark mode, rotation and contrast on hardware. |
| 15 | Local schema | Room upgrade tests from versions 1–7. Build 18 and 19 use schema 8. Check actual in-place update. |
| 16 | Secrets | Local checks cover signing identity, debug flag and common credential patterns. No new CI run. Protect existing CI credentials separately. |
| 17 | Installation | Build steps and limitations recorded. Clean install and update on hardware still pending. |

## Account checks on test identities

- Follow the [privacy guide](privacy.md). Change name and time zone, reopen offline, change theme and screen protection, then check screenshots, recent apps and notification status. Sign in as a second account and confirm the first account's settings and data are absent.
- Enter unsynced purchases, activities and shared edits. Cancel sign-out. Verify all entries remain and deletion is blocked. Resolve pending work before proceeding.
- Use disposable identities and sample collections only. Confirm that even one viewer blocks deletion, a canceled transfer changes nothing, a confirmed transfer invalidates unused invitations and the former owner loses management actions. Test successful deletion only on a disposable account intended for removal. Confirm transferred history survives without the former profile.
- Supabase reports disabled leaked-password protection. Review [password security](https://supabase.com/docs/guides/auth/password-security#password-strength-and-leaked-password-protection) before production. The development project and plan were left unchanged apart from the F28 migration.
