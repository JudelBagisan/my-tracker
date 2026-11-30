# Cloud APK builds

## Repository

The user selected [JudelBagisan/my-tracker](https://github.com/JudelBagisan/my-tracker) and subsequently confirmed that it should remain **public**. The local Git repository is initialized on `main` with that URL as `origin`; source publication and the cloud build are awaiting an account with write access. Recheck remote history before the first commit/push; do not overwrite existing history.

Commit the Gradle Wrapper JAR/scripts, source, workflow, and project documentation. Never commit `.signing/`, `.tools/`, local environment files, or credentials. `.agents/` remains local and is excluded from the repository.

## One-time persistent test signing

The installable workflow requires one reusable signing key. An ephemeral CI debug key changes between machines and prevents normal updates on the phone. This project therefore only distributes APKs when the persistent key is supplied.

1. The test key was already generated and verified in this workspace during F01. Reuse it. For a fresh setup with no existing signing identity, run `node scripts/create-test-signing.mjs` once. Node.js and OpenSSL are sufficient; Git for Windows includes OpenSSL. The script refuses to overwrite existing keys.
2. Securely back up `.signing/my-tracker-test.p12` and `.signing/test-keystore-password.txt`. These files are ignored by Git. Never paste their contents into chat.
3. In the repository's Settings → Secrets and variables → Actions, create `TEST_KEYSTORE_PASSWORD`. Copy the local password to the clipboard without printing it:

   ```powershell
   Set-Clipboard -Value (Get-Content -LiteralPath .signing/test-keystore-password.txt -Raw)
   ```

4. Create `TEST_KEYSTORE_BASE64`. Copy the encoded keystore directly to the clipboard:

   ```powershell
   $testKeyPath = Join-Path (Get-Location) '.signing/my-tracker-test.p12'
   Set-Clipboard -Value ([Convert]::ToBase64String([IO.File]::ReadAllBytes($testKeyPath)))
   ```

5. Clear the clipboard after saving the secrets. This is a development key, separate from any eventual production signing identity.

If authenticated GitHub CLI access becomes available, the agent can configure these secrets from local files through stdin without displaying them. No secret needs to be sent through chat. Do not regenerate the key between builds.

## Verification-only run

Open Actions → Android build → Run workflow. Leave `installable` disabled. This runs Android lint, available unit tests, and compilation, and uploads check reports. It does not distribute the APK signed with the temporary runner debug key.

Pull requests that change app/build files also run verification with no signing-secret access. Ordinary pushes do not automatically run builds, to control usage.

## Phone-installable run

After adding both secrets, manually run Android build with `installable` enabled. Download `my-tracker-dev-<run number>` from the successful run's artifacts, extract it, and install the APK on the phone. The artifact also includes a SHA-256 checksum.

The workflow checks the key alias, builds, verifies the APK signature, and removes the temporary keystore. It uploads only the APK/checksum and check reports, never signing files.

The GitHub run number becomes the Android version code. Keep this workflow and repository's version sequence stable. If moving repositories, choose a version-code offset before distributing further APKs.

## Required F01 checks

- First install opens the My Tracker Home shell on the Redmi 10C.
- Close/reopen, rotate, and increase text size; the screen remains usable.
- Trigger a second installable build and install over the first without uninstalling.
- Confirm the displayed test version changes and Android accepts the update.
- Record build URLs, versions, and results in `docs/device-checks.md`.

The development APK is debuggable and intentionally separate from future production. Do not use real financial data until its storage and security features exist.
