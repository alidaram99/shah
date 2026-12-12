# Wave 53 Notes — Nadeem Voice in `:app`

- **Roadmap item:** v0.7 P3 #22 — Android TTS, Review story playback, and Coach listen controls.
- **Branch / worktree:** `wave53/nadeem-voice-app` / `C:\projects\shah-wt\wave53`.
- **Base:** `main` at `33b9375`.
- **Scope:** `:app` plus this notes file only. No `:core:*` files, course assets, or `CourseContentTest.kt` were changed.

## What was built

- Added the testable `NadeemSpeaker` contract and `SpeakerState` model, plus lazy `AndroidNadeemSpeaker` backed by Android `TextToSpeech`.
- Added Arabic/English locale mapping, explicit missing-data/unavailable states, speech-rate application, utterance completion callbacks, and cleanup on stop/error/shutdown.
- Added transient audio-focus ducking with `USAGE_ASSISTANT` and `CONTENT_TYPE_SPEECH`, using `AudioFocusRequest` on API 26+ and the legacy fallback below it. The manifest now declares the Android 11+ TTS service query.
- Wired the app-wide speaker through `AppContainer` and composition locals. Voice settings persist inside `CoachSettings.voice` and are normalized on load and update.
- Added Settings controls for the master voice switch, Review auto-speak, speech speed (`0.75×`, `1.0×`, `1.25×`, `1.5×`), ducking, and a local test phrase. The controls remain available with `Provider.NONE`.
- Added `StoryPlayerController` and Review Story mode. Stories come from `GameStoryNarrator` through the loaded game source, step the board to each beat, highlight focus squares, show beat progress and controls, auto-advance on completion, and stop when exploring, navigating, changing tabs, or leaving Review.
- Added explicit Listen/Stop controls to Review coach explanations, completed Coach Chat replies, and ready Inline Coach replies. Review auto-speak uses `VoicePlaybackPolicy` and only runs for new plies in Browse mode.
- Added EN/AR resource strings with exact key parity and local speaker/pause/stop vector glyphs.

## Verification

Command run with offline JDK 17 and Android SDK from the previous wave instructions:

```powershell
$env:JAVA_HOME = 'C:\Users\PREDATOR\AppData\Local\Chesskey\toolchain\jdk-17.0.21.1+2'
$env:ANDROID_HOME = 'C:\Users\PREDATOR\AppData\Local\Chesskey\toolchain\android-sdk'
.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug --offline
```

Result: **BUILD SUCCESSFUL** — **438 tests, 0 failures, 0 errors**. The debug APK was assembled at:

`C:\projects\shah-wt\wave53\app\build\outputs\apk\debug\app-debug.apk`

New/updated coverage includes story start/advance/final-stop, pause/resume/previous/next/stop transport, explicit-vs-auto policy gating, voice settings persistence and speech-rate normalization, and EN/AR resource key parity.

## Not tested / caveats

- No physical device or emulator run was performed in this worker pass; Arabic and English TTS engine data still depends on the device's installed speech service. The JVM tests use a fake speaker.
- No UI screenshot review, release gate, publish, merge, or deployment was performed.
