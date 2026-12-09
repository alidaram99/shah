# Wave 50 Notes — P1 #13 Remainder: Puzzles Hub Polish & Insights (`:app`)

- **Branch:** `wave50/puzzles-hub-remainder` (branched from `main` `d59f878`)
- **Scope:** Strictly `:app` + `docs/NOTES-wave50.md` (zero edits to `:core:*`, Gradle files, Manifest, Room schema/migrations, `version.properties`, or `CHANGELOG.md`)
- **Requirements:** R8 (zero daily caps, zero session limits, zero streaks), R9 (RTL Arabic + LTR English parity, clean hierarchy), R20 (inline verdict/WHY preserved), R21 (strict side-to-move preserved), R22 (zero Lichess population/opening-explorer DB usage in puzzles)

## Summary of Changes

### 1. Pure Puzzles Hub Analytics & Personal Records (`app/src/main/java/io/miro/shah/feature/puzzles/PuzzleHubStats.kt`)
- **Rating trend reconstruction (`buildRatingTrend`):** replays rated Glicko-1 updates using the exact filtering (`mode == null || mode == "RATED"` and excluding hinted solves), chronological ordering (`attemptedAt`, `id`), and Glicko-1 math of `ProfileAggregates.puzzleRating`. Downsamples long histories to at most 24 points (preserving endpoints and monotonic timestamps), computes recent delta over the last 10 rated attempts (or against initial rating when 2–10 attempts), and returns an honest empty trend when `< 2` rated attempts exist.
- **Sprint & Survival personal bests:** persists personal bests in existing `kv` storage (`puzzle.pb.sprint`, `puzzle.pb.survival`) via `data.db.sync()` (`KvEntity`, no Room schema change), with non-regressing historical backfill (`inferBestRunFromAttempts`, `effectivePersonalBest`) and monotonic update evaluation (`evaluatePersonalBest`).
- **Per-theme solve % & weakness ordering (`buildThemeStats`, `filterThemeStats`):** joins `data.puzzles.themes()` with `data.puzzles.observeThemeProgress()` to compute rounded `solvePercent` and `needsWork` (`< 60%` with `>= 3` attempts). Orders weak attempted themes first (ascending solve %), then other attempted themes, then unattempted themes alphabetically; supports `ALL` and `NEEDS_WORK` filter toggles without restricting access to any theme.
- **Personal-games readiness & Daily puzzle status:** counts non-suspended due and total `MOMENT`/`PATTERN` FSRS cards (`countPersonalReady`) and detects whether today's daily puzzle was solved today (`dailyPuzzleStatus`). Daily solved status is strictly informational (R8).

### 2. Upgraded Puzzles Hub UI (`app/src/main/java/io/miro/shah/feature/puzzles/PuzzleHub.kt`)
- Live-observes `observeAttempts()`, `observeThemeProgress()`, `observeCards()`, and KV personal-best keys so returning from a puzzle run updates all insights automatically.
- **Hero Rating Card:** displays current puzzle rating, signed recent delta pill (with LTR isolation for RTL safety), custom Compose `Canvas` sparkline/trend chart (time axis flips right-to-left in Arabic RTL matching `MeScreen.AccuracyChart` and `PRODUCT.md`), low/high range labels, accessible `contentDescription`, honest empty prompt when `< 2` rated attempts, and primary Rated puzzle CTA.
- **2×2 Mode Tiles:**
  - **3-minute sprint** & **Survival:** show `Best: N` badge when `> 0` alongside mode rules.
  - **From my games:** displays plural-aware due/ready position count (`puzzle_positions_due` / `puzzle_positions_ready` with all 6 Arabic CLDR forms) when available, else fallback subtitle.
  - **Daily puzzle:** displays primary theme & rating when available plus a subtle informational "Solved today" badge when completed today; always clickable anytime (R8).
- **By Theme section:** wrapping `All` / `Needs work` filter chips and theme chips displaying localized name + localized solve percentage via `formatPercent(...)` (`%` in EN, `٪` U+066A in AR), with clear `warningContainer` + dot cue for weak themes.

### 3. Sprint & Survival Personal Best Wiring (`PuzzleViewModel.kt`, `PuzzleScreen.kt`)
- Added backward-compatible default methods `personalBest(mode)` and `savePersonalBest(mode, score)` on `PuzzleTrainingRepository`, wired to `data.db.sync()` in `PuzzleViewModel.factory`.
- Added `personalBest`, `previousPersonalBest`, and `isNewPersonalBest` to `PuzzleUi`.
- During active Sprint/Survival runs, displays the target ghost (`Best: N` / `Ahead of best (N)` per FEATURE-MAP CB-D3).
- Persists new personal best on run end (3 misses, Sprint timer expiry, or `finish()` to `PuzzlePhase.SUMMARY`) only when `solved > previousBest`, and displays a clear "New personal best!" banner on both the ended-run card and `PuzzlePhase.SUMMARY` while keeping inline R20 coaching and R21 strict side-to-move untouched.

### 4. Bilingual Strings & Unit Tests
- Added EN + MSA Arabic strings and 6-form Arabic plurals in `values/strings_puzzles.xml` and `values-ar/strings_puzzles.xml`.
- Added `PuzzleHubStatsTest` (9 tests), `PuzzleStringsTest` (3 tests), and extended `PuzzleViewModelTest` (+2 tests covering Sprint timer-expiry PB persistence, Survival 3-miss PB persistence, Summary banner state, restart ghost reload, and no-regression).

## Verification (Offline, JDK 17)
- Command:
  ```powershell
  $env:JAVA_HOME = Join-Path $env:LOCALAPPDATA 'Chesskey\toolchain\jdk-17.0.21.1+2'
  $env:ANDROID_HOME = Join-Path $env:LOCALAPPDATA 'Chesskey\toolchain\android-sdk'
  gradlew.bat --no-daemon --offline :app:testDebugUnitTest :app:testReleaseUnitTest :app:assembleDebug
  ```
- Result: **BUILD SUCCESSFUL — 433/433 debug unit tests, 433/433 release unit tests, 0 failures, 0 errors, 0 skipped; `:app:assembleDebug` succeeded.**
- Highlighted suites:
  - `PuzzleHubStatsTest` (9/9), `PuzzleStringsTest` (3/3), `PuzzleViewModelTest` (22/22), `PuzzleSoundTest` (3/3)
  - `ArabicCountPhrasesTest` (6/6), `LocalizedDisplayAndPercentTest` (5/5), `PrepPopulationSeparationTest` (5/5)

## Honest Limits
- Verification was JVM unit tests + debug APK assembly offline; emulator/device visual rendering across AR RTL / EN LTR and Light / Dark themes was not executed in this worker job (left for the release gate per CHARTER §3.6).
- Historical backfill for Sprint/Survival personal bests infers run boundaries from attempt timestamps and 3-miss resets for pre-wave50 attempts that predate KV persistence (`puzzle.pb.sprint` / `puzzle.pb.survival`); once a run finishes on wave50+, KV stores the exact run score directly.
