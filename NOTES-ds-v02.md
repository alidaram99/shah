# Design System v0.2 — Slice P0-0 Notes (`wave5/ds-v02`)

Implementation of slice **P0-0 ("Tokens + shared session components")** from `docs/design/v0.2/09-BUILD-LIST.md` and `docs/design/v0.2/08-COMPONENTS-AND-TOKENS.md` (§1–§7, §12).

Scope strictly limited to `:core:designsystem` and `docs/design/tokens/` (plus this notes file). No edits were made to `:app`, `:core:data`, `:core:coach`, or `:core:sources`, and no existing public signatures were broken.

---

## 1. Token Additions (§12)

Updated in both `docs/design/tokens/tokens.json` and `core/designsystem/src/main/kotlin/io/miro/shah/core/designsystem/ShahTokens.kt` (`check_kt_vs_json.py`: `checked 100 mismatches 0`, `contrast.py`: `FAILS: 0`).

### 1.1 Colour Role Aliases (`ShahColors`, no new hex values)
Added as computed properties on `ShahColors` (constructor signature unchanged) and mirrored under `color.aliases` in `tokens.json`:

| Property | Light alias | Dark alias |
|---|---|---|
| `trendImproving` / `trendImprovingContainer` | `success` / `successContainer` | `success` / `successContainer` |
| `trendSteady` / `trendSteadyContainer` | `textSecondary` / `surfaceSunken` | `textSecondary` / `surfaceSunken` |
| `trendAttention` / `trendAttentionContainer` | `warning` / `warningContainer` | `warning` / `warningContainer` |
| `repeatRepeated` | `warning` | `warning` |
| `repeatAvoided` | `success` | `success` |
| `repeatUntested` | `outlineStrong` *(only on `surface`)* | `outlineStrong` *(only on `surface`)* |
| `stepDone` | `primary` | `primary` |
| `stepCurrent` | `primaryContainer` | `primaryContainer` |
| `stepBorder` | `outlineStrong` | `outlineStrong` |
| `progressTrack` | `surfaceSunken` | `outline` |
| `streak` | `accent` *(decorative only on light)* | `accent` |

### 1.2 Layout Dimensions (`ShahLayout`)
18 new constants matching `tokens.json › layout`:
- `stepperNode = 32.dp`, `stepperNodeProgress = 38.dp`, `stepperConnector = 2.dp`, `stepperMinHeight = 72.dp`, `stepperVerticalRow = 56.dp`
- `sessionProgressHeight = 4.dp`, `sessionProgressGap = 4.dp`
- `ratingButtonHeight = 64.dp`
- `streakChipHeight = 32.dp`
- `trendChipHeight = 28.dp`, `trendChipHeightLarge = 36.dp`
- `repeatMarker = 16.dp`, `repeatMarkerLarge = 20.dp`, `repeatTimelineGap = 8.dp`
- `sparklineHeightCard = 32.dp`, `sparklineHeightDetail = 64.dp`
- `patternExampleBoard = 160.dp`
- `celebrationSize = 120.dp`

### 1.3 Motion & Sound (`ShahMotion`, `ShahSound`)
- `ShahMotion.stepperDrawMs = 300`, `stepperDrawStaggerMs = 60`
- `ShahMotion.celebrationTotalMs = 1600`, `celebrationDotStaggerMs = 80`, `celebrationStreakTickMs = 220`, `celebrationRowsStaggerMs = 40`, `celebrationDotPop(reduceMotion)` (`spring(0.55f, 500f)` or `snap()`)
- `ShahMotion.timelineStaggerMs = 30`
- `ShahMotion.streakPulseMs = 450`, `streakPulseScale = 1.15f`
- `ShahSound.sessionComplete = "snd_session_complete"`

### 1.4 New Vector Icons (`ShahIcons`)
Added in `io.miro.shah.core.designsystem.icons.ShahIcons`:
`Dash`, `EventRepeat`, `TrendingUp` (`autoMirror = true`), `TrendingFlat` (`autoMirror = true`), `TrendingDown` (`autoMirror = true`), `Replay`, `HourglassEmpty`, `EightPointStar` (monochrome 8-point Rub el Hizb star matching `QualityBadge.BadgeShape.Star8`).

---

## 2. Shared Session Component API Reference

All new v0.2 components live in package:
```kotlin
io.miro.shah.core.designsystem.components.session
```

