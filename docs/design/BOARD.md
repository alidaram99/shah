# Shah (شاه) Board spec v1.0

_Owner: لمسة. 2026-12-06. Implemented in `:core:designsystem` as `ShahBoard` (one component, configured by state; no second board implementation anywhere)._
_Tokens: `tokens.json › board`, `moveQuality`, `motion.piece`. Motion and haptics: DESIGN-SYSTEM.md §7._

The board is the product's most important surface. chesskey's board was its strongest asset (legible arrows, tap-to-move, resume; audit §7.2), so we keep those virtues. What we fix is the clutter around it, a quality judgement detached from the square, and the extra taps.

---

## 1. Board themes

### 1.1 Themes (original color pairs)

| id | AR / EN | Light square | Dark square | Coord on light | Coord on dark | Notes |
|---|---|---|---|---|---|---|
| `lapis` (**default**) | لازوردي / Lapis | `#E8E3D6` | `#7083AD` | `#3F5283` (5.97:1) | `#141929` (4.61:1) | Our signature: bone and muted lapis. Calm for long study sessions. |
| `walnut` | خشب الجوز / Walnut | `#ECDCBF` | `#9C7552` | `#6A4626` (6.18:1) | `#160E08` (4.62:1) | Classic wood feel. |
| `slate` | حجر / Slate | `#DDE0E5` | `#6E7887` | `#3E4654` (7.18:1) | `#000000` (4.70:1) | Neutral, low saturation. |
| `contrast` | تباين عالٍ / High contrast | `#F7F7F7` | `#4A5160` | `#2B303B` (≥ 4.5) | `#FFFFFF` (≥ 4.5) | For low vision and bright sunlight. |

All coordinate pairs are **≥ 4.5:1** (DECISIONS fix: coordinates are 9–10sp text, so the 3:1 large-text/UI threshold did not apply). Lapis, Walnut and Slate now use a deep "ink" tone of the theme's hue on both square colours — a light label on these mid-tone dark squares cannot reach 4.5:1 (white on Lapis-dark is only 3.79:1). High contrast keeps white on dark. See `contrast-report.txt`. The square-to-square contrast is 2.96 (lapis), 3.06 (walnut), 3.38 (slate) and 7.43 (contrast).

We deliberately do **not** offer a green-and-cream board or a brown `#F0D9B5/#B58863` copy, so that Shah doesn't look like another brand.

### 1.2 Board frame
- Edge-to-edge in Play/Review: no frame and no radius.
- Inset boards (Today hero thumbnail, coach mini-board, My games preview): radius `sm` 8 with a 1dp `outline` border, clipped.
- No wood textures, no gradients, no square noise in v0.1. Flat squares render faster and read better.

### 1.3 Dark mode
The board keeps the same square colors in dark mode, because a board that changes with the theme confuses pattern memory. The board area does not get a dimming overlay. Only the UI around it changes.

### 1.4 Square rendering
The board is drawn with a single `Canvas`: squares, then highlights, then pieces, then **coordinates**, then arrows, then badges, then the drag ghost (drawing coordinates after pieces with a `0.04 × square` corner inset keeps piece bases from hiding them). Don't use 64 composables. Squares are integer-pixel aligned: compute `squarePx = floor(boardPx / 8)` and centre the remainder as transparent padding. This avoids hairline seams.

---

## 2. Piece sets

### 2.1 Default: **cburnett** (Colin M.L. Burnett)
- **Licence:** multi-licensed by the author on Wikimedia Commons ("You may select the license of your choice"): GFDL 1.2+, **CC BY-SA 3.0**, **3-clause BSD**, and **GPL v2 or later**. Lichess's `COPYING.md` lists it as "GPLv2+". Shah is GPL-3.0-or-later, so we take it under **GPL-2.0-or-later** (compatible). We also keep the BSD-3 notice, which is the simplest obligation.
- Sources: https://commons.wikimedia.org/wiki/File:Chess_klt45.svg (and the sibling files `Chess_{k,q,r,b,n,p}{l,d}t45.svg`), or the copy in lichess-org/lila `public/piece/cburnett/`.
- **Why the default:** it has the most legible silhouettes at 40–50dp, it is the most familiar shape family for learners, and white pieces carry a dark outline that works on all four themes.
- Files: `core/designsystem/src/main/res/drawable/piece_cburnett_{w,b}{k,q,r,b,n,p}.xml`, converted from SVG to VectorDrawable (Android Studio "Vector Asset" or `vd-tool`). Keep the original geometry; strip only metadata. The licence file goes in `third_party/pieces/cburnett/LICENSE.txt` with author, source URL and chosen licence.
- Verified on 2026-12-06: the Commons file page lists the four licences above, and lila `COPYING.md` lists cburnett as "Colin M.L. Burnett, GPLv2+".

