# Wave 52 Notes — Nadeem Voice & "Tell it to me" Review Story Narration Core (`:core:coach`)

- **Roadmap item:** v0.7 P3 #22 (Core) — Nadeem Voice & "Tell it to me" Review Story Narration Core
- **Branch / Worktree:** `wave52/nadeem-voice-core` (`C:\projects\shah-wt\wave52`, branched off `main` `a313d2d`)
- **Requirements addressed:** R2, R8, R9, R14, R16, R18, R20, R22
- **Module boundary:** Pure Kotlin/JVM inside `:core:coach` only (zero `android.*` / `TextToSpeech` imports; `:app` will wire Android TTS, audio-focus ducking, Settings UI, and Review story playback in wave53).

---

## 1. Files Added / Modified

- `core/coach/src/main/kotlin/io/miro/shah/core/coach/voice/VoiceSettings.kt` *(new)*
- `core/coach/src/main/kotlin/io/miro/shah/core/coach/voice/ChessSpeechFormatter.kt` *(new)*
- `core/coach/src/main/kotlin/io/miro/shah/core/coach/voice/GameStoryNarrator.kt` *(new)*
- `core/coach/src/main/kotlin/io/miro/shah/core/coach/config/CoachSettings.kt` *(small additive wiring: `val voice: VoicePlaybackSettings = VoicePlaybackSettings()`)*
- `core/coach/src/test/kotlin/io/miro/shah/core/coach/voice/VoiceSettingsTest.kt` *(new)*
- `core/coach/src/test/kotlin/io/miro/shah/core/coach/voice/ChessSpeechFormatterTest.kt` *(new)*
- `core/coach/src/test/kotlin/io/miro/shah/core/coach/voice/GameStoryNarratorTest.kt` *(new)*
- `docs/NOTES-wave52.md` *(this file)*

---

## 2. Public API (`io.miro.shah.core.coach.voice`)

### 2.1 Settings & Playback Policy (`VoiceSettings.kt`)
- `enum class SpeechLanguage(val bcp47Tag: String)` — `AR("ar")`, `EN("en")`; converts to/from `CoachLanguage`.
- `@Serializable data class VoicePlaybackSettings`:
  - `enabled: Boolean = false`
  - `autoSpeakReview: Boolean = false`
  - `speechRate: Float = 1.0f` (safe clamp range `0.6f..1.6f`)
  - `duckOtherAudio: Boolean = true`
  - `effectiveSpeechRate: Float` (clamps out-of-range and non-finite `NaN`/`Infinity` values safely)
  - `canAutoSpeakReview: Boolean` (`enabled && autoSpeakReview`)
  - `normalized()`, `withSpeechRate(rate)`
- `enum class SpeechTrigger` — `AUTO_REVIEW`, `AUTO_COACH_REPLY`, `EXPLICIT_PLAY`.
- `data class UtteranceSpec(text, language, speechRate, duckOtherAudio, estimatedSeconds)`.
- `object VoicePlaybackPolicy`:
  - `effectiveSpeechRate(settings)`
  - `shouldSpeak(settings, trigger)` (`AUTO_REVIEW` requires `enabled && autoSpeakReview`, `AUTO_COACH_REPLY` requires `enabled`, `EXPLICIT_PLAY` is always `true` when user taps Play/Listen)
  - `shouldDuckOtherAudio(settings)`
  - `prepareUtterance(rawText, language, settings): UtteranceSpec`
  - `estimateDurationSeconds(speechText, language, speechRate): Int`
- `CoachSettings.voice: VoicePlaybackSettings = VoicePlaybackSettings()` — backwards-compatible defaulted field so `:app`'s existing `CoachSettings` JSON persistence handles voice settings automatically.

### 2.2 Speech Formatter (`ChessSpeechFormatter.kt`)
- `ChessSpeechFormatter.formatSan(san: String, lang: SpeechLanguage): String`
  - Handles all 6 pieces (`King`/`ملك`, `Queen`/`وزير`, `Rook`/`رخ`, `Bishop`/`فيل`, `Knight`/`حصان`, `Pawn`/`بيدق`), captures (`x`), file/rank/square disambiguation (`Nbd2`, `R1e2`, `Qh4e1`, `Qh4xe1`), kingside/queenside castling (`O-O`, `O-O-O`, `0-0`, `0-0-0`), promotions (`e8=Q`, `exd8=N+`), en passant (`e.p.`), check (`+`), double check (`++`), checkmate (`#`), and all 6 NAG suffixes (`!!`, `??`, `!?`, `?!`, `!`, `?`).
  - Strips Unicode bidi isolate marks (`U+2066`/`U+2069`) before parsing and returns unrecognized tokens unchanged.
