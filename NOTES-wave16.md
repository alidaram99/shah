# wave16/learn-s1: Stage 1 content and the three Learn gaps

Off `main` @ 0e77343, worktree `C:\projects\shah-wt\wave16`. Not merged, not pushed, not tagged, not released.
Charter: R3 (courses), R7 (progress), R8 (no limits), R9 (no chesskey UI), R11 (AR/EN, states).
No Gradle, manifest or Room schema change.

## Lessons: S1 is 70 of 71 (was 21)

| course | now | new here |
|---|---|---|
| S1.C1 board vision | 8 / 8 | 7 |
| S1.T1 safety check | 10 / 10 | 0 |
| S1.O1 opening principles | 10 / 10 | 10 |
| S1.T2 basic tactics (fork, pin, skewer) | 12 / 12 | 12 |
| S1.T3 mate patterns | 10 / 10 | 10 |
| S1.E1 basic mates, king and pawn | 9 / 9 | 0 |
| S1.P1 how to play a game | 6 / 6 | 6 |
| S1.M1 model games | 5 / 6 | 4 |

**Not written: S1.M1.L06 "Your best win, replayed with Nadeem".** It is a lesson built from his own game, so it needs
code that makes a lesson at run time. I did not write a generic text under that title. It shows "not written yet".

Sources: tactics and mate puzzles are CC0 Lichess puzzles (each step keeps its `source`), other positions are my own
or standard opening lines. Model games are old public-domain scores. The Légal game is presented as traditionally
credited, and the lesson says the exact record is not certain. No Chess.com or paid course content was used.

## The gaps

1. **"Continue my course" tile** on the Majlis home: first tile in "Nadeem suggests next", one tap, resumes at the
   saved step. It picks the half-done lesson, else the next one in the course he last used, else the course his games
   point to. Also shown on the empty home (no games).
2. **Nadeem inside a lesson**: "Ask Nadeem" on every step opens the sheet with the board position attached. Checked
   with no AI key, EN and AR: "Explain this position" gives the engine's verdict and line.
3. **His own positions**: a lesson that asks for moves ends with one of his analysed mistakes (blunder, mistake or
   miss) that matches the lesson's pattern. Newest first, rotated by lesson number. Not in tests or model games. No
   extra review card (his moments already have their own).

## Choices for Miro to confirm

- **Asking Nadeem before solving a step counts as help** (credit at most 0.5; in a test the step is not a first try).
  Nothing is blocked or hidden. If this reads as a limit under R8, delete `askedCoach` in `LessonViewModel`.
- A learner with no history and no known weakness now lands on S1.C1 (first on the map), not S1.T1. With a
  HANGING_PIECE weakness he still lands on S1.T1.
- S1.P1.L04 (the "stop after two losses" lesson) states that it is his own rule and the app never blocks anything.

## Format additions (also in the validator)

- Answer rules `attacked`, `undefended`, `attacks_from`.
- `accept.rule.judge = "exact"`: only the written move counts (the notation lesson). The validator checks legality
  only for these steps, not move quality.

## Checks

- **Validator**, all bundled courses: **1359 PASS, 0 FAIL, 0 WARN, 171 INFO** (Stockfish 19, target depth 20, 3 s cap,
  depth reached min 11 / median 19; local 3-piece Syzygy + Lichess tablebase). Searches are cached from the runs made
  while writing. Report: `C:\projects\shah-wt\wave16-validation.md`.
- **Prose** is not checked by the validator. I reread it while writing, then two independent reviewer agents reread
  every new lesson against the positions. They found 20 errors (for example "Rc8 mates" when it only checks, and an
  absolute pin described as unable to move at all). All were corrected; the corrections were validated but not given a
  second independent reread.
- **Tests**: offline JDK 17 `test :app:assembleDebug --rerun-tasks` on `f0589df` (only this file added after it): **exit 0,
  203 result XMLs, 1461 cases, 0 failures, 0 errors, 6 skipped** (main had 1449; +12 = 6 new tests × debug and release).
  Log: `C:\projects\shah-wt\wave16-test.log`.

## Device check (AVD chesskey16k, debug app)

Screenshots: `C:\projects\shah-wt\wave16-shots`.

Seen working: home tile and resume; Ask Nadeem and its no-key answer (EN, AR); select moves; multiple choice (wrong,
retry, right); find the plan; safe or not; a full test played to the end (S1.C1.L08, 6 of 6); a lesson card inside
"review your positions" including its second move; exact-move refusal in AR (RTL); an own-game position at the end of
S1.O1.L03 and the lesson summary.

**One crash found only on the device and fixed:** the new home tile used `%d` while `tr()` passes numbers as strings,
so the home crashed. Fixed; `CourseContentTest` now rejects `%d` in the Learn and Majlis string files.

The app language was set back to `en`. The debug app keeps this build, some lesson progress and reviewed cards.

## Not verified

- Arabic is MSA, not Iraqi, and unread by Ali.
- On a device: the new play-outs (S1.T3.L05 queen mate, S1.O1.L06 and L10, S1.P1.L02), the four new model games, the
  tile on the empty home, light theme, large font, TalkBack, landscape, a real phone.
- Nadeem inside a lesson **with** an AI key.
- Own-game positions against his real games (the emulator holds test games).
- Whether the lessons are pitched right for him: no human has played through them.
- Upgrade drill from the signed v0.3.0.
- Historical names and dates of the model games are from memory, not checked against a database.
- The S1.T2.L12 and S1.T3.L10 tests have one fixed set of items, and their feedback only names the move.

The authoring scripts are outside the repo, in
`C:\Users\PREDATOR\AppData\Local\mirokey\default\work\f4f0792a2e814831ac1e5dae506b9123\author`. The course JSON is the
source of truth.