### 2.1 `SessionStepper` (§1)
File: `core/designsystem/src/main/kotlin/io/miro/shah/core/designsystem/components/session/SessionStepper.kt`

**Types:**
- `enum class SessionStepState { Done, Current, InProgress, Upcoming, Skipped, Rest, Preparing }`
- `enum class SessionStepperLayout { Auto, Horizontal, Vertical }`
- `data class SessionStepItem(val number: Int, val label: String, val caption: String? = null, val state: SessionStepState = SessionStepState.Upcoming, val progress: Float = 0f, val progressDescription: String? = null)`

**Composable:**
```kotlin
@Composable
fun SessionStepper(
    steps: List<SessionStepItem>,
    modifier: Modifier = Modifier,
    onStepClick: ((Int) -> Unit)? = null,
    layout: SessionStepperLayout = SessionStepperLayout.Auto,
    animateInitialDraw: Boolean = true,
)
```

**Pure helpers (unit-tested):**
- `shouldUseVerticalStepperLayout(fontScale: Float, availableWidthDp: Float): Boolean` (`true` when `fontScale >= 1.5f` or `availableWidthDp < 320f`)
- `stepperConnectorFilled(previousStepState: SessionStepState): Boolean`
- `stepperHorizontalConnectorSpan(columnIndex, stepCount, totalWidthPx, nodeDiameterPx, gapPx, isRtl): Pair<Float, Float>`
- `sessionStepContentDescription(stepOfTotal, label, caption, stateLabel, progressDescription, isArabic): String`

**Behaviour:**
- `Auto` renders horizontal row (min height `72.dp`) normally and switches to vertical list (`56.dp` min row height, vertical connectors, trailing `ChevronEnd` when clickable) when `fontScale >= 1.5f` or width `< 320.dp`.
- `InProgress` draws a 3dp outer progress arc on a `38.dp` ring (`progress.coerceIn(0f, 1f)`). `Preparing` shows a 16dp `CircularProgressIndicator`.
- RTL: horizontal steps and connector draw animation flow right-to-left (`LayoutDirection.Rtl`).
- TalkBack: each step merges descendants into `"Step 2 of 3. Recall. 1 of 3 puzzles. In progress."` / Arabic equivalent with `،`.
- Reduce motion: initial connector draw snaps immediately; state cross-fade uses `tween(0)`.

**Usage snippet:**
```kotlin
SessionStepper(
    steps = listOf(
        SessionStepItem(1, stringResource(R.string.step_review), "1 game", SessionStepState.Done),
        SessionStepItem(2, stringResource(R.string.step_recall), "2 of 3", SessionStepState.InProgress, progress = 2f / 3f, progressDescription = "2 of 3 positions"),
        SessionStepItem(3, stringResource(R.string.step_focus), "Forks", SessionStepState.Upcoming),
    ),
    onStepClick = { index -> onJumpToStep(index) },
)
```

---

### 2.2 `StepHeader` & `SessionProgressBar` (§2)
File: `core/designsystem/src/main/kotlin/io/miro/shah/core/designsystem/components/session/StepHeader.kt`

**Types:**
- `enum class SessionSegmentState { Done, InProgress, Upcoming, Skipped }`
- `data class SessionSegment(val state: SessionSegmentState, val progress: Float = 0f)`
- `data class SessionProgress(val segments: List<SessionSegment>)`

**Composables:**
```kotlin
@Composable
fun StepHeader(
    title: String,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    elevated: Boolean = false,
    onInfo: (() -> Unit)? = null,
    onOverflow: (() -> Unit)? = null,
    titleContentDescription: String? = null,
    progress: SessionProgress? = null,
    trailingActions: (@Composable RowScope.() -> Unit)? = null,
)

@Composable
fun SessionProgressBar(
    segments: List<SessionSegment>,
    modifier: Modifier = Modifier,
    animate: Boolean = true,
)
```

**Pure helper:** `sessionSegmentFillFraction(segment: SessionSegment): Float`

**Behaviour:**
- `StepHeader` sits on `bg` (`surfaceRaised` + 1dp `outline` hairline when `elevated = true`), with `ShahIcons.Close` on start (`48.dp` touch target), centered title (optional `titleContentDescription` for TalkBack), and optional `onInfo` / `onOverflow` / `trailingActions` on end.
- When `progress != null`, renders `SessionProgressBar` full-bleed along the bottom edge (`4.dp` height, `4.dp` gaps, `progressTrack` unfilled track, `primary` active fill, RTL-aware fill direction, 6dp end-dot pop on segment completion skipped in reduce-motion, `hideFromAccessibility()` because `StepHeader` title carries the step progress semantics).

