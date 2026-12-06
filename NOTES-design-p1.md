# Design Review P1 Notes (`wave4/design-p1`)

Applied all P1 items (`P1-1` … `P1-14`) that live in `:core:designsystem` and `docs/design/tokens/`, plus all listed spec edits in `docs/design/*.md`, from `DESIGN-REVIEW-1.md` on branch `wave4/design-p1` (branched off `main` `0374368`).

Scope was strictly limited to `:core:designsystem`, `docs/design/`, and this notes file. No edits were made to `:app`, `:core:data`, `:core:coach`, or `:core:sources`, and neither `adb` nor an emulator was invoked. All public API additions in `:core:designsystem` remain source-compatible with `:app` via defaulted parameters.

## Per-Item Status (`P1-1` … `P1-14`)

| ID | Item | Status | Summary / Exact `:app` Follow-Up |
|---|---|---|---|
| **P1-1** | Last-move & selected per-square-colour tokens | **done** | Replaced translucent-only tint with per-square-colour tokens in `tokens.json` and `ShahTokens.kt` (`BoardOverlay.lastMoveOnLight`, `lastMoveOnDark = #CCAD66`, `lastMoveOnWalnutDark = #C39750`, `selectedOnLight`, `selectedOnDark = #E8C45A`, `lastMoveColor(theme, isLightSquare)`, `selectedColor(theme, isLightSquare)`). Legacy `lastMove`/`selected` aliases preserved. `ChessBoard.kt` selects tint per square colour and theme. |
| **P1-2** | Coordinate draw order above pieces | **done** | Reordered `BoardRender.draw` in `board/ChessBoard.kt` so `drawPieces` runs before `drawCoordinates` (and coordinates still draw below arrows). Added `BoardDrawLayer` / `BoardDrawOrder`, `BoardOverlay.coordPadOfSquare = 0.04f` (`tokens.json` `board.overlay.coordPadOfSquare: 0.04`), and `coordinateFileOffset` / `coordinateRankOffset`. |
| **P1-3** | Mini badges 16/18dp + Inter Bold glyph legibility | **done** | Added `badge` tokens in `tokens.json` and `BadgeTokens` constants (`miniSize = 16.dp`, `miniAngularSize = 18.dp`, `miniSizeFor(shape)`, `glyphMinSize = 9.sp`, `glyphSizeOfBadge = 0.55f`, `glyphTwoCharLetterSpacing = (-0.5).sp`). `QualityBadge.kt` expands `BadgeTokens.miniSize` to `18.dp` for `Star8`/`Diamond` (`resolveBadgeSize`), renders glyphs in Inter Bold at `max(9sp, 0.55 × badge) / fontScale`, and applies `-0.5sp / fontScale` letter spacing to two-character glyphs (`!!`, `?!`, `??`). |
| **P1-4** | Eval number width (36dp) & clipping at 200% font | **designsystem-part-done** | Added `layout.evalBarWidthWithNumber: 36` (`ShahLayout.evalBarWidthWithNumber = 36.dp`), dp-locked eval bar font sizing (`evalBarFontSizeSp(fontScale) = 12f / fontScale`) with `softWrap = false, maxLines = 1`, centred in bar, and `Evaluation.shortLabel()` omits decimals at `>= 10` pawns (`+10`, `+12`, `−13`).<br>**`:app` follow-up:** `app/src/main/java/io/miro/shah/feature/review/ReviewScreen.kt:446-450` currently passes hardcoded `showNumber = false` to `BoardWithEvalBar`; wire it to the user's "Show evaluation number" preference when that setting is connected. |
| **P1-5** | Badge position consistent between strip & table | **done** | `MoveStripItem` (`components/MoveList.kt`) now places `MoveQualityBadge` **after** the SAN (`[number] SAN [badge]`), matching `MoveTable` and standard annotation order (`Nxe5 ?`). `MoveChip` (`components/Surfaces.kt`) gained optional `quality: MoveQuality? = null` rendered after SAN. |
| **P1-6** | Variation line direction in Arabic | **designsystem-part-done** | Added `variationTokens(text)`, `formatVariationLine(text, rtl)`, and `@Composable VariationLine(...)` (`FlowRow` of individually `ltrIsolate`d tokens) in `components/MoveList.kt`. Updated `MoveTable`'s variation row to render via `VariationLine` so variations flow RTL in Arabic while keeping each token intact.<br>**`:app` follow-up:** `app/src/main/java/io/miro/shah/feature/review/ReviewScreen.kt:579` currently renders `Text(ltrIsolate(numberedLine(m.startFen, m.line)), ...)`, which forces the whole variation line LTR; switch it to `VariationLine(numberedLine(m.startFen, m.line))` (or `formatVariationLine(..., rtl = LocalLayoutDirection.current == LayoutDirection.Rtl)`). |
| **P1-7** | Current move centred in English & Arabic strip | **done** | Fixed root cause in `MoveStrip` (`components/MoveList.kt`): initial `LaunchedEffect` previously computed `scrollOffset = 0` before first layout (`viewportSize.width == 0`) and did not re-centre once measured. Added `centeredScrollOffset(viewportWidthPx, itemWidthPx, beforeContentPaddingPx)` and updated `MoveStrip` to await `snapshotFlow { listState.layoutInfo.viewportSize.width }.first { it > 0 }`, scroll with density-scaled item estimate when off-screen, then refine with measured item width. *(Note: unit tests verify `centeredScrollOffset`; visual/instrumented verification on emulator deferred since emulator/adb is out of scope.)* |
| **P1-8** | Bidi isolation helper for signed numbers | **designsystem-part-done** | Added `formatEval(cp: Int?, mate: Int?)`, `Evaluation.formatted()`, and `formatSignedNumber(value: Int)` in `Labels.kt` (all using true minus U+2212 and `ltrIsolate`). Updated `CapturedRow` (`components/Progress.kt`) to use `formatSignedNumber(advantage)` and `ComponentGallery.kt` (`EvalSection`) caption to use `formatEval`. Grep audit confirmed zero unisolated signed-number concatenations in `:core:designsystem`.<br>**`:app` follow-up:** Ensure all evals, accuracy deltas, and signed scores rendered in prose (review summary, coach templates, `CoachPortsImpl` / game cards) format through `formatEval` / `formatSignedNumber`, and run the hand-off grep across `:app` and `:core:coach` when those templates are wired. |
| **P1-9** | SAN move-chip rendering helper + Inter for SAN | **designsystem-part-done** | Added `@Composable fun coachText(raw: String, onSan: (String) -> Unit): AnnotatedString` and pure overload `coachText(raw, chipBackground, onSan)` in `components/Coach.kt`. Matches SAN tokens (piece moves, captures, promotions, checks/mates, castling, and numbered pawn moves) and applies `ltrIsolate`, Inter `tnum`, `surfaceSunken` chip fill, and `LinkAnnotation.Clickable(tag = token)`. Bare square references (`g2`, `e5`) receive `ltrIsolate` + Inter `tnum` without chip fill or link. Added defaulted `onSanClick: ((String) -> Unit)? = null` to `CoachMessage(text: String, ...)` and wired `ComponentGallery.kt` (`CoachSection`) to `coachText`.<br>**`:app` follow-up:** Pass `coachText(raw, onSan = ...)` (or `onSanClick = ...`) at `CoachMessage` call sites that display chess prose: `app/src/main/java/io/miro/shah/feature/review/ReviewScreen.kt:303`, `app/src/main/java/io/miro/shah/feature/coach/CoachChatScreen.kt:62,82,92`, `app/src/main/java/io/miro/shah/feature/today/MomentTrainerScreen.kt:74,92,95`, and `app/src/main/java/io/miro/shah/feature/puzzles/PuzzleScreen.kt:60,74`. |
| **P1-10** | Coach avatar saffron dots | **done** | Added two-layer vectors `ShahIcons.CrownDome` and `ShahIcons.CrownDotsOnly` in `icons/ShahIcons.kt`. Updated `CoachAvatar` (`components/Coach.kt`) to draw bone silhouette (`#F6F4EF`) + saffron dots (`c.accent`) on `coachAvatarBackground(c)` (`c.primary` `#2A4DB8` in light; `c.primaryContainer` `#22336E` in dark). Added 4 `$fixedChecks` entries in `tokens.json` — all PASS (saffron dots 3.36 light / 6.49 dark; bone silhouette 6.70 light / 10.81 dark). |
| **P1-11** | Coach error bubble icon | **done** | Added defaulted `contentColor: Color? = null` parameter to `ShahButton` (`components/Buttons.kt`). Updated `CoachMessage` (`components/Coach.kt`) error state to render a leading 20dp `ShahIcons.Error` icon tinted `c.onDangerContainer` (`ShahSpace.sm` gap) and tinted the retry ghost button with `c.onDangerContainer`. |
| **P1-12** | LTR field direction for username / SAN / AI key fields | **designsystem-part-done** | Added `resolveFieldTextStyle(...)` in `components/Controls.kt` forcing `TextDirection.Ltr`, `TextAlign.Left`, and `InterFamily` when `ltr || secret`. Applied to both field text and placeholder inside `LocalLayoutDirection provides LayoutDirection.Ltr` (while label above, error below, and trailing slot keep app layout direction). `OnboardingScreens.kt:249` already uses `ShahTextField(..., ltr = true)` and inherits this automatically.<br>**`:app` follow-up:** Migrate `SecretEditor` in `app/src/main/java/io/miro/shah/settings/ServiceSettings.kt:190` from Material3 `OutlinedTextField` to `ShahTextField(secret = true, ...)` so API key / Lichess token fields also get forced LTR direction. |
| **P1-13** | Secret field "last 4" mask + Paste button | **designsystem-part-done** | Added `ShahIcons.Paste`, `R.string.action_paste` ("Paste" / «لصق»), `LastFourMask : VisualTransformation` (`••••••••` + last 4 chars for length `> 4`; `••••••••` for `1..4`; `""` for empty), defaulted `trailing: (@Composable () -> Unit)? = null` slot on `ShahTextField`, and `PasteTrailingButton` in `components/Controls.kt`. `ShahTextField` applies `LastFourMask` when `secret && readOnly` and `PasswordVisualTransformation` while editing; `ComponentGallery.kt` (`InputsSection`) demonstrates both saved (`readOnly`) and editable secret fields with `PasteTrailingButton`.<br>**`:app` follow-up:** In `app/src/main/java/io/miro/shah/settings/ServiceSettings.kt:64,127,162-192`, replace `OutlinedTextField` in `SecretEditor` with `ShahTextField(secret = true, readOnly = saved, trailing = { PasteTrailingButton(...) })`, store/display last-4 summary without revealing the saved secret, and apply `WindowManager.LayoutParams.FLAG_SECURE` while the secret field is focused on the settings screen. |
| **P1-14** | Arabic count strings with 6-form plurals | **designsystem-part-done** | Converted `eval_a11y_mate` and `eval_graph_a11y` in `values/strings_designsystem.xml` and `values-ar/strings_designsystem.xml` to `<plurals>` with all six CLDR Arabic forms (`zero`, `one`, `two`, `few`, `many`, `other`), and updated `evalDescription` & `EvalGraph` (`components/Evaluation.kt`). Added `count_moves` and `count_moments` `<plurals>` plus `ArabicPluralCategory`, `arabicPluralCategory(count)`, `formatMoveCount` (Composable & `Context`), and `formatMomentCount` (Composable & `Context`) in `Labels.kt`.<br>**`:app` follow-up:** Expand the 13 `<plurals>` entries in `app/src/main/res/values-ar/strings.xml:155-167` (currently only `<item quantity="other">`) to full 6-form Arabic plurals, and convert non-pluralized count strings (`review_summary_chesskey:277`, `games_sync_count:300`, `games_moment_count:317`, `play_moves:353`) to `<plurals>` (or reuse `formatMoveCount` / `formatMomentCount`). |

