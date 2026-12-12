# Wave 54 — Stage S2 content, part 2

P3 #21b completes the bundled Stage S2 curriculum for the 900–1200 band on **wave54/s2-content-part2**, based on **67afc66**. The five courses follow the curriculum map's lesson IDs and sequence. CourseContentTest pins the counts and order. The bundled catalog has 198 authored lessons, including 100 in S2.

| Asset under app/src/main/assets/courses/ | Course | Lessons | Steps | Validator passes | Informational checks |
| --- | --- | ---: | ---: | ---: | ---: |
| S2.E1.json | Pawn Endgames I | 9 | 24 | 59 | 15 |
| S2.E2.json | Rook Endgames I | 9 | 21 | 67 | 21 |
| S2.O1.json | First Repertoire | 11 | 25 | 101 | 45 |
| S2.P1.json | Practical II | 6 | 18 | 22 | 3 |
| S2.M1.json | Model Games II | 8 | 18 | 49 | 40 |
| | **Total** | **43** | **106** | **298** | **124** |

## Content decisions

- Move exercises and quizzes use bilingual explanations on the same card. Guided lines annotate every ply, and historical game exercises annotate every prompted move. The lessons identify demonstrations appended to the recorded Steinitz, Marshall and Rubinstein scores.
- Each move exercise, guided line and playout starts with the learner's colour matching the position's turn. Game prompts follow the learner's colour as the score advances.
- The repertoire teaches plans through the Italian, Caro–Kann and Queen's Gambit Declined, with guided alternatives, traps and spaced-review cards. The five assets contain zero population statistics or reply frequencies.
- S2.E2.L07–L08 use engine playouts because the bundled tablebase covers simpler material. Local Syzygy confirms the Lucena win and Philidor draw. The engine cards ask the learner to preserve the evaluation over eight turns. S2.E1 uses the on-device tablebase for its king-and-pawn playouts.
- S2.O1.L01 and L10 use a bundled reference repertoire and a worked first-deviation example. S2.M1.L05 uses a Shah training example for the rating band, and L06 teaches the own-game annotation routine using a worked position. Automatic selection from the learner's repertoire or games would require runtime work. The authored lesson titles describe the shipped exercises.

## Verification

- The offline app Debug unit suite passed on JDK 17.0.21.1+2. The XML reports count **433 tests across 63 suites**, zero failures, zero errors and zero skips. CourseContentTest passed all nine checks.
- tools/content/validate_courses.py ran with **Stockfish 19**, target depth 18 and a one-second cap per search, matching wave 51. Completed depths ranged from 11 to 18 with a median of 18. The validator checked **42 distinct FENs**, with **298 passes, zero failures, zero warnings and 124 informational checks**. It evaluated 17 prompted historical-game moves as played. The run provided local Syzygy WDL files for the pawn and rook material and made zero remote tablebase calls.
- A separate offline run replayed one eight-turn line from each rook playout at the lesson player's search limits. Local Syzygy returned a win throughout the Lucena line and a draw throughout the Philidor line. After each learner move, Stockfish stayed above the corresponding in-app evaluation threshold.
- The full validator report is at C:/projects/shah-wt/wave54/build/wave54/engine/VALIDATION-REPORT.md, with validation-results.json alongside it. The Gradle and supplemental audit logs are in C:/projects/shah-wt/wave54/build/wave54/ under gradle.log and audit.log. These are local build artifacts.

Game-score references used for the historical lessons include [Anderssen–Dufresne](https://www.chesshistory.com/winter/extra/evergreen.html), [Paulsen–Morphy](https://www.e2e4colchester.uk/blog/louis-paulsen-vs-paul-morphy/), [Steinitz–von Bardeleben](https://betterchess.co/games/steinitz-von-bardeleben-1895), [Levitsky–Marshall game from Marshall's Chess Swindles](https://www.chessage.com/books/chess-swindles/levitsky-vs-marshall-1912), [Greco's miniature](https://openpawn.org/famous-games/greco-nn-1620), and [Rotlewi–Rubinstein](https://www.chessage.com/famous-games/rubinsteins-immortal).
