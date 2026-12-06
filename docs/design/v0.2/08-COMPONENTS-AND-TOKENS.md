> **Partly superseded by «المجلس» (v1.1):** §1 SessionStepper and §3 StreakChip and their tokens are retired (DESIGN-SYSTEM-DELTAS §4); the other components stay.

# v0.2 components and tokens

_New components for v0.2, specified like DESIGN-SYSTEM §8 (anatomy, sizes, states, tokens, motion, RTL, a11y). Everything else reuses v0.1 components unchanged. All new components live in `:core:designsystem` (`components/session/…` suggested) so features don't fork them._
_Tokens below are **proposals**: this branch is docs-only, so `tokens.json`/`ShahTokens.kt` are not edited here. The builder of slice P0-0 ([09-BUILD-LIST.md](09-BUILD-LIST.md)) adds them, then re-runs `tools/contrast.py` and `tools/check_kt_vs_json.py`._

## 0. Reused as-is (no changes)

Primary/secondary/outline/ghost buttons (§8.1, incl. loading state) · cards and hero card (§8.2) · filter and suggestion chips (§8.3) · segmented control (§8.4) · bottom nav (§8.5) · move chips + mini badges (§8.3, BOARD §5) · coach bubble/card + evidence line (§8.8) · progress ring 40/72/120 (§8.9) · bottom sheet (§8.10) · dialogs (§8.11) · banners and snackbars (§8.14) · skeleton/empty/error (§8.16) · switch, list rows, slider (§8.17) · `ShahBoard` + ArrowLegend + badges (BOARD.md) · rating sparkline (SCREENS §7) · radio cards (O3) · M3 TimePicker dialog.

---

## 1. SessionStepper

The 4-step progress on Today's hero (H1) and the Recap's done card.

**Anatomy (horizontal, default).** 4 columns of equal width. Each column: node (32dp) → 8dp → label (`labelSmall`, 1 line) → 2dp → caption (`bodySmall`, `textSecondary`, max 2 lines). Connectors (2dp) run between node edges with a 4dp gap on each side. Total height 72dp + caption lines.

| Node state | Fill | Border | Content | Label |
|---|---|---|---|---|
| `upcoming` | `surface` | 1.5dp `outlineStrong` | step number, `labelSmall`, `textSecondary` | `textPrimary` 500 |
| `current` | `primaryContainer` | none | number, `onPrimaryContainer` 600 | `textPrimary` 600 |
| `inProgress` | as current, plus a 3dp arc on a 38dp circle around the node showing inner progress (`primary` on `surfaceSunken` track light / `outline` track dark) | — | number | 600 |
| `done` | `primary` | none | check icon 18dp `onPrimary` | `textPrimary` 500 |
| `skipped` | `surface` | 1.5dp `outlineStrong` | dash icon 16dp `textSecondary` | `textSecondary` |
| `rest` (nothing to do: first day, nothing due, needs games) | `surface` | 1.5dp **dashed** `outlineStrong` (dash 3, gap 3) | number `textSecondary` | `textSecondary`; caption says why |
| `preparing` | `surface` | 1.5dp `outlineStrong` | 18dp spinner `primary` | `textSecondary` |

Connector: `outline` (decorative) by default; `primary` when the step **before** it is done. Contrast checked: `outlineStrong` on `surface` 3.58 (light) / 3.58 (dark); `primary` on `surface` 7.36 / 8.33.

**Interaction.** Each column is one 48dp-wide-minimum tappable target (full column height), opening the step sheet (H1 §1.5). Pressed: 12% state layer clipped to a `md` rounded rect around the column. Focus ring around the column.

**Motion.** Initial draw: connectors grow from step ① toward ④ (`stepperDraw` 300ms, stagger 60ms). Step completes: node crossfades to `done` and the check pops (badgePop spring); the next connector fills at `medium`. Reduce motion: final state.

**RTL.** Order mirrors (① at the inline-start = right). Connectors fill from the inline-start side. Numbers inside nodes are Western digits and are not mirrored.

