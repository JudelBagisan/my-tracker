# My Tracker

Native Android expense tracker and scheduler. Development follows [blueprint.md](blueprint.md), one feature per session unless a larger batch is requested.

**Build 19 is a signed development release candidate.** Update build 18 in place. Settings now includes profile, time zone, theme, screen protection, reminder status and account deletion. In Shared, transfer ownership to an editor before deleting an account that owns collections with other members. Read the [privacy guide](docs/privacy.md) and [release checks](docs/release-19.md).

**Offline collaboration and CSV export.** Open Shared while connected before working offline. See [conflict review, recovery, exports and phone checks](docs/offline-export.md).

Personal expenses sync between installations. Sign in online to download synced purchases. Offline changes upload when connected. Open Expenses to review competing edits, retry a sync or download the full history again. Unsynced purchases can still be lost if you discard them at sign-out. See [sync behavior and phone checks](docs/expense-sync.md).

Automated build results are recorded in [progress](docs/progress.md). F06's cloud schema previously passed 38 assertions. Detailed phone acceptance after F03 remains unreported. See [the model contract](docs/expense-models.md) and [persistence contract](docs/expense-persistence.md).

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
.\scripts\build-local.ps1 -BuildNumber 12
```

Choose a higher build number for each phone update. The script configures its own environment, runs checks, verifies signing, and writes the APK/checksum to ignored `dist/`. It never prints the signing password. Running Gradle directly without that environment uses a different default debug key.

Copy `supabase.local.properties.example` to ignored `supabase.local.properties` and configure the project URL/publishable key before building. See [authentication setup and phone checks](docs/auth-setup.md). Only a publishable key belongs in this app; never use a service-role or secret key.

## Continue work

Read [progress](docs/progress.md), [decisions](docs/decisions.md), and the [sync contract](docs/expense-sync.md). The next feature is F16, the Insights interface.
