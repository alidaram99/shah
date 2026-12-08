# Wave 34 · Inline move explanations

Worktree C:\projects\shah-wt\wave34 on branch wave34/explain-inline, based on f5d4533 (v0.4.8). Covers R20 with the R16 perspective and R18 explanation depth.

## Changed places

- Lessons and own positions. LessonScreen, LessonViewModel, LessonState, LessonLab, LessonExplore, OwnPositions and the own-position reader in LearnViewModels now pass the judged move to the shared explainer. The card shows the idea, opponent's reply, plans, a thinking habit and replay controls. Own positions compare the recorded game move and lower-scoring engine candidates. Stored analysis can supply the best line, the tactic in that line and the actual game's refutation. A lesson try's Ask action retains its existing hint-credit behavior.
- Puzzles. PuzzleScreen and PuzzleViewModel render the feedback and Nadeem's response in the same card. Correct puzzle moves can use the verified solution while local analysis runs. Off-line attempts use the exploration engine and keep their existing variation tree.
- Review. ReviewScreen, CoachModeCards, ReviewExploreCard and ReviewViewModel open the response in place for the game summary, the current move, best-line playback, retries and free exploration. Review's existing main-board line playback remains available.
- Majlis and own-game training. MajlisScreen shows the deciding move's reasoning beside the board. The Learn and Openings coach bubbles in Hubs open inline answers. MomentTrainerScreen, MomentTrainerViewModel and TrainingModel display the explanation for the current try or reveal and carry the original game reference. The course catalog and ladder layout were outside this wave.
- Coach wiring. InlineCoach uses the chat's ShahCoachConversation through MainActivity. ShahNavigation removes the move cards' sheet callbacks. CoachAttachment carries the pre-move FEN, UCI, line, side, game and ply when available. TemplateChat reuses the existing verdict evidence. CoachAgent can expand it under the existing consent and grounding checks.
- Core wording and replay. CoachModel and MoveExplainer render check evasions, lower-scoring alternatives and the response after an error from legal lines. An immediately recaptured piece is no longer described as free. Inline response states and replay labels are localized in both strings_coach.xml files. The judged-move copy audit also covered strings_learn, strings_majlis, strings, strings_today, strings_me and strings_personal_course in both locales.
- InlineMoveFeedbackTest covers the deferral wording, both colours and locales, the reconstructed Kf8/Bd7 case and the lesson/puzzle Ask wiring. The test exercises the shared request handler using a fake conversation and checks the route call sites.

## Verification

- With the Chesskey toolchain JDK 17 and Android SDK, ran the command below. It exited 0. Across 241 JUnit reports, 1,732 tests were recorded. 1,726 passed, 6 were skipped, with 0 failures and 0 errors. The four new tests passed in both the debug and release unit suites. The build log is at C:\projects\shah-wt\wave34\app\build\reports\wave34-gradle.log.

  ```powershell
  .\gradlew.bat test assembleDebug --max-workers=4 --offline '-Pshah.skipSigning=true' '-Pshah.engine.emulator=true'
  ```

- Used the read-only chesskey16k AVD at emulator-5584 with ANDROID_AVD_HOME set to the toolchain's avd directory. Imported a one-move PGN reconstructed from the screenshot and set the fixture's ownership to Black and lesson progress to the own-position step. Stockfish analysed that fixture in Shah. The original full PGN was unavailable for this run.
- In Arabic on the rebuilt debug APK, played Kf8 in «أربع إجابات للتهديد» (lesson 5 of 10), read why it works before tapping Ask, then received Nadeem's answer in the same card without configuring an AI key. Stepped from Bd7 to Bxd7+ on the replay board.
- In the Arabic «من مبارياتي» puzzle flow, tried Bd7, saw the Bxd7+ refutation and received Nadeem's answer while the same puzzle stayed open. The first lesson smoke run exposed a replay-label formatting crash. Both locales now use string placeholders compatible with the UI formatter. Lesson and puzzle Ask passed on the rebuilt APK and the crash buffer was empty after both runs.

## Screenshots

- Correct verdict and explanation — C:\projects\shah-wt\wave34-shots\lesson-correct-ar.png
- Answer inside the lesson card — C:\projects\shah-wt\wave34-shots\lesson-ask-nadeem-ar.png
- Replay after Bxd7+ — C:\projects\shah-wt\wave34-shots\lesson-bd7-refutation-ar.png

## Verification limits

The device walkthrough covered Arabic in dark mode, the reconstructed lesson and the personal puzzle. English and both learner colours were checked in unit tests. Live AI provider behavior, physical phones, light mode, and a complete device walkthrough of Review, Majlis and all lesson/puzzle modes were outside this verification. The APK is a local debug build.
