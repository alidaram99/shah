# Wave 49 — R6 Chess.com Accuracy Calibration (`:core:analysis`)

- **Branch / worktree:** `wave49/r6-accuracy-calibration` (`C:\projects\shah-wt\wave49`, branched from `main` `e8d2f39`)
- **Roadmap item:** v0.6 R6 — Chess.com accuracy calibration on at least 20 of Ali's games
- **Scope:** Strictly `:core:analysis`, `tools/calibration/`, and `docs/NOTES-wave49.md` (zero edits to `:app`, `:core:data`, `:core:designsystem`, `:core:coach`, `:core:chess`, `:core:engine`, `:core:sources`, `version.properties`, or `CHANGELOG.md`). All existing public Kotlin signatures and defaults in `:core:analysis` are preserved unchanged.

---

## 1. Reproducible Calibration Harness (`tools/calibration/`)

- [`tools/calibration/calibrate_accuracy.py`](../tools/calibration/calibrate_accuracy.py)
- [`tools/calibration/README.md`](../tools/calibration/README.md)

### Exact Commands Run

```powershell
# 1. Full 60-game calibration (40 older train + 20 untouched newest holdout) at depth 12, MultiPV 3
& 'C:\Users\PREDATOR\AppData\Local\Programs\Python\Python311\python.exe' `
  'C:\projects\shah-wt\wave49\tools\calibration\calibrate_accuracy.py' `
  --username alidaram9 --train-games 40 --holdout-games 20 --depth 12 --multipv 3 --workers 8 `
  --cache-dir 'C:\projects\shah-wt\wave49-cache' --fit-sides both --objective mae

# 2. Emit deterministic synthetic Kotlin/Python parity vectors
& 'C:\Users\PREDATOR\AppData\Local\Programs\Python\Python311\python.exe' `
  'C:\projects\shah-wt\wave49\tools\calibration\calibrate_accuracy.py' --emit-parity-vectors
```

### Engine & Dataset Details

- **Stockfish binary:** `C:\Users\PREDATOR\AppData\Local\Chesskey\WorkerApp\stockfish.exe` (`id name Stockfish 19`)
- **Search policy:** `depth = 12`, `MultiPV = 3`, `Threads = 1`, `Hash = 64 MB` per worker (8 parallel game workers; 60 games evaluated in 46.3 s and cached outside the repo under `C:\projects\shah-wt\wave49-cache`).
- **Dataset (`alidaram9` public Chess.com PubAPI):** 321 total archived games across 14 months; 184 finished standard chess games with public Chess.com CAPS2 `accuracies` for both players.
- **Temporal split (zero leakage):**
  - **Untouched Holdout (20 newest reviewed games):** `2026-11-26` to `2026-12-08` (19 rapid, 1 blitz; owner mean CAPS2 = 62.8, mean rating = 672). Never touched during fitting or model selection.
  - **Train (40 preceding reviewed games):** `2026-10-16` to `2026-11-24` (39 rapid, 1 blitz; owner mean CAPS2 = 70.0, mean rating = 635). All model fitting and 5-fold game-grouped cross-validation ran strictly inside these 40 games (both sides = 80 game-sides).
- **Privacy:** No personal PGNs, raw Chess.com archives, eval caches, or per-game CSVs are committed to the repository. `calibrate_accuracy.py` refuses any `--cache-dir` located inside the git repository.

---

## 2. Selected Calibrated Model (`r6-caps2-v1`, `cutoff_pow_sqrt_2p`)

Selected strictly by lowest 5-fold Train CV owner MAE among 7 transparent, monotonic, 2-to-4-parameter candidate models:

- **Per-move accuracy (`WinChance.moveAccuracy(loss)`):**
  $$\text{moveAccuracy}(\text{loss}) = \operatorname{clamp}_{[0, 100]}\!\left(100 \cdot \left(1 - \left(\frac{\text{loss}}{L_0}\right)^p\right)\right)$$
  with only **2 fitted parameters**:
  - `WinChance.ACCURACY_LOSS_ZERO` ($L_0$) = `21.516921` (win-chance percentage points; naturally aligns with `Thresholds.BLUNDER = 20.0`)
  - `WinChance.ACCURACY_LOSS_EXPONENT` ($p$) = `0.746844`
