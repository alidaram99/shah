# wave24/release-v041: Shah 0.4.1 prepared and gated

Off `main` @ `5386add`, worktree `C:\projects\shah-wt\wave24`. **Not merged, not pushed, not tagged, not published.**

## Verdict: the build passes; one decision before publishing

Tests, signed dry run and upgrade drill pass. Gates (c) and (d) are open. **I recommend fixing finding 1 below first**:
the new "Plan" row, new in 0.4.1, can tell a side to castle when the expected reply removes that right. Not fixed
here (the job was to report coach text).

| CHARTER §3.6 gate | state | evidence |
|---|---|---|
| (a) tests green | **PASS** | 223 result XMLs, 1588 cases, 0 failures, 0 errors, 6 skipped |
| (b) emulator AR+EN, light+dark, no crash | **PASS** (Review + lesson only) | `wave24-shots\after-041` |
| (c) Miro has looked at the screens | **OPEN (Miro)** | |
| (d) لمسة compared them with `design-majlis` | **OPEN (لمسة)**, not done here | |
| (e) upgrade drill from v0.4.0 | **PASS** | below |
| (f) CHANGELOG ar+en | **PASS** | 5 + 5 bullets; the dry run parsed them |

## Commits

- `73f4653` version **0.4.1 (6)** and changelog. 0.4.0 is published as code 5, and `publish.ps1` refuses a code that
  is not above it.
- `9312eb5` changelog wording. This is the commit the dry-run APK was built from.
- After it, only this file is added.

## Changelog check against `v0.4.0..main`

- Branch bullet: narrowed. Branches live only while exploring; "Back to game / lesson" clears them (code, and seen
  in Review in two runs).
- Layered explanation, lesson board stays visible, variation list follows the selection: match waves 22 and 23.
- Added: the check-position fix. v0.4.0 has the same faulty `hanging` code and the "saves …, which was loose"
  sentence. Confirmed by reading the code; not reproduced on a 0.4.0 screen (its Kh8 lesson card does not show it).
- Added: mate threats no longer reported as "997 points" (`docs/wave22/coach-depth-audit-before.md`).
- No "known limits" bullet (0.4.0 had one) and the list is at the 5-bullet maximum.

## Tests

`gradlew --no-daemon --offline test :app:assembleDebug --rerun-tasks` with JDK 17 on `73f4653`: exit 0, 359 tasks
executed. Log `C:\projects\shah-wt\wave24-test.log`. `9312eb5` changes only `CHANGELOG.md`; the dry run on it ran
`testDebugUnitTest` again, green.

## Signed dry run: PASS

`pwsh tools/release/publish.ps1 -DryRun`, log `C:\projects\shah-wt\wave24-release-dryrun.log`. The signing file was
read only by Gradle.

- APK `C:\projects\shah-wt\wave24\dist\v0.4.1\shah.apk` (with `update.json`, `SOURCE.txt`, `RELEASE-NOTES.md`)
- `io.miro.shah` 0.4.1 (6), arm64-v8a, 43,994,534 bytes
- SHA-256 `617f5305a717a863022a9b3965357983e29834fbb46a53e67d36b4a148b047e1`
- v2+v3, one signer, `798662f530c3a5ed42bd1df9072c8b59162a552b248d63361a8c068087c771f3` = pinned = published v0.4.0
- One warning: the commit is not on GitHub yet.
- Private data: `main` still has no release guard (wave20). The secret guard passed. Assets are courses, NNUE,
  puzzles, `ideas.json` and baseline profiles. The one `.pgn` in the APK is the ECO opening list, byte-identical in
  v0.4.0.

## Upgrade drill: PASS

AVD `chesskey16k` (`emulator-5554`, x86_64, 16 KB pages, arm64 under translation, airplane mode). Published v0.4.0
downloaded from GitHub (SHA-256 `c8649c9c…48b9`, same signer), installed fresh, data created, then
`adb install -r` of the APK above.

| created in 0.4.0 | after 0.4.1 |
|---|---|
| 3 PGN games, all analysed (60 moves, 2 moments, 2 review cards) | all there; game 1 still 51.3 / 86.1 |
| Lesson «القطعة السائبة», stopped at step 4 of 6 | resumes at step 4 |
| 1 puzzle attempt (800 → 789) | next shows 789 → 788 |
| Arabic, light theme, reduce motion, walnut board, eval number | all kept |

- Database right after install, before first launch: every table hash, both preference files and the original PGN are
  identical (`wave24-upgrade\fingerprint-1-on-040.txt` vs `-2-after-install.txt`). `integrity_check` ok, schema 3.
