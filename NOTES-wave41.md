# wave41 — v0.5.2 follow-up polish (R5, R16, R18, R20)

Branch `wave41/v052-polish` on `main` (`62136e3`, Release v0.5.2). Scope: `:core:designsystem` and `:core:coach` only (no `:app` edits).

## What changed

### 1. Arrow `%` chip collision avoidance (`:core:designsystem`, R5)
- `ArrowLayout.kt`:
  - Added `LabelChipSpec(layout, widthPx, heightPx)` and deterministic `ArrowLayouts.resolveLabelCenters(...)` (plus uniform-chip-size convenience overload).
  - Priority order: arrow 0 stays at its preferred `0.60` shaft position (clamped strictly inside `[halfW..boardW-halfW, halfH..boardH-halfH]`), preserving existing single-arrow `labelCenter(layout)` behavior whenever inside board bounds.
  - Later arrows search candidate fractions along their shaft first (`0.60, 0.45, 0.72, 0.35, 0.80, 0.25, 0.88, 0.15, 0.95`), then symmetric perpendicular offsets scaled by directional chip extent (`±0.60, ±1.05, ±1.55, ±2.10`), picking the first collision-free padded bounding box (or minimum-overlap fallback if crowded).
- `ChessBoard.kt`:
  - Draws all arrow halos and bodies first, then resolves non-overlapping chip centers via `ArrowLayouts.resolveLabelCenters` (with `paddingPx = sq * 0.06f` and each chip's measured text width) and draws all `%` chips on top so later arrow shafts never obscure earlier chips.
- `ArrowLayoutTest.kt`:
  - Added 6 unit tests covering single-arrow identity, the exact `1.e4 f6` crossing case (`d2->d4` vs `f1->c4` + `g1->f3` in both White and Black orientations, determinism), shared-target arrows, short 1-square crossing/adjacent arrows, board-edge clamping with wide chips, and variable chip widths via `LabelChipSpec`.

### 2. Arabic `%` consistency & duplicate win-chance fix (`:core:coach`, R16, R18, R20)
- `TemplateCoach.kt`:
  - Unified percentage formatting in `TemplateCoach.percent(value: Int)` to emit Arabic percent (`٪`) wrapped in LTR bidi isolation (`\u2066N٪\u2069`) in Arabic (matching Explorer arrow chips) and `N%` in English.
  - Wired `openingAnswer` and `openingsOverview` to use `percent(...)` so all Arabic percentages across `:core:coach` are consistent and bidi-isolated.
- `MoveExplainer.kt`:
  - Wired `pct(v)` and alternative-line win-chance formatting (`altChance`/`playedChance`) through `coach.percent(...)`.
  - Removed the duplicate win-chance drop sentence appended to the end of `RowKind.WHY` (around line 243) while keeping `gist = Sentence(chancesClause(mine, a, b, lost), listOf(cid))` so the verdict lead states the drop (and any material loss) cleanly once without losing factual detail.
  - Fixed a missing `played` ground ref on the alternative-line win-chance comparison sentence (caught by `ClaimVerifier` when testing alternatives).
- `ClaimVerifier.kt`:
  - Updated `numberRe` from `%` to `[%٪]` so Arabic `٪` claims are strictly verified against ground facts.
- Tests (`CoachDepthTest.kt`, `OpponentCourseWhyTest.kt`, `TemplateCoachTest.kt`, `OpeningChatTest.kt`):
  - Pinned Arabic `٪` + LRI/PDI isolation (and absence of Latin `%` and bare `٪`) across good moves, errors, alternatives, templates, and opening chat, plus a negative `ClaimVerifier` check for ungrounded `٪`.
  - Pinned non-duplication of the win-chance drop between verdict lead and `WHY` row across EN, AR Standard, and AR Iraqi, for both mover perspectives (White/Black, own move vs opponent move — R16) and both positional and material-loss mistakes.

## Verification
- JDK: `C:\Users\PREDATOR\AppData\Local\Chesskey\toolchain\jdk-17.0.21.1+2`
- Command: `.\gradlew.bat --no-daemon --offline :core:designsystem:testDebugUnitTest :core:coach:test`
- Results (exit 0, 0 failures, 0 errors, 0 skipped):
  - `:core:designsystem:testDebugUnitTest`: 114 tests across 11 suites (`ArrowLayoutTest`: 23 tests)
  - `:core:coach:testDebugUnitTest`: 163 tests across 21 suites
  - `:core:coach:testReleaseUnitTest`: 163 tests across 21 suites
- Not run here (per brief — handled by Miro at merge): `:app` unit tests, `:app:assembleDebug`, emulator visual check.

## Commits
- `5bd0975` `designsystem: avoid arrow % chip overlaps and clamp to board bounds`
- `131f406` `coach: unify Arabic % formatting (٪ + bidi isolation) and deduplicate win-chance drop`
