# My Tracker

Native Android expense tracker and scheduler. Development follows [blueprint.md](blueprint.md), one feature per session.

Current scope: **F01 build foundation and F02 theme/navigation source**. The shell includes Home, Expenses, Calendar, Insights, Shared, and Settings. Feature destinations are explicitly labeled as coming soon; expense entry, authentication, and scheduling are not implemented. Compilation and phone verification are still pending.

## Build and test

Use GitHub Actions; Android Studio and a local emulator are not required. Follow [cloud-build setup](docs/cloud-build.md).

- Confirmed test phone: Redmi 10C, Android 13.
- Minimum: Android 8 / API 26.
- Development application ID: `com.mytracker.app.dev`.
- Cloud toolchain: JDK 17.0.17+10, Gradle 8.13, AGP 8.13.2, Kotlin 2.2.21, Compose BOM 2025.12.00.
- Compile/target SDK: 36. Build tools: 35.0.0.
- Production signing and app-store publication are not configured.

Optional local build, only with JDK 17 and the required Android SDK packages already installed:

```powershell
.\gradlew.bat :app:lintDebug :app:testDebugUnitTest :app:assembleDebug
```

Without persistent test signing environment variables this local command uses the machine's default debug key. Do not install such an APK over the cloud test installation.

## Continue work

Read [progress](docs/progress.md), [decisions](docs/decisions.md), and the selected feature card. Finish F01/F02 cloud and device checks before F03. The current shell contains no business logic and no unit tests; the test task becomes meaningful as testable features are added.
