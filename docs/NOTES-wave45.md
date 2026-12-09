# NOTES — wave45 (R21 Strict Side-to-Move Enforcement + R22 Prep-Only Lichess Population DB Separation)

Branch: `wave45/turn-and-prep-separation` (worktree `C:\projects\shah-wt\wave45`, branched from `main` `dc55d70`)
Scope: `:core:designsystem` (board interaction) and `:app` (`LessonScreen`, `LessonViewModel`, `LessonExplore`, `RepertoireScreen`, `PrepStudy`, `ReviewScreen`, `ReviewViewModel`, `ReviewExplore`, `AnalysisBoard`, `PuzzleViewModel`, `MomentTrainerScreen`). Untouched: `feature/play` and `:core:data`.

## Part 1 — R21 (Strict side-to-move enforcement)
1. **Board layer (`:core:designsystem`)**:
   - `BoardModel.kt`: added `val allowOutOfTurn: Boolean = false` and `BoardInteraction.canMove(side, sideToMove)` enforcing `side in movableSides && (allowOutOfTurn || side == sideToMove)`.
   - `ChessBoardState.kt`: enforced `interaction.canMove(piece.side, position.sideToMove)` across `canPickUp`, `tap`, `startDrag`, `endDrag`, `commit`, and `choosePromotion`, preventing tap, drag, or promotion paths from bypassing turn/side checks even if interaction tightens mid-gesture.
   - `ChessBoard.kt`: enforced `interaction.canMove` for highlighted legal target squares, drag completion, promotion resolution, and TalkBack square semantics (`BoardSquaresSemantics`).
2. **App layer (`:app`)**:
   - Deleted `AnyColourMoves.kt` (`anyColourMoves`, `anyColourProvider`, `anyColourMove`), which previously injected `Rules.nullMove` moves and caused implicit out-of-turn / consecutive same-colour moves across the app.
   - `PrepStudy.kt`: switched `PrepBoard` from `anyColourProvider` + `setOf(Side.WHITE, Side.BLACK)` to `legalMovesOf(position)` + `BoardInteraction(movableSides = setOf(position.sideToMove))`.
   - `ReviewExplore.kt`, `ReviewScreen.kt`, `ReviewViewModel.kt`:
     * `Variation.play` now accepts strictly legal moves for `Position.fromFen(fen).sideToMove` (`passed = false`).
     * `ReviewScreen` enforces `legalMovesOf(position)`, `movableSides = setOf(position.sideToMove)` (intersected with `view.movable` when set), and `allowOutOfTurn = false` in all review/coach/explore modes.
     * `ReviewViewModel.onBoardMove` and `dialogBoardMove` no longer silently pass the turn or open out-of-turn exploration on wrong-colour moves during `Retry`, `DialogStep.TRY`, `DialogStep.FOLLOW_UP`, `DialogStep.ASK`, or `Browse`.
   - `LessonExplore.kt`, `LessonViewModel.kt`, `LessonScreen.kt`:
     * `ExploreUi.play` accepts strictly legal side-to-move moves (`passed = false`).
     * `LessonViewModel.onMove` rejects out-of-turn/illegal moves and moves during `BUSY`, hidden, or `TAP` states.
     * `LessonScreen` uses `legalMovesOf(position)` and `BoardInteraction(movableSides = setOf(position.sideToMove))` (and `BoardInteraction.ReadOnly` when hidden, busy, or tap-input).
   - `RepertoireScreen.kt`: removed `allowAnySide` / `anyColourProvider` from `RepertoireBoard`, always using `legalMovesOf(position)` and `setOf(position.sideToMove)`, and added legality guards in line entry and drill recall callbacks.
   - `MomentTrainerScreen.kt` & `PuzzleViewModel.kt`: removed `anyColourProvider` / `anyColourMove` from `TrainingBoard` and `PuzzleViewModel.move`, strictly enforcing `position.sideToMove` during puzzle play, wrong-move branching, and moment training.
   - `AnalysisBoard.kt`: kept strict `setOf(state.position.sideToMove)` with `allowOutOfTurn = false` (no implicit pass-turn mode).

## Part 2 — R22 (Strict separation of Lichess Population DB to Prep only)
1. `LessonScreen.kt`: removed `rememberPopulationStudy`, `populationLookup`, `populationArrows`, `PopulationPanel`, and `ArrowKind.Population` legend entries from lessons and opening courses.
2. `AnalysisBoard.kt`: removed `rememberPopulationStudy`, `populationLookup`, `populationArrows`, and `PopulationPanel` from the position/game analysis board so only engine analysis arrows are displayed.
3. `PrepStudy.kt`: kept `PopulationPanel`, `populationArrows`, `populationLookup`, and `rememberPopulationStudy` intact for opponent prep.
4. Verified 100% EN/AR string key parity (`:app`: 1,925 EN / 1,925 AR; `:core:designsystem`: 126 EN / 126 AR) and `ArabicCountPhrasesTest` passing.

## Tests (offline)
- `:core:designsystem:testDebugUnitTest`: **116 tests across 11 suites — 0 failures, 0 errors, 0 skipped** (added R21 out-of-turn and tap/drag/promotion tightening tests in `ChessBoardStateTest`).
- `:app:testDebugUnitTest`: **382 tests across 56 suites — 0 failures, 0 errors, 0 skipped**:
  * Updated `ReviewExploreTest`, `LessonExploreTest`, `LessonVariationTreeTest`, and `PuzzleViewModelTest` from legacy implicit pass-turn expectations to strict R21 rejection assertions.
  * Added R21 tests in `RepertoireTest` (`DrillSession`) and `PrepArchiveTest` (`Variation`).
  * Added `PrepPopulationSeparationTest` verifying R22 removal from `LessonScreen` & `AnalysisBoard`, retention in `PrepStudy`, absence of `anyColourProvider`/`allowOutOfTurn = true` across app boards, and strict turn enforcement in `AnalysisBoardViewModel`.

## Follow-ups
- Legacy `VarMove.passed` / `ExploreMove.passed` boolean fields and `strings_explore.xml` passed-turn strings remain source-compatible (always `false` now) and can be pruned in a future cleanup wave if no longer needed for migration/UI history.
- If Ali later requests an opt-in free-analysis pass-turn toggle exclusively on `AnalysisBoard`, `BoardInteraction.allowOutOfTurn` is already wired at the board layer (default `false`).