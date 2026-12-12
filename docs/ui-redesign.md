# Visual redesign — December 12, 2026

Feature implementation is temporarily paused at the user's request. This update redesigns the existing native Compose screens; F10 and the remaining feature cards are not being implemented.

## Direction

Use a calm green-and-white palette, open spacing and a clear reading order: screen title → amount or primary action → supporting details. The system uses a 36sp amount style, 28–32sp headings, 20sp section titles, 16sp body text and 12–14sp labels. Use weight, spacing and contrast together; do not use small gray paragraphs as the default UI.

UI/UX Pro Max is the primary skill, with Kotlin Patterns for implementation. Its Python/alternate Python launchers are unavailable on this machine, so the search generator could not run. Guidance was taken directly from the supplied mobile rules, accessibility/touch/performance reference, Minimalism & Swiss Style record and Compose stack reference. This is a project-specific design direction, not generated search output. No packages were installed for the redesign.

- Reuse the app's outlined vector icon style at 24dp. Decorative icons have no accessibility label; standalone controls have meaningful names. Android touch targets remain at least 48dp.
- Use native buttons, cards, dropdowns and modal sheets for ripple feedback, dismissal and accessibility behavior. No custom animation or motion dependency.
- Support dark system appearance with an independently defined green palette. Keep native scalable text, wrapping labels, scrolling and system insets.
- Main list: prominent filtered total, one Add expense action, compact purchase rows, and one local-storage help affordance. Remove repeated explanatory paragraphs and per-row storage disclaimers.
- Entry: labeled fields, price/quantity alongside each other at normal text size and stacked at large text size. Keep payment/note/book in an expandable optional section. Keep the total and Save together; validation is repeated beside Save for context.
- Details: lead with amount and date; Edit is primary. Duplicate and Delete are in an overflow menu. Delete and draft-discard still require confirmation; Undo remains available according to the existing session-only contract.
- Filters: a modal bottom sheet with Search, Period and Sort first. More filters reveals book/category/payment/contributor/amount controls. Apply validates a temporary selection; closing the sheet discards unapplied changes. Reset edits the sheet; Clear filters on the list resets active filters.
- Settings: compact account card and a Start screen selection dialog instead of five always-visible radio rows. Keep pending data and sign-out consequences visible where relevant.
- Home: a single expense entry point and a secondary calendar card. No invented spending graphs or dashboard calculations. Future sections remain clearly marked Coming soon.
- Authentication: one prominent title, icon-led email/password fields and a labeled visibility toggle. Password/session behavior is unchanged.

## Review

Automated checks and final APK identity are recorded in `progress.md`. Host-rendered review images live under ignored `app/build/ui-review/`. Synthetic sample records in those images belong only to tests.

Phone review remains required: install the new APK over the existing app, check normal/large text, dark mode, keyboard behavior, filter Apply/Close/Reset, duplicate/delete/Undo, and TalkBack labels on the Redmi 10C. Do not uninstall or clear storage. Host renders do not establish physical-device, system-keyboard or screen-reader acceptance.
