# Expense model contract — F06a

Implemented December 8, 2026 using `.agents/skills/kotlin-patterns`.

F06 is split into three focused sessions to keep the work reviewable: F06a domain models/calculations, F06b Room persistence/migration, and F06c cloud schema/security. The original acceptance criteria remain required. F05 phone acceptance is still pending; the pure domain layer can be tested independently.

## Amounts and limits

`PhpMoney` stores nonnegative `Long` centavos, uses checked addition/multiplication, and has no floating-point input. Decimal parsing accepts digits with an optional decimal point and one or two fractional digits. Surrounding whitespace is trimmed. Commas, currency signs, exponent notation, negative amounts and fractional centavos are rejected. No rounding is performed, including for input such as `1.000`; the UI must request a corrected amount. Formatting always produces two decimal digits independently of device locale.

The money primitive supports values up to `Long.MAX_VALUE`. Expense-specific limits are deliberately smaller:

| Field | Accepted range |
|---|---|
| Unit price | PHP 0–999,999.99 |
| Quantity | Whole numbers 1–10,000; default 1 |
| Items per expense | 1–100 |
| Grand total | PHP 0–9,999,999,999.99 |
| Item name | Nonblank, at most 120 Kotlin string code units |
| Category name | Nonblank, at most 80 Kotlin string code units |
| Note | At most 1,000 Kotlin string code units |
| Date | Calendar date, years 1–9999 |

Zero-price items are allowed for free items. Refunds/negative expenses and fractional quantities require a future explicit product decision. Dates have no time or timezone conversion. All IDs are canonical UUID strings suitable for offline creation. Currency is explicitly PHP; optional payment method defaults to unspecified.

## Purchase invariants

An expense copies its items into an unmodifiable snapshot. A caller cannot mutate the supplied list later and invalidate the total. Each item has a unique ID, a validated unit price and quantity, and an optional category from the same expense book. Totals are computed from the items and cannot be supplied by callers. A category reference is a domain snapshot, not proof of database existence or authorization.

F06b must enforce parent/category integrity in Room and preserve F05 records/outbox through a non-destructive migration. F06c must enforce these rules independently in PostgreSQL with owner-only access, indexed relationships, cross-book constraints, and server-derived totals. Client validation is not an authorization boundary. Database character limits must account for Kotlin UTF-16 lengths versus PostgreSQL character counts; do not silently claim exact parity for supplementary characters.

No expenses are saved or synchronized by this substep. The app's visible screens are unchanged. F07 will add the entry and list UI once all F06 substeps pass.

## Verification

`ExpenseModelsTest` covers exact decimals, rejected precision/malformed input, checked overflow, quantity/price/total boundaries, multi-item totals, zero prices, duplicate IDs, item counts, foreign-book categories, immutable snapshots, and date/note limits. Build results are recorded in `docs/progress.md` after verification.

Build 5 (`0.1.5-dev`) passed on December 8, 2026: all 30 tests, lint with zero errors and 17 warnings, APK assembly and existing-key signature verification. The ten new domain tests all passed. F06b/F06c were subsequently implemented and verified in build 6; see [persistence](expense-persistence.md). Phone checks remain pending.