**Usage snippet:**
```kotlin
StepHeader(
    title = "Step 2 of 3 · Recall",
    titleContentDescription = "Step 2 of 3. Recall.",
    onClose = onCloseSession,
    onInfo = onOpenStepInfo,
    elevated = isScrolled,
    progress = SessionProgress(
        segments = listOf(
            SessionSegment(SessionSegmentState.Done),
            SessionSegment(SessionSegmentState.InProgress, progress = 0.5f),
            SessionSegment(SessionSegmentState.Upcoming),
        ),
    ),
)
```

---

### 2.3 `StreakChip` (§3)
File: `core/designsystem/src/main/kotlin/io/miro/shah/core/designsystem/components/session/StreakChip.kt`

**Composable:**
```kotlin
@Composable
fun StreakChip(
    streakDays: Int,
    countedToday: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    animatePulse: Boolean = false,
)
```

**Pure helper:** `streakChipContentDescription(formattedDays, countedToday, countedTemplate, notCountedTemplate): String`

**Behaviour:**
- Always visible (including `0 days`). Uses `EightPointStar` tinted `accent` (`streak`) when `countedToday = true` (decorative — numeric count + text convey state; `accent` is never used for text) and `outlineStrong` when `false`.
- `32.dp` visual capsule centered inside a `48.dp` touch target (`surfaceRaised` + `outline` border; `accentContainer` + `accent` border on `countedToday = true` only in dark theme).
- Number formatted via `formatDayCount(streakDays)` (6-form Arabic CLDR plurals) with `tabularDigits()`.
- One-shot `1.15f` scale pulse (`450ms`) when `animatePulse = true` (skipped in reduce-motion).

**Usage snippet:**
```kotlin
StreakChip(
    streakDays = uiState.streakDays,
    countedToday = uiState.countedToday,
    animatePulse = uiState.justIncrementedStreak,
    onClick = onOpenStreakSheet,
)
```

---

### 2.4 `RecallRatingBar` (§4)
File: `core/designsystem/src/main/kotlin/io/miro/shah/core/designsystem/components/session/RecallRatingBar.kt`

**Types:**
- `enum class RecallGrade(@StringRes val labelRes: Int)` — `Again` (`"Didn't remember"` / `«لم أتذكّرها»`), `Hard` (`"Took a while"` / `«بصعوبة»`), `Good` (`"Knew it"` / `«عرفتها»`), `Easy` (`"Instant"` / `«فوراً»`)
- `data class RecallRatingOption(val grade: RecallGrade, val intervalLabel: String, val nextDateLabel: String? = null, val labelOverride: String? = null)`
- `sealed interface RecallIntervalBucket` (`Tomorrow`, `Days(val count: Int)`, `Weeks(val count: Int)`, `Months(val count: Int)`)

**Composable:**
```kotlin
@Composable
fun RecallRatingBar(
    options: List<RecallRatingOption>,
    onSelect: (RecallGrade) -> Unit,
    modifier: Modifier = Modifier,
    title: String? = null,
    hintUsed: Boolean = false,
    suggestedGrade: RecallGrade = suggestedRecallGrade(hintUsed),
    committing: Boolean = false,
    selectedGrade: RecallGrade? = null,
    hintCaption: String? = null,
    useGridOverride: Boolean? = null,
)
```

**Pure helpers (unit-tested):**
- `classifyRecallInterval(days: Int): RecallIntervalBucket` (`<= 1 -> Tomorrow`, `2..13 -> Days`, `14..59 -> Weeks(round(d/7))`, `>= 60 -> Months(round(d/30))`)
- `formatRecallInterval(days: Int): String` (`@Composable`) and `formatRecallInterval(context: Context, days: Int): String`
- `recallGradeLabel(grade: RecallGrade): String`
- `visibleRecallGrades(hintUsed: Boolean): List<RecallGrade>` (omits `Easy` when `hintUsed = true`)
- `suggestedRecallGrade(hintUsed: Boolean): RecallGrade` (`Hard` when `hintUsed = true`, else `Good`)
- `shouldUseRecallRatingGrid(fontScale: Float): Boolean` (`fontScale >= 1.5f` switches to 2×2 grid)
- `recallRatingContentDescription(...)`: builds full TalkBack string including next review date & `"Suggested."` suffix.

