package io.miro.shah.feature.prep

import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.ui.unit.dp
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource as tr
import io.miro.shah.R
import io.miro.shah.core.chess.Game
import io.miro.shah.core.chess.Move
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Side
import io.miro.shah.core.coach.coachmode.MoveExplanation
import io.miro.shah.core.coach.coachmode.MoveExplainer
import io.miro.shah.core.coach.config.CoachLanguage
import io.miro.shah.core.coach.template.TemplateCoach
import io.miro.shah.core.data.learning.RepertoireLine
import io.miro.shah.core.designsystem.ArrowKind
import io.miro.shah.core.designsystem.ShahSpace
import io.miro.shah.core.designsystem.ShahTheme
import io.miro.shah.core.designsystem.board.BoardAnimation
import io.miro.shah.core.designsystem.board.BoardArrow
import io.miro.shah.core.designsystem.board.BoardBadge
import io.miro.shah.core.designsystem.board.BoardDecorations
import io.miro.shah.core.designsystem.board.BoardInteraction
import io.miro.shah.core.designsystem.board.BoardPosition
import io.miro.shah.core.designsystem.board.ChessBoard
import io.miro.shah.core.designsystem.board.legalMovesOf
import io.miro.shah.core.designsystem.board.rememberChessBoardState
import io.miro.shah.core.designsystem.components.BoardWithEvalBar
import io.miro.shah.core.designsystem.components.ButtonSize
import io.miro.shah.core.designsystem.components.ButtonVariant
import io.miro.shah.core.designsystem.components.Evaluation
import io.miro.shah.core.designsystem.components.ShahButton
import io.miro.shah.core.designsystem.components.ShahCard
import io.miro.shah.core.designsystem.components.ShahFilterChip
import io.miro.shah.core.designsystem.components.ShahListRow
import io.miro.shah.core.designsystem.components.VariationMoveItem
import io.miro.shah.core.designsystem.components.VariationMoveList
import io.miro.shah.core.designsystem.components.coachText
import io.miro.shah.core.designsystem.formatted
import io.miro.shah.core.designsystem.ltrIsolate
import io.miro.shah.core.engine.Engine
import io.miro.shah.feature.explorer.PopulationPanel
import io.miro.shah.feature.explorer.populationArrows
import io.miro.shah.feature.explorer.populationLookup
import io.miro.shah.feature.explorer.rememberPopulationStudy
import io.miro.shah.feature.games.GameLabels
import io.miro.shah.feature.review.ExploreEngine
import io.miro.shah.feature.review.PositionEval
import io.miro.shah.feature.review.VarMove
import io.miro.shah.feature.review.Variation
import io.miro.shah.feature.review.VariationJudge
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private val ratingBands = (400..2600 step 200).map { it until it + 200 }

@Composable
internal fun PrepStudy(
    name: String, rapidRating: Int?, games: List<PrepGame>, dateRange: String, repertoire: List<RepertoireLine>, engine: Engine,
    playShadow: (Side, List<String>) -> Unit = { _, _ -> },
    drill: suspend (RepertoireLine) -> Unit,
) {
    var you by remember { mutableStateOf(Side.WHITE) }
    var band by remember { mutableStateOf<IntRange?>(null) }
    var pickBand by remember { mutableStateOf(false) }
    val sample = remember(games, you, band) {
        games.filter { it.side == you.opposite && (band == null || it.otherRating?.let { rating -> rating in band!! } == true) }
    }
    ShahCard(Modifier.fillMaxWidth()) {
        Text(ltrIsolate(name), style = ShahTheme.type.title)
        rapidRating?.let { PrepText(tr(R.string.prep_rapid_rating, it)) }
        PrepText(tr(R.string.prep_sample, sample.size, ltrIsolate(dateRange)))
        Row(horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm)) {
            ShahFilterChip(tr(R.string.prep_you_white), you == Side.WHITE, { you = Side.WHITE })
            ShahFilterChip(tr(R.string.prep_you_black), you == Side.BLACK, { you = Side.BLACK })
        }
        ShahButton(band?.let { tr(R.string.prep_band_range, it.first, it.last) } ?: tr(R.string.prep_all_levels),
            { pickBand = true }, variant = ButtonVariant.Secondary)
        DropdownMenu(expanded = pickBand, onDismissRequest = { pickBand = false }) {
            DropdownMenuItem(text = { Text(tr(R.string.prep_all_levels)) }, onClick = { band = null; pickBand = false })
            ratingBands.forEach { range ->
                DropdownMenuItem(text = { Text(tr(R.string.prep_band_range, range.first, range.last)) },
                    onClick = { band = range; pickBand = false })
            }
        }
        ShahButton(tr(R.string.prep_play_shadow), { playShadow(you, emptyList()) }, fullWidth = true)
    }
    key(you) {
        StudyBoard(name, you, sample, repertoire, engine, playShadow, drill)
    }
    val early = remember(sample) { clockHabit(sample, 1..10) }
    val late = remember(sample) { clockHabit(sample, 11..Int.MAX_VALUE) }
    ShahCard(Modifier.fillMaxWidth()) {
        Text(tr(R.string.prep_clock), style = ShahTheme.type.titleSmall)
        if (early == null && late == null) PrepText(tr(R.string.prep_no_clock))
        early?.let { PrepText(tr(R.string.prep_clock_early, it.medianSeconds, it.count)) }
        late?.let { PrepText(tr(R.string.prep_clock_late, it.medianSeconds, it.count)) }
    }
}

