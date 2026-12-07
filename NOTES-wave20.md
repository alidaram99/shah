# wave20/release-v040: Shah 0.4.0 prepared and gated

Off `main` @ 55c4688, worktree `C:\projects\shah-wt\wave20`. **Not merged, not pushed, not tagged, not published.**

## Verdict: GO for Miro's review. Not publishable until gate (c) and (d) are done

| CHARTER §3.6 gate | state |
|---|---|
| (a) tests green | done |
| (b) emulator AR+EN, light+dark, no crash | done |
| (c) Miro has looked at the screens | **open (Miro)** |
| (d) لمسة compared them with `design-majlis` renders | **open (لمسة)**, not done here |
| (e) upgrade drill from v0.3.0 | done |
| (f) CHANGELOG ar+en | done |

I found no blocker. Read "Found, not fixed" before deciding.

## Commits

Code head **`18dc633`** (only this file is added after it):

- `7bd8a2c` R15: while "tap the piece" waits, a tap still answers and dragging a legal move of either colour opens
  free exploration. The transparent tap layer that swallowed drags is gone; `ChessBoard(onSquareTap=…)` reports taps
  (also a held tap, keyboard, TalkBack). Version 0.4.0 (5), CHANGELOG.
- `36126eb` R16, found on the emulator: "Explain this position" from a Black-side lesson opened with "White is
  winning". It now says "Your opponent is winning" / «خصمك فائز».
- `18dc633` R16: the same answer on a checkmate or stalemate position (found by reading the code, tested, not seen on
  a device). Changelog: "always speaks to you" reworded without "always".

## Tests

- Offline JDK 17 `test :app:assembleDebug --rerun-tasks` on `18dc633`: **exit 0, 215 result XMLs, 1555 cases,
  0 failures, 0 errors, 6 skipped** (wave19: 1547). Log: `C:\projects\shah-wt\wave20-test.log`.
- New: `ReviewExploreTest` +2 (tap answers; drag of either colour explores), `PerspectiveTest` +2.
- `BoardInstrumentedTest` on the emulator: **4 of 4** (one new: quick tap, held tap and put-back drag answer; a real
  drag moves). Run at `36126eb`; the board code is the same in `18dc633`.
- The forced run failed three times with the Windows lock on a `classes.jar`. Each time I stopped only the Gradle
  daemon whose log showed wave19/wave20 builds. No `gradlew --stop`. A wave22 daemon was left running.

## Signed APK

- `C:\projects\shah-wt\wave20\dist\v0.4.0\shah.apk` (with `update.json`, `SOURCE.txt`, `RELEASE-NOTES.md`)
- `io.miro.shah` **0.4.0 (5)**, arm64-v8a, 43,954,366 bytes
- SHA-256 `8c5c2d98c16bd37ab7a4fca1b0ba03261536e13533731c93bcb79169ff38dfcb`
- apksigner: v2+v3, one signer, `798662f530c3a5ed42bd1df9072c8b59162a552b248d63361a8c068087c771f3` = the pinned
  certificate = the published v0.3.0's.
- Built with `publish.ps1 -DryRun` (log `C:\projects\shah-wt\wave20-release-dryrun.log`). One warning: the commit is
  not on GitHub yet.
- **`publish.ps1` rebuilds**, so the published file will have a different hash from the one drilled here.

### Private data

- **There is no Chess.com release guard on `main`.** It exists only on the unmerged `wave6/opponent-prep` (with the
  explorer), so it could not be run on this branch.
- Instead: `publish.ps1`'s secret guard passed, and the APK holds only course JSON, the NNUE net, the Lichess puzzle
  CSV, `ideas.json` and baseline profiles as assets. No SQLite file, no explorer/chesscom/crawl entry.
- The guard must arrive with the explorer when that branch is merged.

## Upgrade drill: PASS

Emulator AVD `wave20` (android-36 x86_64, arm64 under translation). Published v0.3.0 downloaded from GitHub
(SHA-256 matches its `update.json`), installed fresh, then the final APK installed over it (`adb install -r`).

| created in 0.3.0 | after 0.4.0 |
|---|---|
| 2 imported, analysed games | both listed; opponent now named correctly (0.3.0 showed "vs Tester") |
| 1 puzzle attempt (estimate 800 → 789) | next attempt shows 789 → 788 |
| Dark theme (phone light), reduce motion | kept |
| Walnut board, evaluation number on | kept |

Crash buffer empty. **v0.3.0 has no lesson player**, so "finish part of a lesson" could not be done before the
upgrade; the puzzle attempt stood in. Lesson progress surviving an app restart was checked on 0.4.0.

## Emulator pass

Screenshots in `C:\projects\shah-wt\wave20-shots`:

- `matrix\` (APK of `36126eb`): for en/ar × light/dark, `1` home, `2` learn ladder, `3`–`4` lesson wrong try,
  `5` lesson free board with the other colour, `6` report, `7` coach ASK, `8` ASK drag exploring, `9` Review with
  opponent arrows. `10`–`12`: Black-side wrong try, Nadeem knows the colour, correct tap on ASK.
- `upgrade-drill-final\` (final APK): the drill, plus an ASK drag and a lesson smoke test.
- `first-build\` (APK of `7bd8a2c`): earlier walk-through, including a second wrong try replacing the first message,
  both colours dragged during ASK, and the update screen.

Crash buffer empty after each pass. The last log check showed no ANR or fatal signal for the final build.

**Update sheet: not reachable.** The latest published version is 0.3.0, so 0.4.0 shows "Shah is up to date."

## Found, not fixed (Miro decides)

1. **Iraqi wording on the default Arabic home**, with the dialect option off (R14): `majlis_preparing_line`,
   `majlis_line_game`, `majlis_line_clean` in `values-ar/strings_majlis.xml`. Unchanged since the published 0.3.0.
2. **The engine's answers vary between runs** on the same lesson position: Bxf7+ said "You lose 3 points" once and
   "2 points" in later runs, with the same four moves shown; the tried a6 was "Inaccuracy" or "Mistake"; the orange
   threat arrow was there in some runs and missing in others. Likely the time-limited search; not investigated.
3. Review's text for the opponent's great move reads "Your opponent played a free piece: …", which is odd English.
4. Nadeem's no-key position answer still quotes a very long "likely continuation" (noted in wave19).
5. Release gap: no private-data guard on `main` (above).

## Not verified

- A real phone (S25), and engine speed on it.
- The in-app update from 0.3.0 to 0.4.0 (download, signer check, install): only possible once published.
- Upgrade with a linked Chess.com account, an AI key, review/memory cards, backups or a non-default language.
- On a device: ASK with the board flipped, promotion by drag during ASK, the check case, typed move entry, large
  font, TalkBack, landscape, the Iraqi option.
- Lesson formats other than concept, tap-squares and find-the-move; Play; Openings.
- The new Arabic (changelog, verdict and mate sentences) is MSA written by me, not reread by anyone.

## Left on the machine

AVD `wave20` (stopped), `C:\projects\shah-wt\wave20-upgrade\published-v030\`. The other emulators and the Lichess
python build were not touched.