**Behaviour:**
- 4 equal-width buttons (`64.dp` min height, `8.dp` gap), or 3 buttons + muted `hintCaption` when `hintUsed = true`.
- `suggestedGrade` uses tonal container fill + 2dp semantic border (`dangerContainer`/`danger`, `warningContainer`/`warning`, `successContainer`/`success`, `primaryContainer`/`primary`). Non-suggested buttons use `surfaceRaised` + 1dp `outline` border + semantic top label tint.
- `committing = true` disables all buttons and dims non-selected buttons to `0.5f` alpha while keeping `selectedGrade` highlighted.
- Switches automatically to a 2×2 grid at `fontScale >= 1.5f` (or `useGridOverride = true`).

**Usage snippet:**
```kotlin
RecallRatingBar(
    options = previewIntervals.map { (grade, days, dateText) ->
        RecallRatingOption(
            grade = grade,
            intervalLabel = formatRecallInterval(days),
            nextDateLabel = dateText,
        )
    },
    hintUsed = state.hintUsed,
    committing = state.isSaving,
    selectedGrade = state.selectedGrade,
    onSelect = { grade -> viewModel.rateRecall(grade) },
)
```

---

### 2.5 `AddedToMemoryChip` (§5)
File: `core/designsystem/src/main/kotlin/io/miro/shah/core/designsystem/components/session/AddedToMemoryChip.kt`

**Composable:**
```kotlin
@Composable
fun AddedToMemoryChip(
    nextReviewLabel: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    animateEntrance: Boolean = false,
    prefixLabel: String? = null,
)
```

**Pure helper:** `addedToMemoryContentDescription(prefix, nextReviewLabel, template): String`

**Behaviour:**
- `primaryContainer` tonal pill with `ShahIcons.EventRepeat` (`16.dp`) + `"Saved to memory · "` + `nextReviewLabel`, inside a `48.dp` min-height touch target.
- Wraps gracefully to 2 lines at 200% font scale; optional 200ms fade+slide entrance (skipped in reduce-motion).

**Usage snippet:**
```kotlin
AddedToMemoryChip(
    nextReviewLabel = formatRecallInterval(nextIntervalDays),
    animateEntrance = true,
    onClick = onOpenMemoryCardSheet,
)
```

---

### 2.6 `TrendChip` (§6)
File: `core/designsystem/src/main/kotlin/io/miro/shah/core/designsystem/components/session/TrendChip.kt`

**Types:**
- `enum class PatternTrend(@StringRes val labelRes: Int)` — `Improving`, `Steady`, `NeedsAttention`, `NotEnoughGames`, `Mastered`, `CameBack`
- `enum class TrendChipSize { Normal, Large }` (`28.dp` / `36.dp`)

**Composable:**
```kotlin
@Composable
fun TrendChip(
    trend: PatternTrend,
    modifier: Modifier = Modifier,
    size: TrendChipSize = TrendChipSize.Normal,
    onClick: (() -> Unit)? = null,
    label: String? = null,
)
```

**Pure helpers (unit-tested):**
- `classifyPatternTrend(rawTrend: String?, isMastered: Boolean = false, cameBack: Boolean = false): PatternTrend`
- `classifyTrendFromRates(recentRate, previousRate, recentGames, previousGames, minGamesPerWindow = 6, isMastered = false, cameBack = false, tolerance = 0.05): PatternTrend`
- `patternTrendLabel(trend: PatternTrend): String`

**Behaviour:**
- Always pairs icon + text (never colour alone): `Improving` (`TrendingUp`, `successContainer`/`onSuccessContainer`), `Steady` (`TrendingFlat`, `surfaceSunken`/`textSecondary`), `NeedsAttention` (`TrendingDown`, `warningContainer`/`onWarningContainer`), `NotEnoughGames` (`HourglassEmpty`, `surfaceSunken`/`textSecondary`), `Mastered` (`Check`, `successContainer`/`onSuccessContainer`), `CameBack` (`Replay`, `warningContainer`/`onWarningContainer`).
- Trending icons use `autoMirror = true` for RTL.
- When `onClick != null`, wraps in a `48.dp` min-height touch target with focus ring and pressed state layer.

**Usage snippet:**
```kotlin
TrendChip(
    trend = classifyPatternTrend(pattern.trend, isMastered = pattern.mastered),
    size = TrendChipSize.Large,
    onClick = onExplainTrend,
)
```

---

