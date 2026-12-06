# Shah (شاه) Design System v1.0

_Owner: لمسة (design). 2026-12-06. Package `io.miro.shah.core.designsystem`._
_Companion files: [BOARD.md](BOARD.md), [SCREENS.md](SCREENS.md), [tokens/tokens.json](tokens/tokens.json) (source of truth), [ShahTokens.kt](../../core/designsystem/src/main/kotlin/io/miro/shah/core/designsystem/ShahTokens.kt), [tokens/contrast-report.txt](tokens/contrast-report.txt)._

If this document and `tokens.json` disagree, `tokens.json` wins. No screen may hard-code a color, size, duration or radius. Use the tokens.

## v1.1 «المجلس» deltas (2026-12-06)

v1.1 evolves this system; it does not restart it. The full delta spec is DESIGN-SYSTEM-DELTAS (design-majlis); the prototype CSS `tools/shell.css` is the reference implementation. In code:

- **Colours:** `coachSurface` → `coachSurfaceEnd` (vertical gradient, `ShahColors.coachSurfaceBrush`) and `coachEdge` (1dp, decorative) in both themes. `ShahColors.mqText(q)` gives the move-quality TEXT colour (verdicts, kickers); `MoveQuality.color` stays for fills only. All pairs are in `tokens.json` `$contrastChecks` (report: `tokens/contrast-report.txt`).
- **Board:** `ArrowKind.Danger` (#C62F3A α .85, solid). The white halo (α .55, 3 units of 100 per square each side) is drawn on every arrow. Short-arrow rule below 1.6 squares (insets .10/.04, head ≤ .42 × length, head width ≥ 1.9 × shaft). `BoardDecorations.pulse` = red "problem square" ring (r .41, stroke .07, 1.2 s opacity pulse, static with reduce motion). Badges sit at (+.84, +.16) of the square, clamped inside the board (cx ≤ 7.79, cy ≥ .21 squares).
- **Components** (`components/Majlis.kt`): `NadeemAvatar` (28/36/54/72, idle/talking/thinking), `CoachLine`, `RailTile`, `GameRow`, `ShahBottomNav` (BottomNav v2, 78dp, raised centre Nadeem button; replaces §8.5 `ShahTabBar`), `StatusChip`. Icons: `Home`, `Knight`, `Ladder`, `Branch`, `AnalysisBoard`, `Bolt`.
- **Retired:** the v0.2 SessionStepper and StreakChip and their tokens (stepper*, sessionProgress*, streakChipHeight, motion stepperDraw/streakPulse/streakTick, sound sessionComplete). StepHeader and AddedToMemoryChip now use `stepProgressHeight`/`stepProgressGap` and `memoryChipHeight`.

---

## 0. What we learned from chesskey (and must not repeat)

The 2026-12-04 independent audit (`<chesskey>\audit\2026-12-04-independent-audit\REPORT.md`, §6–7) found these problems. Each one has a rule here:

| chesskey problem | Shah rule |
|---|---|
| Home had six equal doors and no recommendation | **One primary action per screen.** Exactly one filled primary button is visible at a time. Everything else is secondary, ghost or a list row. |
| Interface "reads as a tool panel: dense chips, small captions, many borders" | **Space over lines.** Cards are separated by 12–24dp of space, not by borders. Captions (12sp) are never the only carrier of important information. Max 2 chips in a row on main screens. |
| Three vocabularies at once (chess, product, engineering: nodes, hash, UTC, MultiPV…) | **One vocabulary: chess in plain words.** Banned on main screens: nodes, hash, edition, sample, UTC, MultiPV, token, depth, engine route, CKP. Settings > Advanced is the only place technical words may appear. |
| Feedback reports what the app recorded ("1 attempt · 0 to revisit") | **Feedback reports what the player achieved** ("You found the defence"). |
| Coach board needed an extra "Use on board" tap | **Any position the coach shows opens the board directly** (one tap). |
| Branch tree rendered as an indented staircase | Move list is a single strip/table. Variations are shown inline as one indented line at most. See §8.6. |
| Back glyphs not mirrored, hard-coded strings, mixed dialects | Full RTL rules (§10), every string in `strings.xml`, one register: plain Modern Standard Arabic. |
| Explanations hidden below the fold | The explanation of the current move sits **directly under the board**, never in a tab. |

---

## 1. Brand

**Name.** «شاه» means *king*. It is the root of the word *chess* itself and of *checkmate* (شاه مات, "the king is helpless"). The brand is old, calm and confident, not loud.

**Feel in three words:** calm, warm, clear (هادئ، دافئ، واضح).
The app should feel like a good private teacher's study: a warm, quiet room with one board on the table. It should not feel like an arcade or a stock-trading dashboard.

**Visual signature (original, ours):**
- **Lapis + saffron.** Lapis lazuli blue (`#2A4DB8`) is the working color. Saffron (`#E0A526`) is used rarely, only for moments that deserve celebration: brilliant moves, a solved moment, the crown dots. Bone white (`#F6F4EF`) is the paper.
- **The three dots of ش as a crown.** The letter ش carries three dots, arranged like the points of a crown. That is our mark: three saffron dots above a simple king-head silhouette. It appears in the app icon, the coach avatar and the empty states. Never use another brand's pawn or knight logo.
- **No chunky "3D" buttons, no green-and-cream board, no green primary.** These belong to other brands' trade dress, so we keep away from them. Our buttons are flat, with a press-scale animation and a tonal state layer.

**Design principles** (in priority order, to settle disagreements):
1. **The board is the hero.** On any screen with a position, the board gets the most space, and its explanation sits right next to it.
2. **Tell him what to do now.** Every screen answers the question "what next?" with one primary action.
3. **Plain words, real evidence.** Any claim about his play points at a move in his own game.
4. **Kind, never punishing.** Mistakes are information. We never use red full-screen flashes, buzzers or shame copy.
5. **Arabic first, bilingual always.** Design in Arabic RTL first, then check English LTR. Neither may look like a translation.
6. **Quiet by default, rich on request.** Numbers (eval, accuracy) are one tap away, not shouted.

**App icon (adaptive, 108dp canvas, 66dp safe zone).** Background is Lapis `#2A4DB8`, with a subtle radial lightening to `#3557C4` at the top-start. The foreground is a bone (`#F6F4EF`) king-head silhouette: a rounded dome on a short collar, built from geometric primitives and 40dp tall. Above it sit three saffron (`#E0A526`) dots, arranged as ش's dots (two on the bottom and one centred above), 7dp each. The monochrome layer uses the same silhouette with the dots. The icon is drawn by us as a vector. It is not derived from any piece set.

**Wordmark.** «شاه» set in IBM Plex Sans Arabic Bold, with the ش dots replaced by three saffron circles. The Latin form is "Shah" in Inter SemiBold. Show it only in onboarding and About, never in the top bar of working screens.

---

## 2. Color

All values are in `tokens.json › color.light / color.dark`. Every text and UI pair below was checked with `tokens/tools/contrast.py` against WCAG 2.1 AA: 99 pairs, 0 failures. The output is in [`tokens/contrast-report.txt`](tokens/contrast-report.txt).

### 2.1 Roles

| Token | Light | Dark | Use | Checked pair (min ratio) |
|---|---|---|---|---|
| `bg` | `#F6F4EF` | `#0F1218` | App canvas | — |
| `surface` | `#FFFFFF` | `#171B23` | Cards, sheets, nav bar | — |
| `surfaceRaised` | `#FFFFFF` | `#1F2430` | Raised cards (dark theme steps up) | — |
| `surfaceSunken` | `#ECE9E1` | `#232835` | Inputs, move strip, chips, segmented track, wells (dark steps up vs `bg` 1.27:1; textPrimary 12.68; textSecondary 6.76) | ≥ 6.76 |
| `outline` | `#E0DBD0` | `#2A303D` | Decorative dividers only | — |
| `outlineStrong` | `#8C877A` | `#6A7285` | Input border, secondary button border, eval bar border | 3.26 (L) / 3.58 (D) ≥ 3 |
| `textPrimary` | `#1B1D24` | `#ECEEF3` | Body, titles | ≥ 13 |
| `textSecondary` | `#565B67` | `#A9B0BE` | Meta, captions, placeholders | 5.6 (L on sunken) / 7.1 (D on raised) |
| `textDisabled` | `#A3A6AE` | `#5C6372` | Disabled controls only | exempt |
| `primary` | `#2A4DB8` | `#9DB2F7` | Primary button, links, selection | onPrimary 7.4 / 8.4 |
| `primaryContainer` | `#DEE5FA` | `#22336E` | Tonal button, selected chip, nav indicator | ≥ 9 |
| `accent` | `#E0A526` | `#F0B640` | Saffron **fills** (brilliant, crown dots, streak) | onAccent 8.5 |
| `accentText` | `#855600` | `#F0B640` | Saffron **text** | ≥ 5 |
| `success` / `…Container` | `#1D7348` / `#DDF1E5` | `#6FD39C` / `#123826` | Correct answer, "found it" | ≥ 5.3 |
| `warning` / `…Container` | `#8A5A00` / `#FCEFD2` | `#F2C46B` / `#3A2B0A` | Inaccuracy, low-key alerts | ≥ 5 |
| `danger` / `…Container` | `#B3261E` / `#FBE3E1` | `#FF8A80` / `#4A1512` | Errors, destructive actions | ≥ 5.6 |
| `coachBubble` | `#FFFFFF` + outline | `#1F2430` | Coach messages | ≥ 13 |
| `userBubble` | `#2A4DB8` | `#22336E` | User messages | 7.4 / 9.6 |
| `evalWhite` / `evalBlack` | `#F4F3EF` / `#2B2E36` | `#E9E8E3` / `#2B2E36` | Eval bar halves | 12.6 |
| `scrim` | black 40% | black 60% | Behind sheets/dialogs | — |

### 2.2 Rules
- **Color is never the only signal.** Move quality uses color, shape and glyph together. A win/loss result uses color, a letter and a word. Errors use an icon and text.
- Saffron is **≤ 5% of any screen**. If two saffron things compete, one of them is wrong.
- Red (`danger`) is for system errors, destructive actions and the small "L" loss marker in game lists. A player's chess mistake is not a system error, so it uses the move-quality colors (BOARD.md §5), never `danger` backgrounds.
- **State layers** (pressed/hovered/focused/dragged) are an overlay of the content color at these alphas: pressed 12%, focused 12%, hovered 8%, dragged 16%. Example: primary button pressed = `primaryPressed` fill (explicit token) plus scale 0.97.
- **Dark theme is not inverted light.** Surfaces step up in lightness (`bg` → `surface` → `surfaceRaised`) instead of using shadows. The board keeps its own colors in dark mode (BOARD.md §1.3).
- **Theme choice:** System (default) / Light / Dark, in Settings › Appearance.

---

## 3. Typography

### 3.1 Typefaces (free licences)

| Role | Family | Licence | Weights bundled | Files (`core/designsystem/src/main/res/font/`) |
|---|---|---|---|---|
| Arabic UI (when app language = Arabic) | **IBM Plex Sans Arabic** (Bold Monday / IBM) | SIL Open Font License 1.1 | 400, 500, 600, 700 | `ibm_plex_sans_arabic_regular.ttf`, `…_medium.ttf`, `…_semibold.ttf`, `…_bold.ttf` |
| Latin UI (when app language = English) | **Inter** (Rasmus Andersson) | SIL Open Font License 1.1 | 400, 500, 600, 700 (static) | `inter_regular.ttf`, `inter_medium.ttf`, `inter_semibold.ttf`, `inter_bold.ttf` |
| Notation and numbers (both languages): SAN, ratings, clocks, eval, accuracy | **Inter** with `tnum` (tabular figures) | SIL OFL 1.1 | 500, 600 | same files |

**Why this pairing.** Plex Sans Arabic is a clear, modern Naskh-influenced sans with open counters, and it stays readable at 13sp. It also ships matching Latin glyphs, so mixed strings in the Arabic UI (opponent names, "Chess.com") look consistent. Inter is the most legible free Latin UI face and has true tabular figures, which keeps move lists and clocks from jittering.

**How to apply (engineer).** Pick the family by **app language**, not per character. Arabic UI → `PlexArabic` for all text styles except `notation` and `number`. English UI → `Inter` everywhere. Android font fallback only covers characters a font lacks, so do not rely on it to mix families.

Get the fonts from the official repositories only (github.com/IBM/plex for Plex Sans Arabic, github.com/rsms/inter for Inter). Copy each font's `OFL.txt` to `third_party/fonts/` and list it in Settings › About › Licences. Expected cost is about 1.2–1.6 MB for 8 static TTFs (to verify at build). If the APK budget is tight, subset Inter to Latin + Latin-1 + punctuation + digits.

**Digits.** Use Western digits (0–9) in both languages for ratings, move numbers, clocks, eval and dates. This matches chess notation and Chess.com, which Ali uses daily. See Open question Q3.

### 3.2 Scale

The sizes are in `tokens.json › type`. Arabic runs +1sp at body sizes and has a taller line height (~1.6×), because Arabic letterforms carry ascenders, descenders and dots.

| Style | EN size/line, weight | AR size/line, weight | Use |
|---|---|---|---|
| `display` | 34/40, 600 | 34/50, 700 | Result sheet ("You won"), big streak |
| `headline` | 24/32, 600 | 24/36, 700 | Screen title (large top bar), onboarding titles |
| `title` | 20/28, 600 | 20/32, 600 | Card titles, sheet titles |
| `titleSmall` | 16/24, 600 | 17/26, 600 | List row titles, player names |
| `body` | 16/24, 400 | 17/28, 400 | Coach messages, explanations, paragraphs |
| `bodySmall` | 14/20, 400 | 15/24, 400 | Secondary lines, metadata |
| `label` | 15/20, 600 | 16/22, 600 | Buttons, tabs, chips |
| `labelSmall` | 13/18, 500 | 14/20, 500 | Nav labels, badges with text |
| `caption` | 12/16, 500 | 13/20, 500 | Timestamps, legal footnotes; never the only carrier of meaning |
| `notation` | 15/22, 500, Inter tnum | same | SAN in move list, move chips |
| `number` | 28/34, 600, Inter tnum | same | Rating, accuracy %, counters |

**Rules.**
- Minimum on-screen size: 12sp in EN and 13sp in AR. Board coordinates are the only exception (BOARD.md §6).
- **Font scale:** support up to 200%. Text must wrap; never truncate a chess explanation. Titles may truncate with an ellipsis after 2 lines. Buttons grow in height, never shrink their text.
- Do not use letter-spacing in Arabic (it breaks the joins) or ALL CAPS in English.
- Line length for paragraphs is at most ~65 characters EN and ~55 AR (`maxContentWidth` 640dp on tablets).

---

## 4. Spacing, layout, radius

**Spacing scale (dp):** `xxs 2 · xs 4 · sm 8 · md 12 · lg 16 · xl 20 · xxl 24 · x3 32 · x4 40 · x5 48 · x6 64`. Nothing off-scale.

| Layout token | dp | Notes |
|---|---|---|
| `screenPadding` | 16 | Phone side padding (24 for windows ≥ 600dp) |
| `cardPadding` | 16 | Inside cards |
| `sectionGap` | 24 | Between sections |
| `itemGap` | 12 | Between cards in a list |
| `topBarHeight` | 64 | Small top bar. Large title variant adds 48 above content and collapses on scroll. |
| `bottomNavHeight` | 72 | Plus the system gesture inset |
| `minTouch` | 48 | Every tappable thing has ≥ 48×48dp hit area, even if drawn smaller |
| `buttonHeightLarge / buttonHeight / buttonHeightSmall` | 56 / 48 / 36 | Small buttons still get a 48dp hit area |
| `listRow / listRowTwoLine` | 56 / 72 | |
| `playerStrip` | 48 | Above and below the board |
| `moveStrip` | 44 | Horizontal move list |
| `evalBarWidth` | 10 | Vertical eval bar |

**Board sizing (phones).** The board is **edge-to-edge** in Play and Review (width = window width − eval bar when shown). Its height must leave at least `playerStrip×2 + moveStrip + 120dp` for the explanation area. On short windows (height < 680dp) the board shrinks to fit, and side padding appears automatically. Galaxy S25 Ultra at default display size is about 412dp wide, so each square is about 50dp, which clears the 48dp touch target. Landscape or ≥ 600dp: the board goes on the start side at full height, with the panel on the end side (min 320dp).

**Radius scale (dp):** `xs 4 · sm 8 · md 12 · lg 16 · xl 24 · xxl 28 · full`.
| Component | Radius |
|---|---|
| Buttons | `md` 12 |
| Cards, coach bubbles (with one tail corner at `xs` 4) | `lg` 16 |
| Chips, segmented control, nav indicator, progress pills | `full` |
| Bottom sheet (top corners) | `xxl` 28 |
| Dialogs | `xl` 24 |
| Inputs | `md` 12 |
| Board edge-to-edge | 0 |
| Board inset (thumbnails, coach mini-boards) | `sm` 8 |

---

## 5. Elevation

| Level | dp | Light | Dark | Used by |
|---|---|---|---|---|
| e0 | 0 | flat | flat | Most content; cards on `bg` are flat `surface` (no border) |
| e1 | 1 | ambient shadow 8% | `surfaceRaised` | Hero card on Today, coach mini-board |
| e2 | 3 | shadow 10% | `surfaceRaised` + `outline` 1dp | Top bar *after scroll*, bottom nav |
| e3 | 6 | shadow 12% | `surfaceRaised` + `outline` 1dp | Bottom sheets, extended FAB |
| e4 | 12 | shadow 12% | `surfaceRaised` + `outline` 1dp | Dialogs, dragged piece shadow |

Shadow color is `#1B1D24`. Use at most 2 elevation levels per screen.

---

## 6. Iconography

- **Base set:** Material Symbols **Rounded** (Apache 2.0), via `androidx.compose.material:material-icons-extended` (`Icons.Rounded.*`, `Icons.Outlined.*`). R8 strips the unused ones.
- **Grid:** 24dp icon in a 48dp touch target, with 2dp optical stroke. In the nav bar, inactive icons are Outlined and active icons are Rounded (filled). Elsewhere use Rounded.
- **Sizes:** 20dp inline with text, 24dp standard, 32dp in empty-state circles, 48dp in onboarding illustrations.
- **Custom icons** (ours, drawn as `ImageVector` on the same 24dp grid with 2dp strokes and round caps; never copied from another app): `ic_crown_dots` (brand), `ic_coach` (speech bubble with three crown dots), `ic_engine` (gear-tooth king), `ic_key_moment` (diamond with a dot), `ic_board_flip` (two curved arrows around a square), `ic_eye_off_target` (missed-win badge), `ic_book_open` (book badge), `ic_hint` (lit lamp), `ic_takeback` (curved arrow + piece).
- **Mirroring in RTL:** mirror the icons that show direction or flow (back, forward, chevrons, send, undo/redo, list-with-arrow, open-in, reply). Never mirror check, clock, search, settings, play-pause, flag, crown, piece glyphs, the board-flip icon, or anything with letters or digits. In Compose use `Icons.AutoMirrored.Rounded.*` where available. For custom vectors set `autoMirror = true` only on directional icons.
- Every icon-only button has a `contentDescription` in both languages (strings.xml).

---

## 7. Motion, haptics and sound

### 7.1 Motion tokens

| Token | ms | Easing (cubic-bezier) | Use |
|---|---|---|---|
| `micro` | 90 | standard (0.2, 0, 0, 1) | Press feedback, toggles, chip selection |
| `short` | 150 | standard | Fades, icon swaps, badge colour |
| `medium` | 220 | enter (0.05, 0.7, 0.1, 1) / exit (0.3, 0, 0.8, 0.15) | Sheets, cards appearing, page transitions |
| `long` | 300 | standard | Board flip, large layout changes |
| `xlong` | 450 | standard | Eval bar, celebration |

**Navigation transitions.** Between tabs: crossfade at `short` with no slide. Push into a detail: the new screen slides in from the inline-end by 30% of the width plus a fade, at `medium` with enter easing. Back is the reverse. In RTL the inline-end is on the left, so push comes from the left.

### 7.2 Piece and board motion (canonical; BOARD.md refers here)

| Event | Motion |
|---|---|
| Tap-to-move (user) | Piece translates 160ms, standard easing |
| Drag and drop | Piece follows the finger 1:1 and lifts (scale 1.15, offset up by 0.25 square so it is visible above the finger, e4 shadow). On drop it settles into the square in 90ms, enter easing. |
| Illegal drop | Spring back to origin (damping 0.72, stiffness 700) plus the "reject" haptic. No red flash. |
| Opponent / engine move | 220ms, standard, so the eye can follow it |
| Review step (next/prev) | 140ms. When steps arrive < 180ms apart (fast tapping or long-press auto-repeat), animation is 0ms. |
| Capture | Captured piece fades out 120ms while the capturer arrives |
| Castling | King and rook move together, both 160ms |
| Promotion | Pawn moves, the picker appears (§8.12), the chosen piece cross-fades in 120ms |
| Board flip | 300ms crossfade + 180° rotation of square positions (pieces stay upright) |
| Move-quality badge | Pops in after the piece lands: scale 0.6 → 1, spring (damping 0.55, stiffness 700) |
| Arrows | Grow from start to end in 180ms, standard |
| Eval bar | Height animates 450ms, standard |

**Reduce motion.** When Settings › Accessibility › Reduce motion is on, or Android "Remove animations" is set (`Settings.Global.ANIMATOR_DURATION_SCALE == 0`): piece moves become instant (or a 60ms crossfade), and there are no springs, no rotation and no celebration. Arrows appear instantly. Never animate while the user is scrubbing.

### 7.3 Haptics (Compose `HapticFeedbackType`, Compose BOM 2025.10)

| Event | Haptic |
|---|---|
| Pick up a piece (drag start or tap-select) | `SegmentTick` |
| Move committed | `GestureEnd` |
| Capture | `Confirm` |
| Illegal move attempt | `Reject` |
| Correct answer in a moment/puzzle | `Confirm` |
| Toggle on/off | `ToggleOn` / `ToggleOff` |
| Long-press (arrow drawing starts) | `LongPress` |
| Wrong answer | **none** (kind, never punishing) |

Settings › Sound & haptics › Vibration (default on). Haptics also follow the system touch-feedback setting.

### 7.4 Sound cues

All sounds are **original**. They are produced for Shah (synthesised or recorded in-house) and stored as `res/raw/*.ogg`: Ogg Vorbis, 48 kHz mono, each under 20 KB and under 300ms unless noted. Loudness is normalised to about −20 LUFS so they sit under speech. Do **not** use Chess.com sounds. Also do not use Lichess's "standard" set, which is listed as non-free in lila's COPYING.md.

| Cue | Character | When |
|---|---|---|
| `snd_move` | Soft wooden tap, single, warm low-mid | Any non-capture move |
| `snd_capture` | Heavier tap with a short second knock | Capture |
| `snd_check` | Two quick ascending taps | Move gives check |
| `snd_castle` | Two taps 70ms apart | Castling |
| `snd_promote` | Tap + short rising bell | Promotion |
| `snd_game_start` | Soft two-note chime (up a fifth), 400ms | Game start |
| `snd_game_end` | Soft three-note cadence, 600ms; same for win/loss/draw (no "fail" sound) | Game end |
| `snd_correct` | Warm two-note rise (major third) | Correct answer in a moment/puzzle |
| `snd_try_again` | Single soft low wooden note, not a buzzer | Incorrect attempt |
| `snd_notify` | Very soft pluck | Coach reply arrives while the chat is not visible (off by default) |

Play through `SoundPool` with ≤ 4 streams and respect `AudioManager` ringer mode (silent → no sound). Settings › Sound & haptics has: Sounds (on), Volume (follows media volume), Coach notification sound (off).

---

## 8. Components

Each component lists its anatomy, sizes, states and behaviour. "Disabled" always means: content at `textDisabled`, fill at `surfaceSunken`, not focusable for touch, still readable by TalkBack with "disabled".

### 8.1 Buttons

| Variant | Fill | Content | Border | Height | Use |
|---|---|---|---|---|---|
| **Primary** | `primary` | `onPrimary`, `label` | none | 56 (hero) / 48 | The one main action per screen |
| **Secondary** (tonal) | `primaryContainer` | `onPrimaryContainer` | none | 48 | Second-level action |
| **Outline** | transparent | `textPrimary` | 1dp `outlineStrong` | 48 | Neutral alternatives (Cancel next to Primary) |
| **Ghost** (text) | transparent | `primary` | none | 48 (36 small) | Tertiary: "Skip", "Not now", "See all" |
| **Destructive** | `danger` | `onDanger` | none | 48 | Only inside confirmation dialogs (Resign, Remove key) |
| **Icon button** | transparent | `textPrimary` 24dp icon | none | 48×48 | Toolbars |
| **Extended FAB** | `primary` | `onPrimary`, icon + label | none, e3 | 56 | My games › New game |

- Layout: horizontal padding 24dp (ghost 12dp), 8dp between icon and label, icon 20dp. Width hugs content, min 96dp. Full-width (minus screenPadding) on the bottom of sheets and onboarding.
- **States:** enabled; pressed (fill → `primaryPressed` for primary, +12% state layer for others, scale 0.97 at `micro`); focused (2dp `focusRing` outside, 2dp gap); disabled; **loading** (label replaced by a 20dp circular progress in the content color; width locked so it does not jump; not tappable; TalkBack "Loading").
- Label copy is a verb ("Try it" / «جرّب»), never "OK" or "Submit".
- In a horizontal button pair, the primary sits on the inline-end (right in LTR, left in RTL). Stacked on narrow widths: primary on top.

### 8.2 Cards

- `surface` fill, radius `lg`, padding 16, no border in light (`outline` 1dp in dark only for e1+).
- **Hero card** (Today): e1, can contain a board thumbnail (radius `sm`), title, one-line body, and exactly one primary or secondary button.
- **List card**: whole card is tappable (ripple clipped to radius), with a trailing chevron (auto-mirrored).
- States: default, pressed (state layer 12%), focused (focus ring), disabled (content at 38% opacity), loading (skeleton §8.16).

### 8.3 Chips
- Height 36 (48 hit), radius `full`, padding 12/16, `label` style.
- **Filter chip:** unselected = `surface` + 1dp `outlineStrong`. Selected = `primaryContainer` fill + leading check icon (16dp) + `onPrimaryContainer` text.
- **Suggestion chip** (coach quick replies): `surfaceSunken` (plus 1dp `outline` border in dark), `textPrimary`.
- **Move chip** (SAN inside text): `surfaceSunken` (plus 1dp `outline` border in dark when not current), radius `sm`, `notation` style (Inter `tnum`), LTR isolated; optional mini badge sits after the SAN. Tap = show that position on the board.
- Max 2 chip rows visible on main screens. Overflow scrolls horizontally with a 16dp fade at the edges.

### 8.4 Segmented control
- 2–4 options, height 40, radius `full`, track `surfaceSunken`. Selected thumb: `surface` with e1 and `textPrimary` in light; `primaryContainer` (`#22336E`) and `onPrimaryContainer` in dark. Unselected text is `textSecondary`. The thumb slides at `short`. Used for White/Random/Black, Light/Dark/System, Summary/Moves.

### 8.5 Bottom navigation
- 4 destinations, in order (start → end): **Today** «اليوم» · **My games** «مبارياتي» · **Coach** «المدرّب» · **Me** «أنا». In RTL "Today" is at the far right.
- Height 72 + system inset, fill `navBar`, e2 only after content scrolls under it.
- Item: 24dp icon over `labelSmall` label. Labels are always shown. Active: indicator pill 64×32 `navIndicator`, icon Rounded, label `onPrimaryContainer` at weight 600. Inactive: Outlined icon, `textSecondary`.
- Icons: Today = `Icons.Rounded.WbSunny`; My games = custom `ic_board_list`; Coach = custom `ic_coach`; Me = `Icons.Rounded.Person`.
- Badge: small 8dp `accent` dot on Today when today's moments are unfinished. No numbers. Hidden in Play and Review (full-screen flows) and while the keyboard is open.
- Re-tapping the active tab scrolls to top, then pops to the tab root.

### 8.6 Move list
Two presentations of the same data:

**(a) Move strip** (Play, Review): a horizontal single-line strip, height 44, `surfaceSunken`.
- Item = `[number] SAN [badge]`: move number (only before White's move, `caption`, `textSecondary`) + SAN in `notation` + mini quality badge (16dp; 18dp for star/diamond) **after** the SAN for !!, !, ?!, ?, ?? and miss only (others only on the current move). Matches standard annotation order (`Nxe5 ?`); in Arabic RTL the badge sits to the left of the SAN.
- The current move gets a `primaryContainer` pill. It auto-scrolls to keep the current move centred, using `medium` timing.
- **Direction follows reading direction.** In RTL move 1 is at the right and the strip flows leftward. Each SAN token is wrapped in an LTR isolate (`\u2066…\u2069`) so `Nxe5+` never reorders.
- Piece letters: SAN uses English letters (K Q R B N) in both languages by default. Figurine notation (♔♕♖♗♘ drawn from our piece set as inline icons) is an option in Settings › Board. See Q4.

**(b) Move table** (Review › "All moves" sheet): rows of `n. | White | Black`, 40dp per row, badge **after** SAN. Tapping a cell jumps there. The current move cell has a `primaryContainer` fill. A variation is shown under its parent row as one indented line (16dp inset, `bodySmall`, `textSecondary`) with ✕ to collapse, rendered as reading-direction tokens (each token individually LTR-isolated so variations flow RTL in Arabic, matching the strip). Never nest deeper than one level on phones.

States: empty ("No moves yet" «لا توجد نقلات بعد» in `textSecondary`); loading (3 skeleton pills); analysing (badges fade in as analysis arrives, `short`).

### 8.7 Eval bar
- Vertical, 10dp wide, full board height, attached to the **inline-start** edge of the board (left in LTR, right in RTL), 1dp `outlineStrong` border.
- The white portion is `evalWhite` and the black portion is `evalBlack`. The white side is at the bottom when White is at the bottom, so it follows board orientation.
- The fill is a sigmoid of the eval: `whiteShare = 1 / (1 + 10^(-cp/400))`, clamped to 3%..97%. Mate = 100%/0%. It animates at `xlong`.
- **Number label:** hidden by default for a 600–700 player (Settings › Board › Show evaluation number). When shown, the bar widens to **36dp** (`evalBarWidthWithNumber`), and the number is centred inside the leading side's end in Inter `tnum` at `12 / fontScale` sp (`softWrap = false`, `maxLines = 1`, fixed in dp so it never clips at 200% font scale): one decimal below 10 (`+1.4`, `−0.8`), integer at 10 or more (`+12`), and `M3` for mate. In Arabic UI TalkBack uses full six-form plurals («كش مات بعد نقلة واحدة / نقلتين / 3 نقلات»).
- Never shown in Play vs engine unless "Show eval" is enabled in the game setup (default off).
- TalkBack: "Evaluation: White better, about plus 1.4" / «التقييم: الأبيض أفضل، حوالي +1.4».
- States: loading (striped shimmer on the bar, `skeleton` colors); unavailable (bar hidden and board width reclaimed).

### 8.8 Coach bubble
- **Coach message:** start-aligned (right in RTL), max width 85%, `coachBubble` + 1dp `outline` (light), radius `lg` with the start-top corner at `xs` (the "tail"). 28dp coach avatar (`primary` in light, `primaryContainer` in dark; two-layer crown-dots mark with bone `#F6F4EF` silhouette and saffron `accent` dots) to the start, shown once per group.
- **User message:** end-aligned, `userBubble`, `onUserBubble`, radius `lg` with the end-top corner at `xs`.
- Body uses the `body` style. Paragraph spacing 8. Lists are allowed. SAN inside text becomes a **move chip** (§8.3).
- **Embeds** (inside a coach bubble, full bubble width):
  - **Mini-board card:** board at width = bubble width (max 280dp), radius `sm`, arrows and highlights drawn, a caption line under it, and a primary-ghost button "Open on board" «افتحها على الرقعة». **Tapping the board itself also opens it**, so no extra step is needed.
  - **Evidence line:** `caption` + 16dp check icon in `success`: "Checked by the engine" «تم التحقّق بالمحرّك». Shown under any coach claim that cites an evaluation or line (hard rule 1).
  - **Action button:** at most one secondary button (e.g., "Try this position" «جرّب هذا الموقف»).
- **States:** streaming (text appears at token rate, with a blinking 2×16dp caret in `primary`); thinking ("Thinking…" «يفكّر…» + three crown dots pulsing in sequence 600ms; reduce-motion = static); tool working (a single line with spinner: "Checking your game vs Ahmed…" «أراجع مباراتك ضد أحمد…»); error (bubble with `dangerContainer` + leading 20dp `Error` icon in `onDangerContainer` + message + "Try again" ghost button in `onDangerContainer`); stopped by user ("Stopped" caption).
- Long-press a bubble: Copy, Share text.

### 8.9 Progress ring
- Sizes: 40dp (inline), 72dp (cards), 120dp (Me header). Stroke 4 / 6 / 8dp, round caps.
- Track `surfaceSunken` in light / `outline` in dark, progress `primary`. When complete it turns `accent` and the centre shows a check.
- Centre label in `number` (or `labelSmall` for 40dp): "2/3".
- It always starts at 12 o'clock and runs clockwise in LTR, counter-clockwise in RTL (it follows the reading direction).
- Animates from 0 → value at 700ms the first time it appears, then at `medium` for changes.
- TalkBack: "2 of 3 moments done" «أنجزت 2 من 3».

### 8.10 Bottom sheet
- Modal, `surface`, top radius `xxl`, e3, 32×4dp drag handle centred 8dp from the top (`outlineStrong`), padding 16/24.
- Structure: title (`title`), optional supporting text, content, then the action area pinned to the bottom (primary full-width on top, ghost below).
- Snap points: content height (≤ 90% of the window). Swipe down or tap the scrim dismisses, **except** while an operation is running (an update download keeps the sheet; it shows a Cancel action instead).
- Enter: slide up `medium` with enter easing. Exit: `short` with exit easing.

### 8.11 Dialogs
- Only for destructive or blocking decisions: Resign, Remove AI key, Discard game, Install permission.
- `surface`, radius `xl`, max width 360, padding 24. Title `title`, body `body`, actions: ghost "Cancel" + Destructive/Primary on the inline-end.

### 8.12 Promotion picker
- A popover anchored to the promotion square: 4 squares (Q, R, B, N) stacked toward the board centre, each a board-square-sized tile on `surface` with e4. It shows the player's color pieces. The queen is nearest the pawn.
- Tap outside cancels the move (the pawn returns). TalkBack labels: "Promote to queen" «ترقية إلى وزير».

### 8.13 Inputs (text fields)
- Filled style: `surfaceSunken`, radius `md`, height 56, 1dp `outlineStrong` bottom-free full border. Label above the field (`labelSmall`, `textSecondary`), not floating, which keeps Arabic legible.
- States: focused (2dp `primary` border); error (2dp `danger` border + `bodySmall` `danger` text with an icon below); disabled; read-only.
- **Secret field** (AI key): masked •••• with only the last 4 characters visible after saving ("••••••••3f9A"). Paste button, no eye-toggle after saving (the key can't be revealed again, only replaced or removed). Keyboard `KeyboardType.Password`, `autoCorrect=false`, excluded from autofill/screenshots (`FLAG_SECURE` on that screen while the field is focused).

### 8.14 Banners and snackbars
- **Inline banner** (top of content): container color by type (info `primaryContainer`, success `successContainer`, warning `warningContainer`, error `dangerContainer`), 20dp icon, text `bodySmall`, optional ghost action, optional ✕. Radius `md`.
- **Snackbar:** `surfaceInverse` fill, `onSurfaceInverse` text, one line + optional action in `inversePrimary` (light `#9DB2F7`, dark `#2A4DB8`). Duration 4s; with an action 8s. Positioned 8dp above the bottom nav.

### 8.15 Player strip
- Height 48, padding inline 12. Contents (start → end): avatar 32dp (initial letter on `primaryContainer`, or the engine icon), name (`titleSmall`) + rating in `textSecondary` (`notation`), captured pieces (16dp glyphs from the piece set, grouped, with "+2" material diff in `caption`), then the clock at the end (if timed).
- Clock: `surfaceSunken` pill, `number` at 20sp. The active side's clock gets `surface` + `textPrimary` and a 2dp `primary` bottom edge. Under 20s the active clock becomes `dangerContainer`/`onDangerContainer`, and a single `Reject` haptic plays at 10s.
- In RTL the strip mirrors (avatar at right), but the clock digits stay LTR.

### 8.16 Loading, empty and error patterns (system-wide)
- **Skeleton:** shapes in `skeleton` with a 1200ms linear shimmer to `skeletonHighlight`, sweeping in reading direction. Use skeletons for lists/cards. Use a spinner only for a single button or a < 1s action. After 10s of loading, add the line "Still working…" «ما زلنا نعمل…».
- **Empty state:** centred within content. 64dp circle in `primaryContainer` with a 32dp icon, a `title` line, a `body` line (max 2), and one primary or secondary button. Never just "No data".
- **Error state:** same layout, with an `dangerContainer` circle + icon. The title says what happened in human words, the body says what the player can do, then a "Try again" button. Technical detail (HTTP code etc.) goes behind a "Details" ghost button that opens a copyable sheet.
- **Offline:** an info banner "You're offline. Your games and the engine still work." «أنت غير متصل. مبارياتك والمحرّك يعملون.» Features that need the network show their own inline state. They never block the app.

### 8.17 Switch, slider, list row
- Switch: M3 switch with track `primary` (on) / `surfaceSunken` with 2dp `outlineStrong` (off), thumb `onPrimary`/`outlineStrong`. It mirrors in RTL (on = thumb at the end).
- Slider: M3-2025 style (16dp track, bar handle), active `primary`, inactive `surfaceSunken` in light / `outline` in dark, value label above while dragging. Discrete sliders show tick marks.
- Settings list row: 56/72dp, leading 24dp icon (`textSecondary`), title `titleSmall`, summary `bodySmall` `textSecondary`, trailing control or chevron. Whole row tappable. Group headers are `labelSmall` in `primary`, 16dp above the group.

---

## 9. Voice and copy (short version; strings live in `strings.xml`)

- **Arabic register:** simple Modern Standard Arabic, warm and direct, addressing the player as «أنت». Use short sentences. No dialect in UI strings (see Q2 for the coach's voice).
- **English:** plain, second person, sentence case.
- Use verbs on buttons, and say what happened plus what to do in errors.
- **Glossary (fixed, AR ↔ EN):** نقلة move · موقف position · رقعة board · قطعة piece · كش check · كش مات checkmate · تعادل draw · المحرّك the engine · المدرّب the coach · لحظة مهمّة key moment · مراجعة review · دقّة accuracy · تقييم evaluation (Settings only; main screens say «من الأفضل؟» "who's better") · افتتاح opening · تهديد threat · قطعة معلّقة hanging piece · فرصة ضائعة missed win · تلميح hint · تراجع takeback · استسلام resign · مستوى level · تنويع variation.
- Piece names: الملك king · الوزير queen · القلعة rook · الفيل bishop · الحصان knight · البيدق pawn.

---

## 10. RTL and LTR behaviour (complete rules)

**Mirrors in RTL:**
- Layout order: nav bar order, row order (leading icon at the right), text alignment (start), sheets, chevrons, back arrow, list swipe actions, the progress-ring direction, skeleton shimmer, the snackbar action position, and button pairs (primary at inline-end).
- **Timelines that follow reading order:** the move strip (move 1 at the right), the eval graph's x-axis (move 1 at the right), the rating sparkline's x-axis, the onboarding step indicator, and the Review transport ("next move" points to the inline-end, so it shows as ◀ in RTL). This is a deliberate choice: content and controls run in the same direction.
- Eval bar position (inline-start of the board).

**Never mirrors:**
- **The chessboard**: files a→h run left to right from White's side, always. Only the explicit Flip control changes orientation. This covers pieces, coordinates, arrows and highlights.
- SAN tokens, move numbers, ratings, clocks, scores, URLs, usernames and API keys. Wrap them in LTR isolates (`BidiFormatter.unicodeWrap` or `\u2066…\u2069`).
- Media-style icons that aren't navigation (play/pause), check marks, the clock icon, the crown-dots logo, and piece glyphs.
- Charts' y-axis meaning (up = better for White).

**Mixed text:** an English username inside an Arabic sentence is isolated. Sentences that start with a SAN move ("Nf3 attacks…" in Arabic → «Nf3 تهاجم…») must start with an RLM (`\u200F`) in Arabic so the paragraph direction stays RTL. Engineers: use `TextDirection.Content` only for user-generated chat; everything else uses the locale direction.

**Language switching** is in Settings › Language: «العربية» / "English" / System (default: System; if the system language is neither, use English). It applies instantly via `AppCompatDelegate.setApplicationLocales` and is persisted. The first onboarding screen shows both languages side by side so the choice is possible before any text is understood.

**Testing:** every screen ships with Compose previews in AR-RTL light, AR-RTL dark, EN-LTR light and EN at 200% font. Screenshots of all four are attached to each review request to لمسة.

---

## 11. Accessibility

- **Contrast:** WCAG 2.1 AA for all text (4.5:1, large text 3:1) and UI parts (3:1). Verified by `tokens/tools/contrast.py` and listed in `tokens/contrast-report.txt`. Re-run it whenever a token changes.
- **Touch:** ≥ 48×48dp for every target. Board squares are ≥ 48dp on 412dp-wide phones. On narrower windows the board stays tappable, and the accessible move-input sheet (BOARD.md §7.4) is always available.
- **TalkBack:**
  - Every square is a node: "e4, white knight" «e4، حصان أبيض». Empty squares: "e4, empty" «e4، فارغ». Selected piece: "selected". Legal destinations: "legal move" «نقلة ممكنة».
  - After each move, a polite live-region announcement: "Black: knight takes e5, check" «الأسود: الحصان يأخذ e5، كش».
  - Custom actions on the board: "Describe position", "Show legal moves for this piece", "Enter move by list".
  - Headings are marked (`semantics { heading() }`) on screen titles and section titles.
  - Order follows visual order in both directions.
- **Font scaling** to 200% (§3.2). Layouts are tested at 200%.
- **Color independence:** move quality = color + shape + glyph + name. Results = color + W/L/D letter («ف/خ/ت») + word.
- **Motion:** Reduce motion (§7.2), plus the system animator scale.
- **Sound and haptics** are always optional and never the only feedback.
- **Focus:** a visible 2dp `focusRing` for keyboard/switch access. Board squares are navigable with arrow keys (hardware keyboard) in file/rank order regardless of RTL.
- **Time:** nothing auto-dismisses that the player must act on. Snackbars with actions last 8s and the action is also available elsewhere.
- **Screenshots/secret fields:** `FLAG_SECURE` while the AI key field is focused only, not app-wide.
