package io.miro.shah.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import io.miro.shah.AppContainer
import io.miro.shah.core.coach.agent.CoachAttachment
import io.miro.shah.core.update.UpdateState
import io.miro.shah.core.designsystem.ShahLayout
import io.miro.shah.core.data.profile.SkillPractice
import io.miro.shah.feature.progress.ProgressCard
import io.miro.shah.feature.progress.ProgressSection
import io.miro.shah.feature.majlis.MajlisActions
import io.miro.shah.feature.majlis.MajlisScreen
import io.miro.shah.feature.majlis.MajlisUi
import io.miro.shah.feature.majlis.MajlisViewModel
import io.miro.shah.feature.today.MomentKey
import io.miro.shah.feature.today.ShahTrainingRepository
import io.miro.shah.settings.SettingsPage
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

/** «المجلس» home route: the ViewModel over `ShahData` and every tap wired to its route (≤ 1 tap to the moment). */
@Composable
internal fun MajlisRoute(
    container: AppContainer,
    nav: NavHostController,
    openReview: (String, Int?) -> Unit,
    openPuzzles: (String?, Int?, Int?) -> Unit,
    updateNotes: (@Composable () -> Unit)?,
    onCoachContext: (CoachAttachment?) -> Unit,
) {
    val updates = container.updater.state.map {
        it is UpdateState.Available || it is UpdateState.ReadyToInstall || it is UpdateState.Downloading
    }
    val vm: MajlisViewModel = viewModel(factory = MajlisViewModel.factory(container.data, container::effectiveCoachSettings, updates, flowOf(false), container.courses))
    val state by vm.state.collectAsStateWithLifecycle()
    LaunchedEffect(state) {
        val ready = state as? MajlisUi.Ready
        val m = ready?.moment
        onCoachContext(m?.let { CoachAttachment(it.moment.fen, it.key.gameKey, it.key.ply, null) })
    }
    val repertoire by container.repertoire.lines
        .catch { emit(emptyList()) }.collectAsStateWithLifecycle(initialValue = emptyList())
    val now = io.miro.shah.feature.repertoire.repertoireNow()
    MajlisScreen(
        vm,
        MajlisActions(
            showWhy = { id, ply -> openReview(id, ply) },
            letMeTry = { id, ply -> nav.navigate(ShellRoutes.moment(MomentKey(id, ply))) },
            playFrom = { fen, _ -> nav.navigate(ShellRoutes.playFrom(fen)) },
            openGame = { openReview(it, null) },
            allGames = { nav.navigate(ShellRoutes.GAMES) { launchSingleTop = true } },
            openMe = { nav.navigate(ShellRoutes.ME) { launchSingleTop = true } },
            search = { nav.navigate(ShellRoutes.GAMES) { launchSingleTop = true } },
            board = { nav.navigate(ShellRoutes.board(io.miro.shah.core.chess.Position.START_FEN)) },
            pattern = { nav.navigate(ShellRoutes.memoryPattern(it)) },
            review = { nav.navigate(ShellRoutes.PRACTICE) },
            puzzles = { openPuzzles(it, null, null) },
            linkAccount = { nav.navigate(SettingsPage.LINK.route) },
            addGames = { nav.navigate(ShellRoutes.LIBRARY) },
            playEngine = { nav.navigate(ShellRoutes.PLAY) },
            sync = { nav.navigate(ShellRoutes.LIBRARY) },
            update = { nav.navigate(SettingsPage.UPDATES.route) },
            lesson = { nav.navigate(ShellRoutes.lesson(it)) },
            repertoire = { nav.navigate(ShellRoutes.repertoireDrill()) },
            repertoireDue = repertoire.count { it.due <= now },
            faceNemesis = { nav.navigate(ShellRoutes.play(it)) },
            masterGame = { nav.navigate(ShellRoutes.masterGame(it)) },
        ),
        updateNotes = updateNotes,
        progress = {
            io.miro.shah.feature.prep.SavedPrepTile(container, Modifier.padding(horizontal = ShahLayout.screenPadding)) {
                nav.navigate(ShellRoutes.prep(it))
            }
            ProgressCard(container.progress, ProgressSection.HIGHLIGHTS, nav::openSkillPractice,
                Modifier.padding(horizontal = ShahLayout.screenPadding), onDetails = { nav.navigate(ShellRoutes.ME) })
        },
    )
}

internal fun NavHostController.openSkillPractice(practice: SkillPractice) {
    val route = when (practice) {
        is SkillPractice.Puzzles -> ShellRoutes.puzzles(practice.theme)
        is SkillPractice.Lesson -> ShellRoutes.lesson(practice.id)
        SkillPractice.Review -> ShellRoutes.PRACTICE
    }
    navigate(route)
}

/** "Train a moment": opens the trainer on the selector's best untried moment, or the review when none is left. */
@Composable
internal fun NextMomentResolver(container: AppContainer, nav: NavHostController) {
    LaunchedEffect(Unit) {
        val next = runCatching { ShahTrainingRepository(container.data).observeCandidates(1).first().firstOrNull() }.getOrNull()
        val target = next?.let { ShellRoutes.moment(it.key) } ?: ShellRoutes.PRACTICE
        nav.navigate(target) { popUpTo(ShellRoutes.MOMENTS_NEXT) { inclusive = true } }
    }
    Box(Modifier.fillMaxSize())
}
