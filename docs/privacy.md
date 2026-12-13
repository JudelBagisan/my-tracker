# My Tracker privacy and account controls

This guide covers the development app connected to the My Tracker Supabase project. Use test data for release checks.

## What is stored

- Supabase Auth handles email and password sign-in. The app stores the session on the phone using its encrypted auth store. Passwords entered in the delete dialog are kept in memory for the request and never passed to the database function.
- The cloud database holds your display name, time zone, collections, memberships, purchases, activities and sync history. Other members can see your display name through membership tools. Use a nickname or leave it blank. Your email and profile time zone are excluded from the membership response.
- Room keeps separate local records, pending changes, conflict copies and recovery drafts for each account. Android app storage is private to the app. The database is not separately encrypted. Android backup is disabled. Theme, start screen, screen protection and reminder choices are device settings. The app caches the last profile it loaded.
- Sync needs internet access. Revocation takes effect on the server immediately. Offline devices may display a cached copy until they reconnect. Other phones can still have unsynced work. Sync them before deleting anything.
- Android notification permission controls reminder delivery. Exact alarm access controls precision. Boot recovery restores eligible local reminders. Notifications may show details on a lock screen according to Android settings.
- CSV export opens the Android share sheet with a temporary read grant. Files saved or sent outside the app remain with the recipient. Signing out or deleting the account cannot recall copies.

## Settings

**Profile** saves your name and time zone online. The zone sets calendar days, timed activity exports and the default date for new purchases and events. Existing expense dates and all-day dates stay fixed. Event details retain their original zone. All-day reminders still use Manila time.

**Theme** follows Android or uses light or dark mode. **Block screenshots and previews** requests Android screen protection while that account is open. This can affect screen sharing. It does not hide notification contents, lock the app or protect files already exported.

**Sign out** clears local records, local alarms, pending uploads and temporary report access on this phone. If changes or recovery drafts remain, stay signed in to resolve them or choose explicit discard. Synced data returns after signing in online. A connection failure may prevent server session revocation.

## Permanent deletion

1. Sync all devices. Resolve conflicts and review private recovery drafts. This phone blocks deletion while any local queue or recovery draft is outstanding.
2. For every book or calendar you own with another member, open **Shared → collection → Members**. Choose a trusted editor and tap **Transfer ownership**. If only viewers remain, promote the intended recipient to editor first. Confirm the recipient carefully. You become an editor and unused invitations are revoked. The new owner controls future transfers.
3. In **Settings → Delete account**, check the email and consequences. Enter your current password and type `DELETE`. Tap **Delete permanently** only if you intend to erase this account. Cancel leaves it unchanged.
4. The server checks the caller, recent password session and membership under locks. Any remaining co-member blocks deletion. Otherwise the sign-in identity, profile, memberships, personal data and collections you own alone are deleted together. After confirmation the app clears this phone's account data, preferences, alerts and session.
5. Contributions to surviving collections stay with those collections. Record history and membership audit entries may keep opaque user identifiers. The deleted profile is no longer available. If the connection breaks during deletion, check sign-in before retrying. The app cannot remotely wipe disconnected phones or copies already shared.

A deleted user's access token can remain valid until expiry. The database removes the corresponding profile and memberships. The app uses a fresh password session for deletion. See [Supabase user management](https://supabase.com/docs/guides/auth/managing-user-data#deleting-users). This document describes active app data. It makes no guarantee about the provider's backup retention.