### 2.7 `RepeatMarker`, `RepeatTimeline` & `RepeatTimelineRow` (§7)
File: `core/designsystem/src/main/kotlin/io/miro/shah/core/designsystem/components/session/RepeatMarker.kt`

**Types:**
- `enum class RepeatOutcome { Repeated, Avoided, Untested, Mixed }`
- `enum class RepeatMarkerSize(val dp: Dp) { Compact(ShahLayout.repeatMarker), Large(ShahLayout.repeatMarkerLarge) }` (`16.dp` / `20.dp`)
- `data class RepeatTimelineSlice(val visible: List<RepeatOutcome>, val hiddenCount: Int)`

**Composables:**
```kotlin
@Composable
fun RepeatMarker(
    outcome: RepeatOutcome,
    modifier: Modifier = Modifier,
    size: RepeatMarkerSize = RepeatMarkerSize.Compact,
    contentDescription: String? = null,
)

@Composable
fun RepeatTimeline(
    outcomes: List<RepeatOutcome>,
    modifier: Modifier = Modifier,
    maxVisibleNormal: Int = 10,
    maxVisibleLargeFont: Int = 5,
    animateStagger: Boolean = false,
)

@Composable
fun RepeatTimelineRow(
    outcome: RepeatOutcome,
    title: String,
    statusLabel: String,
    modifier: Modifier = Modifier,
    detail: String? = null,
    leadingDetailSlot: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    contentDescription: String? = null,
)
```

**Pure helpers (unit-tested):**
- `repeatOutcomeFromCounts(repeatedCount: Int, avoidedCount: Int): RepeatOutcome`
- `sliceRepeatTimeline(outcomes, fontScale, maxNormal = 10, maxLargeFont = 5): RepeatTimelineSlice`
- `repeatOutcomeLabel(outcome: RepeatOutcome, twoStateFallback: Boolean = false): String`
- `repeatRowContentDescription(title, statusLabel, detail, isArabic): String`

**Behaviour:**
- Distinct shapes + tints on `surface` (never `surfaceSunken` because `outlineStrong` on light `surfaceSunken` is 2.95:1):
  - `Repeated`: filled `warning` circle (`repeatRepeated`)
  - `Avoided`: `1.5.dp` `success` outline circle + checkmark (`repeatAvoided`)
  - `Untested`: `1.5.dp` `outlineStrong` outline circle (`repeatUntested`)
  - `Mixed`: left half `warning` fill + right half `success` fill (`1.dp` `surface` seam)
- `RepeatTimeline` caps visible dots at 10 (5 at `fontScale >= 1.5f`) and renders `+N` overflow badge with `tabularDigits()`, optional `30ms` stagger entrance (skipped in reduce-motion), and single merged TalkBack summary (e.g., `"Last 7 games: repeated 2 times, avoided 3 times, didn't come up 2 times."`).
- `RepeatTimelineRow` renders the 20dp `RepeatMarker` + pattern title + status pill (`repeatOutcomeLabel`) + optional `leadingDetailSlot` (e.g., `MoveChip`) + detail text in a `56.dp` min-height clickable card row on `surface`.

**Usage snippet:**
```kotlin
RepeatTimelineRow(
    outcome = repeatOutcomeFromCounts(item.repeatedCount, item.avoidedCount),
    title = item.patternName,
    statusLabel = repeatOutcomeLabel(outcome),
    leadingDetailSlot = item.moveSan?.let { san ->
        { MoveChip(san, quality = MoveQuality.Mistake, onClick = { onJumpToMove(item.ply) }) }
    },
    detail = item.explanation,
    onClick = { onOpenPattern(item.patternId) },
)
```

---

## 3. String Resources & Plural Helpers

- Added matching EN (`values/strings_designsystem.xml`) and AR (`values-ar/strings_designsystem.xml`) keys for every v0.2 component (verified identical key sets in `DesignSystemV02Test`).
- Added 6-form Arabic CLDR `<plurals>` (`zero`, `one`, `two`, `few`, `many`, `other`) for all 8 v0.2 nouns (`count_days`, `count_positions`, `count_puzzles`, `count_games`, `count_mistakes`, `count_patterns`, `count_weeks`, `count_months`) plus 3 recall-interval plurals (`interval_in_days`, `interval_in_weeks`, `interval_in_months`).
- Added `@Composable` and `Context` overloads in `Labels.kt`:
  `formatDayCount`, `formatPositionCount`, `formatPuzzleCount`, `formatGameCount`, `formatMistakeCount`, `formatPatternCount`, `formatWeekCount`, `formatMonthCount`.

