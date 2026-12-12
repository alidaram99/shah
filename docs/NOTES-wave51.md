# Wave 51 — Stage S2 content, part 1

P3 #21a adds the first five Stage S2 courses for the 900–1200 band. The branch is `wave51/s2-content-part1` and starts at `a313d2d`.

| Course asset under `app/src/main/assets/courses/` | Topic | Lessons |
| --- | --- | ---: |
| `S2.T1.json` | Tactics II | 16 |
| `S2.T2.json` | Combinations and mate patterns II | 13 |
| `S2.C1.json` | Thinking process | 11 |
| `S2.C2.json` | Calculation and visualisation I | 7 |
| `S2.S1.json` | Strategy basics | 10 |
| | **Total** | **57** |

`CourseContentTest` pins the per-course counts and the complete lesson order from the curriculum map. The bundled catalog now has 155 authored lessons, including 70 from S1.

## Content review

- Kept feedback bilingual and addressed to the player in both colours. Fixed inline safety explanations, inaccurate material counts, the overload example, and the annotations on the historical game.
- Rechecked FENs, setup moves, move order, solutions and refutations. The null-move question is a mental threat check. The learner still plays the board's legal side to move.
- The five assets contain no Prep population data, move frequencies or loading references. Validation used local Stockfish and made zero Lichess tablebase calls.
- S2.C1.L10 uses eight bundled practice positions. Its lesson title reflects that, and the course ladder reads the authored title. The curriculum map entry still uses the old wording. A test generated from the player's own games would require runtime work beyond this content update.

## Verification

- Offline Gradle 8.13 with JDK 17 completed `:app:test`. Debug and Release each passed 433 tests across 63 suites. Across both variants there were 866 tests, zero failures, zero errors and zero skips. `CourseContentTest` passed all nine checks in each variant.
- `tools/content/validate_courses.py` checked all 57 lessons, comprising 256 steps and 188 distinct FENs. Stockfish 19 used target depth 18 and a one-second cap per search. The median completed depth was 15. The final result was 1,486 passes, zero failures, zero warnings and 38 informational entries. The report covers engine-judged moves, scripted replies, legal refutations and quiz claims. The historical game is checked for legality and its prompted moves are evaluated as played.
- The Gradle log is at `C:\projects\shah-wt\wave51-full.log`. The final engine report is at `C:\projects\shah-wt\wave51-validation\final\VALIDATION-REPORT.md`.
