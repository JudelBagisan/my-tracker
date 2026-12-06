# My Tracker

Native Android expense tracker and scheduler. Development follows [blueprint.md](blueprint.md), one feature per session.

Current scope: **F01 build foundation and F02 theme/navigation**. Local compilation, Android lint, and APK signature verification passed on December 6, 2026. Phone verification is pending. The shell includes Home, Expenses, Calendar, Insights, Shared, and Settings. Feature destinations are explicitly labeled as coming soon; expense entry, authentication, and scheduling are not implemented.

## Build and test

Use the workspace-local command-line tools; Android Studio and an emulator are not required. See [local-build instructions](docs/local-build.md). The [GitHub Actions setup](docs/cloud-build.md) remains available, but the account's billing lock currently prevents hosted jobs.

- Confirmed test phone: Redmi 10C, Android 13.
- Minimum: Android 8 / API 26.
- Development application ID: `com.mytracker.app.dev`.
- Cloud toolchain: JDK 17.0.17+10, Gradle 8.13, AGP 8.13.2, Kotlin 2.2.21, Compose BOM 2025.12.00.
- Compile/target SDK: 36. Build tools: 35.0.0.
- Production signing and app-store publication are not configured.

Local Java and Android SDK tools are installed under ignored `.tools/`. Build using the existing development signing identity:

```powershell
.\scripts\build-local.ps1 -BuildNumber 1
```

Choose a higher build number for each phone update. The script configures its own environment, runs checks, verifies signing, and writes the APK/checksum to ignored `dist/`. It never prints the signing password. Running Gradle directly without that environment uses a different default debug key.

## Continue work

Read [progress](docs/progress.md), [decisions](docs/decisions.md), and the selected feature card. Finish F01/F02 cloud and device checks before F03. The current shell contains no business logic and no unit tests; the test task becomes meaningful as testable features are added.