**A11y.** Container `selectableGroup`-free list; each column `Role.Button`, merged label: «الخطوة 2 من 4، تعلّم، الشوكة، جارية، 1 من 3 ألغاز» / "Step 2 of 4, Learn, Forks, in progress, 1 of 3 puzzles". States in words: «لم تبدأ / جارية / تمّت / تخطّيتها / لا شيء اليوم / نجهّزها» / "not started / in progress / done / skipped / nothing today / preparing".

### 1.4 Vertical layout (fontScale ≥ 1.5, or width < 320dp)
Each step is a list row (min 56dp): node at the inline-start, label + caption stacked, chevron at the end. A 2dp vertical connector joins nodes (centred under them). Same states and semantics.

---

## 2. StepHeader + SessionProgressBar

**StepHeader:** a small top bar (64dp, `topBarHeight`): close icon button (✕, `Icons.Rounded.Close`, not mirrored) at the start; title `titleSmall`→`title` («صحّح · الخطوة 1 من 4»), start-aligned after the close button; info (`Icons.Rounded.Info`, outlined) and overflow icon buttons at the end. No elevation until content scrolls (e2 after scroll, §5). Title is a heading.

**SessionProgressBar:** directly under the header, inset by `screenPadding`. 4 segments, each `sessionProgressHeight` 4dp, gap 4dp, radius full. Track: `surfaceSunken` (light) / `outline` (dark) — the P0-4 rule for tracks. Fill: `primary`. The current segment fills to its inner progress (puzzle 2 of 3 = 67%). Done = full. Skipped/rest = empty track. Fill animates at `medium`; on step completion, the segment end gets a 6dp dot that pops (badgePop) and fades over 450ms. RTL: segments ordered from the inline-start; fill grows from each segment's inline-start. Semantics: part of the header label; the bar itself is `invisibleToUser`.

---

## 3. StreakChip + WeekStrip

**StreakChip.** Height 32dp (48dp hit), radius full, padding 12/8, fill `surfaceSunken` (dark adds 1dp `outline`, like suggestion chips after P0-4). Content: `ic_crown_dots` 16dp + 4dp + number in `label` with Inter `tnum`, `textPrimary`.
- Today already counted: dots in `accent` (decorative; saffron on light `surface` is 2.19:1, so meaning is in the number and the TalkBack label).
- Today not yet counted (streak still alive from yesterday): dots in `outlineStrong`. No other change, no warning colour, no text. TalkBack adds «لم يُحتسب اليوم بعد» / "today not counted yet".
- Streak 0: chip hidden.
- Pressed: 12% layer + scale 0.97. Tap → streak sheet.
- Motion: count-up and dot pulse once per day (H1 §1.7).

**WeekStrip** (in the streak sheet). 7 columns × 48dp; day name `caption` above a 16dp marker:

| Day | Marker |
|---|---|
| Full session | filled circle `primary` |
| Some training | half-filled circle (`primary` on the inline-start half) + 1.5dp `outlineStrong` ring |
| Rest day | 1.5dp `outlineStrong` ring with a diagonal slash |
| No training (outside a streak) | 4dp dot `outlineStrong` |
| Future | nothing |
| Today | any of the above + 2dp `primary` ring 22dp around it |

Shapes differ, so colour is not the only signal. Each column is one TalkBack node: «الثلاثاء: جلسة كاملة».

---

## 4. RecallRatingBar

Replaces the action row after a found review position (S3b).

**Anatomy.** Optional title (`bodySmall`, `textSecondary`) above. A row of **4** (or **3** when a hint was used) equal-width buttons, gap 8dp, inside `screenPadding`. Each button: height `ratingButtonHeight` 64dp (grows with text), radius `md`, padding 8/12, content centred: label (`label`) over interval (`bodySmall`).

| Variant | Fill | Content | Border |
|---|---|---|---|
| Suggested (one only: «عرفتها» by default; «بصعوبة» after a hint) | `primary` | label and interval both `onPrimary` at full opacity (no dimmed interval: it would lose contrast) | none |
| Others | transparent | label `textPrimary`, interval `textSecondary` | 1dp `outlineStrong` |