- **Game accuracy (`Accuracy.game(moves, graph, minMoves)`):**
  Unweighted square-root power mean ($q = 0.5$):
  $$\text{Accuracy}_{\text{game}} = \left(\frac{1}{n}\sum_{i=1}^{n}\sqrt{\operatorname{clamp}_{[0,100]}(a_i)}\right)^2$$
- **Why this works:**
  1. Legacy Shah used Lichess's 50/50 blend of volatility-weighted mean and harmonic mean (`floor = 1.0`), which caused a single heavy blunder to collapse game accuracy while over-crediting repeated blunders at high/low win-chance tails.
  2. The square-root power mean smoothly penalizes `0.0` blunders without harmonic collapse, preserves exact `100.0` for zero-loss play, and is completely invariant to `null`/`NaN` gaps in the win graph.
  3. Across all 5 folds of the 40-game train split, fitted parameters were stable (`L0` in `20.24..24.04`, `p` in `0.666..0.788`).

---

## 3. Before / After Calibration Results

### Owner-Side Metrics (Primary — Ali's side only)

| Split & Model | n | MAE | Median AE | p90 AE | Worst AE | Signed Bias | Within ±3 | Within ±5 |
|---|---:|---:|---:|---:|---:|---:|---:|---:|
| **Train (40) — Baseline (Pre-R6 Shah)** | 40 | 8.31 | 7.48 | 17.67 | 25.47 | -1.86 | 27.5% | 37.5% |
| **Train (40) — 5-Fold CV (`cutoff_pow_sqrt_2p`)** | 40 | 2.57 | 2.13 | 5.30 | 9.27 | -0.08 | 67.5% | 85.0% |
| **Train (40) — Shipped `r6-caps2-v1`** | 40 | **2.40** | **2.06** | **5.02** | **9.27** | **-0.01** | **75.0%** | **90.0%** |
| **Untouched Holdout (20) — Baseline (Pre-R6 Shah)** | 20 | 11.19 | 9.39 | 20.61 | 35.75 | +5.35 | 20.0% | 30.0% |
| **Untouched Holdout (20) — Shipped `r6-caps2-v1`** | 20 | **6.26** | **4.38** | **12.41** | **29.14** | **+2.74** | **35.0%** | **60.0%** |

### Both-Sides Metrics (Secondary Check — White + Black)

| Split & Model | n | MAE | Median AE | p90 AE | Worst AE | Signed Bias | Within ±3 | Within ±5 |
|---|---:|---:|---:|---:|---:|---:|---:|---:|
| **Train (40 games) — Baseline (Pre-R6 Shah)** | 80 | 9.17 | 7.27 | 21.01 | 38.42 | -2.06 | 23.8% | 37.5% |
| **Train (40 games) — 5-Fold CV (`cutoff_pow_sqrt_2p`)** | 80 | 3.04 | 2.34 | 6.42 | 10.00 | +0.06 | 58.8% | 80.0% |
| **Train (40 games) — Shipped `r6-caps2-v1`** | 80 | **2.88** | **2.10** | **6.14** | **9.83** | **+0.12** | **62.5%** | **82.5%** |
| **Untouched Holdout (20 games) — Baseline (Pre-R6 Shah)** | 40 | 11.10 | 8.70 | 21.60 | 35.75 | +5.95 | 17.5% | 27.5% |
| **Untouched Holdout (20 games) — Shipped `r6-caps2-v1`** | 40 | **6.05** | **4.45** | **12.41** | **29.14** | **+3.33** | **37.5%** | **60.0%** |

### Honest Assessment of Remaining Error & Caveats

