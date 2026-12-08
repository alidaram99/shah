# Wave 40 · Population reply percentages

Branch `wave40/explorer-percent`, based on v0.5.1 (`a4a5e99`).

## Data and shipping

- Source is the finalized, partial November 2026 Lichess CC0 snapshot. The source file is 24,149,311,488 bytes and contains 54,980,896 accepted games out of 95,146,393 in the full month. It was opened immutable and read-only. The ingestion job stayed stopped.
- The source builder at `9d39bb4` maps each player's rating using `lichess_to_chesscom.json` and bands the game by the mean of those two mapped ratings. The slice preserves those stored bands. Raw ratings are absent from this database, so the export validates the declared mapping and does not apply the map twice. The mapping comes from rapid games and is approximate, especially for blitz and bullet.
- The slice keeps all ten bands for bullet, blitz and rapid. The default is 600–799 rapid. Band and speed selections persist across the opening analysis board, courses and opponent prep. The exact number of games in the selected source cell is shown separately from the number of observed replies at the current position.
- The exporter walks up to the source's 16-ply limit, with up to 384 frequent positions per ply plus authored course positions and their legal solution prefixes. Candidate ranking gives 3× weight to replies from the 600–799 and 800–999 bands. Ranking determines which positions ship. Every shipped frequency is the original cell's count divided by **all** observed replies from that position in that cell, including pruned moves. These are reply occurrences, so repeated visits to a position in a game may count more than once.
- Minimum 30 occurrences per displayed population reply. The 16-ply frontier produced 513,646 moves across 121,100 position/cell rows and 5,342 distinct EPDs. At the same positions, a threshold of 100 would retain 271,827 moves; at plies 12–15 it would retain 15,772 of 49,720. Keeping those four plies adds 49,720 moves for late opening lines. All eligible authored positions in the six priority cells were retained. Eligible positions out of the 250 inspected were bullet 120/126, blitz 126/132, and rapid 119/124 for 600–799 / 800–999 respectively.
- Preselected source games in the priority cells were bullet 1,170,556 / 1,649,284, blitz 2,182,616 / 2,922,289, rapid 1,246,570 / 1,472,216. These are cell totals before position selection. For example, the rapid slice retains 3,603 positions in 600–799 and 4,169 positions in 800–999.
- The SQLite asset is **11,890,688 bytes** on disk and **4,230,718 bytes** in the standard ARM64 debug APK, whose total size is 56,176,927 bytes. APK inclusion gives immediate offline access for all 30 cells at approximately 4.23 MB of download overhead. The app copies the asset to its private no-backup directory on first use. SHA-256 of the exact bytes verified inside the APK is `577747e13027cd189a8493d5be64c02d2c89d817fde522a2da3a040dfc6212a5`. The app receives the asset through the signed APK.
- The build entry is `tools/explorer/build_slice.py`. With Python 3.11+ and python-chess installed, run `python tools/explorer/build_slice.py <source-sqlite> <new-output-sqlite>` from the worktree. The builder expects a new output path. Copy the resulting SQLite file to `app/src/main/assets/explorer/lichess-2026-11.sqlite` and verify the resulting APK asset. When the release owner merges and stages the next signed release, use the existing `tools/release/publish.ps1` workflow to publish its APK and update metadata. The bundled slice requires no separate GitHub asset. A release dry run, signing check, upload and publication were outside this job.

## Direct source checks

Queried the source replies by speed, band and canonical EPD. Compared the entire retained move list and the unpruned denominator to the actual APK asset. All 30 exact game totals matched the source samples table. SQLite integrity check passed.

| Cell | Position | Reply | Count / total | Percent |
|---|---|---|---:|---:|
| Rapid 600–799 | Start | e4 | 855,874 / 1,246,570 | 68.6583% |
| Rapid 800–999 | 1.e4 e5 2.Nf3 | Nc6 | 261,360 / 382,563 | 68.3182% |
| Blitz 600–799 | 1.d4 d5 | Bf4 | 71,454 / 266,466 | 26.8154% |
| Bullet 2000+ | 1.e4 c5 2.Nf3 d6 | d4 | 38,296 / 61,224 | 62.5506% |
| Rapid 600–799 | 1.e4 e5 2.Nf3 Nc6 3.Bc4 Bc5 4.c3 Nf6 5.d4 exd4 6.cxd4 Bb4+ 7.Nc3 Nxe4 8.O-O | Nxc3 | 74 / 131 | 56.4885% |
| Rapid 600–799 | 1.Nf3 d5 2.d4 or 1.d4 d5 2.Nf3 | Nc6 | 10,914 / 27,531 | 39.6426% |

## App and verification

- v0.5.1 already had a live Lichess client and coach adapter, an opening library built on the lesson board, and exact-move-order percentages for opponent archives. The offline lookup uses the chess core's existing transposition key. Both languages show the source, band, time class and counts. Arabic uses the Arabic percent glyph inside a left-to-right isolate in labels and rows.
- Engine and teaching arrows with no qualifying reply show a dash. The population list shows only retained moves. Opponent prep has distinct Lichess and opponent-game arrow modes, and the opponent list keeps its own exact-order counts. Opponent-game samples under ten replies show counts instead of percentages. Cached opponent games can reopen offline.
- `JAVA_HOME` was the specified JDK 17.0.21.1+2. `gradlew.bat --offline test :app:assembleDebug` passed with 1,776 test cases reported, zero failures or errors and six skips. The x86_64 emulator APK built with `-Pshah.engine.emulator=true`. The Arabic emulator used airplane mode and a synthetic local archive for opponent prep. The opening and course checks changed the band, played e4 and verified the 800–999 responses. The analysis board changed rapid to blitz and reloaded the correct source total. In prep the same position showed e4 at 68% of Lichess replies and 75% of the 16 fixture games after switching arrow source.

  Arabic screenshots are in `C:/projects/shah-wt/wave40-shots`: `01-opening-ar.png`, `02-course-replies-800-999-ar.png`, `03-prep-population-ar.png`, `04-prep-opponent-ar.png` and `05-analysis-board-ar.png`.
- Verification limits include rare and out-of-frontier positions, whose missing statistics are expected, calibration against actual Chess.com populations, a real opponent fetch, release signing, and the upgrade drill. The Lichess sample is a partial month. No private Chess.com population data is included.