*(Note: `P1-15 · Missing review renders` in `DESIGN-REVIEW-1.md` is an emulator screenshot capture item and is out of scope because emulator/`adb` runs are prohibited here.)*

## Spec Edits Applied (`docs/design/`)

Applied all spec edits listed under "Spec edits I will make in my next pass (`docs/design`)" in `DESIGN-REVIEW-1.md`:
- `docs/design/BOARD.md`:
  - `§1.4`: Updated canvas draw order (pieces before **coordinates**, `0.04 × square` inset) (P1-2).
  - `§3`: Replaced single last-move/selected tint rows with per-square-colour tokens (`lastMoveOnLight`, `lastMoveOnDark` `#CCAD66` / `#C39750` walnut, `selectedOnLight`, `selectedOnDark` `#E8C45A`) (P1-1).
  - `§4`: Added `played` arrow suppression when matching `lastMove`, thinner `0.12` shaft @ `60%` alpha, and 32dp `ArrowLegend` under the board (P0-1).
  - `§5`: Changed badge corner to **absolute top-right** (never mirrors in RTL) (P0-2) and mini badge size to **16dp** (**18dp** for star/diamond), placed **after** SAN, Inter Bold `max(9sp, 0.55 × badge)` with `-0.5sp` tracking for 2-char glyphs (P1-3, P1-5).
  - `§6`: Documented coordinates drawn above pieces with `0.04 × square` inset (P1-2) and hidden below `28dp` squares (`coordMinSquare`) (P0-3).
