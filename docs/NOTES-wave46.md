# NOTES ? wave46 (P1 #12 Nemesis System: `:app` UI, Seal Wiring & Deterministic Bot Steering)

Branch: `wave46/nemesis-app` (worktree `C:\projects\shah-wt\wave46`, branched from `main` `fed1a3c`)
Scope: **`:app` ONLY** + `docs/NOTES-wave46.md`. Zero edits to `:core:data`, `:core:designsystem`, `:core:coach`, `:core:analysis`, or any other `:core:*` module (consuming `data.nemeses` and `NemesisMappings` from wave43 in `:core:data` directly).

## Summary of Changes

### 1. Me Screen, Majlis Home Rail, Play Hub & Memory (`feature/me`, `feature/majlis`, `feature/memory`, `navigation`)
- **`NemesisUi.kt`**:
  - Added `NemesisSection`, `NemesisCard`, `NemesisPowerBar`, `NemesisSealPill`, `nemesisTimesBroken`, and `nemesisPrimaryPuzzleTheme`.
  - Renders active Nemeses (and broken Nemeses clearly separated with `Broken` badge, break date, cycle, and `timesBroken` count derived from `NemesisState`) with an RTL-safe **3-segment power bar** (`power` 3 down to 0) and 3 seal pills (`PUZZLE`, `BOT_GAME`, `REAL_GAME`) in EN + AR.
  - Direct per-card actions:
    1. **Solve puzzle**: launches targeted puzzles using `NemesisMappings.puzzleThemesFor(patternKey)`.
    2. **Face in bot game**: navigates to `ShellRoutes.play(patternKey)`.
    3. **See examples**: opens `ShellRoutes.memoryPattern(patternKey)`.
- **`MeViewModel.kt` & `MeScreen.kt`**:
  - Combined `data.nemeses.observeNemeses()` into `MeRows` and `MeProfile` (defaulting to `emptyList()` for test backward-compatibility) and rendered `NemesisSection` in `MeUi.Ready`.
- **`MajlisModel.kt`, `MajlisScreen.kt`, `MajlisNavigation.kt`**:
  - Added `MajlisPort.observeNemeses()` (implemented in `ShahMajlisPort` via `data.nemeses.observeNemeses()`), `Suggestion.Nemesis(state)`, and `MajlisLogic.nemesisNextAction(state)`.
  - Surfaces the top active Nemesis in the "Nadeem suggests next" rail with remaining power (`3/3`, `2/3`, `1/3`), one-tap face/train routing, and pattern-tile deduplication ? with zero daily limits, timers, or chore streaks (R8).
- **`HubsModel.kt`, `Hubs.kt`, `MemoryScreen.kt`, `PatternDetailScreen.kt`**:
  - Surfaced top active Nemesis with one-tap "Face in bot game" action in `PlayHub`, and added optional `onFaceNemesis` action to `MemoryActions` / `PatternDetailScreen`.
- **`ShellRoutes.kt` & `ShahNavigation.kt`**:
  - Added `ShellRoutes.NEMESIS_ARG`, `ShellRoutes.PLAY_ROUTE = pattern("play", listOf("nemesis"))`, and `ShellRoutes.play(nemesis: String? = null)` while keeping `ShellRoutes.PLAY` compatible.
  - Registered `PLAY_ROUTE` in `ShahNavigation`, applied `nemesis` arg once via `rememberSaveable` + `LaunchedEffect` calling `play.selectNemesis(nemesisArg)`, and passed observed active Nemeses (`rememberActiveNemeses`) to `PlayScreen` on both `PLAY_ROUTE` and `PLAY_LEVEL`.

### 2. Puzzle Seal Wiring (`feature/puzzles`)
- **`PuzzleViewModel.kt` & `PuzzleScreen.kt`**:
  - Added backward-compatible default method `PuzzleTrainingRepository.recordNemesisPuzzleSolved(themes, puzzleId)` (wired in `factory(...)` to `data.nemeses.recordPuzzleSolved(themes, puzzleId)`).
  - Invoked strictly on clean solves (`solved = !s.wrong && !s.revealed && !s.ended`) with all puzzle themes + active filter theme; wrong-then-solved and revealed attempts never award the seal.
  - Surfaces newly updated Nemeses in `PuzzleUi.nemesisUpdated` with a confirmation line in `PuzzlePhase.RESULT`.

