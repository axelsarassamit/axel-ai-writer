# Changelog

Completed Axel AI Writer milestones recovered from the project delivery record.

## 1.5.3

- Added Android Share-sheet support for text.
- Accepts shared `text/plain`, `text/html`, and other `text/*` content.
- Reads shared text from Android `EXTRA_TEXT`.
- Shared text defaults to Rewrite; shared screenshots default to Answer.

## 1.5.2

- Widened Android process-text registration to `text/*` for broader app compatibility.

## 1.5.1

- Reorganized the workflow into independent Action, Voice, and Profile choices.
- Added Voices: Axel, Standard, Gen X, Millennial, Gen-Z, and Teenager.
- Made every Profile available with every Voice.
- Limited Axel's saved personal writing rules to the Axel Voice.

## 1.4.1

- Made Rewrite perform a genuine rewrite with different wording and sentence structure.
- Kept Fix English conservative.
- Strengthened Poetical, Political, and Comedian profile effects.
- Kept the source language locked unless Translate is selected.

## 1.4.0

- Separated the requested Action from the writing Profile.
- Added Poetical, Political, and Comedian profiles.
- Prevented profiles from changing source meaning or facts.
- Removed placeholder text from screenshot requests.

## 1.3.0

- Added Axel natural, Gen-Z, Millennial, Teenager, Hopeless, In love, and Romantic profiles.
- Enabled profiles for both rewriting and answering.

## 1.2.5

- Set selected text to default to Rewrite.
- Set screenshots to default to Answer.
- Prevented rewrite actions from answering or expanding the source.

## 1.2.4

- Added a dedicated Android text-selection entry point for plain-text and HTML selections.

## 1.2.3

- Established a stable signing identity for installable updates.
- Restored plain-text and HTML process-text support.

## 1.2.1

- Broadened Android text-selection MIME matching.

## 1.2.0

- Added separate model choices for text and screenshots.
- Added safe migration from the previous single-model preference.
- Added automatic task-based routing for text, custom instructions, and screenshots.

## 1.0.0

- Added automatic Gemini model routing, the main app UI, branded presentation, screenshot answering, selected-text replacement, local usage estimates, and direct Gemini access.

## Earlier completed milestones

- Direct Gemini API integration and editable Axel voice rules.
- Screenshot answering and selected-text replies.
- Dark UI and local token/request estimates.
- Compatible Gemini model selection.

Historical entries document completed behavior. GitHub release binaries are published only when they are rebuilt and verified from the corresponding committed source; this avoids presenting a later build as an older version.
