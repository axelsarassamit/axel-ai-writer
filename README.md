# Axel AI Writer

Android text-selection assistant that calls the Gemini API directly from the phone.

## What the MVP does

- Appears in Android's selected-text action menu as **Axel AI Writer**.
- Receives selected text from apps that support `ACTION_PROCESS_TEXT`.
- Presets: Answer selected text, Rewrite like me, Shorter, Professional, Polite but firm, Fix English, Translate, Custom.
- Can read a shared screenshot and write a reply to the visible comment or message.
- Sends the selected text directly to Gemini `generateContent`.
- Returns generated text to the Android app and can replace the selected text when the source app supports replacement.
- Includes a normal launcher screen for the local API key, model and writing-profile configuration.
- Includes a local daily usage meter for successful requests and estimated text tokens.
- Includes a direct link to Google's live rate-limit page. The local meter is a warning light, not Google's authoritative quota counter.

## Architecture

Android -> Gemini API

The API key is stored locally on the phone. This is intended for personal use. Do not distribute the APK with your personal key configured.

## 1. Gemini API key

Open the app, enter your Gemini API key, choose a model from the built-in compatible list, and save. The default is Automatic. Normal work uses `gemini-3.5-flash-lite`; custom instructions use `gemini-3.8-flash`. You can also choose a fixed model manually. Google still controls which models and quotas are available to a specific project.

## 2. Android app

Open the `android` folder in Android Studio.

The project is intentionally small and uses Android platform APIs rather than a UI framework.

Build and install the debug APK. Launch it once and enter your Gemini API key and model.

Then in an Android app that supports text processing:

1. Select some text.
2. Open the selection action menu / three dots.
3. Choose **Axel AI Writer**.
4. Choose a preset.
5. Tap **Rewrite with Gemini**.
6. Tap **Replace selected text**. Copy is only the fallback.

To answer a screenshot, take the screenshot and share it to Axel AI Writer, or open the app and tap **Answer a screenshot**. Axel sends the image to Gemini and returns a ready-to-send reply.

Android apps differ in how they expose or accept `ACTION_PROCESS_TEXT`; when replacement is not supported, Copy still works.

## Automatic builds and releases

GitHub Actions validates the Android project on every pull request and every push to `main`.

Every push to `main` also creates a signed APK build artifact. When `versionName` is new, the workflow creates a permanent GitHub Release named `v<versionName>` and attaches:

- The installable signed APK.
- A SHA-256 checksum file.
- GitHub's source ZIP and source tarball.

Use `scripts/publish-version.ps1` to set the next version, commit it and push it. See `RELEASING.md` for the one-time signing-secret setup and release procedure.

## Default writing profile

The included default profile contains Axel's full voice rules. It is intentionally direct, human and evidence-based. Edit it in the app to make it more personal.

## Security notes

- The key is stored in Android app preferences on this phone.
- Android can replace selected text only when the source app supports the text-processing replacement contract. Otherwise Copy is the fallback.
- Release signing credentials are stored only as encrypted GitHub Actions secrets. They are never committed to this repository.
