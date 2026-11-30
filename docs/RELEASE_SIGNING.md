# Release Signing Guide (Android APK)

By default, GitHub Actions signs test builds with Android's temporary debug key so anyone who forks this repo can build an APK right away.

Before publishing a public release for end users, configure a **permanent Release Keystore** in GitHub Secrets. Benefits:
- Consistent publisher signature across all future updates (users can upgrade `v1.0.0 -> v1.1.0` without uninstalling or losing settings/history).
- Avoids `CN=Android Debug` warnings from Android's package installer.

---

## Step 1: Generate Your Keystore (Once)

Run this command on any machine with JDK installed (or in a free GitHub Codespace / Google Cloud Shell):

```bash
keytool -genkeypair -v \
  -keystore eatranslate-release.jks \
  -alias eatranslate \
  -keyalg RSA \
  -keysize 2048 \
  -validity 10000
```

Keep `eatranslate-release.jks` and your passwords backed up somewhere safe (e.g., a password manager). **Never commit `.jks` files to Git.**

## Step 2: Encode the Keystore to Base64

- **Linux / macOS / Cloud Shell:**
  ```bash
  base64 -w 0 eatranslate-release.jks > keystore.b64
  ```
- **Windows PowerShell:**
  ```powershell
  [Convert]::ToBase64String([IO.File]::ReadAllBytes("eatranslate-release.jks")) | Set-Clipboard
  ```

## Step 3: Add 4 GitHub Repository Secrets

Go to your GitHub repo → **Settings → Secrets and variables → Actions → New repository secret**, and add:

| Secret Name | Value |
| :--- | :--- |
| `ANDROID_KEYSTORE_BASE64` | Full Base64 string from Step 2 |
| `ANDROID_KEYSTORE_PASSWORD` | Keystore password chosen in Step 1 |
| `ANDROID_KEY_ALIAS` | `eatranslate` (or the alias you chose) |
| `ANDROID_KEY_PASSWORD` | Key password chosen in Step 1 |

## Step 4: Publish a Public Release

Tag a version and push — GitHub Actions automatically builds the signed APK, computes its SHA-256 checksum, bundles the Windows portable ZIP, and publishes a **GitHub Release**:

```bash
git tag -a v1.0.0 -m "eaTranslate v1.0.0"
git push origin v1.0.0
```
