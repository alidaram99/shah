# Wave 56 — Share a moment and home-screen widget

Roadmap v0.7 P3 #24. Worktree `C:\projects\shah-wt\wave56`, branch `wave56/share-widget`, base `6766d5b`.

## Sharing

- In Review, **More options → Share moment** uses the selected move in the Moves tab. From the Summary it uses the same earliest owner error chosen by the Review summary, then the first recorded key moment, then the final recorded move. In Historic & Master Games, use **More options → Share moment** on the main line to share the displayed position. Sharing an unrevealed decision uses the board currently on screen.
- The Android share sheet offers a board PNG, full main-line PGN, PGN through the selected move when it differs from the full line, and FEN. The image uses Canvas with the bundled pieces, the selected board orientation, last-move highlights, a localized verdict and available evaluation, and the Shah wordmark. Arabic text uses RTL layout while the chessboard follows the chosen orientation.
- Review exports rebuild the PGN from validated moves, the starting position, and the recorded result. Historic exports also include public catalog names, event, and year. Shared PGNs omit imported headers, names, links, comments, variations, and commands. Partial PGNs use an unfinished result. Historic games use an unfinished result where the recorded line does not establish a checkmate. The image URI grants read access through a FileProvider rooted in the dedicated cache subdirectory. Generating another image prunes cached images older than 24 hours.

## Widget

- The dependency-free RemoteViews widget observes committed game and analysis changes while a widget is installed. It takes the latest ready analysis by stored creation time and resolves that game's board and verdict with Review's evidence selection. The board and one-line verdict open Review at the shown ply. The empty widget opens Majlis.
- The widget refreshes after a foreground or background analysis commit, on launcher updates, and when the app's language or theme configuration changes. It follows the app's light, dark, or system setting and has a launcher picker preview.

## Files

- `app/src/main/java/io/miro/shah/feature/share/` contains the pure moment projection, Canvas rendering, share dialog and intents, and widget provider.
- `ReviewScreen.kt`, `ReviewModel.kt`, and `MasterGameStudyScreen.kt` supply the share entry points and recorded game data. `ShahApplication.kt` starts the widget observer in the main process.
- `app/src/main/AndroidManifest.xml` and the `moment_*` resources declare the provider, launcher widget, layout, cache path, and preview. `values/strings.xml` and `values-ar/strings.xml` provide paired strings. No new Gradle dependency was needed.
- `core/data/src/main/kotlin/io/miro/shah/core/data/db/Daos.kt` adds the latest-ready lookup. This is a query change with no database migration.
- `app/src/test/java/io/miro/shah/feature/share/ShareMomentTest.kt` covers clean full and partial PGN, nonstandard starting positions with Black to move, board orientation/highlights, decisive-ply selection, historic export, and routing a widget link to Review.

## Verification

Offline JDK 17 command:

```powershell
$env:JAVA_HOME = Join-Path $env:LOCALAPPDATA 'Chesskey/toolchain/jdk-17.0.21.1+2'
$env:ANDROID_HOME = Join-Path $env:LOCALAPPDATA 'Chesskey/toolchain/android-sdk'
.\gradlew.bat --offline test :app:assembleDebug '-Pshah.skipSigning=true'
```

**BUILD SUCCESSFUL.** All nine modules reported **288 suites, 2,095 test cases, 0 failures, 0 errors, and 6 skips**. Totals include both debug and release executions for Android modules. Both app variants reported 66 suites and 444 tests each, with all six new feature tests passing in each. The skips were in :core:sources (two per variant) and :core:data (one per variant).

The debug APK is at `C:\projects\shah-wt\wave56\app\build\outputs\apk\debug\app-debug.apk`. Inspection confirmed the widget and FileProvider declarations, the packaged layout, preview and provider XML, and the absence of external-storage permissions. The 14 new feature string keys match in English and Arabic.

## Caveats

- The JVM tests exercise the chess position, export content, and route mapping. No emulator or physical device was used. The actual share sheet and recipient URI grant, Canvas text and piece rendering, and widget preview, taps, live refresh, and EN/AR light/dark display still need device verification.
- The catalog supplies recorded lines. Historic PGN covers the catalog line and may represent a historical excerpt. The widget shows the most recent analysed game's position on the launcher, with a final-move fallback when Review has no key moment.
