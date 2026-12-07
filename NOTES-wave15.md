# wave15/learn-player: Learn ladder and lesson player (BUILD-LIST P1 #14)

Off `main` @ 36f982c (v0.3.0). Not merged, not pushed, not tagged, not released.
Charter: R3 (courses), R7 (progress), R8 (no limits), R9 (no chesskey UI), R11 (AR/EN, light/dark, states).

## What is built

**Learn tab** (`feature/learn/LearnLadder.kt`, inside the existing hub):
- Stage chips S1–S5, course chips, one course path (done / current / later / not written yet) and the
  **"prove it in a real game"** node, plus per-track progress. Loading, error and empty states.
- A quiet suggestion line when his most frequent weakness points to a course.
- The earlier Learn content (from your games, review, memory, puzzles) stays below.

**Lesson player** (`LessonScreen.kt`, `LessonViewModel.kt`, route `lesson/{id}`):
- All formats: concept, find_move (multi-move, refutation lines), tap_squares, select_moves, choose, safe_or_not,
  find_plan, playout, guess_move, visualise, drill, and test lessons (no hints, first try only).
- Hint ladder, show-answer, resume at the next step, summary, next lesson, replay.
- Play-outs: king+Q/R/P v king is judged by an **exact tablebase computed on the phone** (`Tablebase.kt`, no data
  files); two rooks by the rules; other play-outs by Stockfish plus the board detectors.
- Steps flagged `drill.fsrs_card` become `LESSON` cards in "review your positions".

**No limits (R8):** nothing is per day or per time. Every written lesson can be opened ("Open it now" on a later one),
tests can be retaken at once, review-ahead is unchanged.

## Lesson count

**28 playable lessons, 21 of them in S1** (the map lists 71 for S1; the other 50 show "not written yet").

| course | lessons | source |
|---|---|---|
| S1.T1 safety check | 10 | curriculum job, copied unchanged |
| S1.E1 basic mates, king and pawn | 9 | curriculum job, copied unchanged |
| S1.C1.L07 flash positions | 1 | **written here** (to exercise `visualise`) |
| S1.M1.L01 Morphy 1858 | 1 | **written here** from the curriculum's sample (`guess_move`) |
| S3.S2 active pieces | 7 | curriculum job, copied unchanged |

Checks: `tools/content/validate_courses.py` (python-chess 1.11.2, Stockfish 19, depth 20 with a 4 s cap, depth
reached min 12 / median 20, local 3-piece Syzygy + Lichess tablebase for 4 positions) on exactly these files:
**356 PASS, 0 FAIL, 0 WARN, 31 INFO**. `CourseContentTest` repeats the rules-only checks on every build, and
`LessonViewModelTest` plays every lesson to the end with its own answers.

## For #15 (content)

