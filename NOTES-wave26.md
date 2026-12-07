# Wave 26 · Puzzles hub

Branch `wave26/puzzles-hub`, based on `bb31b89` (v0.4.2). Worktree `C:/projects/shah-wt/wave26`.

## Delivered

- Arabic and English puzzle hub with rated Glicko-1 play, theme practice, From my games, a three-minute sprint, survival and a date-based offline daily puzzle. The existing home, Play, Nadeem and coach transfer routes all open the hub. Incoming themes, rating ranges and suggested puzzle IDs remain available as a recommended session.
- The solve board uses the existing chess board, lesson explorer, variation tree and coach. Either colour can be played where legal. Tried lines remain selectable during that puzzle and carry engine class and evaluation. A wrong try shows the engine reply and coach explanation. The hint ladder highlights the piece, draws the move and reveals a playable solution line.
- Rated and theme queues refill immediately and allow revisiting previously solved puzzles. Sprint and survival can be restarted immediately. Daily play offers more puzzles through the hub. Personal practice serves due FSRS cards followed by future cards. It records game-position attempts and same-theme Lichess transfer attempts in the existing progress history and grades the related FSRS card.
- Room v4 adds nullable mode and hint-depth fields to puzzle attempts. Legacy entries keep their existing values. The existing Settings licence list credits the bundled 45,000-puzzle Lichess CC0 asset.

## Verification

- Ran `gradlew --offline --no-daemon --max-workers=2 test :app:assembleDebug` with the requested JDK. JUnit XML totals across modules and build variants were **1,616 cases, 1,610 passed, 0 failures, 0 errors and 6 skipped**. The suite covers v3 migration, kept sibling branches, either-colour play, immediate result state before persistence, queue refill, sprint timing and survival restart.
- Independently replayed all 45,000 setup and solution sequences with python-chess. All moves were legal, and the packaged Lichess asset is byte-identical to the baseline.
- Upgraded a fresh `ShahWave26` AVD (`emulator-5574`) in place from a debug APK built from `bb31b89`. Room upgraded from 3 to 4. A seeded game, analysis, lesson progress and legacy puzzle attempt survived. The settings file hash matched before install and after the new app launched. The published release and its data on `chesskey16k` (`emulator-5554`) were left in place.
- On the AVD, opened rated, theme, sprint, survival, daily and personal play. Played a rated decoy through Stockfish's refutation, returned to the puzzle, finished the line and checked the retained move classes, evals and rating update. Solved a game position and verified its saved attempt and FSRS review. Revealed the related Lichess transfer line and verified its FSRS review. The emulator crash buffer was empty.
- Hub and solve screenshots in AR and EN, light and dark, are in `C:/projects/shah-wt/wave26-shots`. The folder also contains supplementary verification screenshots.
- The debug APK at `C:/projects/shah-wt/wave26/app/build/outputs/apk/debug/app-debug.apk` is **51,576,419 bytes**, up **426,614 bytes (416.6 KiB)** from the clean baseline APK of 51,149,805 bytes. The puzzle asset accounts for zero growth.

## Limits and remaining verification

- Success state is published before saving. The under-100-ms end-to-end display and haptic target was not measured on hardware.
- The current run shows its score. The mockup's weekly chart, personal-best history and per-theme percentages are not implemented. Variations are kept for the open puzzle.
- Device verification used synthetic fixtures and a debug-to-debug upgrade. A signed release upgrade, a physical phone, AI-key follow-ups, and an independent design sign-off remain unverified.
