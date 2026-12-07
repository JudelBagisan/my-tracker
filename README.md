# My Tracker

Native Android expense tracker and scheduler. Development follows [blueprint.md](blueprint.md), one feature per session.

Current milestone: **F06 expense persistence — awaiting phone update checks**. The app has account-bound Room storage, atomic record/outbox writes, DataStore start-screen preferences, and logout cleanup with pending-change confirmation. F05's detailed phone acceptance remains pending. Expense entry and cloud synchronization remain later features. See [local storage](docs/local-storage.md).

**F06a–c implementation is complete**: exact PHP calculations, Room v2 persistence/migration, and owner-only cloud expense tables. Build 6 passed all 34 Android tests, lint with zero errors, assembly and signing; 38 cloud database assertions passed. Phone update checks remain pending. See [the model contract](docs/expense-models.md) and [persistence contract](docs/expense-persistence.md). Expense-entry screens are F07.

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
.\scripts\build-local.ps1 -BuildNumber 7
```

Choose a higher build number for each phone update. The script configures its own environment, runs checks, verifies signing, and writes the APK/checksum to ignored `dist/`. It never prints the signing password. Running Gradle directly without that environment uses a different default debug key.

Copy `supabase.local.properties.example` to ignored `supabase.local.properties` and configure the project URL/publishable key before building. See [authentication setup and phone checks](docs/auth-setup.md). Only a publishable key belongs in this app; never use a service-role or secret key.

## Continue work

Read [progress](docs/progress.md), [decisions](docs/decisions.md), and the selected feature card. Next is F07 after recording the pending phone checks. The [cloud database foundation](docs/database-foundation.md) setup RPC still needs authenticated app integration; expense synchronization is scheduled separately.
