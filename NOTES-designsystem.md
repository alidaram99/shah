# NOTES — `:core:designsystem` (wave 2, branch `wave2/designsystem`)

_Built 2026-12-06 on top of `main` 9976cf9. Spec: `docs/design/{DESIGN-SYSTEM,BOARD,SCREENS,DECISIONS}.md`, `docs/design/tokens/tokens.json`._

## What is in the module

| Area | Files (`core/designsystem/src/main/kotlin/io/miro/shah/core/designsystem/`) |
|---|---|
| Tokens + theme | `ShahTokens.kt` (moved from `docs/design/tokens/`; `ShahTheme`, colours, type, spacing, motion, board/arrow/badge tokens) |
| Labels, haptics | `Labels.kt` (string-resource helpers, `ltrIsolate`, TalkBack square/move labels), `Haptics.kt` (`ShahHaptic` → Compose `HapticFeedbackType`, `LocalHapticsEnabled`) |
| Icons | `icons/ShahIcons.kt` — our own 24dp/2dp-stroke vectors (tabs, crown dots, coach, flip, badge glyphs, …). Directional ones `autoMirror`. |
| Board | `board/ChessBoard.kt`, `ChessBoardState.kt`, `BoardModel.kt`, `BoardGeometry.kt`, `ArrowLayout.kt`, `QualityBadge.kt`, `PieceSet.kt`, `PromotionPicker.kt`, `MoveInputSheet.kt` |
| Components | `components/Buttons.kt`, `Surfaces.kt` (cards, chips, segmented, tab bar, top bars, section header), `Controls.kt` (list rows, switch, slider, text field, bottom sheet, dialog), `States.kt` (skeleton/shimmer, empty, error, loading, banners, snackbar), `MoveList.kt` (strip, table, variation bar), `Evaluation.kt` (eval model, eval bar, eval graph, board+bar layout), `Coach.kt` (coach/user bubbles, evidence line, mini-board, thinking dots), `Progress.kt` (progress ring, player strip + clock, step dots) |
| Gallery (debug only) | `src/debug/.../gallery/ComponentGallery.kt`, `GallerySamples.kt`, `GalleryActivity.kt`, `src/debug/AndroidManifest.xml` |
| Resources | `res/font/` (8 TTFs), `res/drawable/piece_{cburnett,merida}_*.xml` (24), `res/values{,-ar}/strings_designsystem.xml` |

## Using the board

```kotlin
val state = rememberChessBoardState(BoardPosition.fromPosition(position))
ChessBoard(
    state,
    legalMoves = legalMovesOf(position),          // or any (from) -> List<Move>
    interaction = BoardInteraction.play(mySide, myTurn),   // .Review, .ReadOnly, or custom
    decorations = BoardDecorations(arrows = …, circles = …, badge = BoardBadge(sq, MoveQuality.Mistake), hint = …),
    onMove = { move -> val next = position.play(move); state.setPosition(next, lastMove = move) },
)
```
- The board knows no chess rules. Its input is `BoardPosition` ("FEN-ish": `fromFen`, `fromPosition`) plus a legal-move lambda; it uses `:core:chess` types (`Move`, `Piece`, `Side`, squares a1 = 0) because the module already depended on it.
- Answer `onMove` with `setPosition(…, lastMove = move)`; the board recognises its own pending move and animates it as a tap slide (160 ms) or drag settle (90 ms). Other changes: `BoardAnimation.Opponent` (220), `ReviewStep` (140, instant when steps come < 180 ms apart), `Undo`, `None`. If the owner never answers, the piece returns after 600 ms.
- `state.flip()`, `state.blinkCheck(king, announcement)`, `state.clearUserArrows()`; `state.userArrows` / `userCircles` (long-press drawing, Review only).
- Accessible move input: `MoveInputSheet(position, onMove, onCancel)` inside `ShahModalBottomSheet`; pass `onRequestMoveInput` to `ChessBoard` so TalkBack gets the "Enter move by list" action.
- Eval bar at the inline-start: `BoardWithEvalBar(evaluation, whiteAtBottom) { m -> ChessBoard(state, m, …) }`.

## Decisions taken here (please review)