@Composable
private fun StudyBoard(
    name: String, you: Side, games: List<PrepGame>, repertoire: List<RepertoireLine>, engine: Engine,
    playShadow: (Side, List<String>) -> Unit,
    drill: suspend (RepertoireLine) -> Unit,
) {
    var variation by remember { mutableStateOf(Variation(0, Position.START_FEN, emptyList(), 0)) }
    var anchor by remember { mutableStateOf(emptyList<String>()) }
    var check by remember { mutableIntStateOf(0) }
    var checking by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var saveFailed by remember { mutableStateOf(false) }
    var evals by remember { mutableStateOf<Map<String, PositionEval>>(emptyMap()) }
    var checkedPath by remember { mutableStateOf<List<String>?>(null) }
    var checkedMoves by remember { mutableStateOf<List<VarMove>>(emptyList()) }
    val scope = rememberCoroutineScope()
    val boardRequest = remember { BringIntoViewRequester() }
    var guidedIds by remember { mutableStateOf<List<Int>>(emptyList()) }
    val position = remember(variation.fen) { Position.fromFen(variation.fen) }
    val pathMoves = variation.model.pathMoves()
    val path = pathMoves.map { it.uci }.takeIf { pathMoves.none(VarMove::passed) }
    val options = remember(games, path) { path?.let { replies(games, it) }.orEmpty() }
    var showAll by remember(path) { mutableStateOf(false) }
    val expected = remember(games, anchor, repertoire) { expectedLine(games, anchor, you, repertoire) }
    val predicted = expected.drop(anchor.size)
    val san = remember(expected) { Game.fromUci(expected).sanMoves }
    val lineCount = remember(games, expected) { games.count { it.moves.take(expected.size) == expected } }
    val language = if (LocalConfiguration.current.locales[0].language == "ar") CoachLanguage.AR else CoachLanguage.EN
    val explainer = remember(language) { MoveExplainer(TemplateCoach(language)) }
    val explorer = remember(engine) { ExploreEngine(engine) }

    fun follow(moves: List<String>, from: Variation = variation): Variation =
        moves.fold(from) { branch, move -> branch.play(move) ?: branch }

    fun fromRoot(moves: List<String>) = follow(moves, variation.selectCursor(0))
    fun showOnBoard(line: Variation, at: Int) {
        guidedIds = listOf(0) + line.model.pathNodeIds()
        variation = line.selectCursor(at)
        scope.launch { boardRequest.bringIntoView() }
    }
    suspend fun evaluate(fen: String): PositionEval {
        evals[fen]?.let { return it }
        val result = explorer.evaluate(fen, you.opposite)
        evals = evals + (fen to result)
        return result
    }

    LaunchedEffect(variation.model.nextId, variation.fen, explainer) {
        evaluate(variation.fen)
        val pending = variation.model.nodes.values.mapNotNull { it.move }.filter { it.label == null }
        for (move in pending) {
            evaluate(move.fenBefore)
            evaluate(move.fenAfter)
        }
        variation = variation.withJudgements(VariationJudge.judge(variation, evals, you, explainer))
    }
    LaunchedEffect(check, expected) {
        if (check == 0 || expected.isEmpty()) return@LaunchedEffect
        checking = true
        checkedPath = null
        try {
            val line = fromRoot(expected)
            val candidates = line.model.pathMoves()
            candidates.forEach { evaluate(it.fenBefore); evaluate(it.fenAfter) }
            checkedMoves = VariationJudge.judge(line, evals, you, explainer).model.pathMoves()
            checkedPath = expected
        } finally {
            checking = false
        }
    }

    val currentEval = evals[position.fen]
    val current = variation.current
    val quality = current?.label?.let(GameLabels::quality)
    val population = rememberPopulationStudy()
    val lookup = populationLookup(population.cell, position)
    var ownArrows by remember { mutableStateOf(false) }
    val baseArrows = buildList {
        val bestKind = if (position.sideToMove == you) ArrowKind.Best else ArrowKind.OpponentBest
        // Observed-frequency arrows stay purple for both sides so they never look like the engine-best arrow (green / plum).
        val observedKind = if (position.sideToMove == you) ArrowKind.ObservedField else ArrowKind.ObservedOpponent
        val best = currentEval?.bestUci
        if (best != null) {
            val frequency = options.firstOrNull { it.uci == best && it.total >= 10 }
                ?.let { tr(R.string.prep_percent, it.percent) }
            add(prepArrow(best, bestKind, frequency ?: "—"))
        }
        currentEval?.threatUci?.let { add(prepArrow(it, ArrowKind.Threat, "—")) }
        if (ownArrows) options.filterNot { it.uci == best }.take(3 - size).forEach { reply ->
            add(prepArrow(reply.uci, observedKind, if (reply.total >= 10) tr(R.string.prep_percent, reply.percent) else "—"))
        }
    }
    val arrows = if (ownArrows) baseArrows else populationArrows(baseArrows, lookup.data, addReplies = true)
    val decorations = BoardDecorations(arrows = arrows,
        badge = quality?.let { BoardBadge(requireNotNull(current).move.to, it) })
    PrepBoard(position, you, current?.move, currentEval?.evaluation, decorations, Modifier.bringIntoViewRequester(boardRequest)) { uci ->
        variation.play(uci)?.let {
            variation = it
            guidedIds = emptyList()
        }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm),
        verticalArrangement = Arrangement.spacedBy(ShahSpace.xs)) {
        ShahButton(tr(R.string.prep_start), { variation = variation.selectCursor(0) }, size = ButtonSize.Small, variant = ButtonVariant.Secondary)
        ShahButton(tr(R.string.prep_previous), { variation = variation.step(-1) }, enabled = !variation.atStart, size = ButtonSize.Small,
            variant = ButtonVariant.Secondary)
        ShahButton(tr(R.string.prep_next), {
            val index = guidedIds.indexOf(variation.model.currentId)
            val next = if (index >= 0) guidedIds.getOrNull(index + 1) else null
            variation = next?.let(variation::selectNode) ?: variation.step(1)
        }, enabled = !variation.atEnd, size = ButtonSize.Small,
            variant = ButtonVariant.Secondary)
    }
    if (ownArrows) PrepText(tr(R.string.population_own_source))
    ShahButton(tr(if (ownArrows) R.string.population_show_field else R.string.population_show_own),
        { ownArrows = !ownArrows }, variant = ButtonVariant.Secondary, size = ButtonSize.Small)
    PopulationPanel(population, position, lookup, Modifier.fillMaxWidth()) { uci ->
        variation.play(uci)?.let {
            variation = it
            guidedIds = emptyList()
        }
    }
    VariationMoveList(variation.rows().map { row ->
        val move = requireNotNull(row.node.move)
        VariationMoveItem(row.node.id, variation.model.pathNodeIds(row.node.id).size, move.san,
            quality = move.label?.let(GameLabels::quality), evaluation = evals[move.fenAfter]?.evaluation?.formatted(),
            pending = move.label == null && move.fenAfter !in evals, passed = move.passed,
            depth = row.depth, branch = row.branch, current = row.node.id == variation.model.currentId)
    }, { variation = variation.selectNode(it) })
    current?.explanation?.let { explanation ->
        PrepExplanation(explanation) { fen, moves ->
            val pathIds = listOf(0) + variation.model.pathNodeIds()
            val id = pathIds.lastOrNull { (variation.model.nodes[it]?.move?.fenAfter ?: Position.START_FEN) == fen }
            if (id != null) showOnBoard(follow(moves, variation.selectNode(id)), variation.model.pathNodeIds(id).size)
        }
    }
    if (current != null && currentEval != null && quality == null) PrepText(tr(R.string.prep_no_grade))

    ShahCard(Modifier.fillMaxWidth()) {
        Text(tr(if (position.sideToMove == you) R.string.prep_your_moves else R.string.prep_replies),
            style = ShahTheme.type.titleSmall)
        if (options.isEmpty()) PrepText(tr(R.string.prep_no_replies))
        (if (showAll) options else options.take(4)).forEach { reply ->
            ShahListRow(ltrIsolate(position.uciToSan(reply.uci)),
                summary = if (reply.total >= 10) tr(R.string.prep_reply_count, reply.count, reply.total, reply.percent)
                else tr(R.string.prep_reply_small_count, reply.count.toString(), reply.total.toString()),
                onClick = { variation.play(reply.uci)?.let { variation = it } },
                trailing = {
                    LinearProgressIndicator(progress = { reply.count.toFloat() / reply.total },
                        modifier = Modifier.width(64.dp), color = ShahTheme.colors.primary,
                        trackColor = ShahTheme.colors.progressTrack, gapSize = 0.dp, drawStopIndicator = {})
                })
        }
        if (options.size > 4) {
            ShahButton(tr(if (showAll) R.string.prep_less else R.string.prep_more_replies), { showAll = !showAll },
                size = ButtonSize.Small, variant = ButtonVariant.Secondary)
        }
        if (path != null && options.isNotEmpty() && path != anchor) {
            ShahButton(tr(R.string.prep_plan_here), { anchor = path }, variant = ButtonVariant.Secondary)
        }
        if (path != null && path.isNotEmpty()) {
            ShahButton(tr(R.string.prep_play_shadow_here), { playShadow(you, path) }, variant = ButtonVariant.Secondary, fullWidth = true)
        }
        if (anchor.isNotEmpty()) ShahButton(tr(R.string.prep_plan_reset), { anchor = emptyList() }, variant = ButtonVariant.Secondary)
    }

    if (predicted.isNotEmpty()) {
        ShahCard(Modifier.fillMaxWidth()) {
            Text(tr(R.string.prep_plan), style = ShahTheme.type.titleSmall)
            PrepText(tr(R.string.prep_expected, lineCount, games.size))
            PrepText(ltrIsolate(san.mapIndexed { i, move -> if (i % 2 == 0) "${i / 2 + 1}. $move" else move }.joinToString(" ")))
            PrepText(tr(R.string.prep_plan_instruction))
            val replyPly = if ((anchor.size % 2 == 0) == (you == Side.WHITE)) anchor.size + 1 else anchor.size
            val fork = expected.take(replyPly)
            if (replyPly < expected.size) {
                val forkPosition = Game.fromUci(fork).positions().last()
                replies(games, fork).filterNot { it.uci == expected[replyPly] }.take(2).forEach { alternative ->
                    val move = ltrIsolate(forkPosition.uciToSan(alternative.uci))
                    val title = if (alternative.total >= 10) tr(R.string.prep_alternative, move, alternative.percent)
                        else tr(R.string.prep_alternative_small_sample, move)
                    ShahListRow(title,
                        onClick = {
                            anchor = fork + alternative.uci
                            showOnBoard(fromRoot(anchor), anchor.size)
                        })
                }
            }
            ShahButton(tr(R.string.prep_show_line), {
                showOnBoard(fromRoot(expected), anchor.size)
            }, variant = ButtonVariant.Secondary)
            val draft = remember(expected, name, you) { RepertoireLine(moves = expected, side = you, name = name) }
            val checked = checkedMoves.takeIf { checkedPath == expected }
            val mistake = checked?.let { firstOpponentError(it, you) }
            val reply = mistake?.value?.let { evals[it.fenAfter]?.bestLine }.orEmpty()
            val drillDraft = if (mistake != null && reply.isNotEmpty()) draft.copy(moves = expected.take(mistake.index + 1) + reply)
                else draft
            ShahButton(tr(R.string.prep_drill), {
                saving = true
                saveFailed = false
                scope.launch {
                    try { drill(drillDraft) }
                    catch (e: CancellationException) { throw e }
                    catch (_: Exception) { saveFailed = true }
                    finally { saving = false }
                }
            }, enabled = draft.answers.isNotEmpty(), loading = saving)
            if (saveFailed) PrepText(tr(R.string.prep_drill_error))
            ShahButton(tr(R.string.prep_check), { check++ }, enabled = checked == null, loading = checking,
                variant = ButtonVariant.Secondary)
            if (mistake != null) {
                val count = replies(games, expected.take(mistake.index)).firstOrNull { it.uci == mistake.value.uci }
                if (count != null) PrepText(tr(R.string.prep_mistake, ltrIsolate(mistake.value.san), count.count, count.total))
                mistake.value.explanation?.let { explanation ->
                    PrepExplanation(explanation) { fen, moves ->
                        val prefix = expected.take(mistake.index + if (fen == mistake.value.fenAfter) 1 else 0)
                        showOnBoard(follow(moves, fromRoot(prefix)), prefix.size)
                    }
                }
                if (reply.isNotEmpty()) PrepText(tr(R.string.prep_reply_plan,
                    ltrIsolate(Position.fromFen(mistake.value.fenAfter).uciToSan(reply.first()))))
                if (reply.isNotEmpty()) ShahButton(tr(R.string.prep_show_reply), {
                    val prefix = expected.take(mistake.index + 1)
                    showOnBoard(follow(reply, fromRoot(prefix)), prefix.size)
                }, variant = ButtonVariant.Secondary)
            } else if (checked != null) {
                val played = checked.filter { it.side != you }
                val absences = played.count { it.label == null }
                PrepText(tr(if (absences > 0 || played.isEmpty()) R.string.prep_check_incomplete else R.string.prep_check_clear))
            }
        }
    }
}

