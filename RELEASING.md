# Releasing Axel AI Writer

The repository keeps every source revision in Git and creates a permanent GitHub Release for every new Android `versionName`.

## One-time GitHub setup

The release workflow requires these repository Actions secrets:

- `ANDROID_KEYSTORE_BASE64`
- `ANDROID_KEYSTORE_PASSWORD`
- `ANDROID_KEY_ALIAS`
- `ANDROID_KEY_PASSWORD`

The keystore and passwords must never be committed. The workflow reconstructs the keystore only inside the temporary GitHub Actions runner and deletes it when that runner is destroyed.

## Publish a version

From PowerShell at the repository root:

```powershell
.\scripts\publish-version.ps1 -Version 1.5.4
```

The script:

1. Validates the semantic version.
2. Increments Android's numeric `versionCode`.
3. Updates `versionName`.
4. Runs repository safety checks.
5. Commits the version change.
6. Pushes `main`.

GitHub Actions then builds and verifies the signed release APK. If the `v<versionName>` release does not exist, it creates it and uploads the APK and checksum. Rebuilding the same version never overwrites the permanent release.

## Recovery

Every release is tied to a Git tag and commit. To inspect an older version:

```powershell
git fetch --tags
git switch --detach v1.0.0
```

Return to current development with:

```powershell
git switch main
```
