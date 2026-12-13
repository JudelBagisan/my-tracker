# Local command-line Android build

The user chose a local build after GitHub Actions was blocked by an account billing issue. Android Studio, an emulator, and a virtual machine are not required.

## Workspace toolchain

All downloaded tools and caches remain under ignored `.tools/` paths. No system-wide Java, Android SDK, or PATH changes are needed.

| Component | Version / location |
|---|---|
| Eclipse Temurin JDK | 17.0.17+10, `.tools/java/jdk-17.0.17+10` |
| Android command-line tools | 19.0, `.tools/android-commandline/cmdline-tools` |
| Android SDK | `.tools/android-sdk` |
| SDK packages | Android 36 platform revision 2, build-tools 35.0.0, platform-tools 37.0.3 |
| Gradle | Wrapper-pinned 8.13; cache in `.tools/gradle-cache` |
| Development signing | Existing `.signing/my-tracker-test.p12` and password file |

Official downloads used:

- [Temurin 17.0.17+10 Windows x64 ZIP](https://github.com/adoptium/temurin17-binaries/releases/download/jdk-17.0.17%2B10/OpenJDK17U-jdk_x64_windows_hotspot_17.0.17_10.zip), SHA-256 `dcf0064efec7e515a5e3b56e7532f1a1c125510303c6c9e60af8878e3f7347fe`.
- [Google command-line tools 19.0 ZIP](https://dl.google.com/android/repository/commandlinetools-win-13114758_latest.zip), published SHA-1 `54a582f3bf73e04253602f2d1c80bd5868aac115`, from [Google's package manifest](https://dl.google.com/android/repository/repository2-1.xml).

If restoring the workspace toolchain, verify the archives, extract them to the locations above, and use `sdkmanager.bat --sdk_root=<absolute SDK path>` to install the listed SDK packages and accept their licenses. Keep `JAVA_HOME` set to the local JDK for that command.

## Build

From the project directory:

```powershell
.\scripts\build-local.ps1 -BuildNumber 19 -Candidate
```

The candidate is a non-debuggable build using the development package, backend and pinned certificate. The script checks the signed APK's package, SDK, version, debug flag and common embedded credentials. Omit `-Candidate` for a regular debug build. Use 20 or greater for the next phone update. The cloud workflow uses its run number as the version code. When moving between build environments, ensure the next distributed version code is higher than the installed one.

The script:

1. Checks that the JDK, SDK signing tool, and existing test signing files are present.
2. Temporarily configures the build process environment; the password is never printed.
3. Runs Android lint, available JVM unit tests, and APK compilation with at most two workers.
4. Verifies the APK signature.
5. Copies the APK and SHA-256 checksum to ignored `dist/`.
6. Restores the original process environment.

Configure `supabase.local.properties` as described in [auth setup](auth-setup.md). The script requires account configuration for installable builds. Environment variables override the ignored properties file.

Authentication has JVM unit tests, and local storage uses host-side Robolectric tests with real Room SQLite files and DataStore. Build 4 passed all 20 tests. These complement device checks for secure storage, email links, preferences and account switching.

## Install and verify

Install [build 19](release-19.md) over build 18 to preserve local data. Sync before signing out. Reminders stay on this device and are removed at sign-out. See [offline and export checks](offline-export.md), [sharing checks](shared-collections.md#two-account-phone-checks), [recovery checks](reminder-recovery-membership.md#redmi-10c-checks), [Calendar and reminder checks](calendar-reminders.md#redmi-10c-checks) and [two-device sync checks](activity-sync-agenda.md#redmi-10c-checks).

Transfer `dist/my-tracker-rc-19.apk` (or `dist/my-tracker-dev-<number>.apk` for debug) to the Redmi 10C and open it to install. Allow installation from the chosen file-transfer app if Android requests it. Keep the existing development signing key for later updates.

Alternatively, with USB debugging enabled and the phone authorized, use the workspace SDK's `platform-tools/adb.exe install -r <APK path>`.

Record the first launch, five destinations, settings/back behavior, rotation, large-text navigation, and second-build update test in `docs/device-checks.md`. A successful build does not establish that these device checks passed.

Signing material and generated APKs must stay out of Git. The development app uses `com.mytracker.app.dev`, separate from any eventual production app.
