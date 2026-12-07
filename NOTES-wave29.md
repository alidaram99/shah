# Wave 29 · Opening lessons

Branch `wave29/opening-lessons` starts at `8877245` (v0.4.5). The shared Opening Library route is available from Openings and Learn. It loads the five opening courses alongside the five-stage curriculum. The lessons reuse the lesson player, engine judging, free board and variation tree. Each ends in a practice position eligible for the existing spaced reviews.

## Lessons and evidence

| Lesson | Content checked |
| --- | --- |
| Italian · Develop and prepare the centre | Bishop development and the c3 plan against the bishop reply, defending e4 against the Two Knights, and castling from a supported centre. Checked both marked replies from the Italian root. |
| London · Build the triangle, watch b2 | Bishop development before e3, the c-pawn challenge and queen pressure on b2, the queen-trade branch, and the c3 practice position. |
| Fried Liver · Punish the recapture | The central block, the a5 knight sidestep, and the f7 fork with the queen check. The d5 recapture is presented as the mistake that permits the attack. |
| Fried Liver · Interrupt the attack | Black's central block, attacking the bishop from a5, blocking its check with c6, and recovering a pawn on c6 with tempo while remaining a pawn down. |
| Caro-Kann · Challenge the centre | The initial c-pawn preparation, Advance bishop development, Exchange recapture, and the Classical bishop attack with the knight's g3 reply. |
| Stop Scholar’s Mate | The two queen positions, the mating refutation of premature knight development, the pawn defence, and knight-block practice. |
| Recognise the Blackburne Shilling trap | Exchanging the advanced knight, the queen's attack on e5 and g2, castling practice, and the conditional mate line after White compounds the pawn capture. |

The academy's STATUS review is dated **2026-12-06 12:38** in the supplied file. The referenced personalisation and course-map JSON both parsed. The lesson catalogue uses the corrected opening IDs. Italian and Fried Liver use the short C50 and C55 foundations before the C57 sacrifice. The London lesson teaches the d5 setup without attaching the reference library's A48 code for a different move order. The trap pack contains Scholar’s Mate and Blackburne Shilling, so it carries no single ECO label. Existing personalisation and the external reference library needed no edits for this slice.

## Verification

- The existing course validator was updated to include opening assets in its discovery. Run `python tools/content/validate_courses.py <Stockfish.exe> <syzygy_dir> <directory containing OL.*.json> <output_dir> --depth 21 --timecap 2.5` for this slice. Stockfish 19 and python-chess 1.11.2 produced **113 passes, 0 failures, 0 warnings and 18 informational results** across 20 FENs. Searches reached depth 16–21 with a median of 20. This checks the guided moves against Stockfish, the setup and solution legality, bilingual fields and placeholders, and the two mating claims.
- An additional python-chess replay compared the lesson FENs against their setup histories. It scored 77 distinct position/move pairs with Stockfish 19 at depth 16, including the nine marked replies, setup histories, illustrative continuations and every scripted refutation ply. The rule-based board and engine findings were reviewed against both sets of prose.
- With `JAVA_HOME=%LOCALAPPDATA%\Chesskey\toolchain\jdk-17.0.21.1+2`, `gradlew.bat --offline --no-daemon test :app:assembleDebug` succeeded. Gradle XML totals were **1,642 test cases, 0 failures, 0 errors**. The bundled rules and perspective tests cover the new content.
- The debug APK was installed on the read-only `wave20` AVD session at `emulator-5580`. Both entry points and all seven lesson openings were exercised. The English Italian lesson accepted the guided moves and kept both explored replies with their own badges and evaluations. The Arabic Scholar lesson showed the mating refutation and accepted the retry and practice. After resuming in English, the finish screen showed a review position and Next Lesson opened Blackburne Shilling. The debug smoke run showed no AndroidRuntime fatal entries.
- Twelve screenshots in English and Arabic, including each catalogue theme, are in `C:\projects\shah-wt\wave29-shots`. The published `chesskey16k` AVD was left alone.

## Remaining scope

This starter library covers the seven lessons above. Further opening courses, model games, player-specific transfer positions, preparation and population-backed frequencies belong to later work. Practice here uses authored positions and the existing review mechanism. Free-board reply branches are created by playing moves and retained within the current lesson step through the existing variation tree. The wider library's ranking, mastery and repertoire features are outside this wave. The emulator smoke run did not play every line of every lesson end to end.
