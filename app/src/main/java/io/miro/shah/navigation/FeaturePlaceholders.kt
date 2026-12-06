package io.miro.shah.navigation

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import io.miro.shah.R
import io.miro.shah.core.designsystem.ltrIsolate
import io.miro.shah.settings.ShellPage
import io.miro.shah.settings.AppPrefs
import io.miro.shah.settings.PositionPreview
import io.miro.shah.core.designsystem.board.BoardPosition
import io.miro.shah.settings.ShellLink

@Composable
internal fun TodayRoute(openPuzzle: () -> Unit, openPlay: () -> Unit, updateNotes: @Composable () -> Unit) = ShellPage(R.string.tab_today) {
    updateNotes()
    ShellLink(R.string.nav_puzzle, openPuzzle)
    ShellLink(R.string.nav_play, openPlay)
}

@Suppress("UNUSED_PARAMETER")
@Composable
internal fun GamesRoute(openReview: (String, Int?) -> Unit, openPlay: () -> Unit) = ShellPage(R.string.tab_games) {
    ShellLink(R.string.nav_play, openPlay)
}

@Suppress("UNUSED_PARAMETER")
@Composable
internal fun ReviewRoute(gameId: String, ply: Int?, back: () -> Unit, openCoach: (String) -> Unit) =
    ShellPage(R.string.nav_review, back) {
        Text(ltrIsolate(listOfNotNull(gameId, ply?.toString()).joinToString(" · ")))
    }

@Composable
internal fun PlayRoute(fen: String?, prefs: AppPrefs, back: () -> Unit) =
    ShellPage(if (fen == null) R.string.nav_play else R.string.nav_position, back) {
        if (fen != null) {
            val position = BoardPosition.fromFen(fen)
            if (position != null) PositionPreview(position, prefs)
            else Text(stringResource(R.string.nav_invalid_position))
        }
    }

@Composable
internal fun PuzzleRoute(back: () -> Unit) = ShellPage(R.string.nav_puzzle, back) {}

@Composable
internal fun CoachRoute(fen: String?, prefs: AppPrefs, openAiSettings: () -> Unit, back: (() -> Unit)? = null) =
    ShellPage(R.string.tab_coach, back) {
        if (fen != null) {
            val position = BoardPosition.fromFen(fen)
            if (position != null) PositionPreview(position, prefs)
            else Text(stringResource(R.string.nav_invalid_position))
        }
        ShellLink(R.string.settings_ai, openAiSettings)
    }

@Composable
internal fun MeRoute(openSettings: () -> Unit) = ShellPage(R.string.tab_me) {
    ShellLink(R.string.settings_title, openSettings)
}
