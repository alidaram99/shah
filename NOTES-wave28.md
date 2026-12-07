# Wave 28 — Personal courses

Branch `wave28/personal-courses` in `C:/projects/shah-wt/wave28`, based on `71712a2` (v0.4.4).

## Delivered

- Learn offers one adaptive personal course in Arabic and English. It starts with written lessons, then offers suitable mistakes from analysed games and bundled Lichess puzzles. Each item explains its reason and opens directly in the existing lesson, moment or puzzle player. Every item is available for independent practice.
- The selection uses shared skill evidence, recurring analysed-game patterns, a rating snapshot, puzzle results and opponents from studied games. It favours moments that match the practice theme, then considers how often you have played the opponent. Sparse evidence produces a labelled starter course. Candidate lessons pass the existing rules checks, puzzle lines are replayed for legality, and game moments come from ready analyses with legal stored moves and answers.
- Recalculation retains finished and started items while their source material remains available. Continue prefers the last unfinished item opened. Course completion derives from the existing lesson and attempt records. Two new values in the existing Room key/value table hold references and the resume pointer. Room stays at schema 4.
- The optional AI action uses the existing provider consent, profile consent and metered client. The provider sees short categories and request-local numbers. Its response can select approved phrasing for those slots. The app renders all chess facts and positions from local evidence.
- Majlis now gives a localized practice prompt when the recorded move is missing. Punctuation-only explanations also fall back to local wording.

## Verification

- The requested JDK ran `gradlew.bat --offline --no-daemon --max-workers=2 -Pkotlin.compiler.execution.strategy=in-process test :app:assembleDebug`. The Gradle run succeeded. JUnit XML reports show **1,640 cases, 1,634 passed, 6 skipped, 0 failures and 0 errors**. Added coverage checks starter level, supported pin weakness, course refresh, resuming a last-opened item, rejecting text or unknown AI slots, and the missing Majlis move.
- Installed the APK in place over the v0.4.3 debug fixture on `ShahWave26` (`emulator-5574`). The database stayed at version 4. The before and after checks matched for two games, two analyses, 19 puzzle attempts, two FSRS cards, two review logs, the saved lesson-progress value and 45,000 puzzles. The settings file hash also matched. The published installation on `chesskey16k` was left in place.
- In airplane mode, Learn recommended absolute and relative pin lessons, an analysed-game position, and exact themed puzzles. Opened the game position and later puzzle directly, restarted the app, resumed the puzzle and solved it. The course showed one finished item. After temporarily removing the synthetic theme evidence, the course switched to a fork starter plan, kept the completed pin puzzle and opened a starter lesson.
- Verified the Arabic Majlis prompt on a synthetic missing-move moment. The emulator crash buffer was empty. Thirteen PNGs cover Arabic and English in light and dark, the starter, the board routes, the solved puzzle, and the Majlis fallback in `C:/projects/shah-wt/wave28-shots`.
- Debug APK at `C:/projects/shah-wt/wave28/app/build/outputs/apk/debug/app-debug.apk`. The Gradle verification log is `C:/projects/shah-wt/wave28-verification.log`.

## Scope and remaining verification

Opponent context comes from your stored games. Dedicated opponent archive preparation, authored opening courses, chat course requests, and mastery or placement workflows from the broader course specification are outside this implementation. Course results live in the existing exercise history. The adaptive path and last-opened pointer are local state.

Live AI-provider requests, a signed v0.4.4 upgrade, a physical phone, and independent design review remain unverified.
