package io.miro.shah.feature.puzzles

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import io.miro.shah.R
import io.miro.shah.core.data.ShahData
import io.miro.shah.core.data.profile.ProfileAggregates
import io.miro.shah.core.designsystem.ShahSpace
import io.miro.shah.core.designsystem.ShahTheme
import io.miro.shah.core.designsystem.components.*
import io.miro.shah.feature.today.TrainingPage
import io.miro.shah.feature.today.themeName
import io.miro.shah.feature.today.tr
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first

private data class HubData(val rating: Int, val themes: List<String>)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PuzzleHub(
    data: ShahData,
    suggested: PuzzleFilter?,
    back: () -> Unit,
    onMode: (PuzzleMode, PuzzleFilter?) -> Unit,
) {
    var reload by remember { mutableIntStateOf(0) }
    var failed by remember { mutableStateOf(false) }
    val hub by produceState<HubData?>(null, data, reload) {
        failed = false
        try {
            val themes = data.puzzles.themes()
            val attempts = data.puzzles.observeAttempts().first()
            val base = data.profile.observeRatings("rapid").first().lastOrNull { it.rating != null }?.rating
            val deviations = data.puzzles.attemptedDeviations()
            value = HubData(ProfileAggregates.puzzleRating(attempts, base) {
                deviations[it]
            }, themes.intersect(PuzzleThemes.known).sorted())
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            failed = true
        }
    }
    TrainingPage(Modifier) {
        ShahButton(tr(R.string.puzzle_close), back, variant = ButtonVariant.Ghost)
        Text(tr(R.string.puzzle_title), style = ShahTheme.type.title)
        if (failed) {
            ErrorState(tr(R.string.puzzle_error_title), tr(R.string.puzzle_error_body), { reload++ })
        } else if (hub == null) {
            Text(tr(R.string.puzzle_loading))
            SkeletonCard(Modifier.fillMaxWidth())
        } else {
            ShahCard(Modifier.fillMaxWidth(), style = CardStyle.Hero) {
                Text(tr(R.string.puzzle_rating_label), style = ShahTheme.type.caption)
                Text(hub!!.rating.toString(), style = ShahTheme.type.title)
                ShahButton(tr(R.string.puzzle_rated), { onMode(PuzzleMode.RATED, null) }, modifier = Modifier.fillMaxWidth())
            }
            if (suggested != null) {
                val label = suggested.theme?.let { themeName(it) } ?: tr(R.string.puzzle_any_theme)
                ShahButton(tr(R.string.puzzle_suggested, label), { onMode(PuzzleMode.THEME, suggested) },
                    variant = ButtonVariant.Secondary)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm)) {
                PuzzleModeTile(R.string.puzzle_sprint, R.string.puzzle_sprint_body, Modifier.weight(1f)) { onMode(PuzzleMode.SPRINT, null) }
                PuzzleModeTile(R.string.puzzle_survival, R.string.puzzle_survival_body, Modifier.weight(1f)) { onMode(PuzzleMode.SURVIVAL, null) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm)) {
                PuzzleModeTile(R.string.puzzle_from_games, R.string.puzzle_from_games_body, Modifier.weight(1f)) { onMode(PuzzleMode.PERSONAL, null) }
                PuzzleModeTile(R.string.puzzle_daily, R.string.puzzle_daily_body, Modifier.weight(1f)) { onMode(PuzzleMode.DAILY, null) }
            }
            Text(tr(R.string.puzzle_by_theme), style = ShahTheme.type.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm), verticalArrangement = Arrangement.spacedBy(ShahSpace.xs)) {
                hub!!.themes.forEach { theme ->
                    ShahSuggestionChip(themeName(theme), { onMode(PuzzleMode.THEME, PuzzleFilter(theme)) })
                }
            }
        }
        Text(tr(R.string.puzzle_source), style = ShahTheme.type.caption)
    }
}

@Composable
private fun PuzzleModeTile(title: Int, subtitle: Int, modifier: Modifier, action: () -> Unit) {
    ShahCard(modifier, onClick = action) {
        Text(tr(title), style = ShahTheme.type.titleSmall)
        Text(tr(subtitle), style = ShahTheme.type.caption, color = ShahTheme.colors.textSecondary)
    }
}
