# Wave 35 · Learn and Nadeem course progression

Branch `wave35/learn-ia` in `C:\projects\shah-wt\wave35`. Base `f5d4533`, v0.4.8. Implements R19 through the existing R3 / wave30–31 design pipeline.

## Learn navigation

| Learn entry | Destination |
| --- | --- |
| Nadeem’s courses | Active course ladder with level, completion, exact resume point, expandable stages and guidance, and replay. Course history opens past ladders. |
| Courses | Curriculum stage and course ladders, proof positions and track progress. |
| Openings | Opening results, library and interactive lessons, repertoire and recall, analysis board, opening progress and game import. The Openings tab also reaches this content. |
| Puzzles | Rated puzzles, sprint, survival, puzzles from your games, daily featured puzzle, and theme selection. |
| Opponent prep | Opponents from your studied games. Choose an opponent to see opening frequency from your own sample, split by the opponent’s side, and open the underlying game reports. |
| From your games | Own-game positions, recurring mistakes, spaced review, Nadeem’s memory, game import, and recommended puzzle themes. |

The Arabic recording showed the completed 21-item course expanded above the curriculum. The new hub puts the five requested destinations first and keeps game-specific practice one scroll away.

## Progress and migration

- Room stays at version 4. The first course load imports the saved rules plan or AI design and visit pointer from the v0.4.8 KV records. It writes `personal_course_series_v2` and retains the original values. Authored lesson steps and results still come from `learn.lessons`, and position and puzzle results still come from their existing attempt tables.
- The ladder expands drill references in the order the lesson player uses and includes the same optional own-game position. Completed lessons replay from the beginning. Continue uses the saved lesson step and the current course item. An item whose linked source is missing stays visible and cannot launch. Available items determine active completion.
- Course N+1 uses the skill profile, current rating estimate, recurring mistakes and the completed course’s results. Its eligible rated puzzles are above the previous training level. The new level records the highest selected puzzle rating. History and the new active course are written in one KV transaction. Selections exclude completed exercise IDs and past course items. The bundled material determines the upper limit of eligible rated challenges.
- With a configured provider and profile consent, the existing metered client handles AI selection. The validator requires the AI successor to include a rated challenge from its verified pool. A provider failure leaves the completed course available and offers offline generation. The daily USD cap and other spending protections use the wave31 path. The broader `COACH-COURSES.md` copywriter design predates the R3 decision for model selection, so this branch uses the later wave30–31 pipeline specified in the brief.

## Verification

```powershell
.\gradlew.bat test assembleDebug --max-workers=4 --offline -Pshah.skipSigning=true -Pshah.engine.emulator=true
```

- Build successful. The 239 Gradle JUnit XML reports contain 1,730 cases, 1,724 passed, 6 skipped, 0 failures and 0 errors. Coverage includes legacy rules/AI order and visit import, exact resume, ladder states, serialized history and replay, higher puzzle ratings, repeated-item rejection, and AI challenge validation.
- On a separate read-only `chesskey16k` instance, installed a debug APK compiled from the exact v0.4.8 base, seeded synthetic legacy course data, and upgraded in place to wave35. Room remained version 4. The rules plan, AI design, visit record, lesson progress and a separate KV sentinel matched exactly. The games, analyses, moves, moments, puzzles, puzzle attempts and review cards tables also matched exactly. The fixture had three games, three analyses and 28,000 puzzle rows at install time. The bundled puzzle load later reached 45,000.
- Verified the upgraded ladder at 33% and Continue opened lesson 2 at stage 2. After seeding completion, used the offline button to go from level 802 to 903 with new items. Opened the archived course at 100% and replayed its first lesson from stage 1. After seeding the second completion, the debug provider simulated a network failure and showed offline fallback. A successful fake response created course 3 at level 1100. The stored record retained both earlier courses and their completion snapshots.
- Opened all six Learn destinations in the emulator, including the opening library and repertoire links on the Openings screen, the curriculum, Puzzle hub and a populated opponent detail. Checked Arabic RTL/light and English LTR/dark. The crash buffer was empty.

## Artifacts

- Debug APK `C:\projects\shah-wt\wave35\app\build\outputs\apk\debug\app-debug.apk`
- Gradle log `C:\projects\shah-wt\wave35-test.log`
- Screenshots in `C:\projects\shah-wt\wave35-shots`
  - `ar-light-learn-hub.png`
  - `ar-light-nadeem-ladder.png`
  - `ar-light-continue-stage-2.png`
  - `ar-light-course-complete.png`
  - `ar-light-course-history.png`
  - `ar-light-ai-successor.png`
  - `ar-light-opponent-prep.png`
  - `en-dark-learn-hub.png`
  - `en-dark-nadeem-ladder.png`

## Scope and remaining verification

Opponent prep uses games already in Shah. Dedicated opponent archive fetching and reply percentages belong to the broader prep work. The in-app learning-backup format stays unchanged, and the new course-series record lives in the installed database.

Live-provider authentication and billing, a signed production upgrade, physical-device testing, and independent visual review remain unverified. The completed-course emulator states used synthetic exercise results. Wave34 owns move-feedback and inline Ask Nadeem changes. This branch changes the shared navigation and Hubs screen structure and leaves the move-feedback blocks untouched. No push or release was performed.
