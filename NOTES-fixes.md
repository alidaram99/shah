# NOTES — fixes from the v0.1.1 emulator walkthrough (`wave5/fixes`)

Branch `wave5/fixes` off `main` 6fc3474. Not merged, not pushed. `version.properties` and `CHANGELOG` untouched.
Not touched: `core/data`, `core/coach`, Room entities/migrations, `chesskey`, `private`.
Scope: `:app` (feature/review, feature/games) + two small, tested additions in `:core:designsystem` (eval graph).
Before/after screenshots: `docs/design/renders/v0.1.2/` (1080×2400, emulator-5554 API 36). Naming:
`{before|after}-{en-light|ar-dark}-{f10|f20}-{today|games|review-summary|review-summary-scrolled|review-moves}.png`
(`f10` = default font, `f20` = 200 % font scale). Extra: `after-*-review-summary-stopped-data.png`,
`after-*-review-moves-scrolled-end.png` (see below).

## 1. Eval graph

**What the data really is (correction to NOTES-followups).** The walkthrough note said the example game has no stored evals
for plies 11–12 and that the graph stops at ~76 %. I pulled the debug DB: the example game (`example:legal-1750`) has
engine evals for **every** ply (10: M2 for White, 11: M2, 12: M1, 13: M1). So nothing was missing. What looked like an early
stop was a drawing problem: a mate for White is 100 % White share, the fill is `evalWhite`, and in the light theme that is
the page colour, so the curve's region simply vanished into the page from ply 10 on (in AR/dark the same region is a pale
block touching the left edge). There was no outline.

Fix (`:core:designsystem`, `components/Evaluation.kt`): the curve now has a 2 dp `outlineStrong` contour and the graph a 1 dp
frame, so the whole width is always visible (before/after: `*-review-summary.png`).

**Real missing data: the rule (also in `docs/design/SCREENS.md`, eval graph row, and the KDoc of `EvalGraphSeries`).** The
old code drew every missing position as 50 % (an invented number) and `EvalGraph` would also have drawn the whole graph at the
final mate's share when only that was known. New rule, nothing is ever filled with a number the engine did not give:

* the graph always spans the whole game (index 0..n-1);
* before the first measured position: nothing drawn;
* between two measured positions: a dashed straight line joining the two measured values;
* after the last measured position: a dashed line held flat at the last measured value (a mate stays pinned to the edge);
* an end-cap (short vertical bar) at the last measurement before the first unmeasured run, plus a pill label
  «Mate found · analysis stopped» (last measurement was a mate) or «Not analysed from here»; no label while the analysis is
  still running (the tail is just not there yet). Labels are strings in `:app` (`review_graph_stopped_mate`,
  `review_graph_stopped`, AR + EN), passed in as `stoppedAtMateLabel` / `stoppedLabel` (optional params, so the gallery
  and other callers are unchanged). The label font is capped at 130 %. TalkBack gets the label appended to the summary.

Verified on the emulator by **temporarily nulling the evals of plies 11–13 in the debug DB** (then restored; the final
screens show the real data again): `after-en-light-f10-…-stopped-data.png`, `after-ar-dark-f10-…`, `after-en-light-f20-…`
(RTL mirrors: move 1 at the right, cap and dashes on the left).

Tests (`EvalGraphSeriesTest`, 9): complete series has no gap; the v0.1.1 game (forced-mate stop) spans all 14 positions and
holds the mate at the edge; interior gap = straight line; trailing gap flat; Black mate pinned to the bottom; nothing before
the first measurement (no invented 50 %); nothing measured; geometry spans the full range LTR and RTL (last position within
5 % of the far edge); scrub position ↔ ply round-trips both directions. The geometry helper (`EvalGraphGeometry`) replaced
the two copies of the scrub maths in `EvalGraph`.

Not done: no change to `AnalysisPipeline` (nothing to find: it stored all evals).

## 2. Review › Moves: explanation below the fold

Cause: the board block (two player strips, board, legend, move strip) is ~1700 px tall on a 2400 px screen, so the coach
panel started at ~y 1900 with 1–2 lines before the transport bar. (The transport bar is a sibling below the scrolling column,
so the *end* of the scroll was already clear of it; the problem was that the explanation could not be read without scrolling.)

Fix (`ReviewScreen.kt`, `MovesTab`): the board gives way, by design principle 1 ("its explanation sits right next to it").
`BoxWithConstraints` measures the region above the transport bar; the board block is capped (`boardBlockMaxWidth`) so that
title + three lines of body text fit under it (`explanationMinHeight`, scaled by font, clamped 100–200 %), never below a
260 dp floor, and centred. The constants are fixed allowances, not measured, so the board does not change size from ply to
ply. If even the floor does not fit (200 % font) the column scrolls as before; its end now has extra bottom padding and
clears the transport bar (`after-*-f20-review-moves-scrolled-end.png`, EN and AR: full text and both chips visible).
At 100 %: board 1080 → ~990 px wide, the whole explanation visible; at 200 %: 1 line → 3–4 lines visible before scrolling.