- Add or extend `app/src/main/assets/courses/<course id>.json` (`shah.course/1`, the curriculum's schema). No code
  change; lesson ids must already be in `course-map.json`.
- Three additions to the schema: `visualise` tap rules `attacked_twice`, `attacked_by_square` (`from`);
  `guess_move` as a lesson step (`game`, `ask_plies`, `per_ply_explain`); `drill` as `{from_steps: ["lesson/step"]}`.
- Run the validator (usage in its header), then update the counts in `CourseContentTest.shippedLessonCount`.
- `course-map.json` in the app has Arabic titles for the 71 S1 lessons (50 of them written here), none for S2–S5
  lessons: in Arabic those courses show their chapter titles until written.
- S2+ play-outs with more material need no code; a tablebase opponent works only for the endings above.

## Data on upgrade

**No Room schema change, no migration** (still version 3). Lesson progress is one JSON value in the existing `kv`
table (`learn.lessons`). It is included in the learning backup as an optional `lessons` field (schema string
unchanged: older builds ignore it; older files restore as before). Tests: `LessonProgressTest`.

## One progress model (R7): what is wired

- Drill-flagged steps → FSRS cards with the grade from hints / retries / reveal.
- A finished lesson marks its first pattern "trained"; a finished course marks its proof pattern, so the existing
  "did it repeat?" verdicts decide the proof node.
- MEASURED facts `learn.course.<id>` reach the coach's `player_model` tool.
- **Not wired:** a per-step evidence log and the skill posteriors of PROGRESS-MODEL §3.2.

## Where I chose the charter over a spec (Miro to confirm)

1. CURRICULUM §2.2 says a failed test is retaken **after 48 h** with new items. R8 forbids time gating: retake is
   immediate, with the same items (there is no item pool).
2. FLOWS F4 / the learn render say a **stage opens only when proven in a real game**. Here the proof node is shown
   but locks nothing.
3. Play-outs keep their data's takeback allowance (2) inside one run; "start over" is unlimited outside tests.
4. The lesson header shows one segment per step with a phase word, not the render's fixed five
   (افهم · شوف · جرّب · العب · أثبت): the real lessons do not have five stages.
5. Lesson `minutes` are not shown anywhere.

## Not built

- Home "continue my course" tile (F4, one tap): it lives in `MajlisModel`, which wave14 owns.
- Nadeem sheet with lesson-step context; lesson voice button.
- Inserting his own game positions into queued lessons, and reordering lessons from his games (#15).
- AI-designed personal courses (separate roadmap line).

## Merge notes

Files outside `feature/learn` that wave14 could also touch: `ShahNavigation.kt` (Learn hub block, new `lesson`
route, one line in `PRACTICE`), `ShellRoutes.kt`, `Hubs.kt` (`LearnHub` slot), `AppContainer.kt`,
`feature/practice/CardReview*.kt`. `MajlisModel`, `ReviewModel` and the coach deep link were not touched.

## Test result

Offline JDK 17 `test :app:assembleDebug --rerun-tasks` on `e61910b` (only this file was added after it):
**exit 0, 201 result XMLs, 1439 cases, 0 failures, 0 errors, 6 skipped** (v0.3.0 was 1351; +88 = 44 new tests × debug
and release). Log: `C:\projects\shah-wt\wave15-test.log`. Two earlier attempts failed on a Windows file lock on a
`classes.jar` ("used by another process"); it passed after `gradlew --stop`.

Merge with `wave14/v031-fixes` @ `1d8f81f`: `git merge-tree` reports no conflicts. A throwaway export of the merge of
`9ae1cfe` (before the last Arabic-only commit) ran app, coach, designsystem and data debug tests: 568, 0 failures.

## Device check

AVD `chesskey16k` (arm64 APK under translation), screenshots in `C:\projects\shah-wt\wave15-shots`, AR and EN, light
and dark. Seen working: ladder and path, concept, tap squares, a wrong move answered by Stockfish, hint, show answer,
summary, next lesson unlocking, resume after force-stop, "open it now", tablebase play-out (refusal, takeback, reply),
engine play-out (clean move accepted, hung knight refused), visualise, model-game guess scored by the engine, a test
lesson opening without hints. Installing over the existing debug app kept its games. Crash buffer empty.

**One real bug only the device could show:** every lesson failed to open, because Android's regex engine rejects an
unescaped `}` that desktop Java accepts. Fixed in `495ea6a`. JVM tests cannot catch this class of error.

Most screenshots were taken before the last three small commits (review-count, Arabic wording, one lesson title); the
`ar-dark-01`, `-02` and `-06` shots are from the final code.

**The emulator was shared.** The wave14 worker was launching `shah://coach` on the same debug app while I first used it
(about 08:37–08:43). I installed my build over `io.miro.shah.debug` and force-stopped it in that window, so any wave14
emulator observation from then may be of my build or interrupted. I stopped, waited, and saw no other launches during
my later sessions. My install at 08:50 may also have replaced a wave14 build. The app theme (Dark), app language (en)
and night mode are back as found; the debug app now holds this branch's build and some lesson progress.

## Not verified

- On a device: select_moves, choose, safe_or_not, find_plan; a test played to the end; the two-rook, pawn-promotion,
  draw-holding and S3 "hold the advantage" play-outs; lesson cards inside "review your positions"; backup export and
  restore from the UI; large font; TalkBack; landscape; a real phone.
- `drill` steps: no bundled lesson uses one (unit test only).
- Upgrade drill from the signed v0.3.0 release (there is no schema change, but it has not been run).
- Tablebase build time on a phone (the first pawn ending builds three tables).
- The judging margins I chose for engine play-outs (30 cp below the goal for "hold"; 10 / 30 win-% points for "leave
  nothing loose") have not been tuned against real play.
- All Arabic is MSA and unread by Ali, including the 50 S1 titles, the two lessons written here and their
  explanations. The validator checks moves and quiz answers, not the prose.
