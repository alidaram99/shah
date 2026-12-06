package io.miro.shah.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import io.miro.shah.AppContainer
import io.miro.shah.BuildConfig
import io.miro.shah.feature.play.PlayScreen
import io.miro.shah.feature.play.PlayViewModel
import io.miro.shah.feature.puzzles.PuzzleViewModel
import io.miro.shah.feature.session.FixStepScreen
import io.miro.shah.feature.session.HubActions
import io.miro.shah.feature.session.HubUi
import io.miro.shah.feature.session.LearnStepScreen
import io.miro.shah.feature.session.NextTarget
import io.miro.shah.feature.session.PlayStepScreen
import io.miro.shah.feature.session.RecapScreen
import io.miro.shah.feature.session.ReviewStepScreen
import io.miro.shah.feature.session.SessionDebug
import io.miro.shah.feature.session.SessionDemoSeed
import io.miro.shah.settings.StudyReminderPrimer
import kotlinx.coroutines.launch
import io.miro.shah.feature.session.SessionHubViewModel
import io.miro.shah.feature.session.SessionLogic
import io.miro.shah.feature.session.SessionWiring
import io.miro.shah.feature.session.StepKind
import io.miro.shah.feature.session.TodayHubScreen
import io.miro.shah.feature.today.MomentKey
import io.miro.shah.feature.today.MomentStatus
import io.miro.shah.feature.today.TodayUiState
import io.miro.shah.feature.today.TodayViewModel
import io.miro.shah.settings.SettingsPage
import io.miro.shah.sound.PlaySoundEffect

/*
 * v0.2 session routes (H1 hub on Today, S1–S4, R). Registered from ShahNavigation with one call so the shell file only
 * changes by a few lines. Deep links: shah://session (next undone step) and shah://session/step/{fix|learn|review|play}.
 */

internal object SessionRoutes {
    const val STEP = "session/{step}"
    const val NEXT = "next"
    const val RECAP = "recap"
    const val PLAY_PRESET = "play-session"

    fun step(kind: StepKind) = "session/${kind.route}"
    fun recap() = "session/$RECAP"
    fun next() = "session/$NEXT"

    /** shah://session → the next undone step (or Today); shah://session/step/x → that step. */
    fun external(path: String?): String {
        val parts = path.orEmpty().trim('/').split('/').filter { it.isNotEmpty() }
        if (parts.size == 2 && parts[0] == "step") StepKind.of(parts[1])?.let { return step(it) }
        return next()
    }
}

/** The Today tab: the session hub, with the v0.1 key-moment entry kept under "Then". */
@Composable
internal fun TodaySessionRoute(container: AppContainer, nav: NavHostController, updateNotes: (@Composable () -> Unit)?) {
    val context = LocalContext.current
    val hub: SessionHubViewModel = viewModel(factory = SessionWiring.hub(context, container.data))
    val legacy: TodayViewModel = viewModel(factory = TodayViewModel.factory(container.data, container.app))
    val state by hub.state.collectAsStateWithLifecycle()
    val legacyState by legacy.state.collectAsStateWithLifecycle()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { hub.refresh() }
    var override by remember { mutableStateOf<HubUi?>(null) }
    var debugMenu by remember { mutableStateOf(false) }
    val moment = (legacyState as? TodayUiState.Session)?.moments?.firstOrNull { it.status == MomentStatus.TODO }
    val theme = (state as? HubUi.Ready)?.focus?.theme
    val actions = HubActions(
        openStep = { step -> hub.onOpenStep(step); nav.navigate(SessionRoutes.step(step)) },
        openRecap = { nav.navigate(SessionRoutes.recap()) },
        addGames = { nav.navigate(SettingsPage.IMPORT.route) },
        onePuzzle = { nav.navigate(ShellRoutes.puzzles(theme)) },
        practiceGame = { nav.navigate(ShellRoutes.PLAY) },
        browsePuzzles = { nav.navigate(ShellRoutes.puzzles()) },
        retry = hub::retry,
        moreMoments = moment?.let { m -> { nav.navigate(ShellRoutes.moment(MomentKey(m.key.gameKey, m.key.ply))) } },
    )
    TodayHubScreen(
        override ?: state, actions, updateNotes = updateNotes,
        onDebugMenu = if (BuildConfig.DEBUG) ({ debugMenu = true }) else null,
    )
    if (debugMenu) {
        val today = (state as? HubUi.Ready)?.date ?: java.time.LocalDate.now()
        val samples = remember(today) { SessionDebug.samples(today, System.currentTimeMillis()) }
        AlertDialog(
            onDismissRequest = { debugMenu = false },
            confirmButton = { TextButton(onClick = { override = null; debugMenu = false }) { Text("Live") } },
            dismissButton = {
                TextButton(onClick = {
                    debugMenu = false
                    container.appScope.launch {
                        val result = runCatching { SessionDemoSeed.seed(container.data) }.fold({ it }, { "seed failed: ${it.message}" })
                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                            android.widget.Toast.makeText(context, result, android.widget.Toast.LENGTH_LONG).show()
                            hub.retry()
                        }
                    }
                }) { Text("Seed demo data") }
            },
            title = { Text("Hub state (debug)") },
            text = {
                androidx.compose.foundation.lazy.LazyColumn {
                    samples.forEach { (name, ui) ->
                        item { TextButton(onClick = { override = ui; debugMenu = false }) { Text(name) } }
                    }
                }
            },
        )
    }
}

