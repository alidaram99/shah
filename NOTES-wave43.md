# Wave 43 · v0.6 «العب ويا نديم» — Nemesis Core (`:core:data`)

Branch `wave43/nemesis-core`, based on `main` (`8edcc60`).
Roadmap: **v0.6 «العب ويا نديم»** — P1 #12 Nemesis system (core domain model, 3-seal progression, persistence, `LearningLoop` hook, and backup).
Requirements: **R7** (one unified progress model), **R8** (no chore limits/streaks), **R10** (never lose data / backup fidelity, zero Room schema bump).

## Scope & Files Changed

Strictly within `:core:data` + `NOTES-wave43.md` (disjoint from parallel wave44; zero edits to `:app` or any other module):

- `core/data/src/main/kotlin/io/miro/shah/core/data/learning/Nemesis.kt` (new)
- `core/data/src/main/kotlin/io/miro/shah/core/data/learning/LearningRepositories.kt`
- `core/data/src/main/kotlin/io/miro/shah/core/data/learning/LearningBackup.kt`
- `core/data/src/main/kotlin/io/miro/shah/core/data/ShahData.kt`
- `core/data/src/test/kotlin/io/miro/shah/core/data/learning/NemesisTest.kt` (new)
- `NOTES-wave43.md` (new)

## Design Summary

### 1. Domain Model & 3-Seal Progression (`Nemesis.kt`)
- `NemesisSeal { PUZZLE, BOT_GAME, REAL_GAME }`: the three proofs that break a recurring Nemesis.
- `NemesisState`: exposes `patternKey`, `power` (`3 - earnedSeals.size`, 3 down to 0), `earnedSeals`, `broken` (`power == 0`), `brokenAt`, `cycle` (starts at 1), `occurrences`, `gamesCount`, `trend`, `puzzleThemes`, and `steeringMotifs`.
- `NemesisRules`: owns the qualification thresholds (`MAX_POWER = 3`, `MIN_OCCURRENCES = 2`, `MIN_GAMES = 2`, plus `MIN_PATTERN_GAMES = MemoryRules.MIN_PATTERN_GAMES` for UI context). No daily caps, streaks, or cooldown timers (R8).
- `NemesisMappings`: single source of truth mapping pattern keys (with `ProfileAggregates.pattern` alias normalization) to Lichess puzzle themes (primary theme matching `PatternKeys.puzzleTheme` / `ProfileAggregates.PUZZLE_THEME` first) and canonical `:core:analysis` `Motif` steering tags so the upcoming `:app` UI / bot-steering wave does not duplicate tables.

### 2. Persistence & Repository (`NemesisRepository`)
- Persists `NemesisSealRecord` entries as JSON (`kotlinx.serialization`) in the existing Room `kv` table under key `"nemesis.seals.v1"` — **zero Room schema bump**, seamless upgrade on existing databases.
- Lenient row-by-row JSON decoding (`decodePreserving`, matching `RepertoireRepository`) skips malformed rows without crashing and preserves unknown rows verbatim; corrupt root storage refuses overwrites.
- `observeNemeses(): Flow<List<NemesisState>>` and `list(): List<NemesisState>` merge `player_patterns`, `MemoryControls` hidden patterns, and persisted seals:
  - Hidden patterns are never surfaced and ignore seal awards.
  - Patterns qualify when non-hidden, non-mastered, `trend != GONE`, `occurrences >= 2`, and `games >= 2` (or already carry persisted seal/cycle progress).
  - Sorted cleanly: active Nemeses highest-impact first (`recentRate`, `RISING`, `occurrences`, `gamesCount`, `power`, `patternKey`), then broken Nemeses most-recently-broken first.
- `recordSeal(...)`: idempotent within the current cycle; on earning all 3 seals sets `brokenAt = clock()`, `power = 0`, and increments `timesBroken`. When a pattern is not yet marked trained, calls `markTrainedLocked` so R7 stays unified and subsequent real games check recurrence automatically.
- `recordPuzzleSolved(themes, puzzleId)`: matches puzzle themes (case-insensitive) against active unbroken Nemeses and awards `NemesisSeal.PUZZLE`.
- `recordBotGameClean(patternKey, gameKey)`: awards `NemesisSeal.BOT_GAME`.
- `onRecurrence(patternKey, outcome, gameKey)`:
  - `AVOIDED`: awards `NemesisSeal.REAL_GAME`.
  - `REPEATED` on a previously broken Nemesis: increments `cycle`, clears `seals` and `brokenAt`, re-awakens at `power = 3` while keeping `timesBroken` intact.
  - `REPEATED` on an unbroken Nemesis: preserves already-earned seals and cycle.
  - `NOT_SEEN`: no change.

### 3. `LearningLoop`, `LearningBackup`, and `ShahData` Wiring
- `LearningLoop`: accepts optional `nemeses: NemesisRepository? = null` (backward compatible with existing constructor calls/tests) and invokes `nemeses.onRecurrence(finding.patternKey, finding.outcome, gameKey)` after recording recurrence verdicts for each analysed game.
- `LearningBackup` (`shah.learning/v1`): adds optional `nemeses: List<NemesisSealRecord> = emptyList()` to `LearningBackupFile` (plus counts on `BackupSummary`, `RestorePreview`, `RestoreReport`).
  - Old backup JSON files omitting `"nemeses"` restore cleanly (`MERGE` keeps local nemesis progress; `REPLACE` clears `"nemesis.seals.v1"`).
  - Cross-device `MERGE` advances to the higher cycle when cycles differ, and unions earned seals within the same cycle so progress from either device is never lost (R10).
- `ShahData`: exposes `val nemeses: NemesisRepository` and passes it into `learningLoop`.

## Verification

- Command (offline, JDK 17 `C:\Users\PREDATOR\AppData\Local\Chesskey\toolchain\jdk-17.0.21.1+2`, SDK `C:\Users\PREDATOR\AppData\Local\Chesskey\toolchain\android-sdk`):
  `.\gradlew.bat --no-daemon --offline :core:data:testDebugUnitTest`
- Result: **BUILD SUCCESSFUL**, exit code `0`.
  - `NemesisTest`: **9 tests, 0 failures, 0 errors, 0 skipped**:
    - `powerProgressionAndIdempotency`
    - `puzzleThemeMatchingAwardsPuzzleSealToActiveNemesesOnly`
    - `mappingHelpersCoverPuzzleThemesAndSteeringMotifs`
    - `learningLoopAvoidedBreaksNemesisAndRepeatedReawakensNextCycle`
    - `repeatedOnUnbrokenNemesisPreservesEarnedSeals`
    - `hiddenPatternsAreExcludedFromObserveAndRecord`
    - `qualificationThresholdsAndOrdering`
    - `learningBackupRoundTripMergeAndBackwardCompatibility`
    - `corruptStorageIsDecodedLenientlyWithoutCrashing`
  - Full `:core:data:testDebugUnitTest`: **27 test suites, 130 tests, 0 failures, 0 errors, 1 skipped** (pre-existing `RealBundleSmokeTest` skipped when local private bundle is absent).

## Notes for Next Wave (`:app` UI & Bot Steering)

- UI and bot-steering code can consume `data.nemeses.observeNemeses()`, `data.nemeses.recordPuzzleSolved(...)`, `data.nemeses.recordBotGameClean(...)`, and `NemesisMappings.puzzleThemesFor(...)` / `NemesisMappings.steeringMotifsFor(...)` directly without duplicating pattern/theme/motif tables.