# Wave 57 notes

Roadmap v0.7 P3 #27 covers TalkBack board access and large-font layouts. The worktree is `C:\projects\shah-wt\wave57` on `wave57/a11y-talkback`, based on `6766d5b`.

## Board accessibility

- `:core:designsystem` gives each square an English or Arabic piece label, or an empty-square label. The 64 semantic nodes follow the board's visual order when flipped. Board geometry stays left-to-right in Arabic UI and algebraic coordinates are directionally isolated in Arabic speech text.
- The selected square, legal destinations, the last move's origin and destination, and the king in check expose state descriptions. Legal destinations remain available to accessibility services when visual move hints are off.
- TalkBack can double-tap the source and then the destination. Both activations go through the existing board tap handler, including the configured playable side, side-to-move, legal-move provider, pending move and promotion. Existing Describe position and Show legal moves actions remain available.
- Move speech uses a validated forward transition and a polite live region. It identifies the moving side and piece, captures including en passant, both kinds of castling, promotion, check and checkmate. Reduced motion uses the same move facts. Review jumps and rewinds can still expose last-move squares without announcing them as newly played moves.
- Main files are `ChessBoard.kt`, `ChessBoardState.kt`, `BoardModel.kt`, `BoardSpeech.kt` and `Labels.kt`. The matching English and Arabic Android resources are in `:app` and `:core:designsystem`.

## Static layout audit

| Screen | Source-level issue | Change |
| --- | --- | --- |
| Home / Today | Home routes to Majlis. Its shared navigation labels capped font scale and clipped long labels. | Let the five bottom navigation labels wrap at enlarged font sizes with the user's font scale. |
| Learn | Learn entries had a text hierarchy but lacked heading semantics. The settings shell also used a fixed-height top bar. | Marked Learn entry titles as headings and let the shared shell title grow and wrap. The entry list already scrolls. |
| Play | Controls competed horizontally in move confirmation, and fixed player strips and segmented controls constrained larger text. Hub descriptions were capped. | Wrapped confirmation controls, let player strips grow, stacked segments for enlarged text, and let hub descriptions wrap. |
| Puzzles hub | Paired mode tiles and capped title, status and description text left little space at larger scales. | Put tiles in one column at enlarged scales with wrapping text. Retained paired equal-height tiles at default scale and marked the hub title as a heading. |
| Review | The subtitle was hidden above 130%, the mode strip was fixed-height, story controls crowded the row, the move-type table capped fonts, and pinned summary actions could squeeze scrollable content. | Kept subtitle text in the growing toolbar, grew the mode strip, wrapped story actions, let table headers wrap at full scale, and put summary actions inside the scroll area at enlarged scales. |
| Me | The title and Settings button competed for horizontal space. | Weighted the title so it can wrap, added heading semantics, and retained the scrollable body. |
| Settings | The fixed-height shared bar and compact choice controls constrained the title and touch area. | Made the shared bar grow with its text and set a 48dp minimum for choices. |
| Majlis | The status chip had a fixed height and coach and rail text used hard line caps. | Made the chip grow, let coach, rail and recent-game text wrap at enlarged scales, and kept the profile button's localized name separate from its decorative initial. Search, board and play controls use their existing localized descriptions. |

Most text reflow is conditional on enlarged system fonts. The default navigation, paired puzzle tiles, and Review footer placement are preserved by the layout code. Default-scale visual equivalence and combined 200% font/large display rendering still need device verification.

## Verification

JVM tests cover all 64 coordinates in both languages, flipped traversal order, 12 colored pieces in both languages, legal move facts, capture with reduced motion, and suppression of forward speech for Review jumps and rewinds.

Offline command with JDK 17 and the local Android SDK:

```powershell
$env:JAVA_HOME = Join-Path $env:LOCALAPPDATA 'Chesskey/toolchain/jdk-17.0.21.1+2'
$env:ANDROID_HOME = Join-Path $env:LOCALAPPDATA 'Chesskey/toolchain/android-sdk'
.\gradlew.bat --offline test :app:assembleDebug
```

**BUILD SUCCESSFUL** with Temurin 17.0.21.1+2. Gradle XML reports contain **288 suite reports, 2,091 test cases, 2,085 passed, 0 failures, 0 errors, and 6 skipped**. Totals count debug and release runs separately where both exist.

| Module | Suite reports | Test cases | Failures / Errors / Skipped |
| --- | ---: | ---: | --- |
| :app | 130 | 872 | 0 / 0 / 0 |
| :core:analysis | 7 | 62 | 0 / 0 / 0 |
| :core:chess | 3 | 31 | 0 / 0 / 0 |
| :core:coach | 48 | 376 | 0 / 0 / 0 |
| :core:data | 56 | 278 | 0 / 0 / 2 |
| :core:designsystem | 24 | 244 | 0 / 0 / 0 |
| :core:engine | 6 | 82 | 0 / 0 / 0 |
| :core:sources | 8 | 54 | 0 / 0 / 4 |
| :core:update | 6 | 92 | 0 / 0 / 0 |

The skipped cases were the existing real-bundle import smoke test and two live sources smoke tests, each in both Android unit-test variants. The six new `BoardSpeechTest` cases passed in both variants. A resource check matched the 21 board accessibility override values against the design-system defaults in each language.

Debug APK at `C:\projects\shah-wt\wave57\app\build\outputs\apk\debug\app-debug.apk`.

## Device caveats

The layout audit was static. No emulator, physical device, TalkBack session, or screenshot comparison was run. Real focus order, Arabic pronunciation, polite live-region delivery, and rendering at 200% font with large display size remain unverified. Square hit areas must follow the board grid. On an available board width below 384dp, individual squares necessarily measure less than 48dp. Diagram-only positions without a validated predecessor can expose their squares and last-move states, with no synthesized move speech.
