# Axel AI Writer

Personal Android writing assistant and **Voice Studio** trainer that works from selected text, shared text, or a screenshot, streams responses directly from the Gemini API, and exports portable **Voice Packs** for your AI plugins.

## Current version: **2.0.0**

### Core Workflow
- **Action — what to do:** Rewrite, Answer, Make shorter, Fix English, Translate (with 1-tap target language chips), or Custom.
- **Voice — who is writing:** Axel, **any custom trained voice from Voice Studio**, Standard, Gen X, Millennial, Gen-Z, or Teenager.
- **Profile — how it should sound:** Natural, Professional, Polite but firm, Comedian, Poetical, Political, Romantic, In love, or Hopeless.

### What's New in 2.0.0
- **Obsidian Editorial Studio UI + Nano Banana Visuals:** Custom generated hero artwork and Voice Studio emblem (`bg_hero_banner.webp`, `img_voice_studio.webp`), dark custom picker dialogs, Android 15 edge-to-edge `WindowInsets`, adaptive icon with Material You monochrome layer, and rotation state preservation.
- **Voice Studio & AI Plugin Add-on:** Train custom personal voices from 2–5 writing samples, tune Trait Dials (Directness, Brevity, Warmth, Formality 1–5), ban clichés, iterate rules with AI refinement, test live in a Voice Sandbox, and export `.axelvoice.json` (`axel.voice-pack.v1`), Antigravity `SKILL.md`, `VOICE_RULES.md`, or connect via Android Intent IPC (`com.axel.aiwriter.action.PICK_VOICE` / `TRAIN_VOICE`). See [PLUGIN_INTEGRATION.md](PLUGIN_INTEGRATION.md).
- **Live SSE Streaming & Cancel:** Responses stream token-by-token via `streamGenerateContent?alt=sse` with progress indicators, instant cancellation, session draft history (`‹ Prev / Next ›`), 1-tap Refine chips, and **"Teach active voice from this draft"**.
- **Hardened Security & Reliability:** Gemini API key encrypted with **AES-256 Android Keystore** and excluded from cloud backups; memory-safe EXIF-aware screenshot downscaling; **Verify & Sync Models** (`GET /v1beta/models`) with 24-hour 404 cooldown caching; real `usageMetadata` token telemetry; R8 minification in release builds; and automated JVM unit tests + Android Lint in CI.

## Architecture

```text
Android app (Keystore-encrypted API key) -> Gemini generateContent / streamGenerateContent API
External AI Plugin  <-- Intent IPC / .axelvoice.json / SKILL.md -->  Axel Voice Studio
```

The API key is encrypted on-device in Android Keystore and never committed or bundled into APKs.

## Build & Test

Run unit tests, Android Lint, and APK builds via the included Gradle Wrapper:

```text
./android/gradlew --project-dir android :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

Requires Android 8.0 (API 26) or newer (`targetSdk = 35`).

## Automatic builds and releases

GitHub Actions runs unit tests and Android Lint on pull requests and pushes, builds debug and R8-minified signed release APKs, verifies signatures with `apksigner`, and publishes permanent GitHub Releases for every new `versionName`. See [RELEASING.md](RELEASING.md) and `scripts/publish-version.ps1`.

## Licensing

Original source code and original project materials are protected under [LICENSE](LICENSE). Official releases supplied with these terms may be used without a license fee for personal, noncommercial use under [EULA.md](EULA.md). Source reuse, redistribution and commercial or organizational application use require separate permission, except where another applicable license or law permits them.

[Third-party notices](THIRD_PARTY_NOTICES.md) and bundled component licenses remain applicable.
