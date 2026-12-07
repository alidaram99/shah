# wave18/lesson-freedom: freedom on the board in lessons (R15, R16, R17)

Off `main` @ 71c5ff5, worktree `C:\projects\shah-wt\wave18`. Not merged, not pushed, not tagged, not released.
No Gradle, manifest, Room schema or navigation change.

## What is built (lesson player only)

**Any move, either colour (R15)**
- Every lesson board takes moves at any time (tap-the-squares and hidden-pieces views excepted: use the button).
  The move the step asks for is the answer; any other move (the other colour, or after answering, or on a concept,
  quiz or model-game step) opens the free board with that move.
- **Try moves** opens the free board before or after answering, on every step with a board.
- A piece of the side **not** to move can be played too: the turn is passed once, and the card says so.
- Each move gets a class badge (the game analyzer's ten classes), an evaluation bar, "N for you", and words.
- **Engine replies: on/off** (on by default): it answers his moves; off, he moves both sides. **Play opponent's best /
  Play my best**, one move back / on / start of line, **Back to the lesson** (and the system back gesture).
- Opening it from a wrong try keeps the refutation as the line, so he can step back to before his move.
- It is a separate state. It never solves a step, grades a card, or moves the resume point (tested).

**Wrong tries**
- The move, the opponent's reply on the board, then one explanation: the course's own text when it has one, otherwise
  the class, evaluation and the coach explainer's "why" (the better move is withheld). A new try replaces it.
- Then Try again, Hint, Try moves, Opponent's arrows, Show the answer.
- Same for find-the-plan moves and failed play-outs (the refutation is now played on the board).
- **Narrower elsewhere:** a wrong pick in "play every check" steps gets the class and the why but no reply on the
  board. Model-game guesses and good play-out moves get no class badge on the lesson board (use the free board).
  Square and multiple-choice quizzes are not moves and are unchanged.
- I found no list of wrong moves in the lesson player at 71c5ff5 (the message was already replaced on each try), so
  the complaint about a growing list may be about another screen. A test now pins "one message, latest try only".

**Arrows (R17)**: his best = green; the opponent's best or expected reply = plum (new `ArrowKind.OpponentBest`, the
same hunk as wave17); the opponent's threat = dashed orange. A legend names them. They update each ply on the free
board. On the lesson board they appear after a find-the-move or plan answer and a failed play-out, and the
**Opponent's arrows** button keeps them on at any time.

**Perspective (R16)**
- "Your move (White)" / "Your opponent's move (Black)", and "your opponent" in replies and play-out messages.
- About 140 course texts rewritten (EN and AR) so neither side is called by its colour, except to tell him which one
  is his, and three texts about notation. `LessonPerspectiveTest` pins this for both colours.
- The shared sentence "The line gains N material points" did not say who gains; the lesson rewords it to the opponent.

## Choices for Miro to confirm

1. **His best move is not drawn at the step's own position until the step is done.** The free board offers
   **Show my best move**; using it before solving counts as help (credit at most 0.5, 0 in a test), like Ask Nadeem.
   Without this, the free board would give the answer and the spaced reviews would grade it as known.
   Opponent arrows never cost anything, even where the threat is close to the answer.
2. Opening the free board on a hidden-pieces step before answering counts like "Look again".
3. The class badge leaves the board when the reply captures that piece; the class stays in the card.

## Checks

- Offline JDK 17 `test :app:assembleDebug --rerun-tasks` on `87a467f` (only this file added after it): **exit 0,
  207 result XMLs, 1489 cases, 0 failures, 0 errors, 6 skipped** (wave16 reported 1461).
  Log: `C:\projects\shah-wt\wave18-test.log`.
- Two earlier full runs failed on a Windows lock on a `classes.jar`. It passed after stopping one idle Gradle daemon
  (PID 47108, whose log showed only wave15 and wave18 builds). I did not run `gradlew --stop`.
- Device: AVD `chesskey16k` (emulator-5554), debug app, lesson S1.T1.L01. wave17 runs its own AVD (`wave17`,
  emulator-5570), which I did not touch. Screenshots in `C:\projects\shah-wt\wave18-shots`:
  02–03 wrong try (Black) · 04 free board before answering (threat shown, his best hidden) · 05 engine reply, badge
  and the three arrows · 06 the opponent's turn · 07 an opponent move played by hand · 08 opponent's reply arrow after
  solving · 09–12 Arabic, playing Black. 00 is the emulator as found; 01 a concept step.
  Crash buffer empty. App language (`en`) is as found. The debug app now holds this build and the progress of
  S1.T1.L01 (left at step 4).

## Not verified

- On a device: play-outs (including the new refutation animation), model-game, select-moves, find-the-plan, quiz and
  hidden-pieces steps with the free board; tests; drag (I moved by tapping); the out-of-turn move; promotion; typed
  entry on the free board; light theme; large font; TalkBack; landscape; a real phone.
- **Speed.** On the emulator (arm64 under translation) the class and "why" arrive several seconds after the move; I
  waited 7–13 s before screenshots and did not time it. Not measured on a phone.
- **Quality of the engine "why".** It is the coach explainer's text. Without a named tactic it can quote a long line
  (see 02–03 and 05), and in Arabic that line wraps awkwardly. Shortening it is a `core/coach` change.
- The rewritten Arabic is MSA, written by me and not reread by anyone. `tools/content/validate_courses.py` was not
  rerun (only prose changed; `CourseContentTest` passes).
- Upgrade drill from the signed v0.3.0.

## Merge with wave17

`git merge-tree` of this branch (`87a467f`) with `wave17/board-freedom` @ 726656e reports no conflicts. A throwaway
export of that merged tree passed `testDebugUnitTest :core:coach:test :core:analysis:test :core:chess:test
:app:assembleDebug` (exit 0, 923 cases, 0 failures, 3 skipped; debug variants only, not run on a device).
wave17 still had uncommitted edits (`MoveExplainer.kt`, `PerspectiveTest.kt`) when I last looked, so check again.

Shared files touched here:
- `core/designsystem`: `ShahTokens.kt`, `Labels.kt`, `ArrowLegend.kt`, both `strings_designsystem.xml` (hunks copied
  from wave17, so they merge as one).
- `feature/today`: `ArrowType.OPPONENT` and its mapping (two lines).

Follow-ups once both are in:
1. **Nadeem from a lesson does not know his colour.** wave17 adds `CoachAttachment.studentSide`. Pass the lesson's
   orientation: give `LessonScreen.askNadeem` the side and set `studentSide` in the lesson route of
   `ShahNavigation.kt`. Until then Nadeem's no-key answer about a lesson position may not say "you" for Black.
2. **Review does not allow an out-of-turn move** (it passes only the side to move's legal moves). R15's example asks
   for either colour; `anyColourMoves` in `LessonExplore.kt` is the few lines that do it.
3. Two explore engines now exist (`LessonLab`/`LessonExplore` here, `ReviewExplore` there) with the same threat rule.
   Worth unifying later. The lesson uses its own short sentences for opponent moves; with wave17's explainer fixes it
   could use the explainer for those too.
