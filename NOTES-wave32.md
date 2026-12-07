# Wave 32 · Repertoire and recall

Roadmap v0.5 P2 #17. Worktree `C:\projects\shah-wt\wave32`, branch `wave32/repertoire-drill`, base `3de76d6` (v0.4.6).

## What was built

- Openings → My repertoire groups move orders by the colour you play. You can build a line on a board, save it from the opening library, an opening lesson, the analysis board, or a game or legal variation in Review. Saved lines can be named, edited, removed, and drilled individually.
- The Majlis rail shows the number of due lines and opens recall directly. Recall plays the opponent's moves, accepts legal board moves, reveals the saved move on request, and shows a next review date at the end. Due dates order practice. “Drill more now” also selects a line when all reviews are ahead.
- A different legal move opens a variation. You can play either side in turn, return to recall, and select retained alternatives at that question. Stockfish and the existing Review judge supply evaluation, move class and coach detail, with verified lines available to step through on a board. Recall feedback uses an authored idea when attached to the saved move, or an available engine fact from Stockfish. The drill requires no network or paid model.
- FSRS grades a completed move order as one card. A miss or reveal sets the line's next due time to ten minutes and keeps the FSRS memory updates. A successful first recall moves the line to learning. A subsequent successful recall moves it to solid. The latest result for each saved line feeds the existing openings skill axis as drill evidence.
- Line data lives under a new key in the existing Room KV table, with the move order and FSRS state written in one transaction. Room schema 4 is unchanged. Changing the move order or colour resets recall for that line. Renaming keeps its schedule.
- Checked chesskey J4 and J6 in the feature map and `PersonalIntelligence.kt`. Review matches the deepest exact position for your colour, including transpositions and lines that start from a lesson position. The chip shows the real move number.

## Charter and spec differences

- Stopped the F6/prototype assumption that recalling the saved move always earns “Best.” A saved line can differ from engine preference. The drill acknowledges recall. Branch move classes come from engine analysis.
- Stopped the depth-1-only treatment for free variation explanations. R18 takes precedence there. The drill uses the existing full explanation and stepped lines when Stockfish supplies enough evidence. The recall prompt itself stays brief.
- BUILD-LIST refers to PRODUCT §B3. The supplied PRODUCT.md has numbered sections 1–7 and no §B3. Used its repertoire/drill screen rows and F6, COACH-MODE, FEATURE-MAP and the prototype for that detail.

## Verification

- `gradlew.bat test :app:assembleDebug --offline --max-workers=4` passed. The JUnit reports contained 1,690 cases, including 6 skipped, with 0 failures and 0 errors. Nine new test methods ran in both the debug and release suites. Coverage includes White and Black prompts, Arabic and English perspective, lesson idea import, FSRS transitions, transpositions, and persistence plus skill-profile integration.
- Ran the Android debug variant on AVD `chesskey16k`, using the existing `-Pshah.engine.emulator=true` flag for x86_64. In English/light as White, saved `e4 e5 Nf3`, tried `d4`, revealed `e4`, completed recall and started another line with zero due. In Arabic/dark as Black, saved `e4 c6`, observed White play `e4`, tried `e5`, revealed `c6`, and completed recall. Visually checked both reveal arrows and the side labels. The Arabic Majlis rail displayed 0 due and opened recall directly.
- Screenshots are in `C:\projects\shah-wt\wave32\screenshots-wave32`. Files beginning `en-light-` and `ar-dark-` cover the saved line, drill, off-line move, and reveal. The full build log is at `C:\projects\shah-wt\wave32-test.log`.
- The persistence test keeps an existing KV row through save, grade, edit and removal. The Room schema and existing data paths are unchanged. A data-rich upgrade from a release APK was outside the emulator walkthrough.

## Open limitations

- Authored lesson ideas explain the saved move where available. For other lines the drill can show a verified engine reply. Positions with neither source have recall guidance only.
- Variation trees in the drill live in the current session. Existing Review and lesson exploration keep their own behaviour.
- The learning-backup export format and chesskey import format have no repertoire mapping in this wave. Existing Shah user data remains in its original Room schema.
