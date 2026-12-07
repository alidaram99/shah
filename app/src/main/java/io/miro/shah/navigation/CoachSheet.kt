package io.miro.shah.navigation

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.miro.shah.AppContainer
import io.miro.shah.R
import io.miro.shah.core.coach.agent.CoachAttachment
import io.miro.shah.core.designsystem.ShahTheme
import io.miro.shah.core.designsystem.components.ShahModalBottomSheet
import io.miro.shah.feature.coach.CoachChatScreen
import io.miro.shah.feature.coach.CoachChatViewModel

/** What Nadeem's sheet was opened with: the thing he is looking at (a position / a move of a game), a question, or just the screen. */
internal data class CoachRequest(
    val attachment: CoachAttachment? = null,
    val prompt: String? = null,
    /** The tab the question comes from, for the line under his name when nothing more specific is attached. */
    @StringRes val screen: Int? = null,
)

/**
 * Nadeem is a sheet over whatever screen he was called from (design `coach`), not a destination. The same request
 * reopens the same conversation; a new thing to look at starts a new one.
 */
internal class CoachSheetState {
    var request by mutableStateOf<CoachRequest?>(null)
        private set
    var id by mutableIntStateOf(0)
        private set
    private var last: CoachRequest? = null

    val isOpen: Boolean get() = request != null

    fun open(request: CoachRequest) {
        if (request != last) { id++; last = request }
        this.request = request
    }

    fun close() { request = null }
}

@Composable
internal fun CoachSheetHost(
    state: CoachSheetState,
    container: AppContainer,
    openBoard: (fen: String, line: List<String>) -> Unit,
    openGame: (gameId: String, ply: Int?) -> Unit,
    openPuzzles: (theme: String, ids: List<String>) -> Unit,
    openAiSettings: () -> Unit,
    openLesson: (String) -> Unit,
    openReviews: () -> Unit,
) {
    val request = state.request ?: return
    val vm: CoachChatViewModel = viewModel(
        key = "coach-sheet-${state.id}",
        factory = CoachChatViewModel.factory(
            container.data, container.coach, request.attachment, request.prompt,
            container::effectiveCoachSettings, container.coachPorts,
        ),
    )
    val reports by container.autoReports.store.reports.collectAsStateWithLifecycle()
    val attachment = request.attachment
    val screenLine = request.screen?.let { stringResource(R.string.coach_sees_screen, stringResource(it)) }
    val line = when {
        attachment?.label != null -> attachment.label
        attachment?.ply != null -> stringResource(R.string.coach_sees_move, (attachment.ply!! + 1) / 2)
        attachment?.fen != null -> stringResource(R.string.coach_sees_position)
        else -> screenLine
    }
    // Leaving for another screen closes the sheet first, so coming back finds the screen, not the sheet.
    fun leave(action: () -> Unit): () -> Unit = { state.close(); action() }
    ShahModalBottomSheet(onDismissRequest = state::close, containerColor = ShahTheme.colors.bg) {
        Box(Modifier.fillMaxWidth().fillMaxHeight(SHEET_HEIGHT).imePadding()) {
            CoachChatScreen(
                vm,
                onOpenAiSettings = leave(openAiSettings),
                onOpenBoard = { fen, moves -> state.close(); openBoard(fen, moves) },
                onOpenGame = { id, ply -> state.close(); openGame(id, ply) },
                onOpenPuzzles = { theme, ids -> state.close(); openPuzzles(theme, ids) },
                onOpenLesson = { state.close(); openLesson(it) },
                onOpenReviews = leave(openReviews),
                reports = reports,
                contextLine = line,
                detachedLine = screenLine,
                onClose = state::close,
            )
        }
    }
}

/** The design's «80% sheet». */
private const val SHEET_HEIGHT = 0.8f