- `docs/design/DESIGN-SYSTEM.md`:
  - Updated verified contrast pair count (`99 pairs, 0 failures`).
  - `§2.1`, `§8.3`, `§8.4`, `§8.9`: Updated dark `surfaceSunken` (`#232835`), dark chip `outline` border, dark segmented thumb (`primaryContainer`/`onPrimaryContainer`), and dark progress ring track (`outline`) (P0-4).
  - `§8.6`: Updated Move strip & Move table to place mini badge (16/18dp) **after** SAN (P1-5) and render variation lines as reading-direction individually-isolated tokens (P1-6).
  - `§8.7`: Updated Eval bar number label width to **36dp** (`evalBarWidthWithNumber`), dp-locked `12 / fontScale` sp, integer `>= 10`, and 6-form Arabic mate plurals (P1-4, P1-14).
  - `§8.8`: Updated Coach avatar background (`primary` light / `primaryContainer` dark, bone `#F6F4EF` silhouette + saffron `accent` dots) (P1-10) and Coach error bubble leading 20dp `Error` icon + `onDangerContainer` retry button (P1-11).
  - `§8.17`: Updated Slider to M3-2025 style (16dp track, bar handle) + dark inactive track `outline` (P2-22, P0-4).
  - `§9`: Added `تنويع variation` to the fixed AR ↔ EN glossary (P2-6).