- After first launch only `android_metadata` (locale) and `kv` hashes differ (`-3-after-launch.txt`); `kv` keeps its
  4 rows, lesson progress intact.
- Crash buffer empty; no ANR, fatal signal or dropbox crash from just before the upgrade to the end.

## On the upgraded build

- Review at 3...Nd4: `Nxd4` and `Bxf7+` kept as siblings, both graded; selecting a sibling updates the explanation.
- Lesson Kh8: "What Kh8 does: gets out of check." **No claim that d5 or e7 are saved**, in the card or any expanded
  row (AR and EN).
- Matrix: AR light, EN dark (expanded rows); AR dark, EN light (collapsed).

Screenshots: `C:\projects\shah-wt\wave24-shots` (`before-040\` includes the 0.4.0 Kh8 card; `after-041\`).

## Coach text: chess-wrong or engine-speak (reported, not fixed)

Chess-wrong:

1. **Castling after the king must move** (Review, `4. Bxf7+`, AR and EN; `after-041\05-…`, `14-…`). "After 4... Kxf7
   … Your opponent's natural plan: get the king on e8 to safety by castling." After Kxf7 Black can never castle.
   Cause: `MoveExplainer.kt` ~517-548 reads plans and castling rights from the position **before** the expected reply.
   Small fix: use the position after the reply. New in 0.4.1.
2. **"In quiet positions, pick 2–3 candidate moves…"** shown when Black is in check (lesson Kh8) and for a checking
   sacrifice (Bxf7+). It is the fallback at `MoveExplainer.kt` ~811. In check the habit should be: capture the
   checker, block, or move, and compare all three.
3. **"The tactical cause is unverified: no single trick explains it"** (AR, lesson Kh8) when the cause is plain: Kh8
   does not take the checking knight, which then takes the rook.
4. "Kxf7: takes your bishop on f7 **for free**": it is a recapture; the bishop had just taken a pawn.

Unstable (same move, fresh runs):

- Kh8 material loss read 7 points in most runs and 11 in two. Not language-dependent: 4 more runs per language all
  said 7. The row set also changes with it.
- Bxf7+ was "Mistake" (−0.7, −0.9) in most runs and "Blunder" (−1.3) in one.
- In the 11-point runs the card shows −6.9 beside "you lose 11 points", which reads as a contradiction.

Wording:

- «أقوى رد لـخصمك»: stray tatweel, should be «لخصمك».
- «ما زالت 2 من الأحصنة والأفيال» / "2 knights and bishops are still on their first squares": say «قطعتان خفيفتان» /
  name the pieces.
- "Here, after Kh8, **that check** finds 19. Nxe8": "check" reads as a chess check.
- "What is “loose piece”?": missing "a".
- AR rows: no full stop after a quoted line ending in «…», so the next sentence runs into it.
- Report summary «هذه النقلة تسمح لخصمك بقطعة مجانية» is unnatural Arabic (also in 0.4.0).

## Other things found (all also in 0.4.0)

- **PGN import without an account assumes you were White.** Game 3 has "Tester" as Black; the app lists it as
  "vs Tester" and praises the other side's play as yours (R16).
- Iraqi wording on the default Arabic home with the dialect off (R14; wave20 finding 1).
- First puzzle open after a fresh 0.4.0 install showed "loading" for 30 s or more on the emulator.

## Not verified

- A real phone, and engine speed on it.
- The in-app update 0.4.0 → 0.4.1 (download, signer check, install): needs the release.
- The file that will be published: `publish.ps1` rebuilds, so its hash will differ from the drilled APK.
- On this build: Coach mode (including its branches), lesson free-board branches, the Nadeem sheet, the home
  "most costly move" card, large font, TalkBack, landscape, Iraqi option, Play, Openings.
- Upgrade with a linked Chess.com account, an AI key, backups, or from a version older than 0.4.0.
- The with-key (LLM) coach path.
- The new Arabic changelog lines are MSA written by me, not reread by anyone else.

## Publish (only after Miro's go, gates c and d)

```powershell
cd C:\projects\shah
git merge --ff-only wave24/release-v041
git push origin main
pwsh -NoProfile -File tools\release\publish.ps1
```

`publish.ps1` creates the `v0.4.1` tag and release itself. If `main` has moved, the fast-forward fails: merge, rerun
the full test, then publish.

## Left on the machine

- `chesskey16k`: the previous `io.miro.shah` install (the published 0.4.0) was **uninstalled** for a clean drill; its
  database and original PGNs are saved in `wave24-upgrade\prior-install-data.tar` (preferences not copied). It now
  has the 0.4.1 dry-run build with the drill data, app language English. `io.miro.shah.debug` was not touched.
- Drill scripts in `C:\projects\shah-wt\wave24-tools`.
