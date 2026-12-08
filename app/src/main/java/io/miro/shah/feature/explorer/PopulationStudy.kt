package io.miro.shah.feature.explorer

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import io.miro.shah.R
import io.miro.shah.core.chess.Position
import io.miro.shah.core.designsystem.ArrowKind
import io.miro.shah.core.designsystem.ShahSpace
import io.miro.shah.core.designsystem.ShahTheme
import io.miro.shah.core.designsystem.ArrowGeometry
import io.miro.shah.core.designsystem.board.BoardArrow
import io.miro.shah.core.designsystem.components.ButtonSize
import io.miro.shah.core.designsystem.components.ButtonVariant
import io.miro.shah.core.designsystem.components.ShahButton
import io.miro.shah.core.designsystem.components.ShahCard
import io.miro.shah.core.designsystem.components.ShahListRow
import io.miro.shah.core.designsystem.ltrIsolate
import io.miro.shah.feature.today.tr
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal class PopulationStudy(context: Context) {
    private val preferences = context.getSharedPreferences("population_explorer", Context.MODE_PRIVATE)
    var cell by mutableStateOf(PopulationCell(
        preferences.getInt("band", 2).coerceIn(populationBands.indices),
        PopulationSpeed.entries.getOrElse(preferences.getInt("speed", 2)) { PopulationSpeed.RAPID },
    ))
        private set

    fun select(value: PopulationCell) {
        cell = value
        preferences.edit().putInt("band", value.band).putInt("speed", value.speed.ordinal).apply()
    }
}

internal data class PopulationLookup(
    val sample: PopulationSample? = null,
    val pending: Boolean = true,
    val failed: Boolean = false,
) {
    val data: PopulationPosition? get() = sample?.position
}

@Composable
internal fun rememberPopulationStudy(): PopulationStudy {
    val context = LocalContext.current.applicationContext
    return remember(context) { PopulationStudy(context) }
}

@Composable
internal fun populationLookup(cell: PopulationCell, position: Position): PopulationLookup {
    val context = LocalContext.current.applicationContext
    // Key the state as well as the coroutine so a position change cannot briefly show stale labels.
    return key(position.key, cell) {
        val result by produceState(PopulationLookup(), context, position.key, cell) {
            value = try {
                PopulationLookup(withContext(Dispatchers.IO) { PopulationExplorer.lookup(context, cell, position) }, pending = false)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                PopulationLookup(pending = false, failed = true)
            }
        }
        result
    }
}

@Composable
private fun speedLabel(speed: PopulationSpeed) = tr(when (speed) {
    PopulationSpeed.BULLET -> R.string.population_bullet
    PopulationSpeed.BLITZ -> R.string.population_blitz
    PopulationSpeed.RAPID -> R.string.population_rapid
})

@Composable
internal fun populationLabel(reply: PopulationReply, total: Int): String =
    ltrIsolate(tr(R.string.population_percent, reply.percentage(total)))

@Composable
internal fun populationArrows(
    existing: List<BoardArrow>, data: PopulationPosition?, addReplies: Boolean,
): List<BoardArrow> {
    val arrows = existing.map { arrow ->
        val reply = data?.reply(arrow.from, arrow.to)
        arrow.copy(label = if (reply == null) "—" else populationLabel(reply, data.games))
    }
    if (!addReplies || data == null || arrows.size >= ArrowGeometry.maxVisible) return arrows
    val extra = data.replies.distinctBy { it.move.from to it.move.to }
        .filter { reply -> arrows.none { it.from == reply.move.from && it.to == reply.move.to } }
        .take(ArrowGeometry.maxVisible - arrows.size)
    return arrows + extra.map {
        BoardArrow(it.move.from, it.move.to, ArrowKind.ObservedField, populationLabel(it, data.games))
    }
}

private fun formattedGames(games: Int): String = ltrIsolate(String.format(Locale.US, "%,d", games))

@Composable
internal fun PopulationPanel(
    study: PopulationStudy, position: Position, lookup: PopulationLookup,
    modifier: Modifier = Modifier, initiallyShowMoves: Boolean = true, onPlay: ((String) -> Unit)? = null,
) {
    val cell = study.cell
    var pickBand by remember { mutableStateOf(false) }
    var pickSpeed by remember { mutableStateOf(false) }
    var expanded by remember { mutableStateOf(false) }
    var showMoves by remember(initiallyShowMoves) { mutableStateOf(initiallyShowMoves) }
    ShahCard(modifier) {
        Text(tr(R.string.population_source, ltrIsolate(populationBands[cell.band])), style = ShahTheme.type.label)
        Text(tr(R.string.population_period), style = ShahTheme.type.caption, color = ShahTheme.colors.textSecondary)
        Row(horizontalArrangement = Arrangement.spacedBy(ShahSpace.xs)) {
            Box {
                ShahButton(tr(R.string.population_band, ltrIsolate(populationBands[cell.band])), { pickBand = true },
                    size = ButtonSize.Small, variant = ButtonVariant.Secondary)
                DropdownMenu(pickBand, { pickBand = false }) {
                    populationBands.forEachIndexed { index, band ->
                        DropdownMenuItem({ Text(ltrIsolate(band)) }, {
                            study.select(cell.copy(band = index))
                            pickBand = false
                        })
                    }
                }
            }
            Box {
                ShahButton(speedLabel(cell.speed), { pickSpeed = true },
                    size = ButtonSize.Small, variant = ButtonVariant.Secondary)
                DropdownMenu(pickSpeed, { pickSpeed = false }) {
                    PopulationSpeed.entries.forEach { speed ->
                        DropdownMenuItem({ Text(speedLabel(speed)) }, {
                            study.select(cell.copy(speed = speed))
                            pickSpeed = false
                        })
                    }
                }
            }
        }
        lookup.sample?.let {
            Text(tr(R.string.population_cell_games, formattedGames(it.games)),
                style = ShahTheme.type.caption, color = ShahTheme.colors.textSecondary)
        }
        val data = lookup.data
        if (data == null) {
            Text(tr(when {
                lookup.pending -> R.string.population_loading
                lookup.failed -> R.string.population_unavailable
                else -> R.string.population_no_sample
            }), style = ShahTheme.type.bodySmall)
        } else {
            Text(tr(R.string.population_games, formattedGames(data.games)), style = ShahTheme.type.bodySmall)
            if (!showMoves) {
                ShahButton(tr(R.string.population_show_replies), { showMoves = true },
                    size = ButtonSize.Small, variant = ButtonVariant.Ghost)
                return@ShahCard
            }
            val shown = if (expanded) data.replies else data.replies.take(3)
            shown.forEach { reply ->
                val san = if (position.isLegal(reply.move)) position.san(reply.move) else reply.move.uci
                ShahListRow(ltrIsolate(san), summary = tr(R.string.population_move_games,
                    populationLabel(reply, data.games), formattedGames(reply.games)),
                    onClick = onPlay?.let { play -> { play(reply.move.uci) } })
            }
            if (data.replies.size > 3) {
                ShahButton(tr(if (expanded) R.string.prep_less else R.string.prep_more_replies),
                    { expanded = !expanded }, size = ButtonSize.Small, variant = ButtonVariant.Ghost)
            }
        }
    }
}
