# Changelog

Completed Axel AI Writer milestones recorded in the project delivery history.

## 1.8.0

- **Voice Studio & AI Plugin Add-on:** Train custom voices from writing samples, adjust 1–5 Trait Dials, refine rules iteratively, test live in a Voice Sandbox, and export `.axelvoice.json` (`axel.voice-pack.v1`), `SKILL.md`, `VOICE_RULES.md`, or connect from companion AI plugins via `PICK_VOICE` / `TRAIN_VOICE` intents.
- **Obsidian Editorial UI Redesign:** Integrated Nano Banana hero banner and Voice Studio emblem, unified dark `UiKit` styling, custom dark selector dialogs, Android 15 edge-to-edge `WindowInsets`, adaptive icon + monochrome layer, and rotation state preservation.
- **Live SSE Streaming & Workflow Upgrades:** Streaming generation with Cancel button, 1-tap Action and Translate language chips, session draft history, 1-tap Refine strip, "Teach active voice from this draft", and workflow defaults.
- **Security, Stability & Telemetry:** Android Keystore AES-256-GCM encryption + backup exclusion rules for API keys, safe EXIF-aware screenshot downscaling, `GET /v1beta/models` key verification & 24h 404 fallback caching, real `usageMetadata` token tracking, R8 release shrinking, Gradle wrapper, unit tests, and CI Lint checks.

## 1.7.1

- Preserved full rewrite length across multi-paragraph sources and added `MAX_TOKENS` incomplete-output detection (`IncompleteGeneration`).

## 1.7.0

- Focused Writer redesign and in-app GitHub release update checks (`AppUpdates`).

## 1.6.1

- Documented and expanded the automatic model fallback catalog.

## 1.6.0

- Added compatible Gemini models through 3.8, automatic quota/availability model fallback chains, optional instruction validation fixes, and compact style controls.

## 1.5.3

- Added Android Share-sheet support for text (`text/plain`, `text/html`, `text/*`) via `EXTRA_TEXT`.
- Shared text defaults to Rewrite; shared screenshots default to Answer.

## 1.5.2

- Widened Android process-text registration to `text/*` for broader app compatibility.

## 1.5.1

- Reorganized the workflow into independent Action, Voice, and Profile choices.
- Added Voices: Axel, Standard, Gen X, Millennial, Gen-Z, and Teenager.
- Limited Axel's saved personal writing rules to the Axel Voice.

## 1.4.1

- Made Rewrite perform a genuine rewrite with different wording and sentence structure.
- Kept Fix English conservative, strengthened profiles, and locked source language unless Translate is selected.

## 1.4.0

- Separated Action from writing Profile and added Poetical, Political, and Comedian profiles.

## 1.3.0

- Added Axel natural, Gen-Z, Millennial, Teenager, Hopeless, In love, and Romantic profiles.

## 1.2.5

- Defaulted selected text to Rewrite and screenshots to Answer.

## 1.2.4

- Added dedicated Android text-selection entry point for plain-text and HTML selections.

## 1.2.3

- Established stable release signing identity.

## 1.2.0

- Added separate model choices for text and screenshots with migration and task-based routing.

## 1.0.0

- Initial public milestone with Gemini integration, editable Axel voice rules, screenshot answering, selected-text replacement, and local usage estimates.