- `docs/design/SCREENS.md`:
  - `§4` Review actions table: Added explicit glossary note for «تنويع» (never «تفرّع») (P2-6).
- `docs/design/tokens/tokens.json` & `docs/design/tokens/contrast-report.txt`:
  - Added P1-1, P1-2, P1-3, P1-4, and P1-10 tokens/checks and regenerated `contrast-report.txt`.

## Verification Results

### 1. Contrast check (`contrast.py`)
```text
python docs/design/tokens/tools/contrast.py docs/design/tokens/tokens.json
```
Key new lines & summary:
```text
fixed #E0A526 on #2A4DB8   3.36 need 3.0 PASS (coach avatar saffron dots on light primary)
fixed #F6F4EF on #2A4DB8   6.70 need 4.5 PASS (coach avatar bone silhouette on light primary)
fixed #F0B640 on #22336E   6.49 need 3.0 PASS (coach avatar saffron dots on dark primaryContainer)
fixed #F6F4EF on #22336E  10.81 need 4.5 PASS (coach avatar bone silhouette on dark primaryContainer)
FAILS: 0
```
Full report saved to `docs/design/tokens/contrast-report.txt` (99 pairs, 0 failures).

### 2. Kotlin vs JSON token parity (`check_kt_vs_json.py`)
```text
python docs/design/tokens/tools/check_kt_vs_json.py docs/design/tokens/tokens.json core/designsystem/src/main/kotlin/io/miro/shah/core/designsystem/ShahTokens.kt
```
Output:
```text
checked 100 mismatches 0
```

### 3. Gradle unit tests & `:app` source-compatibility compilation
Command (`JAVA_HOME=%LOCALAPPDATA%\Chesskey\toolchain\jdk-17.0.21.1+2`):
```text
.\gradlew.bat --no-daemon --offline '-Pshah.skipSigning=true' :core:designsystem:testDebugUnitTest :app:compileDebugKotlin :core:designsystem:compileDebugAndroidTestKotlin
```
Result:
```text
io.miro.shah.core.designsystem.board.ArrowLayoutTest: 10 tests, 0 failures, 0 errors, 0 skipped
io.miro.shah.core.designsystem.board.BoardGeometryTest: 13 tests, 0 failures, 0 errors, 0 skipped
io.miro.shah.core.designsystem.board.ChessBoardStateTest: 15 tests, 0 failures, 0 errors, 0 skipped
io.miro.shah.core.designsystem.board.MoveInputTest: 3 tests, 0 failures, 0 errors, 0 skipped
io.miro.shah.core.designsystem.board.PositionTransitionTest: 9 tests, 0 failures, 0 errors, 0 skipped
io.miro.shah.core.designsystem.components.EvaluationTest: 4 tests, 0 failures, 0 errors, 0 skipped
io.miro.shah.core.designsystem.DesignSystemP1Test: 11 tests, 0 failures, 0 errors, 0 skipped
io.miro.shah.core.designsystem.DesignTokensP0Test: 2 tests, 0 failures, 0 errors, 0 skipped
TOTAL: 67 tests, 0 failures, 0 errors, 0 skipped
BUILD SUCCESSFUL in 57s
```

### 4. P1-8 signed-number grep audit (`:core:designsystem`)
Audited `core/designsystem/src/main` and `core/designsystem/src/debug` for `"+$..."`, `"−$..."`, `"+M"`, `"−M"`, and `shortLabel()`:
- All inline/gallery signed numbers route through `formatEval` or `formatSignedNumber` (LTR-isolated, U+2212 minus).
- `EvalBar` draws `evaluation.shortLabel()` with `layoutDirection = LayoutDirection.Ltr`.
- `evalDescription` formats TalkBack strings via `R.string.eval_a11y_*` / `R.plurals.eval_a11y_mate`.
