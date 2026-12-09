# Wave 48 Notes — R23 Historic & Master Games (`:app` UI & Interactive Walkthrough)

- **Branch:** `wave48/historic-games-app` (from `e8d2f39`)
- **Scope:** `:app` + `docs/NOTES-wave48.md` only (zero edits outside `:app` and docs)
- **Requirements:** R23, R8, R14, R16, R18, R20, R21, R22

## Summary of Changes

### 1. Historic & Master Games Hub (`app/src/main/java/io/miro/shah/feature/mastergames/`)
- **`MasterGamesViewModel.kt`** (`MasterGamesPort`, `RepoMasterGamesPort`, `MasterGamesViewModel`):
  - Observes `container.data.masterGames.observeDailyPlan()` live.
  - Exposes hub actions for `updatePreferences`, `pinForToday`, `unpinForToday`, `skipForToday`, and `swapRecommendation`, plus catalog difficulty (`ALL`, `FOUNDATIONS`, `CLUB`, `INTERMEDIATE`) and status (`ALL`, `NEW`, `IN_PROGRESS`, `STUDIED`) filters.
- **`MasterGamesScreen.kt`**:
  - **Nadeem Controls (expandable card toggled from top bar / header):** `coachGuided` toggle, `dailyCount` (`1..5`, explicitly labeled advisory — never restricts studying extra games per R8), `DifficultyPreference` (`AUTO`, `FOUNDATIONS_600_900`, `CLUB_900_1200`, `INTERMEDIATE_1200_1600`, `ALL`), and focus pattern/theme chips persisted via `updatePreferences`.
  - **Section 1 — Today's Picks from Nadeem (`plan.recommended`):** bilingual title (`titleAr`/`titleEn`), players/year/event/ECO, difficulty band badge, study status pill (`New` / `In progress` / `Studied`), transparent `SelectionReason` chips (`pinnedByUser`, `matchedNemesis`, `matchedGoals`, `matchedPatterns`, `levelMatch`), and actions (`Study`/`Continue`, `Swap`, `Skip today`).
  - **Section 2 — Full Catalog (`plan.allGames`):** filterable by difficulty and study status, with `Pin for today`/`Unpin` and unrestricted `Study` access on every game (R8).

### 2. Interactive Guided Study (`MasterGameStudyViewModel.kt` & `MasterGameStudyScreen.kt`)
- Replays curated `movesUci` from `Position.START_FEN` oriented to `game.focusSide` (with flip button), clickable `MoveStrip`, and transport controls (start, prev, next key decision, next, end).
- **Key Decision Moments (`moment.ply - 1`):** pauses with bilingual second-person prompt (`promptAr`/`promptEn`, R16), lets the player play directly on the board, request a **Hint** (highlights piece + sorted candidate moves), or **Reveal master's move**.
- **R20 Inline Coaching:** immediately renders verdict + WHY inside the card (matched master move vs listed `alternativesUci` vs other legal move vs revealed), full thinking-process & plan lesson (`lessonAr`/`lessonEn`), reusable principle (`principleAr`/`principleEn`), and in-place `InlineCoach` ("Ask Nadeem") with `CoachAttachment` (never redirects to chat).
- **Local Explore Branch:** available from any ply (or pre-seeded with a tried move), strictly enforcing alternating turns with 1-tap `VariationBar` ("Back to game line") and system back handling.
- **Persistence & Takeaways:** persists study position and studied moments via `recordProgress(gameId, lastPly, studiedMomentPly)` and calls `markCompleted(gameId)` on completion, presenting the takeaways card (`lessonsAr`/`lessonsEn`).
- **R21 & R22 Guardrails:**
  - Always passes `BoardInteraction.play(state.activePosition.sideToMove, true)` when interactive and `BoardInteraction.ReadOnly` when non-interactive (never `allowOutOfTurn = true`), with ViewModel-level `sideToMove` verification in both decision moments and explore mode.
  - Zero Lichess population DB / `PopulationPanel` / `populationArrows` / `ArrowKind.Population` anywhere in the track.

### 3. Navigation, Entry Points & Bilingual Strings
- **`ShellRoutes.kt` & `ShahNavigation.kt`:** added `MASTER_GAMES`, `MASTER_GAME`, `masterGame(gameId)`, deep links `shah://master-games` and `shah://master-games/{id}`, and mapped both to `LEARN` in `tabOf`.
- **`LearnHub.kt`:** added dedicated Historic & Master Games card displaying today's recommended count (via `formatGameCount`) and studied/total count.
- **`MajlisModel.kt`, `MajlisScreen.kt`, `MajlisNavigation.kt`:** added lightweight `Suggestion.MasterGamePick` rail tile when `coachGuided` is enabled and an unstudied recommended master game exists today, wrapped in `.onStart { emit(null) }.catch { e -> if (e is CancellationException) throw e; emit(null) }`.
- **`values/strings_master_games.xml` & `values-ar/strings_master_games.xml`:** complete EN + MSA Arabic (UTF-8) strings with 100% key and placeholder parity, proper Arabic plural helpers (`formatGameCount`/`formatMomentCount`), and Nadeem naming compliance.

## Verification (Offline, JDK 17)
- Command:
  ```powershell
  $env:JAVA_HOME = Join-Path $env:LOCALAPPDATA 'Chesskey\toolchain\jdk-17.0.21.1+2'
  $env:ANDROID_HOME = Join-Path $env:LOCALAPPDATA 'Chesskey\toolchain\android-sdk'
  C:\projects\shah-wt\wave48\gradlew.bat -p C:\projects\shah-wt\wave48 --no-daemon --offline :app:testDebugUnitTest :app:assembleDebug
  ```
- Result: **BUILD SUCCESSFUL — 61 test suites, 419 tests, 0 failures, 0 errors, 0 skipped.**
- Highlighted suites:
  - `MasterGamesViewModelTest` (4/4), `MasterGameStudyViewModelTest` (7/7), `MasterGamesStringsTest` (2/2)
  - `ShellRoutesTest` (13/13), `MajlisLogicTest` (10/10)
  - `ArabicCountPhrasesTest` (6/6), `NemesisStringsTest` (2/2), `NadeemNamingTest` (2/2), `PrepPopulationSeparationTest` (5/5)
