# Wave 23

- Branch `wave23/v041-ui` from `main` at `7f9de3f`.
- Worktree `C:\projects\shah-wt\wave23`.
- Debug APK `C:\projects\shah-wt\wave23\app\build\outputs\apk\debug\app-debug.apk`.
- Screenshots `C:\projects\shah-wt\wave23-shots`.

## Changes

- Lesson wrong tries and lesson exploration use Review’s grounded explanation rows. A verdict and the beginning of the reasoning show immediately. “Explain more” opens every available layer, including the better move, which can reveal the lesson answer. The lesson still plays the existing refutation on the board.
- The lesson board stays above a scrollable area containing the legend, typed move entry, explanations, variation list and actions. Its size is capped relative to the window to reserve room on short screens.
- The shared variation list is capped at 144 dp and scrolls to bring the selected move into view. Review exploration uses compact player labels, and Coach mode wraps its explanation actions so the controls are reachable through vertical scrolling.
- Lesson exploration prioritizes the active line and applies completed judgments to retained nodes by ID. The regression test leaves the first move before it is evaluated and checks that both sibling moves are classified without revisiting the first.
- Added the Arabic and English changelog for 0.4.1. Build metadata stays at the checked-in version.

## Verification

- Git Bash with the supplied JDK 17, running `./gradlew --no-daemon --offline test :app:assembleDebug`. Exit 0. There were 1,587 test cases across 223 result files, with 0 failures, 0 errors and 6 skipped. The log is at `C:\projects\shah-wt\wave23-build.log`.
- Emulator `chesskey16k` (`emulator-5554`), using `io.miro.shah.debug`, local sample PGNs and the bundled Loose pieces lesson. The signed release was left installed separately.
- Captured two graded sibling moves (`Nxd4` and `Bxf7+`), expanded Review reasoning, a lesson wrong try (`Kh8` with the `Nxe8` reply), and Nadeem explaining the attached `3...Nd4`. The screenshot set covers Arabic and English in light and dark, plus Arabic dark at 1.3× font scale. The English Review and lesson captures predate the final Arabic-only label change.
- In a five-node Review tree, the list followed the last move, and scrolling inside the list left the explanation at its current position. Selecting an earlier move or a sibling from the list updated both the board and move explanation.
- In Arabic at 1.3× with a temporary 1080 × 1920 viewport, verified the board stayed at the same coordinates while scrolling and reached all five wrong-try actions, including Retry and Show the answer.
- The Android UI automation process occasionally failed to dump the screen and was retried. The Shah debug process had no crash entries during the checked flows.

## Limits

- Real devices, TalkBack, and the external model path were outside this verification. The Nadeem sheet used the built-in coach.
- Work stopped at the local commit. No release actions were taken.
