# Wave 55 — Skill milestones

Roadmap v0.7 P3 #25. Branch `wave55/skill-milestones`, based on `6766d5b`, in `C:\projects\shah-wt\wave55`.

## Changes

- `:core:data` projects milestones from stored evidence and saves each stable milestone key, its first recorded award time, and its celebration state in `learn.milestones.v1` in the existing Room key-value table. A transaction keeps the source reads and award writes consistent. Later recomputation preserves earned milestones and their timestamps. Concurrent celebration claims can succeed only once.
- The Nemesis milestone uses the existing three-seal rule and remembers the first break when the pattern returns. Hidden patterns stay off the profile surface. Earlier records that only retain a break count use discovery time when the first break date is unavailable.
- The ten-game milestone orders dated, analysed, owner-played human games by game time across time classes. It requires complete classified owner-move coverage with no recorded hanging-piece pattern. A dated analysed game with inconclusive evidence interrupts the sequence. Pending analyses and games without dates cannot establish the sequence. The award reflects the available engine and import detections.
- Accuracy uses the calibrated Shah model and strict thresholds above 80%, 85%, and 90%. New analyses carry the model tag. Older Shah rows can qualify by replaying the current formula from stored scored-move losses when owner-move coverage is complete.
- Chess.com rating milestones use actual upward crossings in stored rating snapshots, independently for each time class. Puzzle milestones replay the existing Glicko-1 aggregate through rated attempts using the latest rapid snapshot available when rated puzzle play began, or the normal 800 seed. The starting value grants no award. The fixed historical seed can differ from the current puzzle hub estimate after a later Chess.com rating update.
- Catalog course and stage awards require all mapped lessons to be playable and completed, including the existing pass requirement for tests. The opening library contributes individual courses. Stages with unpublished lessons and generated personal courses are outside this projection.
- Me shows earned milestones, the next targets and their evidence, and an inline celebration addressed to Ali. The screen groups newly discovered awards into one card, including historical backfill. It displays no running streak count and adds no reminders, limits, or notifications.

## Files

- Rules and local persistence in `core/data/src/main/kotlin/io/miro/shah/core/data/learning/Milestones.kt` and `MilestoneRepository.kt`. Existing analysis, rating, and Nemesis evidence wiring is in `AnalysisPipeline.kt`, `ProfileAggregates.kt`, `Daos.kt`, `ShahData.kt`, `Nemesis.kt`, and `LearningBackup.kt`.
- Me integration in `app/src/main/java/io/miro/shah/feature/me/MilestonesSection.kt`, `MeScreen.kt`, and `navigation/ShahNavigation.kt`. English and Arabic text is in `app/src/main/res/values/strings.xml` and `values-ar/strings.xml`.
- JVM coverage in `core/data/src/test/kotlin/io/miro/shah/core/data/learning/MilestonesTest.kt` spans clean game coverage, strict and legacy accuracy, rating crossings and excluded puzzle modes, course/stage evidence, first Nemesis breaks, persistence, and concurrent presentation claims.

## Verification and limits

- Ran `.\gradlew.bat --offline test :app:assembleDebug` with Temurin JDK 17.0.21.1 and the local Android SDK. Gradle's JUnit XML reports contain 288 suite runs and 2,093 test cases across all modules and variants, with 2,087 passed, zero failures, zero errors, and six skipped. The six skips are the existing real-bundle smoke test and two live-source smoke tests, each in both variants. App debug and release each report 438 passing tests. The new milestone suite reports five passing tests in each data variant.
- Debug APK at `C:\projects\shah-wt\wave55\app\build\outputs\apk\debug\app-debug.apk`. Checked key and format-placeholder parity for all 27 added English and Arabic resources and the six Arabic plural forms.
- Awards are evaluated when Me is open and reconstructed from the source history available then. The award and celebration ledger is local. The existing learning export still carries its underlying course and Nemesis data.
- No emulator or physical-device run, screenshot review, device upgrade drill, merge, or release was performed.