### 2.2 Alternative: **merida** (Armando Hernandez Marroquin)
- **Licence:** GPLv2+, per lila `COPYING.md` (verified 2026-12-06). This is compatible with GPL-3.0-or-later.
- This is a more traditional, book-like look, offered in Settings › Board › Pieces.
- Source: lichess-org/lila `public/piece/merida/`. The licence goes in `third_party/pieces/merida/`.

### 2.3 Sets we must NOT use
- Any CC BY-NC-SA set (california, cardinal, maestro, staunty, fresca, horsey, tatiana, gioco, dubrovny, icpieces, anarcandy, disguised, caliente, monarchy, xkcd), because the NC term conflicts with GPL distribution.
- "Freeware" or unclear sets (alpha, companion, leipzig, chess7, riohacha).
- Any Chess.com piece set, in any form.
- chesskey's piece drawables: they aren't needed, and Shah should not inherit chesskey's look.

### 2.4 Piece rendering
- Piece size is 100% of the square (cburnett's 45×45 viewBox already has padding). The dragged piece is 115%.
- Captured-pieces row in the player strip: 16dp glyphs from the same set, overlapping by 6dp within the same type.
- Figurine notation (optional, Q4) uses the same set at 14dp inline.

---

## 3. Highlights (square overlays)

Overlays are drawn on top of the square color and under the pieces. Values are in `tokens.json › board.overlay`.

| Highlight | Visual | When |
|---|---|---|
| **Last move** | Per-square-colour tokens: `lastMoveOnLight` `#F2C14E` @ 45% on light squares; `lastMoveOnDark` solid `#CCAD66` on lapis, slate and contrast dark squares (`#C39750` on walnut dark squares) | Always, for the most recent move on the board (both sides) |
| **Selected piece** | Per-square-colour tokens: `selectedOnLight` `#F2C14E` @ 68% on light squares; `selectedOnDark` solid `#E8C45A` on dark squares | After tap-select or during drag |
| **Legal move (empty square)** | Dot, 30% of square diameter, `#1B1D24` @ 24%, centred | While a piece is selected and Settings › Board › Show legal moves is on (default on) |
| **Legal capture** | Ring inside the square edge, stroke 9% of the square, `#1B1D24` @ 24% | Same |
| **Drag target** | 3dp inner stroke `#FFFFFF` @ 75% | Square under the finger while dragging |
| **Check** | Radial gradient on the king's square: `#E5383B` @ 90% centre → 0% at the edge, plus a 2dp ring at 60% | The king is in check (both sides) |
| **Premove** | `#7B45C2` @ 50% on from/to squares | A premove is queued (Play vs engine; Settings › Board › Premoves, default off) |
| **Hint** | 3dp inner stroke `accent` `#E0A526`, gently pulsing 100% ↔ 55% every 1.2s (static under reduce motion) | Coach hint step 1 in moments/puzzles ("look here") |
| **Key square** (coach) | 3dp inner stroke of the arrow color it relates to | Coach explanations that refer to a square without a move |

The overlay order (bottom → top) is: last move, check, premove, selected, hint, legal dots/rings, drag target.

---

## 4. Arrows

Values are in `tokens.json › board.arrow`.

| Kind | Color | Style | Meaning (and legend label AR / EN) |
|---|---|---|---|
| `best` | `#0C8A6A` @ 88% | solid | The engine's best move «الأفضل» / "Best" |
| `played` | `#C62F3A` @ 60% | solid, thinner shaft (`0.12` square) | The move actually played when it was a mistake «نقلتك» / "Your move" (suppressed when its from/to matches the current `lastMove` highlight) |
| `threat` | `#E8792F` @ 90% | **dashed** (dash 0.35 square, gap 0.2 square) | What the opponent threatens «التهديد» / "Threat" |
| `idea` | `#7B45C2` @ 85% | solid | Coach's plan/idea arrows «فكرة» / "Idea" |
| `user` | `#E0A526` @ 90% | solid | Arrows the player draws |

**Geometry (in units of one square):** shaft width 0.17, head length 0.42, head width 0.48. The start is inset 0.22 from the origin centre (so the arrow does not hide the piece), and the head ends 0.08 short of the target centre. Knight moves are drawn as an **L** (long leg first, rounded 90° joint), not a diagonal.

Every arrow gets a **halo**: a 1.5dp outline in `#FFFFFF` @ 55% under the arrow fill. That keeps arrows readable on any board theme, including blue-ish lapis squares.

**Rules:**
- **Max 3 arrows at once.** If the coach wants more, it steps through them.
- If two arrows share a target, offset their heads by 0.1 square.
- Suppress the `played` arrow whenever its `from`/`to` matches the current `lastMove` square highlight so the arrow does not hide the tint. When shown, `played` uses a thinner shaft (`0.12` square vs `0.17` for `best`) and `60%` alpha so it stays distinguishable from `best` without relying on hue.
- A 32dp legend row (`ArrowLegend`) appears directly under the board only when ≥ 2 distinct labelled arrow kinds are visible (e.g., "▬ Your move ▬ Best", up to 3 items). Each swatch is `16×4dp` matching the line style (solid, or two `6dp` dashes with a `4dp` gap for `threat`).
- Arrows animate by growing over 180ms (instant under reduce motion).
- **Drawing arrows (user):** long-press a square (300ms, `LongPress` haptic), drag to the target, release. Long-press + release on the same square toggles a `user` key-square ring. Tapping anywhere without a long-press clears user arrows. This is available in Review and in the free board, but **not in Play** (it could be mistaken for a move).

---

## 5. Move-quality badges (original styling)

The classification comes from `:core:analysis` (win-%-based, ported from chesskey). The design is ours: tiers are encoded by **shape**, so color is never the only cue.

| Quality | AR / EN | Shape | Fill | Glyph (onColor) |
|---|---|---|---|---|
| brilliant | عبقرية / Brilliant | **8-point star** (two overlapping squares, 45°; a nod to Arab geometric art) | `#E0A526` | `!!` in `#1A1206` |
| great | نقلة قوية / Great | circle | `#2A4DB8` | `!` white |
| best | الأفضل / Best | circle | `#0B7A6B` | check icon white |
| excellent | ممتازة / Excellent | circle | `#0B7A6B` | thumb-up icon white |
| good | جيدة / Good | circle | `#6B7280` | small dot white |
| book | افتتاح معروف / Book | circle | `#86643F` | open-book icon white |
| inaccuracy | غير دقيقة / Inaccuracy | **rounded square** (radius 30%) | `#F2B53A` | `?!` in `#1A1206` |
| mistake | خطأ / Mistake | rounded square | `#E8792F` | `?` in `#1A1206` |
| miss | فرصة ضائعة / Missed win | rounded square | `#7B45C2` | eye-off icon white |
| blunder | خطأ فادح / Blunder | **diamond** (rotated square) | `#C62F3A` | `??` white |

All glyph pairs pass 4.5:1 (see `contrast-report.txt`).

**On the board:**
- The badge is placed on the **destination square**, at the **absolute top-right** corner (never mirrors in RTL, so it never collides with the top-left rank digits), overlapping the square edge by 25% of the badge, at 40% of the square size (about 20dp on a 50dp square, min 18dp). It has a 1.5dp ring in `#FFFFFF` (light theme) or `#0F1218` (dark theme) to separate it from any square or piece.
- Only the **current** move's badge is shown on the board. It pops in after the piece lands (spring, DESIGN-SYSTEM §7.2).
- For mistakes (?!, ?, ??, miss), the board also shows the `played` arrow and (after "Show best") the `best` arrow.

**In text and lists:** mini badges are **16dp** next to SAN (**18dp** bounding box for the diamond and 8-point star so the inner glyph area stays ≥ 12dp), placed **after** the SAN (`Nxe5 ?`). Glyph text uses Inter Bold at `max(9sp, 0.55 × badge)` (dp-locked across font scales) with `-0.5sp` letter spacing for two-character glyphs (`!!`, `?!`, `??`). The full badge is 20dp plus its name in the coach line ("**Blunder** — the knight on e5 is left undefended").

**Badges shown by default:** to keep noise low for a 600–700 player, the move strip shows mini badges only for brilliant, great, inaccuracy, mistake, miss and blunder. Best/excellent/good/book appear only on the current move. Review › Summary shows counts for all of them.

---

## 6. Coordinates

- **Default:** inside the squares, drawn **above pieces** (§1.4) with a `0.04 × square` corner inset. File letters (a–h) sit on the bottom rank at the bottom-right corner of each square. Rank digits (1–8) sit on the left file at the top-left corner. These positions are absolute: **coordinates never move in RTL**, because the board never mirrors.
- **Small boards:** inside coordinates are automatically hidden when squares are smaller than **28dp** (`coordMinSquare`, e.g. Today thumbnails and My games previews).
- Font: Inter Bold, size = 20% of the square (about 10sp on a 50dp square, minimum 9sp). Color uses the theme's `coordOnLight` / `coordOnDark` (≥ 4.5:1). Weight: Inter Bold (raised from SemiBold for the small size).
- Always Latin letters and Western digits, in both languages, because standard notation is Latin.
- When flipped (Black at the bottom), the labels follow: h…a along the bottom and 8…1 down the left.
- Settings › Board › Coordinates: Inside (default) / Off. "Outside" is not offered on phones (it wastes 16dp per side).

---

## 7. Interaction

### 7.1 Tap to move (primary method)
1. Tap your piece: it is selected, legal targets show, and `SegmentTick` plays.
2. Tap a legal target: the move is made (160ms) with `GestureEnd`, plus `Confirm` on a capture.
3. Tapping another of your pieces switches the selection. Tapping the selected piece again or an empty non-legal square clears the selection. Tapping an opponent piece that isn't capturable clears the selection.
4. Tap on an illegal target with a selection: the selection clears, the `Reject` haptic plays, and nothing else happens. There is no toast for simple misses.
5. If the move is illegal because it leaves the king in check, the king square blinks with the check overlay twice (300ms). TalkBack says "Your king would be in check" «ملكك سيكون في كش».

### 7.2 Drag and drop
- Drag starts after 8dp movement or immediately on a touch-down that is held for ≥ 120ms. The piece lifts (115%, offset up 0.25 square, e4 shadow). The origin square shows the selected tint, and the piece at the origin is drawn at 30% opacity.
- The square under the finger gets the drag-target stroke. Legal targets show as in tap mode.
- Drop on a legal square: settle 90ms and commit. Drop elsewhere or off-board: spring back with `Reject`.
- Both tap and drag are always active. There is no setting to pick one (fewer settings).

### 7.3 Turn rules by context

| Context | Who can move | Notes |
|---|---|---|
| Play vs engine | Only your color, only on your turn. With premoves on: you can queue one premove during the engine's turn. | Long-press arrows are disabled. |
| Review | Either side. Moving off the main line creates a **variation** (the move strip shows a "Variation" chip with "Back to game" «رجوع للمباراة»). | Badges show for game moves. Variation moves get an engine badge after analysis (≤ 1s on device). |
| Moment / puzzle | Only the side to move. A wrong move is undone after 600ms (piece slides back) with a soft `snd_try_again`. | Hint ladder: see SCREENS.md §Today. |
| Coach mini-board | Not interactive. Tap opens the full board. | |

### 7.4 Accessible move input
The board's overflow menu (⋮ → "Enter move" «أدخل نقلة») opens a sheet with two dropdowns: piece (with square), then destination, listing only legal moves in SAN with spoken names. There is also a text field that accepts SAN or UCI ("Nf3", "g1f3"). This is required for TalkBack users and useful on small screens.

### 7.5 Board controls (where present)
Flip «اقلب الرقعة» (icon, both Play and Review), "Enter move", "Copy position (FEN)" (Review only, in the overflow; FEN is fine in an overflow menu, never on the main surface).

---

## 8. Eval bar
See DESIGN-SYSTEM.md §8.7. It lives at the board's inline-start edge. It is off in Play by default, and on in Review (bar only, number hidden by default).

## 9. Performance budget
- Board composition < 4ms per frame on the S25 Ultra. No allocation in the draw lambda (pre-build paths for arrows and badges).
- Piece vectors are rasterised once per square size into a `ImageBitmap` cache (12 bitmaps per set and size).
- Engine work never runs on the main thread. The board shows "Analysing…" in the explanation area, not on the board.
