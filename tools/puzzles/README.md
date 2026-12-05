# tools/puzzles — build Shah's bundled puzzle subset (PC side)

`build_puzzle_subset.py` downloads the Lichess puzzle dump (CC0, ~311 MB `.zst`, ~6.2M puzzles) and writes a
compact, theme-balanced gzip CSV that ships in the app.

```bash
# once: a private venv (keep it and the download OUTSIDE the repo)
python -m venv C:/tmp/shah-puzzles/venv
C:/tmp/shah-puzzles/venv/Scripts/python -m pip install -r tools/puzzles/requirements.txt

# download (conditional on If-Modified-Since when re-run) + build
C:/tmp/shah-puzzles/venv/Scripts/python -I tools/puzzles/build_puzzle_subset.py --download-dir C:/tmp/shah-puzzles
# or reuse an existing dump
C:/tmp/shah-puzzles/venv/Scripts/python -I tools/puzzles/build_puzzle_subset.py --input C:/tmp/shah-puzzles/lichess_db_puzzle.csv.zst
```

Outputs:
- `core/sources/src/main/assets/puzzles/lichess_puzzles_subset.csv.gz` — the asset (≈2.9 MB, 45k puzzles);
  committed to git because it is < 5 MB. AGP merges library assets into the app, so no app-side wiring is
  needed; read it with `PuzzleAsset.read(context) { seq -> … }`.
- `third_party/lichess-puzzles/subset-stats.json` — selection statistics (not packaged).

Knobs: `--target` (default 45000), `--min-rating/--max-rating` (400/1600), `--max-rd` (90),
`--min-popularity` (80), `--min-plays` (200), `--bin` (100). Selection algorithm: see the script docstring.
Runtime ≈ 1 min on the dev PC (two streaming passes, bounded memory).

If a future, larger subset exceeds 5 MB: add `core/sources/src/main/assets/puzzles/*.csv.gz` to
`core/sources/.gitignore` and run the script before `assembleRelease`; `PuzzleAsset.open()` returns null when
the asset is missing, so builds without it still work (the app just has no offline puzzles).
