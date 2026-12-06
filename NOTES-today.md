# Wave 3 training, profile and coach

Worktree `C:\projects\shah-wt\today`, branch `wave3/today`. App namespace `io.miro.shah.feature`. The shell owns route registration, ViewModel scoping and the implementations of the callbacks below.

## Screens and factories

| Screen | Factory | Navigation callbacks |
| --- | --- | --- |
| `today.TodayScreen(viewModel, …, modifier, nowMs)` | `TodayViewModel.factory(data: ShahData, context: Context, playerName: () -> String? = { null })` | `onOpenMoment(MomentKey)`, `onOpenPuzzles(theme: String, minRating: Int, maxRating: Int)`, `onImportHistory()`, `onOpenGame(gameId: String, ply: Int?)`, `onOpenReview()`, `onPlay()` |
| `today.MomentTrainerScreen(viewModel, …, modifier)` | `MomentTrainerViewModel.factory(data: ShahData, context: Context, engine: Engine, coachSettings: () -> CoachSettings, start: MomentKey, coach: Coach? = null)` | `onBack()`, `onOpenGame(gameId: String, ply: Int)`, `onOpenPuzzles(theme: String?, minRating: Int?, maxRating: Int?)`, `onAskCoach(fen: String, contextText: String)` |
| `puzzles.PuzzleScreen(viewModel, onBack, modifier)` | `PuzzleViewModel.factory(data: ShahData, initial: PuzzleFilter? = null)` | `onBack()` |
| `me.MeScreen(viewModel, …, modifier)` | `MeViewModel.factory(data: ShahData)` | `onOpenGames(MeGameFilter)`, `onOpenMoment(MomentKey)`, `onOpenPuzzles(theme: String)`, `onAskCoach(prompt: String)`, `onOpenSettings()`, `onImportHistory()` |
| `coach.CoachChatScreen(viewModel, …, modifier, onBack = null)` | `CoachChatViewModel.factory(data: ShahData, coach: Coach, initialAttachment: CoachAttachment? = null, initialPrompt: String? = null, settings: (() -> CoachSettings)? = null, templatePorts: CoachPorts? = null)` | `onOpenAiSettings()`, `onOpenBoard(fen: String, lineUci: List<String>)`, `onOpenGame(gameId: String, ply: Int?)`, `onOpenPuzzles(theme: String, puzzleIds: List<String>)`, optional `onBack()` |

All screen callbacks return `Unit`. `TodayContent` is also public and accepts `TodayUiState`, the same navigation callbacks, and `onRetry()`. `today.TrainingUi.kt` provides the existing shared translation and formatting Composables `tr`, `trPlural`, `isArabicUi`, `timeClassLabel`, `shortDate`, `longDate`, `themeName`, `opponentLine`, `hookText` and `SyncBoard`.

- Pass a `PuzzleFilter(theme, minRating, maxRating)` for a themed set. A null filter opens free browsing. The filter defaults to 400–1600 when only the theme is known. The trainer passes Today's pinned band when applicable.
- `MeGameFilter` carries optional phase, pattern, opening, color, time class and error classification. Me uses the latest stored Chess.com rating per time class, up to 12 stored monthly accuracy points, and READY analysis. Shah analysis takes precedence per game. Eligible imported labels count immediately, including classification-only moves with unknown phase.
- Use `CoachAttachment(fen = fen, label = contextText)` to open from a moment. Review can also supply `gameId` and `ply`. An initial prompt sends when the ViewModel opens. The basic path is built into the core `Coach` facade. Passing the same settings provider and ports as the shell's Coach enables an explicit basic retry after provider network errors. The retry restores the session from before the failed turn.
- `T1` records found/revisit through the existing Today port and uses the stored Facts for its basic explanation. `T3` checks every ply with core chess before showing a puzzle, saves completed/revealed attempts through the puzzle repository, and uses core data's practice estimate with a rapid rating starting point when available. A clean hinted solve leaves the practice estimate unchanged. The local puzzle session serves up to five puzzles.

## Resources and tests

App strings live in both `app/src/main/res/values` and `app/src/main/res/values-ar`. Files and prefixes are `strings_today.xml` (`today_`), `strings_puzzles.xml` (`puzzle_`), `strings_me.xml` (`me_`) and `strings_coach.xml` (`coach_`). Core coach replies use the configured locale and Arabic dialect.

Synthetic JVM tests live under `app/src/test/java/io/miro/shah/feature`. They cover Today and Moment Trainer (3), Puzzles (4), Me (3) and Coach (3). The app build adds Room on the compile classpath for Me's existing data DAO interfaces and adds the coroutine test dependency for the fake ViewModel ports.

Verification command is `./gradlew --no-daemon --offline :app:testDebugUnitTest :app:assembleDebug` with the workspace JDK 17.

## Integration and verification limits

Shell route wiring, callback destinations and coach ports belong to the shell integration. The coach's exact puzzle IDs are available to the shell callback. PuzzleScreen accepts a theme and band. The chat thread lives in memory for the lifetime of its ViewModel. Unfinished puzzles are discarded on exit. Device rendering, TalkBack and live provider traffic were outside the JVM and APK checks.
