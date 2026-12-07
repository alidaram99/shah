# NOTES: wave10 — fixes from the «المجلس» emulator check (branch wave10/majlis-fixes)

Off `main` @ c14b173. Not merged, not released. Defect numbers refer to NOTES-majlis-check.md.
This file names no local paths; the screenshots folder is outside the repo.

## What changed

- **D3 (med) bottom-nav labels at large font**: `core/designsystem/.../components/Majlis.kt` `NavLabel` follows the system
  font scale up to 1.3 only (the rest of the app keeps the full scale), one line, ellipsis, full slot width. The home
  meta item "move 5" / «النقلة 5» uses a no-break space so the number no longer wraps onto its own line.
- **D4 (med) fixed auto-report cap**: `AutoReportPlanner.MAX_PER_DAY = 3` removed. Each automatic report is a normal AI
  question, so only the user's own adjustable caps bound it (questions/day, spending/day, spending/month, each with
  "No limit"), checked by `UsageGuard` in `AutoReports.eligible` before every report. Settings copy (`trust_auto_sub`,
  EN+AR) no longer says "up to 3 a day" and points to the limits above it. Test updated (`TrustSettingsTest`).
- **D5 (low) home line cut mid move list**: new `feature/majlis/HomeLineText.kt` keeps only the first move of a trailing
  move list, wrapped in an LTR isolate with "…", so it stays in order inside an Arabic sentence. Home line `maxLines` 4 → 5
  (at font 1.6 the shortened line needs five). New `HomeLineTextTest` (plain, isolated, Arabic, sentence-final dot,
  no-move-list cases). Code points are written as numbers in that file on purpose (no invisible characters in source).
- **D6 (low) naming**: `coach_title` (chat title), `coach_intro`, `me_ask`, `mem_title`, `mem_title_short` now say
  Nadeem / «نديم» (EN+AR). `MemoryStringsTest.designTitlesAreVerbatim` updated to the new title on purpose.
  Feature names stay "AI coach" / «المدرّب بالذكاء الاصطناعي» (the feature, not the character). Not exhaustive: other
  "coach" wording (Review "Ask the coach", Settings usage text «يرفض المدرّب السؤال») is unchanged.
- **D7 (low) "chesskey imports for 0 games"**: Me shows `me_provenance_shah` (no chesskey) when nothing was imported.
- **D8 (low) calendar icon for patterns**: "Nadeem knows you" hub entry uses the Coach icon; the home pattern tile uses
  KeyMoment.
- Strings parity: app `values` 1276 / `values-ar` 1276.
- No Gradle, manifest or Room schema change. No secrets, no local paths, no Chess.com link-out added.

## Seen on the emulator (AVD chesskey16k, debug build over the existing debug install, data kept)

- AR light, font 1.0: home line ends «…بلا مقابل: 5… Qxg2 …» in the right order; pattern tile shows the diamond icon;
  Me shows «ما يتذكّره نديم», «اسأل نديم» and the Shah-only provenance sentence; Settings > AI coach > Usage and limits
  shows the new auto-report text with no "3 a day".
- AR light, font 1.6: nav labels have margins (افتتاحيات starts at about x=25 px, المجلس ends at about x=1047 px on 1080;
  before: 5 and 1065).
- EN dark, font 1.0 and 1.6: "5 Dec · vs Rival One · 10+5 · move 5" (at 1.6 "move 5" wraps as one piece), nav
  "Openings" ends about 18 px from the edge at 1.6 (tight, not touching). At 1.6 the home line was cut at 4 lines →
  raised to 5 (that last change was built and unit-tested but not re-shot on the device).

## NOT done / NOT verified

- AR dark and EN light were not shot in this wave. Chat screen title not re-shot (string change only).
- **D9** «رأيت 0 من 5 مباريات» next to a pattern card "3 times in 3 games": still there, not investigated. Also «3 مرة»
  should be «3 مرات» (Arabic plural), not fixed.
- **Hubs richness (D10)** toward the design-majlis renders: not started. Comparison with the renders (gate d) not done.
- Iraqi strings: none added; the Arabic edits are MSA and need Ali's read like the rest.
- Emulator left in English + Dark at font 1.0 (it was Arabic + Light).

## Verification

Full offline JDK17 `test :app:assembleDebug --rerun-tasks` on ba86088 (code identical to this commit, which only adds this
file): BUILD SUCCESSFUL, exit 0, 181 fresh result XML, 1257 test cases, 0 failures, 0 errors, 6 skipped.
Earlier runs on this branch: run 1 failed at resource merge (unescaped apostrophe in two new EN strings, fixed 42cbb83);
run 2 had 1 failure (MemoryStringsTest pinned the old memory title, updated 501cdb8).
