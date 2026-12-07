# Wave 27 · Shared skill profile

Branch `wave27/progress-model`, based on `76648c4` (v0.4.3). Worktree `C:/projects/shah-wt/wave27`.

## Existing data and wiring

| Existing data | How the profile uses it |
| --- | --- |
| ProfileAggregates, games, analyses and moves | Reuses the preferred READY analysis and owner-move selection. Completed Shah practice games with moves now enter the existing analysis queue when background analysis is enabled. Review can still request analysis directly. Existing human-game results, ratings and opening records keep their original scope. |
| Puzzle attempts and bundled theme tags | Uses the latest result for each distinct puzzle. The saved training theme also covers legacy attempts with no local puzzle record. Failed or revealed attempts earn zero, unassisted solves earn full credit, and hinted solves earn half credit. |
| FSRS cards and review logs | Uses the latest independent user grade per distinct card. Good/Easy earn full credit, Hard earns half credit, and Again earns zero. New cards without grades, automatic game reviews, and grades generated from an already-counted lesson or transfer puzzle add no skill samples. Existing FSRS scheduling still uses those automatic grades. |
| Lesson progress and course catalog | Uses the mean of recorded exercise credits in the current or last run of each written lesson. Completion alone contributes no skill evidence. Lesson patterns and track come from the catalog. |
| Player memory and recurrence events | Retains the current memory and callbacks. Observed handled and repeated motifs after training appear as separate transfer evidence, counted once per theme and game, and add no extra weight to the game sample. |

The profile is derived from existing Room rows and lesson JSON. The schema remains v4. Legacy auto-grades share the USER label and have no attempt ID, so the projection suppresses likely duplicates on matching lesson/puzzle references or personal trainer theme within 60 seconds. New lesson and paired puzzle grades record their source explicitly.

## What each claim measures

- **Puzzle themes** combine tagged tactical successes and errors in the owner's analyzed moves, tagged puzzle results, matching drill grades, and credits from lessons tagged for the theme. A game contributes one mean observation per skill. A missing error tag or an unclassified move establishes no success. Book, forced and unsettled moves are excluded. The snapshot carries the selected analyses' source, classifier, engine identity and accuracy version.
- **Tactics track** combines game moves with observed tactical evidence, puzzle results, tagged drills, and tactics lesson credits. A puzzle with multiple theme tags still contributes one tactics-track sample.
- **Openings and endgames tracks** combine eligible owner-move classes in those phases with relevant puzzle tags and the matching lesson or lesson-card evidence. Opening phase performance does not estimate knowledge of a named line.
- **Calculation and thinking, practical play, strategy and model games** use the written catalog's track and graded lessons or independent lesson-card reviews when available. They report insufficient evidence when there is no usable sample.
- **Transfer** shows detected opportunities handled or repeated in games after practice. Games without an observed opportunity do not count.
- The score uses one neutral unit of prior weight centered at 50. Synced and imported games weigh 1.0, Shah practice games weigh 0.65 until 20 are analyzed and 1.0 thereafter, puzzles weigh 0.45, drills 0.35, and lessons 0.25. Five distinct samples and at least 2.0 total evidence weight are required for a score. Strength starts at 70 and needs practice ends at 40. These are provisional thresholds for the recorded evidence. Any score or evidence state leaves practice open.

## User surfaces

- Majlis shows the strongest supported claim and most actionable weakness with their source counts, or an insufficient-evidence message. Me shows the full evidence and observed transfer. Learn shows the tracks, Play shows puzzle themes alongside the existing puzzle rating and practice games routes, and Openings shows the opening track alongside the opening record.
- The shared next action opens a themed puzzle hub, a written lesson, or existing review cards. The basic coach reads the same evidence and shows the same next action. The AI system prompt and profile tool receive evidence only when profile sharing is enabled. The model can use the supplied evidence in conversation, and the app supplies the action on study questions.

## Verification

- Ran `gradlew --offline --no-daemon --max-workers=2 test :app:assembleDebug` with `%LOCALAPPDATA%/Chesskey/toolchain/jdk-17.0.21.1+2`. JUnit XML totals were **1,626 cases, 1,620 passed, 6 skipped, 0 failures and 0 errors**. Added tests cover mixed-source evidence, sparse samples, hinted attempts, repeated puzzle IDs, move exclusions, shared actions and AI profile consent with a fake provider.
- Installed the debug build in place over an existing v0.4.2-debug build that already used schema v4 on ShahWave26 (`emulator-5574`). There was still one game, one analysis, three legacy puzzle attempts, two FSRS cards, two review logs, the lesson-progress record and 45,000 bundled puzzles. The settings file SHA-256 matched before and after launch. The v0.4.3 Room schema is unchanged.
- The sparse fixture showed insufficient evidence. With added synthetic puzzle attempts, Majlis and basic Nadeem showed the same fork strength, pin practice need and source counts. Both actions opened the puzzle hub with Pin selected.
- Played and saved a two-ply Shah practice game. Review produced a READY analysis with one eligible owner move. Learn showed the resulting Shah practice sample in Openings and kept the track at insufficient evidence. The emulator crash buffer was empty.
- Captured 13 screenshots, including Majlis in Arabic and English in both light and dark, plus Me, Nadeem, and the themed practice route. Device screenshots are in `C:/projects/shah-wt/wave27-shots`. The debug APK is `C:/projects/shah-wt/wave27/app/build/outputs/apk/debug/app-debug.apk`.

## Scope and remaining verification

- Opening-library per-line knowledge and first deviation depend on that roadmap work. Unshipped coached/shadow games, think-aloud, and placement evidence have no producer here. This wave does not implement the proposed skill-decay calibration, timed-drill transfer, or a new accuracy-window calculation.
- The AI path was exercised with a fake provider. Live provider responses, a signed v0.4.3 upgrade, and physical-phone behavior remain unverified.