1. **Substantial holdout improvement, ±3 majority not yet universally reached:** On the 20 untouched newest holdout games (owner side), `r6-caps2-v1` cuts MAE by **44%** (`11.19 -> 6.26`), cuts Median AE by **53%** (`9.39 -> 4.38`), cuts p90 AE by **40%** (`20.61 -> 12.41`), halves signed bias (`+5.35 -> +2.74`), raises `<= ±3` coverage from `20.0%` to `35.0%`, and doubles `<= ±5` coverage from `30.0%` to `60.0%`. However, the strict "most games within ±3" goal is **partially reached** (reached on Train 5-fold CV at `67.5%`, not yet on the harder newest-20 holdout at `35.0%`).
2. **Root cause of the hardest holdout outliers (e.g. `Worst AE = 29.14`):** Inspection of the largest holdout outlier shows a wild game where evaluations stayed in `+250..+900 cp` for ~28 plies while both players repeatedly dropped 200–400 cp pieces back and forth. Because `WinChance.SLOPE = 0.00368208` (fixed across Shah's classification thresholds and UI adapters) is fitted for ~2000-rated play, it saturates near `85–97%` at `+500..+900 cp`, compressing 300 cp blunders in winning positions into small win-chance losses. Chess.com's private rating-adjusted expected-points curve penalizes those swings much harder at ~650 rating. Changing `WinChance.SLOPE` or adding rating-dependent win curves would alter `Thresholds` and downstream modules and is intentionally out of scope for wave 49.
3. **Engine mismatch caveat (Windows Stockfish 19 vs Android Stockfish 15.1 NNUE):** Calibration ran on Windows **Stockfish 19** (`C:\Users\PREDATOR\AppData\Local\Chesskey\WorkerApp\stockfish.exe`) at `depth = 12`, `MultiPV = 3`, because no desktop Windows build of the Android app's pinned **Stockfish 15.1 NNUE (`nn-ad9b42354671.nnue`)** binary was available. Re-run `tools/calibration/calibrate_accuracy.py --engine <path-to-sf15.1>` to verify exact drift against the pinned mobile binary/search limit whenever available.
4. **Book moves:** Shah's `:core:analysis` does not currently receive an opening-book mask, whereas Chess.com excludes Book moves from its accuracy denominator; this also contributes small per-game drift in short games.

---

## 4. Kotlin Changes & Verification

### Files Modified / Added

- `core/analysis/src/main/kotlin/io/miro/shah/core/analysis/Judgment.kt` — implemented `r6-caps2-v1` (`WinChance.moveAccuracy`, `Accuracy.game`, versioned constants `ACCURACY_MODEL_VERSION`, `ACCURACY_LOSS_ZERO`, `ACCURACY_LOSS_EXPONENT`, `Accuracy.MODEL_VERSION`). All existing public signatures and `WinChance.SLOPE` / `Thresholds` / `Classifier` remain backward-compatible.
- `core/analysis/src/test/kotlin/io/miro/shah/core/analysis/JudgmentTest.kt` — updated the single hardcoded `WinChance.moveAccuracy(10.0)` expectation (`63.58 -> 43.58`).
- `core/analysis/src/test/kotlin/io/miro/shah/core/analysis/AccuracyCalibrationTest.kt` — added unit tests verifying `< 1e-6` parity with Python reference vectors across 13 loss points and 5 synthetic games, fine-grid monotonicity across `0..100`, bounds/special inputs (`NaN`, `±Infinity`, negative loss, blunder floor), `minMoves`, `null`/`NaN` graph resilience, and forced-move exclusion end-to-end via `GameAnalyzer.analyze`.
- `tools/calibration/calibrate_accuracy.py` & `tools/calibration/README.md` — reproducible calibration harness and documentation.
- `docs/NOTES-wave49.md` — this report.

### Offline Unit Test Verification (JDK 17)

Note: `:core:analysis` is a pure Kotlin/JVM Gradle module (not an Android library module), so its unit test task is `:core:analysis:test` (`:core:analysis:testDebugUnitTest` / `:core:analysis:testReleaseUnitTest` do not exist on pure JVM modules).

```powershell
$env:JAVA_HOME = Join-Path $env:LOCALAPPDATA 'Chesskey\toolchain\jdk-17.0.21.1+2'
$env:ANDROID_HOME = Join-Path $env:LOCALAPPDATA 'Chesskey\toolchain\android-sdk'
& 'C:\projects\shah-wt\wave49\gradlew.bat' -p 'C:\projects\shah-wt\wave49' --no-daemon --offline :core:analysis:test --rerun-tasks
```

Result:
- **Status:** `BUILD SUCCESSFUL` — **62 tests across 7 suites, 0 failures, 0 errors, 0 skipped** (`AccuracyCalibrationTest`: 7/7, `JudgmentTest`: 8/8, `GameAnalyzerTest`: 9/9, `DetectorsTest`: 19/19, `PvWalkerTest`: 9/9, `UnderstandingTest`: 8/8, `WholeGameTest`: 2/2).
