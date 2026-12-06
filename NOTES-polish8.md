# Coach polish (wave8/coach-polish)

Branched from `main` (`bf0ebfe`). Small cosmetic and copy fixes following the emulator check of coach mode. No manifest, Gradle, schema, Room, or dependency changes.

## Fixed

1. **Reveal wording (`core/coach`, `MomentDialog.kt`)**: On error moments (`!positive`), revealing the answer now says `The better move was <SAN>.` (standard Arabic: `النقلة الأفضل كانت <SAN>.`; Iraqi Arabic: `النقلة الأحسن چانت <SAN>.`) instead of `The move was <SAN>.`, which read like the played move. Positive moments (`GREAT` / `BRILLIANT`, where the student re-finds their own played move) retain `The move was <SAN>.`. Covered by `GoldenCoachModeTest.revealWordingSaysBetterMoveForErrorsInEnAndAr`.
2. **Neutral opponent wording in English coach copy (`core/coach`, `MoveExplainer.kt`, `MomentDialog.kt`)**: Replaced gendered opponent pronouns (`he` / `him` / `his`) in the `RowKind.THINK` templates (`thinking` and `habit`) and English moment-dialog prompts with neutral wording (`my opponent`, `your opponent`, `that last move`). Added a check in `GoldenCoachModeTest` asserting no `he`/`him`/`his` appears in English `THINK` rows across the golden positions. XML string key sets remain identical (`values/` vs `values-ar/`: 1,594 keys each, 0 missing, 0 extra).
3. **Neutral empty-state background in `EvalGraph` (`core/designsystem`, `Evaluation.kt`, `EvalGraphSeries.kt`)**: `EvalGraph` now paints a neutral `surfaceSunken` background before checking measured data, draws only the midline and frame when there are no measurements yet (`n == 0` or `firstMeasured < 0`), and restricts the `evalBlack` fill to `EvalGraphGeometry.measuredSpan` so unmeasured prefixes (such as a game ending in checkmate while analysis is still running) never read as Black winning. Covered by `EvalGraphSeriesTest.measuredSpanIsNullWhenEmptyAndOmitsUnmeasuredPrefix`.
4. **My games list bottom clearance (`app`, `GamesScreen.kt`)**: `LazyColumn` already had `bottom = 96.dp` content padding; increased it to `112.dp` so the last game card scrolls cleanly above the Extended `New game` FAB even at large font scales. (Note: mid-list rows naturally pass behind a floating FAB until scrolled to the bottom.)
5. **Headline / Why row verbatim duplication (`app`, `CoachModeCards.kt`)**: Added `shortRepeatsRow(MoveExplanation)` (tested in `CoachModeCardsTest`) without altering `core/coach` output or depth 1. At depth 2 in `CoachModeCard`, when `short` already ends with a sentence shown verbatim in the expanded rows, the repeated headline paragraph is omitted below the move header. In `DialogCard` on `EXPLAIN` / `DONE`, when `shortRepeatsRow` is true, `CoachAvatar` pairs directly with the feedback line (or the compact move header when `feedback == null`, e.g. `Just explain` / `DONE`) above `ExplanationRows` instead of repeating the headline sentence above `Why`.
6. **Ragged label column in `RowView` (`app`, `CoachModeCards.kt`)**: At normal font scales (`fontScale <= 1.3f`), `ExplanationRows` measures the rendered row labels with `rememberTextMeasurer()` and passes a shared minimum pill width (`maxOf(56.dp, maxTextDp + 16.dp + 1.dp)`) to `RowView` so body text aligns cleanly in both English and Arabic. At large font scales (`fontScale > 1.3f`), `RowView` stacks the label pill above the body text (`Column`) so labels never clip or crowd the text column.

## Left unchanged and why

- None of the six target items were left unaddressed.
- `app/src/main/res/values*/strings_today.xml` (`today_revealed`) was left untouched as the reveal wording defect specifically targeted the coach-mode core (`MomentDialog`).
- Visual layout changes (`EvalGraph`, `GamesScreen`, `CoachModeCards`) were verified by build and unit tests only; no emulator screenshot pass was run on this branch.

## Verification

Ran `./gradlew --no-daemon --offline test :app:assembleDebug --rerun-tasks` (JDK 17.0.21.1): `BUILD SUCCESSFUL` (359 actionable tasks).

| Module | JVM or debug cases | Release cases | Skipped (per variant) |
| --- | ---: | ---: | ---: |
| `app` | 188 | 188 | 0 |
| `core:analysis` | 54 | — | 0 |
| `core:chess` | 31 | — | 0 |
| `core:coach` | 89 | 89 | 0 |
| `core:data` | 116 | 116 | 1 |
| `core:designsystem` | 93 | 93 | 0 |
| `core:engine` | 41 | 41 | 0 |
| `core:sources` | 27 | 27 | 2 |
| `core:update` | 46 | 46 | 0 |

- Total JUnit XML counts (all tasks, matching baseline reporting): **1,285 runs, 1,279 passed, 6 skipped, 0 failures, 0 errors** (baseline on `main` @ `bf0ebfe`: 1,277 runs, 6 skipped, 0 failures; delta: +8 runs from 4 new Android unit-test methods across debug and release variants).
- Debug + JVM unique test cases: 685 runs, 3 skipped, 0 failures, 0 errors.
- String resource parity (`values/` vs `values-ar/`): 1,594 keys in English, 1,594 keys in Arabic (0 missing, 0 extra).
