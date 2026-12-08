package io.miro.shah.feature.review

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import io.miro.shah.R
import io.miro.shah.core.chess.Notation
import io.miro.shah.core.chess.Position
import io.miro.shah.core.designsystem.ShahSpace
import io.miro.shah.core.designsystem.ShahTheme
import io.miro.shah.core.designsystem.board.MoveQualityBadge
import io.miro.shah.core.designsystem.components.ChipRow
import io.miro.shah.core.designsystem.components.MoveItem
import io.miro.shah.core.designsystem.components.MoveStrip
import io.miro.shah.core.designsystem.components.VariationMoveItem
import io.miro.shah.core.designsystem.components.VariationMoveList
import io.miro.shah.core.designsystem.components.ShahSuggestionChip
import io.miro.shah.core.designsystem.components.coachText
import io.miro.shah.core.coach.agent.CoachAttachment
import io.miro.shah.feature.coach.InlineCoach
import io.miro.shah.feature.coach.InlineLine
import io.miro.shah.feature.coach.InlineLines
import io.miro.shah.core.designsystem.label
import io.miro.shah.core.designsystem.ltrIsolate
import io.miro.shah.core.designsystem.components.shortLabel
import io.miro.shah.feature.games.GameLabels

/**
 * R15 free exploration card (under the board): the variation as a strip with a class badge on every judged move,
 * the current move's verdict and coach line (R16: a move played for the opponent is "your opponent's"), the engine's
 * best move for whoever is to move, the opponent's threat, "Play it" and "Ask Nadeem". "Back to the game" is the
 * mode bar's button; the transport bar steps inside the variation.
 */
@Composable
internal fun ExploreCard(state: ReviewUiState, game: ReviewGame, v: Variation, vm: ReviewViewModel) {
    val c = ShahTheme.colors
    val me = game.header.me
    val here = state.evals[v.fen]
    val pos = Position.fromFen(v.fen)
    val cur = v.current
    Column(verticalArrangement = Arrangement.spacedBy(ShahSpace.sm)) {
        ReviewBranchMoves(state, game, v, active = true, onSelect = vm::exploreGoToNode)
        if (cur == null) {
            Text(stringResource(R.string.review_explore_start), style = ShahTheme.type.body, color = c.textPrimary)
        } else {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm)) {
                cur.label?.let { MoveQualityBadge(GameLabels.quality(it)) }
                Text(
                    buildAnnotatedString {
                        cur.label?.let { withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(GameLabels.quality(it).label()) }; append(" · ") }
                        append(ltrIsolate(numberedMove(cur.fenBefore, cur.san)))
                    },
                    style = ShahTheme.type.titleSmall, color = c.textPrimary,
                )
            }
            Text(
                stringResource(if (cur.side == me) R.string.review_explore_yours else R.string.review_explore_theirs),
                style = ShahTheme.type.caption, color = c.textSecondary,
            )
            if (cur.passed) Text(
                stringResource(if (cur.side == me) R.string.review_explore_passed_theirs else R.string.review_explore_passed_yours),
                style = ShahTheme.type.bodySmall, color = c.textPrimary,
            )
            val e = cur.explanation
            when {
                e != null -> {
                    if (!shortRepeatsRow(e)) {
                        Text(coachText(e.short.text, vm::showSan), style = ShahTheme.type.body, color = c.textPrimary,
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                    }
                    ExplanationRows(e, vm::showSan)
                    InlineLines(e.lines.map { line -> InlineLine(line.title, line.startFen,
                        line.steps.map { it.uci }, line.steps.map { it.caption }) }, me)
                }
                !state.engineAvailable -> Text(stringResource(R.string.review_explore_no_engine), style = ShahTheme.type.body, color = c.textSecondary)
                else -> Text(stringResource(R.string.review_explore_checking), style = ShahTheme.type.body, color = c.textSecondary)
            }
        }
        // Who moves now, and what the engine says for that side (R17: the opponent's best is "your opponent's").
        val stm = pos.sideToMove
        when {
            pos.legalMoves().isEmpty() -> Text(stringResource(R.string.review_explore_game_over), style = ShahTheme.type.body, color = c.textPrimary)
            else -> {
                Text(stringResource(if (stm == me) R.string.review_explore_turn_you else R.string.review_explore_turn_opp),
                    style = ShahTheme.type.label, color = c.textPrimary)
                here?.bestUci?.let { best ->
                    val san = ltrIsolate(Notation.numbered(pos, listOf(pos.uciToSan(best))))
                    Text(stringResource(if (stm == me) R.string.review_explore_best_you else R.string.review_explore_best_opp, san),
                        style = ShahTheme.type.body, color = if (stm == me) c.success else c.textPrimary)
                }
                here?.threatUci?.takeIf { stm == me }?.let { t ->
                    val passed = io.miro.shah.core.chess.Rules.nullMove(pos)
                    val san = passed?.let { p -> runCatching { p.uciToSan(t) }.getOrNull() }
                    if (san != null) Text(stringResource(R.string.review_explore_threat, ltrIsolate(san)), style = ShahTheme.type.body, color = c.danger)
                }
                if (here == null && state.engineAvailable) Text(stringResource(R.string.review_explore_checking), style = ShahTheme.type.bodySmall, color = c.textSecondary)
            }
        }
        ChipRow {
            if (here?.bestUci != null) ShahSuggestionChip(stringResource(R.string.review_explore_play_it), vm::playEngineMove)
        }
        val line = cur?.explanation?.lines?.firstOrNull { it.steps.firstOrNull()?.uci == cur.uci }
        InlineCoach(CoachAttachment(cur?.fenBefore ?: v.fen, game.gameId, v.anchor.takeIf { it > 0 },
            cur?.san, me, cur?.uci, line?.steps?.map { it.uci } ?: listOfNotNull(cur?.uci)))
        if (cur?.label != null) Text(stringResource(R.string.cm_checked), style = ShahTheme.type.caption, color = c.success)
    }
}

/** The 1-based ply number of the move to be played in [fen] (from its full-move number and side to move). */
internal fun plyOf(fen: String): Int {
    val parts = fen.trim().split(Regex("\\s+"))
    val full = parts.getOrNull(5)?.toIntOrNull() ?: 1
    val black = parts.getOrNull(1) == "b"
    return (full - 1) * 2 + (if (black) 2 else 1)
}

@Composable
internal fun ReviewBranchMoves(
    state: ReviewUiState, game: ReviewGame, v: Variation, active: Boolean, onSelect: (Int) -> Unit,
) {
    val me = game.header.me
    if (v.rows().isNotEmpty()) {
        val cd = stringResource(R.string.review_explore_cd_strip)
        VariationMoveList(
            moves = v.rows().map { row ->
                val m = row.node.move!!
                VariationMoveItem(
                    id = row.node.id,
                    ply = plyOf(m.fenBefore),
                    san = m.san,
                    quality = m.label?.let(GameLabels::quality),
                    evaluation = state.evals[m.fenAfter]?.evaluation?.shortLabel(),
                    pending = m.label == null && active && state.exploreThinking,
                    passed = m.passed,
                    depth = row.depth,
                    branch = row.branch,
                    current = active && row.node.id == v.model.currentId,
                    pendingLabel = stringResource(R.string.review_explore_pending),
                    passedLabel = stringResource(if (m.side == me) R.string.review_explore_passed_yours_short else R.string.review_explore_passed_theirs_short),
                )
            },
            onSelect = onSelect,
            modifier = Modifier.semantics { contentDescription = cd },
        )
    }
}
