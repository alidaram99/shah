# Wave 38 · Interactive opening courses

Branch `wave38/opening-courses` starts at `4f23f2f` (v0.5.0). Work stayed in `C:\projects\shah-wt\wave38`. No version bump, push, or publication.

## What changed

- The Opening Library leads to five numbered, bilingual course ladders. Progress comes from the existing lesson records. Every lesson opens in any order, and a completed lesson opens again at the beginning.
- The seven existing lessons remain available. Fourteen new lessons add 15 guided positions and 67 annotated half-moves. Italian, London, Fried Liver, and the traps pack each have four lessons. Caro-Kann has five.
- Guided lines start on an interactive board. The learner can play either colour manually, follow the authored move, or return to the point where a variation diverged. The existing tree keeps sibling moves, verdicts, explanations, and evaluations for the active step. The plum arrow marks the opponent's intended course reply on the line and their engine reply during free exploration.
- Each guided move has a bilingual authored explanation. Free moves use the offline Stockfish and template coach path. The Fried Liver text now explains that either piece on d5 blocks the bishop's diagonal and that the fork works through the follow-up queen check.
- Lessons can save a line to «ذخيرتي» and start a recall drill from the same editor. Lines retain the learner's colour and the authored explanations attached to their recall moves.
- Three follow-ups landed separately after the opening courses passed the full suite. Restore preview and confirmation count lesson records and repertoire lines. Prep navigation can wrap buttons as units. The prep arrow legend identifies observed opponent moves and observed moves by the people they played.

## Verification

The opening-library fix list in the supplied STATUS is timestamped 2026-12-06 12:38. The 2026-12-07 opening-lesson entry records the Caro-Kann and Fried Liver perspective fixes. The existing lesson IDs and the bundled catalogue were preserved through the expansion.

- `gradlew.bat --offline --max-workers=4 test :app:assembleDebug -Pshah.engine.emulator=true -Pshah.skipSigning=true` passed. Gradle XML totals across modules and variants were **1,768 cases, 0 failures, 0 errors, 6 skipped**. The bundled lesson test played every lesson through completion. Full console log at `C:\projects\shah-wt\wave38\build\wave38-tests.log`. The app reports are in `C:\projects\shah-wt\wave38\app\build\reports\tests`.
- The opening-only validator ran with python-chess 1.11.2 and Stockfish 17.1 at target depth 19, capped at 1.5 seconds per search. It reported **195 passes, 0 failures, 0 warnings, 85 informational results**. A separate depth-16 replay checked **99 distinct legal position/move pairs**, including setups, guided moves, legal concept arrows, and scripted refutations. The annotations were reviewed against the positions and engine scores. Tactical assertions covered the Fried Liver blockade and fork, the Caro-Kann knight mate and defence, and the Blackburne pressure on f7. Reports are in `C:\projects\shah-wt\wave38\build\wave38-validation`.
- Arabic RTL walkthrough on an isolated read-only Android 16 emulator. Opened the library and a later Italian lesson with earlier lessons still incomplete. Played the Italian line with both colours, retained sibling c5 and e5 replies in the move list, saw the opponent reply arrow and inline verdicts, finished the lesson, saw the ladder update, and opened the completed lesson again. Saved the line and entered its repertoire drill, then recalled e4. In dark theme, opened the Caro-Kann trap as Black, played through the mate, continued to the defence, and saw the bishop recapture verdict. No AndroidRuntime fatal entries were present. Screenshots are in `C:\projects\shah-wt\wave38-shots`.

## Remaining scope

- The broader catalogue, model-game coverage, and the population-backed branches are still pending. These five courses use teaching examples and show no population frequencies.
- The variation tree is kept during its current lesson step. Saved course progress is at lesson and step boundaries. An unfinished variation tree does not survive leaving the step or reopening the lesson.
- The optional backup and prep changes passed build and unit verification. Their changed screens were outside the emulator walkthrough. The opening walkthrough sampled the Italian and Caro-Kann courses and the repertoire flow. There was no physical-device or release-upgrade test.