- `ChessSpeechFormatter.formatEval(cp: Int?, mate: Int?, lang: SpeechLanguage): String` (plus perspective-aware overload `formatEval(cp, mate, lang, you: Side?)`)
  - Speaks equal (`|cp| < 40`), slight (`40..124`), clear (`125..299`), and winning (`>= 300`) advantage, plus mate in `N` (with proper Arabic singular/dual/few/many pluralization: `نقلة واحدة`, `نقلتين`, `3 نقلات`, `11 نقلة`).
- `ChessSpeechFormatter.formatForSpeech(text: String, lang: SpeechLanguage): String`
  - Strips bidi marks and markdown (`**`, `*`, `__`, `_`, `` ` ``, headings `#`, blockquotes `>`, unordered bullets, links `[label](url)`) without gluing adjacent words or bullet items together.
  - Expands inline evals (`+2.4`, `-1.8`, `#3`, `M3`, `-M2`) and inline chess moves (numbered moves & pairs like `1. e4 e5`, `14... Nxf7+`, castling `O-O`/`O-O-O`, piece moves, pawn captures, promotions, checked/annotated pawn moves).
  - Preserves regular prose and square mentions untouched (`"Be"`, `"a"`, `"in"`, `"No"`, `"Kg"`, `"b4"`, `"B2B"`, `"R2D2"`, `"your knight on f3"`, `"حصانك على f3"`, `"Why not Nf3?"` keeps `?` as a question mark rather than `"mistake"`).
  - Normalizes Arabic tatweel joiners (`بـحصان` -> `بحصان`), arrows (`->`, `→` -> `", then "` / `"، ثم "`), em/en dashes, ellipses, and whitespace.

### 2.3 Review Story Narrator (`GameStoryNarrator.kt`)
- `@Serializable enum class StoryBeatKind { INTRO, OPENING, TURNING_POINT, HIGHLIGHT, TAKEAWAY }`
- `@Serializable data class StoryBeat(id, kind, ply, headline, displayText, speechText, focusSquares = emptyList())`
- `@Serializable data class GameStory(gameId, language, title, beats, estimatedSeconds)`
- `GameStoryNarrator.narrate(stored: StoredGame, language: SpeechLanguage, speechRate: Float = 1.0f): GameStory`
- `GameStoryNarrator.narrate(ref: GameRef, game: Game, analysis: GameAnalysis?, language: SpeechLanguage, speechRate: Float = 1.0f): GameStory`

---

## 3. Design Choices & Charter Compliance

1. **R14 (MSA Arabic):** All Arabic speech and story beats use clean Modern Standard Arabic; no Iraqi dialect strings are emitted.
2. **R16 (Perspective):** `GameStoryNarrator` always resolves Ali's side with `Perspective.you(ref.userSide)` (`null` falls back to `Side.WHITE`, matching `ReviewBuilder.header`). Both `GameStoryNarrator` prose and delegated `MoveExplainer` explanations speak to Ali in second person (`you` / `أنت`) and refer to the other player as `your opponent` / `خصمك` (never bare `الخصم`, never flipping Ali into the opponent on Black games).
3. **R18 (Depth & Pacing):** Selects 3–5 instructive beats (intro, opening, 1–4 turning points/highlights, concrete habit takeaway) instead of narrating 60 moves. Turning points reuse `MoveExplainer` (grounded verdicts, concrete cause/loss, better idea, opponent reply, thinking habit) so every beat teaches why and what to do next, and the takeaway derives a concrete habit from Ali's top error theme in the game.
4. **Monotonic Board Stepping:** Every `StoryBeat.ply` is guaranteed within `0..game.plyCount` and ordered non-decreasingly (`INTRO` at `0` <= `OPENING` <= chronological moments <= `TAKEAWAY` at `game.plyCount`) so `:app` steps the Review board smoothly forward without jumping backward.
5. **Graceful Unanalysed Fallback:** When `analysis == null`, `GameStoryNarrator` narrates intro, opening (board-observed facts only, e.g. opening name and castling), checkmate finish (if `game.finalPosition.isCheckmate`), and an honest takeaway inviting analysis in Review — never fabricating engine scores, blunders, or best moves.
6. **R20 / R22 / R8:** Explanations are inline (zero `"ask Nadeem"` redirects), zero Lichess population move-frequency text, zero daily caps or chore streaks, and 100% offline without an API key.

---

## 4. Verification

Ran offline JDK 17 Gradle unit tests in `C:\projects\shah-wt\wave52`:

```powershell
.\gradlew.bat :core:coach:test --offline
```

Result: **BUILD SUCCESSFUL — 0 failures, 0 errors, 0 skipped** (both `testDebugUnitTest` and `testReleaseUnitTest`).

- Total `:core:coach` unit tests: **187 passed**
- New voice unit tests: **24 passed**
  - `ChessSpeechFormatterTest`: 10 tests
  - `GameStoryNarratorTest`: 8 tests
  - `VoiceSettingsTest`: 6 tests
- Verified zero `android.*` imports inside `core/coach/src/main/kotlin/io/miro/shah/core/coach/voice/`.

---

## 5. `:app` Integration Contract for Wave 53

Wave 53 wires `:core:coach`'s pure-Kotlin voice core to Android in `:app`:

1. **Settings UI & Persistence:**
   - Persist `CoachSettings.voice: VoicePlaybackSettings` via existing `CoachSettings` storage (already `@Serializable` and backwards-compatible).
   - Expose toggles/slider in Settings → Nadeem:
     - `enabled` ("Nadeem voice" / «صوت نديم»)
     - `autoSpeakReview` ("Auto-speak in Review" / «نطق تلقائي في المراجعة», enabled when master `enabled` is on)
     - `speechRate` slider constrained to `VoicePlaybackSettings.MIN_SPEECH_RATE..VoicePlaybackSettings.MAX_SPEECH_RATE` (`0.6f..1.6f`)
     - `duckOtherAudio` ("Lower other audio while speaking" / «خفض صوت التطبيقات الأخرى»)
2. **Android TTS + Audio Focus Bridge (`:app`):**
   - Wrap Android `TextToSpeech` in a lifecycle-aware controller that accepts `UtteranceSpec` (from `VoicePlaybackPolicy.prepareUtterance(...)`) or `StoryBeat.speechText` + `GameStory.language`.
   - Map `SpeechLanguage.AR` -> `Locale.forLanguageTag("ar")` (with graceful fallback / missing-voice prompt if Arabic TTS data is absent on device) and `SpeechLanguage.EN` -> `Locale.forLanguageTag("en")`.
   - Apply `TextToSpeech.setSpeechRate(spec.speechRate)`.
   - When `spec.duckOtherAudio` is true, request `AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK` (`AudioFocusRequest` on API 26+) before speaking and abandon audio focus on `onDone` / `onError` / `stop()`.
3. **Review "Tell it to me" Story Playback (`:app`):**
   - Build `val story = GameStoryNarrator.narrate(storedGame, SpeechLanguage.from(coachLanguage), settings.voice.effectiveSpeechRate)`.
   - Maintain a `currentBeatIndex` state (`0 until story.beats.size`) with Play / Pause / Next / Previous / Stop controls.
   - Whenever `currentBeatIndex` advances to `beat = story.beats[i]`:
     - Step the Review board to `beat.ply` (guaranteed in `0..game.plyCount`, non-decreasing).
     - Highlight `beat.focusSquares` on the board.
     - Render `beat.headline` + `beat.displayText` in the story banner/card.
     - Speak `beat.speechText` via the TTS bridge (`UtteranceProgressListener.onDone` auto-advances to `i + 1` until the final `TAKEAWAY` beat finishes).
   - Respect `VoicePlaybackPolicy.shouldSpeak(settings.voice, SpeechTrigger.AUTO_REVIEW)` for passive move-by-move auto-speak in Review, and `SpeechTrigger.EXPLICIT_PLAY` for explicit taps on "Tell it to me" / Listen buttons.
   - Stop TTS immediately on leaving Review, dragging a piece to explore a branch (R15), or pausing playback.