private fun prepArrow(uci: String, kind: ArrowKind, label: String? = null): BoardArrow {
    val move = requireNotNull(Move.parse(uci))
    return BoardArrow(move.from, move.to, kind, label)
}

@Composable
private fun PrepExplanation(explanation: MoveExplanation, show: (String, List<String>) -> Unit) {
    Text(coachText(explanation.short.text, null), style = ShahTheme.type.body, color = ShahTheme.colors.textPrimary)
    explanation.rows.forEach { row ->
        val text = row.sentences.joinToString(" ") { it.text }
        if (text.isNotBlank() && !explanation.short.text.endsWith(text)) {
            Text(coachText(text, null), style = ShahTheme.type.bodySmall, color = ShahTheme.colors.textSecondary)
        }
    }
    explanation.lines.forEach { line ->
        ShahButton(line.title, { show(line.startFen, line.steps.map { it.uci }) }, variant = ButtonVariant.Secondary)
    }
}

@Composable
private fun PrepBoard(position: Position, you: Side, last: Move?, evaluation: Evaluation?, decorations: BoardDecorations, modifier: Modifier, play: (String) -> Unit) {
    val board = rememberChessBoardState(BoardPosition.fromPosition(position), orientation = you)
    LaunchedEffect(position.fen, last, you) {
        board.orientation = you
        board.setPosition(BoardPosition.fromPosition(position), last, BoardAnimation.ReviewStep)
    }
    BoardWithEvalBar(evaluation = evaluation, modifier = modifier, whiteAtBottom = you == Side.WHITE,
        showEvalBar = true, showNumber = true, decorations = decorations, lastMove = last, legendForSingleKind = true) { modifier ->
        ChessBoard(board, modifier = modifier, legalMoves = remember(position.fen) { legalMovesOf(position) },
            interaction = BoardInteraction(movableSides = setOf(position.sideToMove)), decorations = decorations,
            onMove = { play(it.uci) })
    }
}
