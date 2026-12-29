# Android release signing

The Android release workflow signs the APK and AAB with a persistent PKCS12 upload key. The keystore and passwords must never be committed to this repository.

## Required GitHub Actions repository secrets

Open repository Settings → Secrets and variables → Actions → New repository secret and add:

- `ANDROID_KEYSTORE_BASE64`: Base64 text of the private `.p12` keystore file.
- `ANDROID_KEYSTORE_PASSWORD`: Keystore password.
- `ANDROID_KEY_ALIAS`: Key alias.
- `ANDROID_KEY_PASSWORD`: Private-key password.

Do not paste passwords into issues, pull requests, workflow files, or build logs. Keep a secure offline backup of the original keystore and passwords. Losing the upload key can prevent future updates through the same signing identity.

## Publish a release

After all four secrets are configured, open Actions → Signed Android release → Run workflow on `nextgen-platform`. Increase versionCode for every release and provide the matching versionName and release notes. The workflow builds and verifies a signed APK and AAB, creates a GitHub Release, and updates `app-update.json` only after the release assets have been published.

For Play Store distribution, use the signed AAB and enable Google Play App Signing. The key used here is the upload key; Google Play will manage the app-signing key when Play App Signing is enabled.