internal fun NavGraphBuilder.sessionGraph(container: AppContainer, nav: NavHostController, openReview: (String, Int?) -> Unit) {
    val close: () -> Unit = { if (!nav.popBackStack(ShellRoutes.TODAY, inclusive = false)) nav.navigate(ShellRoutes.TODAY) }
    val go: (String, NextTarget) -> Unit = { current, target ->
        when (target) {
            is NextTarget.Step -> nav.navigate(SessionRoutes.step(target.kind)) { popUpTo(current) { inclusive = true } }
            NextTarget.Recap -> nav.navigate(SessionRoutes.recap()) { popUpTo(current) { inclusive = true } }
            NextTarget.Today -> close()
        }
    }
    composable(SessionRoutes.STEP, arguments = listOf(navArgument("step") { type = NavType.StringType })) { entry ->
        val context = LocalContext.current
        val step = entry.arguments?.getString("step")
        val here = entry.destination.route ?: SessionRoutes.STEP
        val next: (NextTarget) -> Unit = { go(here, it) }
        when (step) {
            StepKind.FIX.route -> FixStepScreen(
                viewModel(factory = SessionWiring.fix(context, container.data)),
                trainer = { key -> viewModel(key = "fix-trainer-${key.gameKey}-${key.ply}",
                    factory = SessionWiring.trainer(container.data, container.engine, container::effectiveCoachSettings, key)) },
                onClose = close, onNext = next,
                onOpenMemory = { nav.navigate(ShellRoutes.MEMORY) },
            )
            StepKind.LEARN.route -> LearnStepScreen(
                viewModel(factory = SessionWiring.learn(context, container.data)),
                puzzles = { filter, key -> viewModel<PuzzleViewModel>(key = key, factory = PuzzleViewModel.factory(container.data, filter)) },
                onClose = close, onNext = next,
            )
            StepKind.REVIEW.route -> ReviewStepScreen(viewModel(factory = SessionWiring.review(context, container.data, container.engine)), close, next)
            StepKind.PLAY.route -> PlayStepScreen(
                viewModel(factory = SessionWiring.play(context, container.data)),
                onClose = close,
                onChessCom = { SessionWiring.openChessCom(context) },
                onEngineGame = { nav.navigate(SessionRoutes.PLAY_PRESET) },
                onLinkChessCom = { nav.navigate(SettingsPage.LINK.route) },
                onOpenSettings = { nav.navigate(SettingsPage.SOURCES.route) },
                onOpenGame = { openReview(it, null) },
            )
            SessionRoutes.RECAP -> {
                // Study-reminder primer (N1): only on the first Recap of the day; the primer itself enforces
                // <= 2 asks, >= 7 days apart, and stays hidden when the reminder is already on.
                var firstToday by remember { mutableStateOf(false) }
                RecapScreen(
                    viewModel(factory = SessionWiring.recap(context, container.data)),
                    onClose = close,
                    onPlay = { nav.navigate(SessionRoutes.step(StepKind.PLAY)) { popUpTo(here) { inclusive = true } } },
                    onOpenMemory = { nav.navigate(ShellRoutes.MEMORY) },
                    onRecapShown = { firstToday = it },
                    reminderPrimer = if (firstToday) ({ StudyReminderPrimer() }) else null,
                )
            }
            else -> NextStepResolver(container, nav, here)
        }
    }
    composable(SessionRoutes.PLAY_PRESET) {
        val play: PlayViewModel = viewModel(factory = PlayViewModel.factory(container.data, container.engine))
        LaunchedEffect(play) { play.configure(SessionWiring.ENGINE_PRESET) }
        PlaySoundEffect(play.state, { container.settings.current.sounds }, container.boardSounds)
        PlayScreen(play, onReviewGame = { openReview(it, null) }, onBack = { nav.popBackStack() })
    }
}

/** shah://session: opens the next undone step if a session is in progress today, else Today. */
@Composable
private fun NextStepResolver(container: AppContainer, nav: NavHostController, here: String) {
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        val session = runCatching { container.data.sessions.todaySession() }.getOrNull()
        val started = session != null && session.steps.any { it.status == io.miro.shah.core.data.db.StepStatus.DONE }
        val target = session?.let { SessionLogic.nextUndone(it) }
        if (started && target != null) nav.navigate(SessionRoutes.step(target)) { popUpTo(here) { inclusive = true } }
        else nav.navigate(ShellRoutes.TODAY) { popUpTo(here) { inclusive = true }; launchSingleTop = true }
    }
    Box(Modifier.fillMaxSize())
}
