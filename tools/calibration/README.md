# Shah Accuracy Calibration Tool (R6)

Reproducible Python calibration harness comparing Shah's `:core:analysis` accuracy model (`WinChance.moveAccuracy` + `Accuracy.game` in `Judgment.kt`) against public Chess.com CAPS2 game accuracies.

## Privacy & Cache Policy

- **NEVER store or commit PGNs, raw Chess.com game archives, per-position evaluations, or per-game CSVs inside this git repository.**
- `calibrate_accuracy.py` explicitly refuses to run if `--cache-dir` is inside the git repository root. Always point `--cache-dir` at an external path (for example `C:\projects\shah-wt\wave49-cache`).
- Public Chess.com PubAPI archives are fetched serially with polite throttling (`0.15s` delay between archive months) and cached externally.

## Requirements

- Python 3.11+ (`C:\Users\PREDATOR\AppData\Local\Programs\Python\Python311\python.exe`)
- `python-chess` (`pip install python-chess`; no `numpy` or `scipy` required)
- Local UCI Stockfish binary (default `C:\Users\PREDATOR\AppData\Local\Chesskey\WorkerApp\stockfish.exe`, configurable via `--engine`)

## Usage

Run the full 60-game calibration (40 older train games + 20 untouched newest holdout games) at depth 12, MultiPV 3:

```powershell
& 'C:\Users\PREDATOR\AppData\Local\Programs\Python\Python311\python.exe' `
  tools\calibration\calibrate_accuracy.py `
  --username alidaram9 `
  --train-games 40 `
  --holdout-games 20 `
  --depth 12 `
  --multipv 3 `
  --workers 8 `
  --engine 'C:\Users\PREDATOR\AppData\Local\Chesskey\WorkerApp\stockfish.exe' `
  --cache-dir 'C:\projects\shah-wt\wave49-cache' `
  --fit-sides both `
  --objective mae
```

Pass `--refresh` to re-fetch the latest Chess.com archive month.

Emit deterministic synthetic parity vectors for `:core:analysis` unit testing (`AccuracyCalibrationTest.kt`):

```powershell
& 'C:\Users\PREDATOR\AppData\Local\Programs\Python\Python311\python.exe' `
  tools\calibration\calibrate_accuracy.py --emit-parity-vectors
```

## Methodology

1. **Temporal split (zero holdout leakage):** Standard finished Chess.com games with public `accuracies.white` and `accuracies.black` are sorted newest-first by `end_time`. The newest 20 games form the untouched holdout set; the preceding 40 games form the train set.
2. **Exact Kotlin feature parity:** For each game, Stockfish evaluates every non-terminal position at MultiPV 3. Win-chance conversion (`SLOPE = 0.00368208`, centipawns clamped to `±4000`, forced mate `100/0`), terminal scores, move-loss calculation, and forced-move exclusion (`legal_moves == 1`) mirror `core/analysis/src/main/kotlin/io/miro/shah/core/analysis/GameAnalyzer.kt`.
3. **Model selection:** Clean, monotonic, low-parameter (2–4 parameter) accuracy curves and game aggregators are compared via 5-fold game-grouped cross-validation strictly on the 40-game train split. Holdout metrics are evaluated only after selection.
4. **Engine caveat:** Local Windows calibration uses desktop Stockfish 19 whereas the Android app ships pinned Stockfish 15.1 NNUE (`nn-ad9b42354671.nnue`). Re-run with `--engine <stockfish-15.1>` whenever a desktop build of the pinned mobile binary is available.
