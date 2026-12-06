# NOTES — Design P0 Fixes (`wave3/design-p0`)

Applied all 4 P0 items from `DESIGN-REVIEW-1.md` on branch `wave3/design-p0` (branched off `08c08aa`), strictly scoped to `:core:designsystem` and `docs/design/tokens/`. No edits were made to `:app` or `:core:data`, and `adb` / the emulator were not touched.

## Changes Applied

### P0-1 · ArrowLegend + `played` arrow suppression & thinner style
- Added `@Composable fun ArrowLegend(kinds: List<ArrowKind>, modifier: Modifier = Modifier)` in `core/designsystem/src/main/kotlin/io/miro/shah/core/designsystem/board/ArrowLegend.kt`.
  - Renders a `Row` (`height = 32.dp`, horizontal padding `ShahLayout.screenPadding`, `ShahSpace.lg` between items) of up to 3 distinct labelled arrow kinds.
  - Each item renders a `16×4dp` swatch in `kind.color` (solid for `Best`/`Played`/`Idea`, two `6dp` dashes with a `4dp` gap for `Threat`) plus the `arrow_*` string in `ShahTheme.type.labelSmall` / `ShahTheme.colors.textSecondary`.
- Updated `BoardWithEvalBar` in `core/designsystem/src/main/kotlin/io/miro/shah/core/designsystem/components/Evaluation.kt` with optional `decorations: BoardDecorations = BoardDecorations.None` and `lastMove: Move? = null` (defaulted so existing `:app` call sites remain source-compatible without edits).
  - Wraps the `EvalBar` + board `Row` in a `Column` and displays `ArrowLegend` directly under the board when `ArrowLayouts.legendKinds(decorations.arrows, lastMove).size >= 2` (32dp height below the board so the board never shifts and `EvalBar` stays aligned to board height).
  - Wired `ComponentGallery.kt` (`BoardReviewSection`) to pass `decorations = Samples.reviewDecorations, lastMove = state.lastMove`.
- Added `ArrowLayouts.visibleArrows(arrows, lastMove)`, `ArrowLayouts.legendKinds(arrows, lastMove)`, and `ArrowLayouts.shouldShowLegend(arrows, lastMove)` in `core/designsystem/src/main/kotlin/io/miro/shah/core/designsystem/board/ArrowLayout.kt`:
  - Suppresses `ArrowKind.Played` when `from == lastMove.from && to == lastMove.to`.
  - `ChessBoard.kt` uses `ArrowLayouts.visibleArrows(decorations.arrows, state.lastMove)`.
- Updated `ArrowKind` and `ArrowGeometry` in `ShahTokens.kt` (and `board.arrow.played` in `docs/design/tokens/tokens.json`):
  - `ArrowGeometry.playedShaft = 0.12f`; `ArrowKind.Played` uses `alpha = 0.60f` and `shaftOfSquare = 0.12f` (`ArrowKind.Best` stays `0.17f`, `0.88f`).
  - `ArrowLayouts.layout(...)` accepts `shaftOfSquare: Float = ArrowGeometry.shaft`, and `ChessBoard.drawArrow` passes `a.kind.shaftOfSquare`.

### P0-2 · Move-quality badge corner always absolute top-right (never mirrored in RTL)
- Removed `inlineEndIsRight` from `badgeCenter(...)` in `core/designsystem/src/main/kotlin/io/miro/shah/core/designsystem/board/QualityBadge.kt` and from `BoardRender` / `ChessBoard` in `core/designsystem/src/main/kotlin/io/miro/shah/core/designsystem/board/ChessBoard.kt` (also removing unused `appRtl`).
- `badgeCenter` always anchors to absolute top-right (`tl.x + sq + over - diameterPx / 2f`) while preserving the `coerceIn(min, max)` board-edge nudge logic.

### P0-3 · Hide inside coordinates on small boards (`< 28dp` per square)
- Added `BoardOverlay.coordMinSquare: Dp = 28.dp` in `ShahTokens.kt` and `"coordMinSquare": 28` under `board.overlay` in `docs/design/tokens/tokens.json`.
- Added `shouldDrawCoordinates(mode, squarePx, minSquarePx)` in `ChessBoard.kt` and guarded coordinate drawing in `BoardRender.draw` with `shouldDrawCoordinates(coordinates, sq, BoardOverlay.coordMinSquare.toPx())`.

### P0-4 · Dark theme `surfaceSunken` visibility & dark contrast polish
- Changed dark `surfaceSunken` from `#0B0D12` to `#232835` in both `ShahTokens.kt` (`DarkShahColors`) and `docs/design/tokens/tokens.json` (`color.dark.surfaceSunken`), and regenerated `docs/design/tokens/contrast-report.txt`. Light theme (`#ECE9E1`) is unchanged.
- `ShahSegmentedControl` (`components/Surfaces.kt`): in dark theme, selected thumb uses `primaryContainer` (`#22336E`) and selected label uses `onPrimaryContainer` (`#DEE5FA`). Light theme unchanged.
- `ProgressRing` (`components/Progress.kt`), `ShahSlider` (`components/Controls.kt`), and `LoadingState` (`components/States.kt`): in dark theme, track / inactive track uses `outline` (`#2A303D`). Light theme unchanged.
- `ShahSuggestionChip` and `MoveChip` (`components/Surfaces.kt`): in dark theme, added a `1.dp` `outline` border (for `MoveChip`, applied when `!current`; light theme unchanged).

