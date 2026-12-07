package io.miro.shah.feature.repertoire

import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Arrangement
import io.miro.shah.core.designsystem.ShahSpace
import androidx.compose.foundation.layout.padding
import io.miro.shah.core.designsystem.components.StatusChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import io.miro.shah.R
import io.miro.shah.core.chess.Position
import io.miro.shah.core.data.learning.RepertoireLine
import io.miro.shah.core.data.learning.RepertoireRepository
import io.miro.shah.core.data.learning.repertoireMatch
import io.miro.shah.core.designsystem.ShahLayout
import io.miro.shah.feature.review.ReviewGame
import io.miro.shah.feature.review.Variation
import kotlinx.coroutines.flow.catch

@Composable
internal fun ReviewRepertoire(game: ReviewGame, index: Int, variation: Variation?, repository: RepertoireRepository) {
    var draft by remember { mutableStateOf<RepertoireLine?>(null) }
    val lines by produceState<List<RepertoireLine>>(emptyList(), repository) {
        repository.lines.catch { emit(emptyList()) }.collect { value = it }
    }
    val moves = remember(game) { game.plies.map { it.uci } }
    val match = remember(game, lines) { repertoireMatch(game.startFen, moves, game.header.mySide, lines) }
    val seed = remember(game, index, variation?.model?.currentId, variation?.fen) {
        val branch = variation?.model?.pathNodes(variation.model.currentId)?.mapNotNull { it.move }.orEmpty()
        val afterPass = branch.indexOfLast { it.passed }
        val atGamePly = if (variation == null) index else (variation.anchor downTo 0).firstOrNull { game.fenAt(it) == variation.startFen }
        val side = game.header.mySide ?: Position.fromFen(game.startFen).sideToMove
        when {
            afterPass >= 0 -> RepertoireLine(branch[afterPass].fenBefore, branch.drop(afterPass).map { it.uci }, side)
            atGamePly != null -> RepertoireLine(game.startFen, moves.take(atGamePly) + branch.map { it.uci }, side)
            variation != null -> RepertoireLine(variation.startFen, branch.map { it.uci }, side)
            else -> null
        }
    }
    FlowRow(Modifier.padding(horizontal = ShahLayout.screenPadding), horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm)) {
        if (match > 0) {
            val number = Position.fromFen(game.fenAt(match - 1)).fullmoveNumber
            StatusChip(stringResource(R.string.rep_match, number))
        }
        if (seed != null && seed.moves.isNotEmpty()) {
            TextButton({ draft = seed }) { Text(stringResource(R.string.rep_save)) }
        }
    }
    draft?.let { RepertoireEditor(it, repository) { draft = null } }
}
