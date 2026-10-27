# Axel AI Writer

Personal Android writing assistant that works from selected text, shared text, or a screenshot and calls the Gemini API directly from the phone.

## Current version

Version **1.5.3** separates the workflow into three clear choices:

- **Action — what to do:** Rewrite, Answer, Make shorter, Fix English, Translate, or Custom.
- **Voice — who is writing:** Axel, Standard, Gen X, Millennial, Gen-Z, or Teenager.
- **Profile — how it should sound:** Natural, Professional, Polite but firm, Comedian, Poetical, Political, Romantic, In love, or Hopeless.

The same Profile choices are available for every Voice. Axel's personal saved rules apply only when **Axel** is selected.

## What it does

- Appears in Android's selected-text action menu for `text/*` content.
- Appears in the Android Share sheet for shared text and screenshots.
- Defaults selected/shared text to **Rewrite** and screenshots to **Answer**.
- Keeps the source language unless **Translate** is explicitly selected.
- Performs a genuine rewrite with new wording and sentence structure while preserving meaning and facts.
- Keeps **Fix English** conservative.
- Sends images to an image-capable Gemini model and does not insert placeholder source text.
- Replaces selected text when the source app supports Android's process-text result.
- Provides **Copy result and close** when direct replacement is unavailable, including Keep, Gmail, and Instagram workflows.
- Stores separate model choices for text and screenshots and migrates the older single-model preference.
- Includes a local daily usage estimate and a link to Google's live quota page.

## Architecture

```text
Android app -> Gemini generateContent API
```

The API key is stored in the app's private preferences on the phone. No API key is included in source control or release builds.

## Use it

Open the app once, add a Gemini API key, choose Automatic or fixed text/screenshot models, and save.

For selected text:

1. Select text in another Android app.
2. Open the selection action menu and choose **Axel AI Writer**.
3. Choose Action, Voice, and Profile.
4. Generate the result.
5. Replace the selection or copy the result.

When an app does not expose Android's text-processing action, use its normal **Share** command and select **Axel AI Writer**. Shared text opens with Rewrite selected. Shared images open with Answer selected.

To answer a screenshot from the launcher, tap **Answer a screenshot** and choose the image.

## Build

Open the `android` directory in Android Studio, or build from the repository root with Gradle:

```text
gradle --project-dir android :app:assembleDebug
```

The app requires Android 8.0 or newer.

## Automatic builds and releases

GitHub Actions validates the Android project on pull requests and pushes. Every push to `main` also builds and verifies a signed APK. When `versionName` is new, the workflow creates a permanent GitHub Release and attaches:

- The installable signed APK.
- A SHA-256 checksum file.
- GitHub's source ZIP and source tarball.

See `RELEASING.md` and `scripts/publish-version.ps1` for the release process.

## Security

- API keys remain in Android private app preferences.
- Keystores, signing passwords, local configuration, APKs, build output, and environment files are ignored by Git.
- Release signing material exists only in encrypted GitHub Actions secrets and the user's protected local backup.
- Do not distribute an APK from a phone that has a personal API key configured; configuration is not embedded into built APKs.

See `CHANGELOG.md` for the completed version history.

## Licensing

Original source code and original project materials are protected under
[LICENSE](LICENSE). Official releases supplied with these terms may be used
without a license fee for personal, noncommercial use under [EULA.md](EULA.md).
Source reuse, redistribution and commercial or organizational application use
require separate permission, except where another applicable license or law
permits them.

[Third-party notices](THIRD_PARTY_NOTICES.md) and bundled component licenses
remain applicable. These terms do not revoke earlier grants or limit rights
provided by third-party licenses.
