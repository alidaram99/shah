# Shah app shell · wave3/shell

The shell starts at O1 for a fresh install and at Today after onboarding. O2 can verify a Chess.com username or retain it for a later sync if Chess.com is unreachable. O3 can import a chesskey bundle through Android's file picker, sync finished Chess.com games, and set background analysis consent. Me opens Settings. The shell owns tab state, pushed destinations, locale, theme, and update prompts.

## Feature integration

Replace the composables in [FeaturePlaceholders.kt](app/src/main/java/io/miro/shah/navigation/FeaturePlaceholders.kt) when the feature branches land. Keep the graph in [ShahNavigation.kt](app/src/main/java/io/miro/shah/navigation/ShahNavigation.kt). Bottom navigation is visible at the four tab roots.

| Graph route | Placeholder and arguments | Callbacks |
| --- | --- | --- |
| `today` | `TodayRoute(openPuzzle, openPlay, updateNotes)` | Open Puzzle or Play. Render the composable `updateNotes` slot on Today. |
| `games` | `GamesRoute(openReview, openPlay)` | `openReview(gameId: String, ply: Int?)` or open Play. |
| `review/{gameId}?ply={ply}` | `ReviewRoute(gameId: String, ply: Int?, back, openCoach)` | Navigate back or `openCoach(fen: String)` on a pushed Coach destination. |
| `play`, `position/{fen}` | `PlayRoute(fen: String?, prefs: AppPrefs, back)` | Navigate back. A FEN opens a read-only board in the shell. |
| `puzzle` | `PuzzleRoute(back)` | Navigate back. |
| `coach`, `coach-position/{fen}` | `CoachRoute(fen: String?, prefs: AppPrefs, openAiSettings, back: (() -> Unit)? = null)` | Open AI settings. Back is available on the pushed position route. |
| `me` | `MeRoute(openSettings)` | Open Settings. |

`gameId` uses the stable string game key from `:core:data`. Ply is the number of half-moves from the starting position, with zero representing that position. An omitted ply becomes null. Use `ShellRoutes.review(gameId, ply)` and `ShellRoutes.position(fen, coach)` to encode route values.

External Android VIEW links are `shah://game/<encoded-game-id>?ply=7`, `shah://position?fen=<encoded-fen>`, and `shah://coach?fen=<encoded-fen>`. Encode FEN as a URI query value, including spaces and slashes. A pending link waits for onboarding. The pushed Review and Coach placeholders accept the arguments for integration. Only the position preview is a functional board.

Settings routes are `settings` and `settings/{language,appearance,board,ai,data,link,import,about,licences,updates}`. O2 and O3 are reused for `link` and `import`. Settings strings use shell-specific prefixes so the feature resource files can be merged.

## AppContainer

Obtain the process-wide container with `AppContainer.from(context)`. Pass the parts a screen uses into its route or ViewModel.

| Property or method | Purpose |
| --- | --- |
| `app`, `appScope` | Application context and scope for work that can continue after leaving a screen. |
| `data`, `engine` | `ShahData` repositories and the Stockfish engine interface. |
| `chessCom`, `explorer`, `chessComDaily` | Public Chess.com data, Lichess opening explorer, and ongoing Daily lookup for fair play. |
| `settings`, `coachSettings` | Persistent stores. Observe `settings.prefs` and `coachSettings.settings` as flows. |
| `applyBackgroundAnalysis(enabled)`, `applyReanalyseImported(enabled)` | Apply persisted toggle changes to WorkManager and the import-upgrade setting in the database. |
| `coach`, `coachPorts`, `effectiveCoachSettings()` | Coach facade, app-side port implementations, and configuration with the active locale. |
| `llmClients`, `connectionTester` | Construct the selected provider client and test its connection. |
| `aiKeys`, `tokens` | Keystore-backed credential stores. Keep credentials outside saved UI state and plain settings. |
| `updater`, `languageTag()` | Update controller and effective `ar`/`en` language. |

The manifest preserves disabled backups and explicitly excludes `shah_ai_keys.xml` and `shah_tokens.xml` from both backup rule sets. Android 12+ uses platform splash attributes. AndroidX SplashScreen was absent from the offline cache.

## Verification

Use JDK 17 and the installed SDK. The debug checks below bypass release-signing configuration so the build never reads release credentials.

```powershell
.\gradlew.bat --no-daemon --offline '-Pshah.skipSigning=true' :app:assembleDebug :app:testDebugUnitTest
.\gradlew.bat --no-daemon --offline '-Pshah.skipSigning=true' '-Pshah.engine.emulator=true' :app:assembleDebug :app:testDebugUnitTest
```

Both offline builds passed. The app JVM report shows 8 tests, 0 failures, 0 errors, and 0 skipped. The tests cover settings round trips and fallback, onboarding transitions and import/sync with fakes, and coach port wiring including Daily and text fair-play checks.

## Emulator renders

The API 36 x86_64 emulator ran the arm64 + x86_64 debug APK. The screenshots are 1080 × 2400 and show both Arabic dark (RTL) and English light (LTR). The same board orientation is used in both locales. The walkthrough covered the skip path through O1–O3, Settings, the Android document picker, the no-username sync status, the disabled debug updater, opening the same review link twice at ply 7, and FEN links to the board and Coach.

| Screen | Arabic dark | English light |
| --- | --- | --- |
| Welcome | [Arabic](docs/design/renders/shell/ar-dark-onboarding-welcome.png) | [English](docs/design/renders/shell/en-light-onboarding-welcome.png) |
| Chess.com username | [Arabic](docs/design/renders/shell/ar-dark-onboarding-username.png) | [English](docs/design/renders/shell/en-light-onboarding-username.png) |
| Import | [Arabic](docs/design/renders/shell/ar-dark-onboarding-import.png) | [English](docs/design/renders/shell/en-light-onboarding-import.png) |
| Settings | [Arabic](docs/design/renders/shell/ar-dark-settings.png) | [English](docs/design/renders/shell/en-light-settings.png) |
| Board and pieces | [Arabic](docs/design/renders/shell/ar-dark-board.png) | [English](docs/design/renders/shell/en-light-board.png) |

Additional renders show [AI coach settings](docs/design/renders/shell/en-light-ai-coach.png), [Data settings](docs/design/renders/shell/en-light-data.png), and [the debug updater status](docs/design/renders/shell/ar-dark-updates.png).

## Integration limits

- Feature routes are shell placeholders. Full games, review, play, puzzles, coach chat, and profile land on the other wave 3 branches.
- Coach settings present the curated provider presets. Real-provider testing requires a user-supplied key and may incur usage charges. Credential entry and live provider calls were outside emulator verification.
- The Chess.com public API exposes ongoing Daily games. Real-time game detection also relies on the coach text guard and system prompt. The emulator walkthrough used no live archive sync. Bundle import counts and sync transitions were exercised with JVM fakes.
- The debug application ID disables installing release updates. The UI handles controller states and Android's install permission handoff. Signed release download and installation require release-build verification. The shell does not provide a background download notification.