---

## 4. Debug Gallery & Unit Tests

- `core/designsystem/src/debug/kotlin/io/miro/shah/core/designsystem/gallery/ComponentGallery.kt`:
  Added 6 sections (`SessionStepperSection`, `StepHeaderProgressSection`, `StreakAndMemoryChipsSection`, `RecallRatingSection`, `TrendChipSection`, `RepeatMarkerSection`), registered in `GallerySections`, with `@ShahPreviews` (light/dark × EN/AR) plus `PreviewV02LargeFont` (`fontScale = 2f`) covering every component state.
- `core/designsystem/src/test/kotlin/io/miro/shah/core/designsystem/DesignSystemV02Test.kt`:
  16 unit tests verifying v0.2 tokens/aliases/dimensions/motion/sound, EN/AR string & plural key parity (including all 6 Arabic plural quantities), new `ShahIcons` + `autoMirror`, stepper layout breakpoint & LTR/RTL connector geometry, segment progress clamping, recall interval bucketing & hint rules, trend classification & rate windows, repeat outcome & timeline slicing, and TalkBack content descriptions.

---

## 5. Deviations from `08-COMPONENTS-AND-TOKENS.md`

1. **In-house vector icons in `ShahIcons.kt` instead of `material-icons-extended`**: `:core:designsystem` does not depend on `material-icons-extended` (all design-system icons are custom `ImageVector` glyphs in `ShahIcons.kt`). Added `Dash`, `EventRepeat`, `TrendingUp`, `TrendingFlat`, `TrendingDown`, `Replay`, `HourglassEmpty`, and `EightPointStar` directly to `ShahIcons.kt` with matching `autoMirror` behaviour.
2. **Colour aliases exposed as computed getters on `ShahColors` + `color.aliases` in `tokens.json`**: Kept `ShahColors`'s constructor unchanged so no existing theme/caller signatures break, and placed the 11 alias metadata entries under `color.aliases` (instead of a free-form comment key) so `tokens.json` stays machine-readable and `check_kt_vs_json.py` validates cleanly (`checked 100 mismatches 0`).
3. **`hideFromAccessibility()` instead of `invisibleToUser()`**: Compose BOM 2025.10 deprecates `SemanticsPropertyReceiver.invisibleToUser()`; `SessionProgressBar` uses `hideFromAccessibility()` (equivalent TalkBack hiding with zero deprecation warnings).
4. **Skipped `CrownCelebration` (§8) and `Sparkline` (§9)**: Per slice P0-0 scope and build list (`Sparkline` is P2-0, `CrownCelebration` is P0-3), neither composable was built here; their §12 layout & motion tokens (`celebrationSize`, `sparklineHeightCard`, `sparklineHeightDetail`, `celebration.*`) ARE included so those slices can consume them directly.

---

## 6. Verification Outputs

- **Contrast check** (`python docs/design/tokens/tools/contrast.py docs/design/tokens/tokens.json`):
  - Exit code `0`, `FAILS: 0` (101 output lines; includes new dark `progressTrack` fixed check `#9DB2F7 on #2A303D -> 6.39 need 3.0 PASS`).
  - Regenerated `docs/design/tokens/contrast-report.txt`.
- **Token parity check** (`python docs/design/tokens/tools/check_kt_vs_json.py docs/design/tokens/tokens.json core/designsystem/src/main/kotlin/io/miro/shah/core/designsystem/ShahTokens.kt`):
  - Exit code `0`, `checked 100 mismatches 0`.
- **Gradle build & unit tests** (`$env:JAVA_HOME='C:\Users\PREDATOR\AppData\Local\Chesskey\toolchain\jdk-17.0.21.1+2'`, `.\gradlew.bat --no-daemon --offline '-Pshah.skipSigning=true' :core:designsystem:testDebugUnitTest :app:compileDebugKotlin :core:designsystem:compileDebugAndroidTestKotlin`):
  - `BUILD SUCCESSFUL` (zero warnings in `:core:designsystem`).
  - `:core:designsystem:testDebugUnitTest`: **83/83 tests passed** (`0` failures, `0` errors, `0` skipped), including `DesignSystemV02Test` (16/16 passed) and all existing P0/P1/board/component test suites.
  - `:core:designsystem:compileDebugAndroidTestKotlin`: passed.
  - `:app:compileDebugKotlin`: passed.