Checked (screens in the folder): EN light and AR dark, 100 % and 200 %.

Tests (`MovesLayoutTest`, 7): tall region keeps the full-width board; the 411×913 dp case leaves ≥ the reserved explanation
height; larger fonts shrink the block down to the floor, never wider than the screen; reserve clamps.

## 3. Games list cards (and Today)

Cause: `GameCard` used the Material `Card` + un-coloured `Text`s (container `surfaceVariant`-ish, content colour inherited), which
rendered as pale grey blocks with grey text that read as disabled. Fix: `ShahCard` (surface, radius `lg`) with explicit roles,
no new colours: title and the outcome/opening line `textPrimary`, date and accuracy/moments/status line `textSecondary`;
month headers, "My games" title and the empty-state texts also got explicit token colours. Contrast, computed from the token hexes (WCAG formula, AA = 4.5:1): textPrimary on surface 16.8:1 (light) / 14.9:1 (dark); textSecondary on surface 6.8:1 (light, `#565B67` on `#FFFFFF`) / 7.9:1 (dark, `#A9B0BE` on `#171B23`). I did not re-run `contrast.py` (no token changed).

**Today cards**: already use `ShahCard`/`ShahListCard` with `textPrimary`/`textSecondary` everywhere (code and screenshots:
`before-en-light-today.png`, `*-today.png`); no change needed. The Games page still mixes Material `TextButton`s and
filter chips with design-system components (unchanged, out of scope).

## 4. Other defects seen while verifying (fixed, all `:app`)

1. **Player strips clipped at large fonts** (name + captured-pieces row cut off at 150–200 %: "Legal ▲", "Saint Brie ♕ +8").
   The design system fixes the strip at 48 dp; Review now passes a min height that grows with the font
   (`playerStripHeight`). Same defect remains in the Play screen (outside my scope, see below).
2. **Review top bar subtitle cut to a sliver at 200 % (Arabic)**: the 64 dp bar cannot hold title + subtitle, so the
   subtitle (time control · date, also on the Games card) is dropped above 130 % (`showTopBarSubtitle`).
3. **Move-types card at 200 %**: "Opponent" broke into "Oppo / nent" and then clipped. Count columns are 88 dp and the header
   text is capped at 130 % (`capScale`); "Missed win" wraps legitimately.
4. The Moves explanation box did not fill the width (only matters with the new centred board column): now `fillMaxWidth`.

Tests for these are in `MovesLayoutTest` (strip height, subtitle rule, `capScale`).

## Remaining / not done

* `PlayerStrip` (Play screen) has the same fixed 48 dp height and clips at large fonts; the proper fix is in
  the design system (`heightIn(min)`), which I only touch for a provable, tested bug, and a Compose layout test is not
  possible here (no `ui-test`/Robolectric in the module). Not changed outside Review.
* `ShahTopBar` has the same fixed 64 dp problem for any screen with a subtitle at 200 %.
* Review chips row scrolls horizontally at 200 % ("Try the best…" cut, faded edge) — by the design-system `ChipRow`.
* Dark Games cards are now `surface` (#171B23) on `bg` (#0F1218) like Today; they are quieter than the old greyer cards
  (intended by the design system, no border in dark for non-hero cards).
* Arabic copy for the two new strings is mine (MSA), not reviewed by a native speaker.
* Not tested: TalkBack with the new graph label, fonts between 100 and 200 %, small (< 360 dp) screens, tablets/landscape.
* The previous note's remaining items not related to these fixes are unchanged.

## Verification

JDK 17, offline, this PC (2026-12-06):

```
./gradlew --no-daemon --offline -Pshah.skipSigning=true test :app:assembleDebug --rerun-tasks
```

```
BUILD SUCCESSFUL in 2m 20s — 359 actionable tasks: 359 executed
```

Debug-variant unit tests (JUnit XML), **0 failures, 0 errors**, 3 skipped (opt-in live / real-bundle smoke tests):
`:app` 80 · `:core:coach` 79 · `:core:data` 69 (1 skipped) · `:core:designsystem` 76 · `:core:engine` 41 · `:core:sources` 27 (2 skipped) ·
`:core:update` 46 · `:core:chess` 31 · `:core:analysis` 45 = **494** (was 478 in v0.1.1: +9 `EvalGraphSeriesTest`, +7 `MovesLayoutTest`).
Release variants: 418 JVM-android tests, same result (0 failures). I ran the full command twice (before the last 88 dp column
tweak and after it); the numbers above are from the second, final run.

Strings: `values` and `values-ar` both 353 `<string>/<plurals>` entries (was 351/351; +2 each: `review_graph_stopped_mate`,
`review_graph_stopped`), keys identical.

Emulator: APK built with `-Pshah.skipSigning=true -Pshah.engine.emulator=true :app:assembleDebug`, installed over the
v0.1.1 debug build (app data kept). Left as found except that the debug build is now the v0.1.2-fixes APK; font scale 1.0, light mode and English app locale were reset at the end, and the debug DB evals changed for the stopped-data test are restored.
