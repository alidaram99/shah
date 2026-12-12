# Wave 58 — Stage S3 content, part 1

The 1200–1500 ladder gains 49 bilingual lessons in the curriculum's order. The bundled catalog has 247 authored lessons, including 56 in S3.

| Asset under `app/src/main/assets/courses/` | Course | Lessons | Steps |
| --- | --- | ---: | ---: |
| `S3.T1.json` | Tactics III and defence | 13 | 39 |
| `S3.C1.json` | Calculation II | 12 | 38 |
| `S3.S1.json` | Pawn structures I | 13 | 39 |
| `S3.S3.json` | King safety and attack | 11 | 33 |
| | **Total** | **49** | **149** |

- The existing course map already registered all four courses. Its S3.C1.L12 entry now reads **Missed lines: worked examples**, matching the authored lesson. The two fixed examples teach the missed-line review method without requiring the learner's game history. S3.C1.L11 uses a self-timed 30-second target and allows unlimited review.
- The lessons address the learner as the player and use the board's side to move for its orientation. Move exercises explain the intended continuation on the lesson card. Guided lines explain each ply, and four selected wrong moves have authored refutations. The four assets contain no Prep population data.
- `CourseContentTest.kt` pins the per-course counts, lesson order, side to move and bilingual explanations. The `LearnModelTest.kt` resume fixture completes the now-bundled S3.C1 prerequisite of S3.S2 before testing course selection.
- The recorded excerpts use the game scores for [Morphy's Opera Game](https://www.chesscenter.net/files/NotationANOperaHse.pdf#page=2) and [Botvinnik–Vidmar, Nottingham 1936](https://historicchessgames.com/games/nottingham-1936-botvinnik-vidmar-3/).

## Verification

- `tools/content/validate_courses.py` checked **54 distinct FENs** with Stockfish 19 at target depth 18 and a one-second cap. The minimum completed depth was 10, with a median of 18 across 368 searches. The result was **375 passes, 0 failures, 0 warnings and 143 informational checks**, with zero remote tablebase calls.

| Course | Passes | Informational checks |
| --- | ---: | ---: |
| S3.T1 | 103 | 31 |
| S3.C1 | 101 | 31 |
| S3.S1 | 100 | 56 |
| S3.S3 | 71 | 25 |

- The companion audit checked the factual quiz positions and replayed the visualisation line with Stockfish. The stock validator machine-checks supported claims and option counts. Choices about reasoning habits were reviewed as teaching text. Local Syzygy confirmed the wrong-bishop fortress draw and the winning king-and-pawn quiz. The bare-kings draw was checked as a terminal position.
- All four engine playouts reached their goal in a sample replay using the app's search limits. The calculation playout ended in mate. The other replays met their evaluation thresholds through the final learner turn. These replays cover one line per position. The app evaluates other legal branches at play time.
- The offline JDK 17.0.21.1 run of `gradlew.bat --offline test :app:assembleDebug` passed. Gradle XML reports contain **2,115 test cases across 292 suites**, with **2,109 passed, 0 failures, 0 errors and 6 skipped**. The skips were the existing live-source and real-bundle smoke tests in both variants. An explicit rerun of the app tests checked the final asset files in Debug and Release. Each variant passed 443 tests across 66 suites, including 10 `CourseContentTest` checks.
- The four course assets and course map packaged in `app/build/outputs/apk/debug/app-debug.apk` match the source bytes. Emulator rendering and on-device engine performance were outside this verification.

Reports are under `C:/projects/shah-wt/wave58/build/wave58/`. See `engine-final/VALIDATION-REPORT.md`, `engine-final/validation-results.json`, `audit.log`, `gradle.log` and `app-test-rerun.log`. The additional [Syzygy WDL file](https://tablebase.lichess.ovh/tables/standard/3-4-5-wdl/KBPvK.rtbw) was downloaded for local validation and is outside the shipped assets.
