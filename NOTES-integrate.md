# Wave 3 feature integration

`wave3/integrate` starts at merged main `08c08aa`. Feature ViewModels are scoped to their navigation entries. The four tabs keep bottom navigation and pushed screens have an explicit back action.

| Destination | Wiring |
| --- | --- |
| `today` | Today, with installed update notes when pending. Opens the moment trainer, themed puzzles, free puzzles in the no-games state, history import, Games, Review and Play. |
| `games`, `games-filtered` | Games, with an optional profile filter from Me. The ordinary Games tab clears the profile filter. Rows open Review. Other actions open Play and history import. |
| `review/{gameId}?ply={ply}` | Review opens the Moves tab at a supplied ply, clamped to the available game. Template Coach uses the active language and dialect. Stored moment IDs resolve to game and ply. Coach receives the current FEN, context, game and ply. |
| `moment/{gameId}/{ply}` | Moment Trainer with Coach, game review and themed puzzle links. |
| `play`, `position/{fen}?lineUci={lineUci}` | Play opens saved games in Review. The position preview steps through the legal prefix of a supplied line. |
| `puzzle` | Free browsing, a theme and rating band, or exact Coach puzzle IDs in the supplied order, up to five. |
| `me` | Me opens filtered Games, training moments, themed puzzles, a prefilled Coach chat, Settings and history import. |
| `coach`, `coach-chat`, `coach-position/{fen}` | Coach tab and pushed chats support initial prompts, position attachments, AI settings, review links, board lines and puzzle sets. |
| `settings` and its subpages | Existing settings and onboarding-derived history import. |

Android VIEW links use `shah://game/<id>?ply=N`, `shah://position?fen=...` and `shah://coach?fen=...`. Links received during first run wait for onboarding to finish.

## Offline checks

JDK 17 ran both commands from the integration worktree.

```powershell
.\gradlew.bat --no-daemon --offline '-Pshah.skipSigning=true' :app:testDebugUnitTest :app:assembleDebug
.\gradlew.bat --no-daemon --offline '-Pshah.skipSigning=true' '-Pshah.engine.emulator=true' :app:assembleDebug
```

The app JVM suite passed 37 tests. Added coverage exercises reserved characters in routes, external VIEW links, profile and puzzle arguments, legal board stepping and Review's initial ply. The Room dependency diagnostic suppressions are gone. Review still reports its existing clipboard deprecation warnings.

The emulator exposed an asset packaging mismatch. The APK expands the bundled puzzle gzip into a plain CSV and strips the suffix. The data loader now accepts both packaged forms.

## Emulator walkthrough

On `emulator-5554` (API 36, x86_64), the emulator-enabled `io.miro.shah.debug` APK was installed in a temporary Android user. The walkthrough skipped Chess.com linking and history import, then opened Today, Games, Play, Puzzles, Me, Coach and Settings. A position VIEW link sent on first launch opened after onboarding. A local game continued `1. e4 d5` before resignation and was saved and opened in Review. A game VIEW link opened that game at ply 1, and the Coach VIEW link displayed its position attachment.

The walkthrough used the built-in engine and local resources. Installed update notes require a pending update in a release-capable build. Live sync, history import, provider calls, Coach's exact puzzle selection and a stored moment through Moment Trainer were outside the on-device walkthrough.

The screenshots in [`docs/design/renders/v0.1/`](docs/design/renders/v0.1/) are 1080 × 2400. Each locale has Today, Games, Play, Puzzles, Me, Coach, Settings and Review. The Puzzles captures show the first playable puzzle after the bundled catalog finished importing.

The AndroidRuntime error log and crash buffer were empty for the walkthrough window. The emulator was returned to its original Android user after testing.