1. **Coordinate contrast fix (DECISIONS).** A light label cannot reach 4.5:1 on the mid-tone dark squares (white on Lapis-dark is 3.79, Walnut 4.13, Slate 4.47). So Lapis/Walnut/Slate use a deep "ink" tone of the theme hue on dark squares: `#141929` (4.61), `#160E08` (4.62), `#000000` (4.70). Light-square labels were already ≥ 5.97. High contrast unchanged. Weight raised to Inter Bold. Square colours were **not** changed. `contrast.py`: 95 checks, 0 fails (all coordinate pairs now checked at 4.5). `check_kt_vs_json.py`: 100 values, 0 mismatches. BOARD.md table updated.
2. **Tab strings stay in `:app`** (DECISIONS Q1 "rename in `:app` only"). I removed `tab_*` from `strings_designsystem.xml`; `ShahTabBar` takes labels (`ShahTabs.default(today, games, coach, me)`). `:app`: `tab_ask` → `tab_coach`, and the tab order is now Today · My games · Coach · Me. That was the only `:app` change.
3. **Badge corner:** "top inline-end" means top-right in LTR and top-left in RTL (the board itself never mirrors; only the badge corner follows the app direction). Badges near the board edge are nudged inside.
4. **Eval number:** a 10dp bar cannot hold "+1.4", so with "Show evaluation number" on the bar widens to 30dp. Off (default) it stays 10dp.
5. **Illegal tap with a selection** always plays `Reject` and clears (BOARD §7.1 #3 and #4 overlap; I followed #4).
6. **Review gestures:** when arrows are allowed, a still hold means "draw an arrow" (300 ms), so drag starts on 8dp movement only; in Play a 120 ms hold also lifts the piece.
7. **Move input** uses chips (piece, then destination) instead of two dropdowns — same flow, larger targets, plus the SAN/UCI text field.
8. **Icons:** `material-icons-extended` is not in the offline cache, so every icon is drawn in `ShahIcons` (24dp grid, 2dp round strokes).
9. Key-square "circles" are drawn as rings (the objective asked for circles; BOARD.md says inner stroke).

## Tests and checks run

- `./gradlew --no-daemon --offline :core:designsystem:testDebugUnitTest :app:assembleDebug` → **BUILD SUCCESSFUL**. 46 JVM tests, 0 failures:
  `BoardGeometryTest` (9: square↔offset both orientations, integer alignment + centred remainder, inset hit-testing, boundaries, board-point round trip, label squares, no layout-direction input), `ArrowLayoutTest` (7: insets, head size, knight L long-leg-first, grow truncation, shared-target offsets, flipped board), `PositionTransitionTest` (9: quiet move, capture fade, castling, en passant, promotion cross-fade, multi-ply pairing, drag drop point, FEN-ish parsing, check square), `ChessBoardStateTest` (15: tap rules, promotion/cancel, drag drop/spring-back/origin, opponent timing, scrubbing, reduce motion, flip, user arrows, abandoned move), `MoveInputTest` (3), `EvaluationTest` (3).
- **On the emulator** (`chesskey16k` AVD, API 36 x86_64, started `-read-only`): 15 instrumented tests pass — `BoardInstrumentedTest` (real taps a2→a4 in LTR **and** RTL hit the same squares; drag g1→f3 in RTL) and `GalleryRenderTest` (12 render tests).
- Token checks: `contrast.py` 0 fails, `check_kt_vs_json.py` 0 mismatches (see above).

## Renders

`docs/design/renders/` — 26 PNGs, 1080px wide (420 dpi), rendered on the emulator by `GalleryRenderTest` (Paparazzi/Roborazzi/Robolectric are **not** in the offline Gradle cache, so I used the device instead):
board review (en/ar × light/dark), board themes, board states (selected + legal moves, check + hint, promotion picker, flipped + brilliant badge), and components (basics, cards, navigation, move list + eval, coach, forms, feedback, states, sheet) in EN-light and AR-dark.

To re-render: start an emulator, then
```
./gradlew --offline :core:designsystem:installDebugAndroidTest
adb shell am instrument -w io.miro.shah.core.designsystem.test/androidx.test.runner.AndroidJUnitRunner
adb pull /sdcard/Android/data/io.miro.shah.core.designsystem.test/files/renders docs/design/renders
```
(`connectedDebugAndroidTest` uninstalls the test APK and deletes the PNGs, hence `am instrument`.)

The renders caught three real bugs that are now fixed: coach/engine arrows were never drawn (identity check on a re-created list), "?!" showed as "!?" and "−0.8" as "0.8−" in Arabic (now measured LTR), and move numbers reordered in RTL (now LTR-isolated).

Gallery on a device: install the app debug build, then
`adb shell am start -n io.miro.shah.debug/io.miro.shah.core.designsystem.gallery.GalleryActivity` (extra `--ez dark true` forces dark).

## Gaps / not done

- **Performance not measured.** The board is designed for 60 fps (single Canvas, animations and the drag pointer read only in the draw phase, piece bitmaps cached per square size, 64 semantics nodes recompose only on position/selection change), but I did not profile frame times on a device.
- **Premoves:** the premove tint is drawn (`BoardDecorations.premove`), but queuing a premove during the engine's turn is not implemented.
- **Sounds:** none (DESIGN-SYSTEM §7.4 sounds are not produced yet). The board fires haptics only.
- **King-in-check blink** needs the owner to call `state.blinkCheck(...)`; the board cannot tell *why* a move is illegal without rules.
- Not built: dropdown variant of move input, figurine notation, captured-piece row in Arabic figurines, app icon / onboarding wordmark, adaptive tablet layouts, the "Outside" coordinates option (not offered on phones by spec).
- Previews (`@ShahPreviews`) compile, but I did not open them in Android Studio; the PNGs above come from the device, not from preview rendering.
- Font size: the 8 bundled TTFs are ~2.6 MB (Inter static ~415 KB each), above the design estimate of 1.2–1.6 MB. Subsetting Inter is possible (see `third_party/fonts/README.md`).
- `libs.versions.toml` unchanged. `designsystem` gained `debugImplementation(activity-compose)` (gallery host) and androidTest deps pinned to cached versions (espresso 3.7.0, coroutines-test 1.10.2).
- Line endings: the repo's git config converts LF→CRLF on checkout; files were committed with LF.

## Licences

- Fonts: Inter 4.1 and IBM Plex Sans Arabic 1.1.0, SIL OFL 1.1, from the official GitHub releases — `third_party/fonts/` (OFL texts + SHA-256s).
- Pieces: cburnett (Colin M.L. Burnett) and merida (Armando Hernandez Marroquin), GPL-2.0-or-later per lila `COPYING.md` @ `2d17a3c3`, converted with `third_party/pieces/tools/svg2vd.py` — `third_party/pieces/` (licences, provenance, SHA-256s). No Chess.com or chesskey assets are used.