## Verification Results

### 1. Contrast check (`contrast.py`)
Command:
```text
python docs/design/tokens/tools/contrast.py docs/design/tokens/tokens.json
```
Relevant lines & summary:
```text
light textPrimary            on surfaceSunken      #1B1D24 / #ECE9E1  13.87  need 4.5  PASS  (body text in wells)
light textSecondary          on surfaceSunken      #565B67 / #ECE9E1   5.61  need 4.5  PASS  (placeholder / secondary in wells)
light primary                on surfaceSunken      #2A4DB8 / #ECE9E1   6.07  need 3.0  PASS  (switch/checkbox on, slider active track (non-text))
dark  textPrimary            on surfaceSunken      #ECEEF3 / #232835  12.68  need 4.5  PASS  (body text in wells)
dark  textSecondary          on surfaceSunken      #A9B0BE / #232835   6.76  need 4.5  PASS  (placeholder / secondary in wells)
dark  primary                on surfaceSunken      #9DB2F7 / #232835   7.11  need 3.0  PASS  (switch/checkbox on, slider active track (non-text))
FAILS: 0
```
Full updated report saved to `docs/design/tokens/contrast-report.txt`.

### 2. Kotlin vs JSON token check (`check_kt_vs_json.py`)
Command:
```text
python docs/design/tokens/tools/check_kt_vs_json.py docs/design/tokens/tokens.json core/designsystem/src/main/kotlin/io/miro/shah/core/designsystem/ShahTokens.kt
```
Output:
```text
checked 100 mismatches 0
```

### 3. JVM unit tests (`:core:designsystem:testDebugUnitTest`)
Added/updated tests:
- `board/ArrowLayoutTest.kt`: `played == lastMove` filtered, non-matching `played` kept with `0.12f` shaft / `0.60f` alpha (`best` stays `0.17f` / `0.88f`), legend visibility threshold (`< 2` vs `>= 2`), distinct kinds, `User` excluded, 3-item cap.
- `board/BoardGeometryTest.kt`: `badgeCenter` always top-right with no RTL/layout-direction parameter and edge nudge preserved; `BoardOverlay.coordMinSquare == 28.dp` and `shouldDrawCoordinates` threshold (`< 28dp` hidden, `>= 28dp` shown, `CoordinatesMode.Off` hidden).
- `DesignTokensP0Test.kt`: `BoardOverlay.coordMinSquare == 28.dp`, `DarkShahColors.surfaceSunken == #232835`, `LightShahColors.surfaceSunken == #ECE9E1`, dark `primaryContainer` / `onPrimaryContainer` / `outline`.

Command (with `JAVA_HOME=C:\Users\PREDATOR\AppData\Local\Chesskey\toolchain\jdk-17.0.21.1+2`):
```text
.\gradlew.bat --no-daemon --offline '-Pshah.skipSigning=true' :core:designsystem:testDebugUnitTest --rerun-tasks
```
Result:
```text
io.miro.shah.core.designsystem.board.ArrowLayoutTest: 10 tests, 0 failures, 0 errors, 0 skipped
io.miro.shah.core.designsystem.board.BoardGeometryTest: 11 tests, 0 failures, 0 errors, 0 skipped
io.miro.shah.core.designsystem.board.ChessBoardStateTest: 15 tests, 0 failures, 0 errors, 0 skipped
io.miro.shah.core.designsystem.board.MoveInputTest: 3 tests, 0 failures, 0 errors, 0 skipped
io.miro.shah.core.designsystem.board.PositionTransitionTest: 9 tests, 0 failures, 0 errors, 0 skipped
io.miro.shah.core.designsystem.components.EvaluationTest: 3 tests, 0 failures, 0 errors, 0 skipped
io.miro.shah.core.designsystem.DesignTokensP0Test: 2 tests, 0 failures, 0 errors, 0 skipped
TOTAL: 53 tests, 0 failures, 0 errors, 0 skipped
BUILD SUCCESSFUL in 1m 10s
```

## Notes for Follow-Up Integration
- `:app`'s `ReviewScreen.kt` currently renders its own private `ArrowLegend` below `BoardWithEvalBar` and does not pass `decorations`/`lastMove` to `BoardWithEvalBar`. Because `:app` is out of scope for this branch, `BoardWithEvalBar`'s new `decorations`/`lastMove` parameters default to `BoardDecorations.None`/`null`, so `ReviewScreen` continues to compile cleanly without duplicate legends until `:app` is updated to pass `decorations`/`lastMove` and drop its local `ArrowLegend`.
