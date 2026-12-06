# Wave 3B screen integration

The screen entry points live under `io.miro.shah.feature`. Create the models with AndroidX `viewModel(factory = …)`. Key each Review model by the game ID, or give each Review destination its own ViewModel store. The caller supplies the navigation callbacks.

```kotlin
// io.miro.shah.feature.games
@Composable
fun GamesScreen(
    viewModel: GamesViewModel,
    onOpenGame: (String) -> Unit,
    onPlay: () -> Unit,
    modifier: Modifier = Modifier,
    onAddGames: (() -> Unit)? = null,
)

class GamesViewModel(
    games: Flow<List<GamesRow>>,
    syncGames: suspend () -> SyncReport,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
) : ViewModel
class GamesViewModelFactory(data: ShahData) : ViewModelProvider.Factory
GamesViewModel.factory(data: ShahData): ViewModelProvider.Factory

// io.miro.shah.feature.review
@Composable
fun ReviewScreen(
    viewModel: ReviewViewModel,
    onAskCoach: (fen: String, contextText: String) -> Unit,
    onTrainMoment: (momentId: Long) -> Unit,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
)

class ReviewViewModel(
    gameId: String,
    source: ReviewSource,
    engine: Engine?,
    coach: TemplateCoach,
    autoAnalyseShahGames: Boolean = true,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
) : ViewModel
class ReviewViewModelFactory(gameId: String, data: ShahData, engine: Engine, coach: TemplateCoach) :
    ViewModelProvider.Factory
ReviewViewModel.factory(gameId: String, data: ShahData, engine: Engine, coach: TemplateCoach):
    ViewModelProvider.Factory

// io.miro.shah.feature.play
@Composable
fun PlayScreen(
    viewModel: PlayViewModel,
    onReviewGame: (String) -> Unit,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
)

class PlayViewModel(
    engine: Engine,
    store: PlayGameStore,
    now: () -> Long = System::currentTimeMillis,
    monotonicMs: () -> Long = { System.nanoTime() / 1_000_000 },
    chooseSide: () -> Side = { if (Random.nextBoolean()) Side.WHITE else Side.BLACK },
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
) : ViewModel
class PlayViewModelFactory(data: ShahData, engine: Engine) : ViewModelProvider.Factory
PlayViewModel.factory(data: ShahData, engine: Engine): ViewModelProvider.Factory
```

- Games exposes `StateFlow<GamesState>`. The screen calls `filter(GamesFilters)`, `refresh()`, `reload()` and `dismissSync()`. `onOpenGame` receives the persisted game key. The optional `onAddGames` opens the shell’s import or account-link flow. Without it the empty and unlinked states show guidance and the practice action.
- Review exposes `StateFlow<ReviewUiState>`. `ReviewSource.observe(String): Flow<GameDetail?>` provides the game and persisted analysis progress. `ReviewSource.analyseNow(String): GameAnalysisOutcome` is suspend. `onTrainMoment` preserves the existing **Long** Room moment ID callback. `onAskCoach` receives the board FEN and a localised, fact-based context string. The shell supplies a `TemplateCoach` for its language and dialect. On-device analysis starts automatically for a newly reviewed Shah game with moves, and classification-only imports can be analysed manually.
- Play exposes `StateFlow<PlayState>`. Its actions are `configure(PlaySettings)`, `start()`, `setup()`, `move(String)`, `takeback()`, `resign()`, `flip()`, `retryEngine()` and `save()`. `PlayGameStore.save(GameEntity)` is suspend. Completed games are saved as local `shah-play` PGNs. Review navigation uses the saved key. Resigning before any move produces a saved result with no moves to review.
- Play settings and active games live for the lifetime of the ViewModel. The setup and result are screen states. Draw offers, resume after process death, and permanent setup preferences are outside this implementation. Engine level ratings are approximate. Live play only requests the engine’s own turn.
- Review’s saved browsing position, free variations and game deletion are outside this implementation. Best-line playback is manually stepped. Imported data without evaluations stays browsable and displays only available classifications and accuracy.
- Games and Play factory DAO calls use scoped Kotlin diagnostic suppressions because Room is a runtime dependency of `:core:data` and its superclass is absent from the app compile classpath. This keeps the change within the feature packages and is verified with the pinned compiler. The app wiring and emulator renders were outside this verification run.

## Verification

All 10 unit tests passed with zero failures, errors or skips. The debug APK assembled successfully in the same offline JDK 17 run of `:app:testDebugUnitTest :app:assembleDebug`. Synthetic game fixtures and fake engine, sync and data sources cover filtering and month grouping, refresh, review navigation and PV stepping, retry feedback and refutation, imported analysis progress, and the play, takeback, resignation, timeout and save paths.
