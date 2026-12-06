# Personal collection database foundation — F04

Applied December 6, 2026 to the selected **My-Tracker** development project (`iuurlfqnqplygdalpgpa`). No existing user account or application data was changed. F03 was accepted by the user before this work.

This is a database-only milestone. APK build 3 remains installed and does not call the new setup function yet. F05 supplies local persistence and account isolation; authenticated cloud data integration follows in the synchronization cards. No expense, activity, invitation, or collaborator functionality is implied by these tables.

## Schema and access contract

| Object | Purpose | Authenticated client access |
|---|---|---|
| `public.profiles` | Auth-linked UUID, display name, valid timezone, server timestamps/revision | Read/insert own profile; update own display name/timezone |
| `public.collections` | UUID, owner, `expense_book` or `calendar`, name, personal marker, timestamps/revision/tombstone | Read/insert own active personal collections; rename own collections |
| `public.memberships` | Unique collection/user, role, creation timestamp | Read own owner memberships; insert own owner membership for an owned collection |
| `public.initialize_personal_collections()` | Atomic creation/repair of defaults | Execute as authenticated caller; no caller-supplied user ID |

All three public tables enable and force RLS. Anonymous roles have no table or function access. Policies use the authenticated JWT subject, never editable user metadata. Column-level grants prevent changes to IDs, ownership, type, revisions, timestamps, or deletion markers. No direct client DELETE is granted. Triggers additionally protect profile/collection identity and assign update timestamps/revisions.

The membership role constraint includes `owner`, `editor`, and `viewer` for the planned model, but the current policy accepts **owner only** for the current user and their own collection. Editors/viewers gain no access in F04. No member update/delete or invitation API exists. Collection policies do not query memberships, avoiding recursive policy evaluation.

Private trigger functions live in `app_private`, use invoker rights and a fixed empty search path, and have client EXECUTE privileges revoked. There are no security-definer functions or bypass-RLS helpers in this migration.

UUID v4 identifiers use Postgres' built-in generator for compatibility with future offline UUID creation; the small personal-collection tables do not justify a UUIDv7 extension. Foreign-key and ownership lookups are indexed. Timestamp columns are `timestamptz`; revisions are positive `bigint`. These per-record revisions are **not** a global synchronization cursor.

## Initialization API

Authenticated request:

```http
POST /rest/v1/rpc/initialize_personal_collections
apikey: <publishable key>
Authorization: Bearer <current user's access token>
Content-Type: application/json

{}
```

Returns the caller's active personal collection rows, ordered by `kind`. On first call it creates a default profile (`Asia/Manila` timezone), **Personal expenses**, **Personal calendar**, and their owner memberships. One personal collection per owner/type is enforced by a unique partial index. Conflict-safe inserts make retries preserve IDs, renamed collections, profile preferences, and revisions. The entire RPC is one transaction and runs with the caller's table privileges and RLS.

The function can complete setup after partial, authorized direct inserts. It does not overwrite existing edits, restore tombstones, or create shared collections. A missing JWT subject fails with SQLSTATE `42501`. The authenticated data repository must invoke it when that integration is built and persist returned IDs into the account's local store; do not assume default names are stable identifiers or generate replacement IDs on every launch.

## Migration workflow

- Checked-in migration: `supabase/migrations/20261206124859_personal_collection_foundation.sql`.
- Workspace-local CLI **3.5.0** downloaded from the official release; archive SHA-256 verified. It resides in ignored `.tools/supabase/`; no Docker/local database was installed.
- The filename was first created with `supabase migration new personal_collection_foundation`. The reviewed SQL was applied through the hosted Supabase migration tool in one transaction. The local filename was then aligned to the exact version returned by hosted migration history, **20261206124859**. Do not apply the same schema under another timestamp.
- This is an imperative, hosted migration workflow. The skill's local-stack diff/pull instructions do not apply to a local database here because none exists. Use the hosted migration tool for DDL and keep local SQL/history aligned.
- Future changes must be additive migrations; do not edit this applied migration to change an existing deployment or run a database reset against the development project.

## Verification performed

The full [security test](../supabase/tests/personal_collection_foundation.sql) ran as one database request and passed **51 assertions**. It uses temporary helpers and generated user fixtures, switches to the real `authenticated` and `anon` database roles with distinct JWT subjects, and rolls back the entire transaction.

Verified: owner-only reads/writes in both directions; no foreign-profile/collection insert; no membership joining or role escalation; no identity/ownership/type/revision tampering; repeat initialization without duplicates; edit preservation; timezone/name validation; missing-subject rejection; anonymous denial; and RLS/invoker configuration. These are database role tests, not sign-ins through two physical phones. Concurrent requests were not stress-tested; conflict-safe inserts and unique indexes enforce the duplicate invariant.

Four real HTTP checks using the project's publishable key without a user JWT returned **401 / SQLSTATE 42501** for profiles, collections, memberships, and the initialization RPC. The authenticated HTTP path awaits data-repository integration; no user credentials were requested or extracted for testing.

Repeat the anonymous API checks from the workspace with `node scripts/check-database-api.mjs`. It reads the ignored local properties or matching environment variables and never prints the key.

Post-test counts confirmed all fixtures rolled back: the original **2 Auth users** remain; profiles, collections, and memberships each contain **0 rows**. Existing accounts were not backfilled.

Advisors: **no performance findings** and **no schema/RLS security findings**. One project-level Auth warning remains: leaked-password protection is disabled. [Supabase's remediation guide](https://supabase.com/docs/guides/auth/password-security#password-strength-and-leaked-password-protection) notes this feature requires Pro or above. No plan upgrade or billing change was made; revisit during production hardening.

To rerun the database checks, execute the complete SQL file as one request in the development SQL editor or through the connected SQL tool. It must retain `BEGIN` and final `ROLLBACK`; do not run selected fragments or commit the fixture transaction. No pgTAP extension is required.

References: [API grants and RLS](https://supabase.com/docs/guides/api/securing-your-api), [row security](https://supabase.com/docs/guides/database/postgres/row-level-security), and the local Supabase/Postgres skills used for this feature.