States: enabled, pressed (state layer + scale 0.97, `SegmentTick` haptic), focused (focus ring), **committing** (all four disabled for ≤ 150ms while the grade is written, no spinner). There is no disabled resting state.

Width check (412dp phone): (412 − 32 − 24) / 4 = 89dp per button. Longest labels: «سهلة جداً» (≈ 62dp at 16sp Plex 600) and "Knew it"; intervals «بعد أسبوعين» (≈ 74dp at 15sp). Fits at 100%. **At fontScale ≥ 1.5** the bar becomes a 2×2 grid (order: ①② on the first row, ③④ on the second, in reading direction), each cell full height for its text.

RTL: ① «خمّنتها» at the inline-start (right). The scale follows reading direction.

A11y: `selectableGroup` is wrong here (these are actions, not a selection): plain row of buttons. Label: «عرفتها. موعدها التالي بعد 5 أيام، الأحد 13 كانون الأول. مقترح.» Intervals in TalkBack always include the full date.

---

## 5. AddedToMemoryChip

Shown after a fixed position or a missed puzzle is scheduled (S1b, S2b). Assist chip: height 32dp (48 hit), radius full, fill `surfaceSunken` (+1dp `outline` in dark), leading `Icons.Rounded.EventRepeat` 16dp in `primary`, text `bodySmall` `textPrimary`: «أُضيف إلى مراجعاتك · موعده: غداً». Fades in (`short`) 150ms after the success badge pops. Tap → info sheet (S1b). TalkBack: «أُضيف إلى مراجعاتك. يعود غداً. زر، يشرح المزيد.»

---

## 6. IdeaCard (Learn step content block)

Not a card container: full-width content inside the step frame. Eyebrow (`labelSmall`, `accentText`, «فكرة») → 4dp → title (`headline`) → 16dp → mini board (inset board, width = min(window − 32, 280dp), radius `sm`, coordinates hidden below 28dp squares per BOARD §6; arrows kind `idea`/`threat`) → 8dp → ArrowLegend if ≥ 2 kinds → 12dp → body (`body`, ≤ 3 sentences, max ~55 Arabic chars per line) → 16dp → evidence row (list card, `surface`, chevron) → sticky primary at the bottom. Tap on the mini board steps the example (≤ 3 plies). Scrolls if needed; the primary stays pinned.

---

## 7. PatternCard + TrendChip

