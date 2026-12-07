# My Tracker

Native Android expense tracker and scheduler. Development follows [blueprint.md](blueprint.md), one feature per session.

Current milestone: **F05 local persistence and account isolation — awaiting phone checks**. The app now has account-bound Room storage, atomic record/outbox writes, DataStore start-screen preferences, and logout cleanup with pending-change confirmation. Build 4 passed all 20 tests, lint with zero errors, assembly and signature verification. Phone acceptance is still pending. Expense entry and cloud synchronization remain later features. See [local storage](docs/local-storage.md).

**F06a expense domain models is complete** with exact PHP calculations and validation. Build 5 passed all 30 tests, lint with zero errors, assembly and signing. F06 is split into domain logic, Room persistence, and cloud schema/security sessions; see [the model contract](docs/expense-models.md). This substep does not add visible expense screens.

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
.\scripts\build-local.ps1 -BuildNumber 6
```

Choose a higher build number for each phone update. The script configures its own environment, runs checks, verifies signing, and writes the APK/checksum to ignored `dist/`. It never prints the signing password. Running Gradle directly without that environment uses a different default debug key.

Copy `supabase.local.properties.example` to ignored `supabase.local.properties` and configure the project URL/publishable key before building. See [authentication setup and phone checks](docs/auth-setup.md). Only a publishable key belongs in this app; never use a service-role or secret key.

## Continue work

Read [progress](docs/progress.md), [decisions](docs/decisions.md), and the selected feature card. Continue with F06b after the F06a checks pass; F05 phone acceptance remains pending independently. The [cloud database foundation](docs/database-foundation.md) remains unchanged: its setup RPC is ready for later authenticated data integration, and the app does not yet call it.
