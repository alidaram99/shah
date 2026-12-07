# Wave 25 · Keep tried branches

Worktree `C:\projects\shah-wt\wave25`, branch `wave25/keep-branches`, based on `05e4d70` (v0.4.1).

## Changes

- Review and Coach mode keep tried moves grouped by the starting game ply and position. Returning to the game shows the retained trees under the main move strip. Tapping a node reopens its position with available grades and evaluations. Trying another move adds a sibling. Coach and retry answers are retained even when the user leaves without playing a continuation.
- The lesson shows retained trees on the current step after **Back to the lesson**. Tapping a node restores the free board at that move. Branches live in the screen ViewModels and are cleared when the game screen is discarded or the lesson step changes. There is no on-disk branch storage or schema change.
- Capture descriptions omit “for free” because lack of an immediate recapture does not establish that the capture cost nothing. The fallback describes a verified immediate capture when the target is undefended or a cheaper piece takes it. In the reported Kh8 position the d8 rook defends e8, so the coach describes Nxe8 as a capture without calling the rook undefended. Development copy handles singular, dual and plural, the thinking habit names the search for the strongest reply, and the English glossary asks “What is a ‘loose piece’?”

## Verification

- JDK `17.0.21.1+2`, `gradlew --offline test :app:assembleDebug`. 227 result XMLs, 1,604 test cases, 1,598 passed, 6 skipped, zero failures or errors. Covers all five coach changes, Review returning to graded siblings, and lesson branch re-entry. Log at `C:\projects\shah-wt\wave25-verification.log`.
- AVD `chesskey16k` (`emulator-5554`). In-place debug install over the existing 0.4.0 debug app kept the SHA-256 hashes of `shah.db` and its WAL byte-for-byte before launch. The app subsequently opened existing game and lesson data. Hashes at `C:\projects\shah-wt\wave25-upgrade-before.txt` and `C:\projects\shah-wt\wave25-upgrade-after.txt`.
- Review in English and Arabic. From 3...Nd4, tried 4.Nxd4, returned, tried 4.Bxf7+, and returned again. Both moves remained visible with a class and an evaluation. Tapping Bxf7+ put the white bishop back on f7.
  - `C:\projects\shah-wt\wave25-shots\en-review-retained.png`
  - `C:\projects\shah-wt\wave25-shots\en-review-reentered.png`
  - `C:\projects\shah-wt\wave25-shots\ar-review-retained.png`
  - `C:\projects\shah-wt\wave25-shots\ar-review-reentered.png`
- Lesson in English and Arabic, step 3 of “Flash positions: look, then answer.” Tried 2...Nf6 and 2...Nc6 in separate free-board visits. Both graded siblings stayed visible after **Back to the lesson**. Tapping Nf6 reopened the free board with the black knight on f6.
  - `C:\projects\shah-wt\wave25-shots\en-lesson-retained.png`
  - `C:\projects\shah-wt\wave25-shots\en-lesson-reentered.png`
  - `C:\projects\shah-wt\wave25-shots\ar-lesson-retained.png`
  - `C:\projects\shah-wt\wave25-shots\ar-lesson-reentered.png`
- English Coach mode opened at 5.Nxf7. Played 6.h3 after passing Black's turn, returned to the game, and found h3 with its blunder grade and evaluation. Tapping it restored the white pawn on h3 and the same move row.
  - `C:\projects\shah-wt\wave25-shots\en-coach-before-try.png`
  - `C:\projects\shah-wt\wave25-shots\en-coach-retained.png`
  - `C:\projects\shah-wt\wave25-shots\en-coach-reentered.png`
- The same Coach-mode sequence passed in Arabic, with the retained h3 showing خطأ فادح and an evaluation. Tapping the row restored the white pawn on h3.
  - `C:\projects\shah-wt\wave25-shots\ar-coach-before-try.png`
  - `C:\projects\shah-wt\wave25-shots\ar-coach-retained.png`
  - `C:\projects\shah-wt\wave25-shots\ar-coach-reentered.png`

The debug APK is at `C:\projects\shah-wt\wave25\app\build\outputs\apk\debug\app-debug.apk`.

## Verification limits

- Emulator coverage used dark theme and one fixture per flow. Light theme, physical devices and other lesson types were outside the emulator checks. The five wording changes were verified by unit tests.
- The upgrade drill covered the debug package. A production-signed v0.4.1 upgrade, the in-app updater and the with-key coach path were outside this check.
- Saved branches are scoped to the open game screen or current lesson step. Reopening either from scratch starts with an empty tree.