**PatternCard** (M1). `surface`, radius `lg`, padding 16, e0, whole card tappable → M2 (ripple clipped). Content in order: header row (pattern name `titleSmall` at the start, TrendChip at the end, wraps under the name if it doesn't fit) → 4dp → explanation (`bodySmall`, `textSecondary`, 2 lines max, ellipsis; full text in M2) → 8dp → rate line (`bodySmall`) → 12dp → "Last 10 games" `caption` + compact RepeatTimeline (§9) → 4dp → counts line (`bodySmall`) → 12dp → action row: small secondary button (36dp, 48 hit) at the start and an overflow icon button at the end. Inner buttons are separate targets; they don't trigger the card. Loading: skeleton of the same layout.

**TrendChip.** Height 28dp (48dp hit when tappable), radius full, padding 10/4, leading 16dp icon + `labelSmall`.

| Trend | Container | Content | Icon (auto-mirrored) | AR / EN |
|---|---|---|---|---|
| improving | `successContainer` | `onSuccessContainer` | `Icons.AutoMirrored.Rounded.TrendingUp` | «يتحسّن» / "Improving" |
| steady | `surfaceSunken` | `textSecondary` | `Icons.AutoMirrored.Rounded.TrendingFlat` | «ثابت» / "Steady" |
| attention | `warningContainer` | `onWarningContainer` | `Icons.AutoMirrored.Rounded.TrendingDown` | «يحتاج انتباهاً» / "Needs attention" |
| came back | `warningContainer` | `onWarningContainer` | `Icons.Rounded.Replay` | «عاد للظهور» / "Came back" |
| too early | `surfaceSunken` | `textSecondary` | `Icons.Rounded.HourglassEmpty` | «من المبكر الحكم» / "Too early to tell" |
| mastered | `primaryContainer` | `onPrimaryContainer` | 8-point star glyph (BOARD §5 brilliant shape, monochrome) | «أتقنته» / "Mastered" |

The arrow shows **quality over time** (up = getting better), not the raw count. It mirrors in RTL because it lies on the reading-direction time axis. Large variant (M2): height 36dp, `label` text.

(The `Icons.AutoMirrored.Rounded.Trending*` names are from `material-icons-extended`; confirm they exist in Compose BOM 2025.10 at build time, else use the non-mirrored icons with `Modifier.scale(scaleX = -1f)` in RTL.)

---

## 8. CrownCelebration (Recap)

120dp square. Layers: progress ring 120dp (stroke 8, §8.9) → king silhouette 56dp centred (`primary` light / `onPrimaryContainer` dark; same geometry as the app icon foreground, DESIGN-SYSTEM §1) → three 10dp `accent` dots in ش arrangement above the head. Sequence and timing: Recap §R.2. Tokens: `motion.celebration.*`. `invisibleToUser`. Reduce motion: final frame. Runs at most once per day (state stored with the session).

---

## 9. RepeatCard + RepeatTimeline

**RepeatCard** (D1): card `surface`, radius `lg`, padding 16; title row (`ic_key_moment` 20dp + `title`), sub caption, rows (`listRowTwoLine` 72dp, leading RepeatMarker 20dp, pattern name `titleSmall` + status word at the end (`label`, colour per marker), detail line `bodySmall` with optional move chip), optional streak line, optional follow-up caption. Rows with a target are tappable (chevron); "didn't come up" rows are not. Compact variant (Today) = one list card: marker + «هل تكرّر؟ ضد Sara» + one summary line.

**RepeatTimeline** (compact, in PatternCard): up to 10 markers, 16dp each, gap 8dp (232dp total), oldest at the inline-start → newest at the inline-end. Not focusable on its own (the card label summarises it). At fontScale ≥ 1.5: last 5 + a «+5» text.

### 9.1 RepeatMarker

| Result | Shape | Colour | Contrast (vs `surface`) |
|---|---|---|---|
| Repeated | rounded square (radius 30%: the mistake-family shape, BOARD §5) | `warning` fill | 5.93 light / 10.58 dark |
| Avoided | circle with a 12dp check (`onSuccess`) | `success` fill | 5.84 light / 9.42 dark |
| Didn't come up | 6dp dot centred in the 16dp box | `outlineStrong` | 3.58 light / 3.58 dark |
| Mixed (repeated and avoided in one game) | rounded square, left half `warning`, right half `success` (split follows reading direction) | — | as above |

Rule: markers are drawn on `surface` (cards), **not** on `surfaceSunken`: `outlineStrong` on light `surfaceSunken` is only 2.95:1 (checked), below the 3:1 UI threshold.

---

## 10. New assets

| Asset | Spec |
|---|---|
| `snd_session_complete` | Original, made in-house like the others (DECISIONS Q8). Three soft wooden taps rising (root–third–fifth, 90ms apart) and a short soft bell overtone; 700ms total; Ogg Vorbis 48 kHz mono, < 30 KB, about −20 LUFS. Plays once per day on the Recap. Never a fanfare |
| `ic_stat_shah` | Notification small icon: crown dots + king head silhouette, 24dp, single colour white on transparent, no thin details below 2dp |
| Step icons (stepper sheet titles, recap rows) | Fix: `ic_key_moment` (exists). Learn: `ic_hint` (exists). Review: `Icons.Rounded.EventRepeat` (not mirrored: it's a cycle). Play: the knight glyph from the active piece set, monochrome 20dp |

---

## 11. PermissionPrimer

An inline card (not a dialog): `surface`, radius `lg`, padding 16, e0. Leading 24dp icon (`Icons.Rounded.NotificationsActive`, `primary`), title `titleSmall`, body `bodySmall`, a chip row (single-select filter chips; 2 rows max), then an action row: secondary «ذكّرني» at the inline-end, ghost «ليس الآن» at the start. States: asking (default) → allowed (body replaced by a `successContainer` strip with check icon) → denied (body replaced by the "later in Settings" line; no chips). Collapses at `medium` when dismissed. TalkBack: card is a group with heading «تذكير يومي؟».

---

## 12. Token additions (proposal for `tokens.json`; `ShahTokens.kt` mirrors them)

```json
{
  "layout": {
    "stepperNode":            { "$type": "dimension", "$value": "32dp" },
    "stepperNodeProgress":    { "$type": "dimension", "$value": "38dp", "$description": "outer diameter of the in-progress arc" },
    "stepperConnector":       { "$type": "dimension", "$value": "2dp" },
    "stepperMinHeight":       { "$type": "dimension", "$value": "72dp" },
    "stepperVerticalRow":     { "$type": "dimension", "$value": "56dp" },
    "sessionProgressHeight":  { "$type": "dimension", "$value": "4dp" },
    "sessionProgressGap":     { "$type": "dimension", "$value": "4dp" },
    "ratingButtonHeight":     { "$type": "dimension", "$value": "64dp" },
    "streakChipHeight":       { "$type": "dimension", "$value": "32dp" },
    "trendChipHeight":        { "$type": "dimension", "$value": "28dp" },
    "trendChipHeightLarge":   { "$type": "dimension", "$value": "36dp" },
    "repeatMarker":           { "$type": "dimension", "$value": "16dp" },
    "repeatMarkerLarge":      { "$type": "dimension", "$value": "20dp" },
    "repeatTimelineGap":      { "$type": "dimension", "$value": "8dp" },
    "sparklineHeightCard":    { "$type": "dimension", "$value": "32dp" },
    "sparklineHeightDetail":  { "$type": "dimension", "$value": "64dp" },
    "patternExampleBoard":    { "$type": "dimension", "$value": "160dp" },
    "celebrationSize":        { "$type": "dimension", "$value": "120dp" }
  },
  "color": {
    "$aliases (both themes; no new hex values)": {
      "trendImproving":  "{success} / container {successContainer}",
      "trendSteady":     "{textSecondary} / container {surfaceSunken}",
      "trendAttention":  "{warning} / container {warningContainer}",
      "repeatRepeated":  "{warning}",
      "repeatAvoided":   "{success}",
      "repeatUntested":  "{outlineStrong}  (only on surface)",
      "stepDone":        "{primary}",
      "stepCurrent":     "{primaryContainer}",
      "stepBorder":      "{outlineStrong}",
      "progressTrack":   "light {surfaceSunken} / dark {outline}",
      "streak":          "{accent}  (decorative only on light)"
    }
  },
  "motion": {
    "stepperDraw":        { "duration": 300, "stagger": 60, "easing": "standard" },
    "celebration": {
      "total":            1600,
      "dots":             { "spring": { "dampingRatio": 0.55, "stiffness": 500 }, "stagger": 80 },
      "streakTick":       { "duration": 220, "easing": "standard" },
      "rowsStagger":      40
    },
    "timelineStagger":    30,
    "streakPulse":        { "duration": 450, "scale": 1.15 }
  },
  "sound": { "sessionComplete": "snd_session_complete" }
}
```

No new colour **values** are needed. Every new colour role is an alias of an existing token. The pairs the new components rely on (`warning`/`surface`, `success`/`surface`, `outlineStrong`/`surface`, `onSuccessContainer`/`successContainer`, `onWarningContainer`/`warningContainer`) are **already** in `tokens.json › $contrastChecks`, and `tools/contrast.py tokens.json` reports 0 failures on this branch. Two pairs must **not** be used, and the specs above avoid them: `accent` as a meaningful fill on light `surface`/`bg` (2.19 / 1.99) and `outlineStrong` on light `surfaceSunken` (2.95).
