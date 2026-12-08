# My Tracker

Native Android expense tracker and scheduler. Development follows [blueprint.md](blueprint.md), one feature per session.

Current milestone: **F07 local expense entry — awaiting phone checks**. Add purchases with multiple items, select dates/books/payment methods, see exact PHP totals, and open saved purchase details. First-time personal-book setup requires internet; subsequent saves use local storage. Expenses show pending status because cloud synchronization is not implemented yet. See [expense entry and phone checks](docs/expense-entry.md).

F07 passed **43 automated tests**, including a Compose entry/save/details interaction and actual offline Room reopen. F06's cloud schema previously passed 38 assertions. Detailed F05/F06/F07 phone acceptance remains unreported. See [the model contract](docs/expense-models.md) and [persistence contract](docs/expense-persistence.md).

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
.\scripts\build-local.ps1 -BuildNumber 8
```

Choose a higher build number for each phone update. The script configures its own environment, runs checks, verifies signing, and writes the APK/checksum to ignored `dist/`. It never prints the signing password. Running Gradle directly without that environment uses a different default debug key.

Copy `supabase.local.properties.example` to ignored `supabase.local.properties` and configure the project URL/publishable key before building. See [authentication setup and phone checks](docs/auth-setup.md). Only a publishable key belongs in this app; never use a service-role or secret key.

## Continue work

Read [progress](docs/progress.md), [decisions](docs/decisions.md), and the selected feature card. Record F07 phone results, then continue with F08: edit, duplicate and delete local expenses. The app now calls the personal-book setup RPC when needed; expense synchronization remains scheduled separately.
