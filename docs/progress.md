# Progress handoff

Updated: December 6, 2026.

Feature status: **F01 and F02 — awaiting_device_check**. F03 and later remain pending.

## Completed

- Kotlin/Compose green-and-white navigation shell with Home, Expenses, Calendar, Insights, Shared, and Settings.
- Saveable tab/settings state, per-screen scroll state, larger-text section chooser, reusable components, and clearly labeled coming-soon feature screens.
- Public source repository: https://github.com/JudelBagisan/my-tracker, branch main. Initial source commit: 2d94967; cloud-blocker handoff: 55dd973.
- User authorized local command-line builds after GitHub Actions was blocked by an account billing lock.
- Workspace-local Java 17.0.17+10, Android command-line tools 19.0, API 36 platform revision 2, build-tools 35.0.0, and platform-tools 37.0.3. No Android Studio or emulator installed.
- Reusable scripts/build-local.ps1 configures only process-local environment, uses two workers, runs lint/available tests/assembly, verifies signing, and writes APK/checksum files to ignored dist/.
- Existing development signing identity retained. Credentials remain in ignored .signing/ and, with explicit user approval, GitHub Actions secrets. They were never printed or committed.
- Fixed API 26 theme compatibility using values-v27 and dark system-navigation fallback; replaced configuration width with WindowInfo sizing; added explicit no-backup/device-transfer rules.

## Verification

- Build 1: BUILD SUCCESSFUL in 2m 11s. Build 2: BUILD SUCCESSFUL in 1m 45s.
- Kotlin compilation, lintDebug, assembleDebug, and APK v2 signature verification passed for both builds.
- Lint: zero errors; six dependency-version advisories remain. Keep the tested pinned toolchain for this milestone.
- testDebugUnitTest: NO-SOURCE, not a claim of executed unit tests. The shell has no business-logic tests yet.
- Both APKs have the same signer certificate SHA-256: 780215032ee21d8e3711de9505eee134260f5a9e72bc50a715179cc48108c216.
- Package: com.mytracker.app.dev. Minimum API 26; target API 36. Versions: 0.1.1-dev (code 1), 0.1.2-dev (code 2).
- No connected phone was detected. Installation, visual correctness, runtime navigation, and on-device update behavior have NOT been verified.

## Deliverables

- dist/my-tracker-dev-1.apk and matching .sha256: first installation.
- dist/my-tracker-dev-2.apk and matching .sha256: install over build 1 without uninstalling.
- app/build/reports/lint-results-debug.html: lint report.
- .tools/local-build-resume.log and .tools/local-build-update.log: successful build logs (ignored).

## Next action

Have the user install build 1 on the Redmi 10C / Android 13, check the five destinations, Settings/Back, rotation, and large text, then install build 2 over it and verify the version changes in Settings. Record actual results in docs/device-checks.md. If USB debugging is authorized and a device is connected, use the local adb executable to assist. Do not mark F01/F02 done until device checks pass; do not start F03 without resolving the acceptance checks.

Next local build number must be 3 or greater. See docs/local-build.md. Future cloud version codes must also exceed the installed version.

## GitHub access and cloud limitation

- CLI: .tools/gh/bin/gh.exe; GH_CONFIG_DIR must point to .tools/github-config. Authenticated account: JudelBagisan.
- The old global Git credential belongs to another account. Use the CLI credential only for the command; do not replace global authentication or log tokens.
- Repository is public by explicit user choice. Never upload .signing/, .tools/, or credentials. APKs are local deliverables, not committed to source.
- Hosted runs 46428266499 and 46429657919 failed before any job step due to GitHub account billing. Do not retry until billing changes. Local builds now bypass this blocker through the user's chosen environment.