### 3. Nemesis Bot Steering & `BOT_GAME` Seal (`feature/play`)
- **`NemesisSteering.kt`**:
  - Deterministic, fast move steering using `NemesisMappings.steeringMotifsFor(patternKey)` and `:core:analysis` (`Board`, `Detectors`, `MateSearch`, `Understanding`), without ever invoking `engine.analyse` / `engine.analysis` / `engine.threat`.
  - Strict tactical safety gate (`isCandidateSafe`, `isWithinEngineTolerance`, `settledBotMaterial`) rejects moves that blunder material (`> 1` pawn relative to baseline), allow mate-in-1/2, hang a piece, or exceed centipawn tolerance (`120 cp`), falling back cleanly to `engineBestUci`.
  - Deterministic human pattern-repetition check (`didHumanRepeatPattern`) covers `HANGING_PIECE`, `MISSED_FREE_PIECE`, `ALLOWED_MATE`, `MISSED_MATE`, `BACK_RANK`, `FORK`, `PIN`, `SKEWER`, `DISCOVERED_ATTACK`, `TRAPPED_PIECE`, `ALLOWED_TACTIC`, `MISSED_TACTIC`, `MISSED_THREAT`, `OPENING_PHASE`, and `TIME_PRESSURE`.
- **`PlayViewModel.kt` & `PlayScreen.kt`**:
  - Added `nemesisPatternKey: String? = null` to `PlaySettings` and `PlaySession`, `selectNemesis(...)`, `PlayNemesisPort` (default no-op for tests; wired in `PlayViewModelFactory` to `data.nemeses`), and `NemesisGameOutcome` (`SEAL_EARNED`, `NEMESIS_BROKEN`, `ALREADY_EARNED`, `PATTERN_REPEATED`, `TOO_SHORT`).
  - Added "Face a Nemesis" selector and selected banner in `PlaySetup`, live Nemesis status banner during active play (`PlayBoard`), and honest post-game confirmation card in `PlayFinished`.
  - Awards `NemesisSeal.BOT_GAME` via `data.nemeses.recordBotGameClean(patternKey, gameKey)` only when the game is meaningful (`>= 6` human moves, or human won/drew cleanly) and the target pattern was not repeated (`nemesisPatternRepeats == 0`).

### 4. Strings & Charter Requirements
- Added `app/src/main/res/values/strings_nemesis.xml` and `app/src/main/res/values-ar/strings_nemesis.xml` (45 EN / 45 AR keys, 100% key and placeholder parity; total `:app` strings: 1,886 EN / 1,886 AR).
- Preserved R7 (single unified `data.nemeses` source of truth), R8 (no daily caps/timers/streaks), R10 (zero schema/data loss), R21 (strict side-to-move enforcement untouched), R22 (no Lichess population DB outside Prep), `ArabicCountPhrasesTest`, and `NadeemNamingTest`.

## Verification (offline, JDK 17)
Command:
```powershell
$env:JAVA_HOME = "$env:LOCALAPPDATA\Chesskey\toolchain\jdk-17.0.21.1+2"
.\gradlew.bat -p C:\projects\shah-wt\wave46 --no-daemon --offline :app:testDebugUnitTest
```
Result: **BUILD SUCCESSFUL ? 404 tests across 58 suites, 0 failures, 0 errors, 0 skipped**:
- `NemesisSteeringTest`: determinism, pin/fork/back-rank steering, queen-blunder & centipawn safety gate, unknown-pattern fallback, and `didHumanRepeatPattern` checks.
- `PlayViewModelTest`: clean >= 6-move game seal award, short clean win breaking Nemesis, instant-resign rejection (`TOO_SHORT`), repeated-pattern rejection (`PATTERN_REPEATED`), already-earned honesty (`ALREADY_EARNED`), and zero live `engine.analyse` calls.
- `PuzzleViewModelTest`: clean solve invokes `recordNemesisPuzzleSolved`; wrong-then-solved and revealed attempts do not.
- `MeViewModelTest`, `MajlisLogicTest`, `ShellRoutesTest`: Me Nemesis state & `nemesisTimesBroken`/`nemesisPrimaryPuzzleTheme`, Majlis rail surfacing/deduplication/next-action progression, and `ShellRoutes.play(nemesis)` round-trip encoding.
- `NemesisStringsTest`, `ArabicCountPhrasesTest`, `NadeemNamingTest`: 100% EN/AR string parity (45/45 Nemesis keys, 1,886/1,886 `:app` keys) and Arabic grammar/naming compliance.
