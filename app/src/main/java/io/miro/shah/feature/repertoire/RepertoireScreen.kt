package io.miro.shah.feature.repertoire

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.miro.shah.R
import io.miro.shah.core.chess.Move
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Side
import io.miro.shah.core.data.db.CardState
import io.miro.shah.core.data.db.Rating
import io.miro.shah.core.data.learning.DuplicateRepertoireLineException
import io.miro.shah.core.data.learning.RepertoireLine
import io.miro.shah.core.data.learning.RepertoireRepository
import io.miro.shah.feature.anyColourProvider
import io.miro.shah.core.designsystem.ArrowKind
import io.miro.shah.core.designsystem.ShahLayout
import io.miro.shah.core.designsystem.ShahSpace
import io.miro.shah.core.designsystem.ShahTheme
import io.miro.shah.core.designsystem.board.*
import io.miro.shah.core.designsystem.components.*
import io.miro.shah.core.designsystem.ltrIsolate
import io.miro.shah.core.engine.Engine
import io.miro.shah.core.engine.SearchLimit
import io.miro.shah.core.coach.coachmode.MoveExplainer
import io.miro.shah.core.coach.coachmode.ShownLine
import io.miro.shah.core.coach.coachmode.label
import io.miro.shah.core.coach.template.TemplateCoach
import io.miro.shah.feature.games.GameLabels
import io.miro.shah.feature.review.ExploreEngine
import io.miro.shah.feature.review.PositionEval
import io.miro.shah.feature.review.Variation
import io.miro.shah.feature.review.VariationJudge
import io.miro.shah.feature.review.plyOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

internal suspend fun <T> repertoireResult(block: suspend () -> T): Result<T> =
    try { Result.success(block()) } catch (cancelled: CancellationException) { throw cancelled }
    catch (error: Exception) { Result.failure(error) }

@Composable
internal fun ObserveRepertoire(repository: RepertoireRepository, content: @Composable (Result<List<RepertoireLine>>?) -> Unit) {
    var retry by remember { mutableIntStateOf(0) }
    val result by produceState<Result<List<RepertoireLine>>?>(null, repository, retry) {
        value = null
        repository.lines.catch { value = Result.failure(it) }.collect { value = Result.success(it) }
    }
    if (result?.isFailure == true) {
        ErrorState(stringResource(R.string.rep_error), stringResource(R.string.rep_load_error), { retry++ })
    } else content(result)
}

@Composable
private fun RepertoirePage(title: String, back: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize().background(ShahTheme.colors.bg)) {
        ShahTopBar(title, onBack = back)
        Column(
            Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(ShahLayout.screenPadding),
            verticalArrangement = Arrangement.spacedBy(ShahSpace.md), content = content,
        )
    }
}

@Composable
internal fun repertoireNow(): Long {
    val now by produceState(System.currentTimeMillis()) {
        while (true) {
            value = System.currentTimeMillis()
            delay(15_000)
        }
    }
    return now
}

@Composable
internal fun RepertoireScreen(repository: RepertoireRepository, back: () -> Unit, drill: (String?) -> Unit) {
    var edit by remember { mutableStateOf<RepertoireLine?>(null) }
    var remove by remember { mutableStateOf<RepertoireLine?>(null) }
    var failed by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val now = repertoireNow()
    RepertoirePage(stringResource(R.string.rep_title), back) {
        ObserveRepertoire(repository) { result ->
            val lines = result?.getOrNull()
            if (lines == null) {
                SkeletonCard(Modifier.fillMaxWidth())
            } else {
                ShahButton(stringResource(R.string.rep_add), { edit = RepertoireLine() }, fullWidth = true)
                if (failed) Text(stringResource(R.string.rep_save_error), color = ShahTheme.colors.textPrimary)
                if (lines.isEmpty()) Text(stringResource(R.string.rep_empty), color = ShahTheme.colors.textSecondary)
                else {
                    Text(stringResource(R.string.rep_due, lines.count { it.due <= now }), color = ShahTheme.colors.textSecondary)
                    ShahButton(stringResource(R.string.rep_more), { drill(null) }, fullWidth = true)
                }
                for (side in Side.entries) {
                    Text(sideLabel(side), style = ShahTheme.type.title, color = ShahTheme.colors.textPrimary)
                    lines.filter { it.side == side }.sortedBy { it.due }.forEach { line ->
                        ShahListRow(
                            line.name.ifBlank { stringResource(R.string.rep_unnamed) },
                            summary = ltrIsolate(line.san.joinToString(" ")),
                            trailing = { Text(stringResource(when (line.state) {
                                CardState.NEW -> R.string.rep_new
                                CardState.REVIEW -> R.string.rep_solid
                                else -> R.string.rep_learning
                            }), style = ShahTheme.type.label, color = ShahTheme.colors.textSecondary) },
                            onClick = { drill(line.id) },
                        )
                        if (line.due > now) Text(stringResource(R.string.rep_next_due, dueDate(line.due)), color = ShahTheme.colors.textSecondary)
                        Row(horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm)) {
                            TextButton({ edit = line }) { Text(stringResource(R.string.rep_edit)) }
                            TextButton({ remove = line }) { Text(stringResource(R.string.rep_remove)) }
                        }
                    }
                }
            }
        }
    }
    edit?.let { RepertoireEditor(it, repository) { edit = null } }
    remove?.let { line ->
        AlertDialog(
            onDismissRequest = { if (!removing) remove = null },
            title = { Text(stringResource(R.string.rep_remove_confirm)) },
            confirmButton = {
                TextButton(enabled = !removing, onClick = {
                    removing = true
                    scope.launch {
                        failed = repertoireResult { repository.remove(line.id) }.isFailure
                        remove = null
                        removing = false
                    }
                }) { Text(stringResource(R.string.rep_remove)) }
            },
            dismissButton = { TextButton({ remove = null }, enabled = !removing) { Text(stringResource(R.string.rep_cancel)) } },
        )
    }
}

internal fun repertoireSaveErrorRes(error: Throwable?): Int? = when (error) {
    null -> null
    is DuplicateRepertoireLineException -> R.string.rep_duplicate_error
    else -> R.string.rep_save_error
}

@Composable
internal fun RepertoireEditor(
    initial: RepertoireLine,
    repository: RepertoireRepository,
    onDrill: ((String) -> Unit)? = null,
    close: () -> Unit,
) {
    var draft by remember(initial.id) { mutableStateOf(initial) }
    var saving by remember { mutableStateOf(false) }
    var saveError by remember { mutableStateOf<Int?>(null) }
    val scope = rememberCoroutineScope()
    Dialog(onDismissRequest = { if (!saving) close() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        RepertoirePage(stringResource(R.string.rep_save), { if (!saving) close() }) {
            ShahSegmentedControl(
                options = Side.entries.map { sideLabel(it) },
                selectedIndex = Side.entries.indexOf(draft.side),
                onSelect = {
                    if (!saving) {
                        saveError = null
                        draft = draft.copy(side = Side.entries[it], ideas = if (draft.side == Side.entries[it]) draft.ideas else emptyMap())
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
            RepertoireBoard(draft.positions.last(), draft.side, draft.moves.lastOrNull(), enabled = !saving) {
                saveError = null
                draft = draft.copy(moves = draft.moves + it)
            }
            Text(stringResource(if (draft.positions.last().sideToMove == draft.side) R.string.rep_your_turn else R.string.rep_enter_opponent),
                color = ShahTheme.colors.textPrimary)
            Text(ltrIsolate(draft.san.joinToString(" ")), color = ShahTheme.colors.textSecondary)
            TextButton({
                saveError = null
                draft = draft.trimAfter(draft.moves.size - 1)
            }, enabled = draft.moves.isNotEmpty() && !saving) {
                Text(stringResource(R.string.rep_undo))
            }
            OutlinedTextField(draft.name, {
                saveError = null
                draft = draft.copy(name = it)
            }, label = { Text(stringResource(R.string.rep_name)) },
                enabled = !saving, singleLine = true, modifier = Modifier.fillMaxWidth())
            saveError?.let { Text(stringResource(it), color = ShahTheme.colors.danger) }
            fun save(drill: Boolean) {
                saving = true
                scope.launch {
                    val result = repertoireResult { repository.save(draft.copy(name = draft.name.trim())) }
                    saveError = repertoireSaveErrorRes(result.exceptionOrNull())
                    saving = false
                    if (result.isSuccess) {
                        close()
                        if (drill) onDrill?.invoke(draft.id)
                    }
                }
            }
            val canSave = draft.answers.isNotEmpty() && !saving
            ShahButton(stringResource(R.string.rep_save), { save(false) }, enabled = canSave, fullWidth = true)
            if (onDrill != null) {
                ShahButton(stringResource(R.string.opening_course_save_drill), { save(true) },
                    enabled = canSave, fullWidth = true, variant = ButtonVariant.Secondary)
            }
        }
    }
}

@Composable
private fun sideLabel(side: Side) = stringResource(if (side == Side.WHITE) R.string.rep_white else R.string.rep_black)

@Composable
private fun dueDate(due: Long): String = DateFormat.getDateTimeInstance(
    DateFormat.MEDIUM, DateFormat.SHORT, LocalConfiguration.current.locales[0],
).format(Date(due))

@Composable
private fun RepertoireBoard(
    position: Position, side: Side, last: String?, arrow: String? = null,
    enabled: Boolean = true, allowAnySide: Boolean = false, evaluation: Evaluation? = null,
    arrowKind: ArrowKind = ArrowKind.Idea, threat: String? = null, onMove: (String) -> Unit,
) {
    val state = rememberChessBoardState(BoardPosition.fromPosition(position), orientation = side)
    LaunchedEffect(position.fen, last, side) {
        state.orientation = side
        state.setPosition(BoardPosition.fromPosition(position), last?.let(Move::parse), BoardAnimation.ReviewStep)
    }
    val decorations = BoardDecorations(arrows = listOfNotNull(
        arrow?.let(Move::parse)?.let { BoardArrow(it.from, it.to, arrowKind) },
        threat?.let(Move::parse)?.let { BoardArrow(it.from, it.to, ArrowKind.Threat) },
    ))
    BoardWithEvalBar(evaluation = evaluation, whiteAtBottom = side == Side.WHITE,
        showEvalBar = evaluation != null, showNumber = evaluation != null,
        decorations = decorations, lastMove = last?.let(Move::parse)) { modifier ->
        ChessBoard(
            state, modifier = modifier,
            legalMoves = remember(position.fen, allowAnySide) {
                if (allowAnySide) anyColourProvider(position) else legalMovesOf(position)
            },
            interaction = BoardInteraction(
                movableSides = when {
                    !enabled -> emptySet()
                    allowAnySide -> Side.entries.toSet()
                    else -> setOf(position.sideToMove)
                },
            ),
            decorations = decorations,
            onMove = { onMove(it.uci) },
        )
    }
}

@Composable
internal fun RepertoireDrill(
    repository: RepertoireRepository, engine: Engine, first: String?, back: () -> Unit, openRepertoire: () -> Unit,
) {
    RepertoirePage(stringResource(R.string.rep_drill), back) {
        ObserveRepertoire(repository) { result ->
            val lines = result?.getOrNull()
            when {
                lines == null -> SkeletonCard(Modifier.fillMaxWidth())
                lines.isEmpty() -> {
                    Text(stringResource(R.string.rep_empty), color = ShahTheme.colors.textSecondary)
                    ShahButton(stringResource(R.string.rep_title), openRepertoire)
                }
                else -> {
                    var run by remember { mutableIntStateOf(0) }
                    var selected by remember { mutableStateOf(first) }
                    var branchesByLine by remember { mutableStateOf<Map<String, Map<Int, Variation>>>(emptyMap()) }
                    val line = remember(run) {
                        lines.firstOrNull { it.id == selected } ?: lines.minBy { it.due }
                    }
                    key(run) {
                        RecallLine(
                            line = line,
                            repository = repository,
                            engine = engine,
                            initialBranches = branchesByLine[line.id].orEmpty(),
                            onBranchesChange = { branchesByLine = branchesByLine + (line.id to it) },
                        ) {
                            selected = null
                            run++
                        }
                    }
                }
            }
        }
    }
}

internal fun recallPrompt(line: RepertoireLine, index: Int): Pair<Int, String?> =
    if (index > 0 && line.positions[index - 1].sideToMove != line.side) R.string.rep_opponent_played to line.san[index - 1]
    else R.string.rep_your_turn to null

@Composable
private fun RecallLine(
    line: RepertoireLine,
    repository: RepertoireRepository,
    engine: Engine,
    initialBranches: Map<Int, Variation>,
    onBranchesChange: (Map<Int, Variation>) -> Unit,
    more: () -> Unit,
) {
    val answers = remember(line) { line.answers }
    val sans = remember(line) { line.san }
    var cursor by remember { mutableIntStateOf(0) }
    var shown by remember { mutableIntStateOf(0) }
    var session by remember { mutableStateOf(DrillSession(branches = initialBranches)) }
    var full by remember { mutableStateOf(false) }
    var shownLine by remember { mutableStateOf<ShownLine?>(null) }
    var evals by remember { mutableStateOf<Map<String, PositionEval>>(emptyMap()) }
    var missed by remember { mutableStateOf(false) }
    var revealed by remember { mutableStateOf(false) }
    var answered by remember { mutableStateOf(false) }
    var rating by remember { mutableStateOf(Rating.GOOD) }
    var saved by remember { mutableStateOf<RepertoireLine?>(null) }
    var saving by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val index = answers[cursor]
    val expected = line.moves[index]
    val anchor = line.positions[index]
    val exploring = session.exploring
    val activeBranch = session.activeBranch
    val position = if (activeBranch != null) Position.fromFen(activeBranch.fen) else line.positions[shown]
    val arabic = LocalConfiguration.current.locales[0].language == "ar"
    val explorer = remember(engine) { ExploreEngine(engine) }
    fun updateSession(next: DrillSession) {
        session = next
        onBranchesChange(next.branches)
    }
    LaunchedEffect(session.activeAnchor, activeBranch?.fen, activeBranch?.rows()?.size) {
        val anchorKey = session.activeAnchor ?: return@LaunchedEffect
        val branch = session.branches[anchorKey] ?: return@LaunchedEffect
        val allMoves = branch.rows().mapNotNull { it.node.move }
        val order = (listOfNotNull(branch.fen, branch.current?.fenBefore) + listOf(branch.startFen) +
            allMoves.flatMap { listOfNotNull(it.fenBefore.takeIf { _ -> it.passed }, it.fenAfter) }).distinct()
        for (fen in order) {
            if (fen !in evals) {
                repertoireResult { explorer.evaluate(fen, line.side.opposite) }.getOrNull()?.let { evals = evals + (fen to it) }
            }
        }
        val coach = TemplateCoach(if (arabic) io.miro.shah.core.coach.config.CoachLanguage.AR else io.miro.shah.core.coach.config.CoachLanguage.EN)
        val latest = session.branches[anchorKey] ?: return@LaunchedEffect
        val judged = VariationJudge.judge(latest, evals, line.side, MoveExplainer(coach))
        updateSession(session.applyJudgements(anchorKey, judged))
    }
    val reply by produceState<String?>(null, index, missed, revealed, answered) {
        value = null
        if ((missed || revealed || answered) && line.ideas[index] == null) {
            val after = anchor.play(expected)
            value = repertoireResult {
                val response = engine.analyse(after.fen, SearchLimit.Depth(12, maxTimeMs = 1_500)).best?.moves?.firstOrNull()
                response?.takeIf(after::isLegal)?.let(after::uciToSan)
            }.getOrNull()
        }
    }
    fun advance() {
        updateSession(session.returnToLine())
        cursor++
        answered = false
        missed = false
        revealed = false
    }
    LaunchedEffect(index, answered, exploring) {
        if (answered && !exploring && cursor < answers.lastIndex && !missed && !revealed) {
            delay(2_500)
            advance()
        }
    }
    LaunchedEffect(index, answered, cursor) {
        val target = if (answered && cursor == answers.lastIndex) line.moves.size else index
        while (shown < target) {
            delay(350)
            shown++
        }
    }
    fun grade() {
        saving = true
        scope.launch {
            val result = repertoireResult { repository.grade(line, rating, System.currentTimeMillis()) }
            saved = result.getOrNull()
            failed = result.isFailure
            saving = false
        }
    }
    Text(sideLabel(line.side), style = ShahTheme.type.title, color = ShahTheme.colors.textPrimary)
    if (line.name.isNotBlank()) Text(line.name, color = ShahTheme.colors.textSecondary)
    RepertoireBoard(
        position, line.side, if (exploring) activeBranch?.current?.uci else line.moves.getOrNull(shown - 1),
        arrow = if (exploring) evals[position.fen]?.bestUci else expected.takeIf { (revealed || missed) && !answered },
        enabled = !saving && (exploring || shown == index || answered),
        allowAnySide = exploring || answered,
        evaluation = evals[position.fen]?.evaluation.takeIf { exploring },
        arrowKind = when {
            !exploring -> ArrowKind.Idea
            position.sideToMove == line.side -> ArrowKind.Best
            else -> ArrowKind.OpponentBest
        },
        threat = evals[position.fen]?.threatUci.takeIf { exploring },
    ) { move ->
        if (exploring) {
            session.playOnActiveBranch(move)?.let(::updateSession)
        } else if (answered) {
            session.startOrAddBranch(shown, line.positions[shown].fen, move)?.let(::updateSession)
        } else if (move == expected) {
            shown = index + 1
            answered = true
        } else {
            session.startOrAddBranch(index, anchor.fen, move)?.let(::updateSession)
            missed = true
            rating = Rating.AGAIN
        }
    }
    Text(ltrIsolate(sans.take(shown).joinToString(" ")), color = ShahTheme.colors.textSecondary)
    val (prompt, previous) = recallPrompt(line, index)
    val message = when {
        saved != null -> stringResource(R.string.rep_next_due, dueDate(requireNotNull(saved).due))
        answered && rating != Rating.AGAIN -> stringResource(R.string.rep_correct, ltrIsolate(sans[index]))
        answered || revealed || missed -> stringResource(R.string.rep_expected, ltrIsolate(sans[index]))
        shown < index -> stringResource(R.string.rep_opponent_turn)
        previous != null -> stringResource(prompt, ltrIsolate(previous))
        else -> stringResource(prompt)
    }
    Text(message, style = ShahTheme.type.titleSmall, color = ShahTheme.colors.textPrimary)
    if (missed || revealed || answered) {
        val idea = line.ideas[index]
        val response = reply
        Text(when {
            idea != null -> if (arabic) idea.ar else idea.en
            response != null -> stringResource(R.string.rep_engine_reply, ltrIsolate(response))
            else -> stringResource(R.string.rep_recall_only)
        }, color = ShahTheme.colors.textSecondary)
    }
    if (exploring && activeBranch != null) {
        Row(horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm)) {
            TextButton({ updateSession(session.step(-1)) }, enabled = !activeBranch.atStart) {
                Text(stringResource(R.string.review_nav_prev))
            }
            TextButton({ updateSession(session.step(1)) }, enabled = !activeBranch.atEnd) {
                Text(stringResource(R.string.review_nav_next))
            }
        }
        ShahButton(stringResource(R.string.rep_return), { updateSession(session.returnToLine()) }, fullWidth = true)
    }
    when {
        saved != null -> ShahButton(stringResource(R.string.rep_more), more, fullWidth = true)
        failed -> ErrorState(stringResource(R.string.rep_error), stringResource(R.string.rep_save_error), ::grade)
        saving -> SkeletonCard(Modifier.fillMaxWidth())
        answered && cursor == answers.lastIndex -> ShahButton(stringResource(R.string.rep_finish), ::grade, fullWidth = true)
        answered -> ShahButton(stringResource(R.string.rep_continue), ::advance, fullWidth = true)
        shown == index -> {
            ShahButton(stringResource(R.string.rep_forget), {
                updateSession(session.returnToLine())
                revealed = true
                rating = Rating.AGAIN
            }, variant = ButtonVariant.Secondary, fullWidth = true)
            if (revealed) TextButton({
                updateSession(session.returnToLine())
                shown = index + 1
                answered = true
            }) { Text(stringResource(R.string.rep_play_answer)) }
        }
    }
    val orderedBranches = session.orderedBranches()
    for (b in orderedBranches) {
        val isActive = exploring && session.activeAnchor == b.anchor
        if (orderedBranches.size > 1 || b.anchor != index) {
            val prefix = sans.take(b.anchor).joinToString(" ")
            if (prefix.isNotEmpty()) {
                Text(ltrIsolate(prefix), style = ShahTheme.type.caption, color = ShahTheme.colors.textSecondary)
            }
        }
        VariationMoveList(
            moves = b.rows().map { row ->
                val move = requireNotNull(row.node.move)
                VariationMoveItem(
                    id = row.node.id, ply = plyOf(move.fenBefore), san = move.san,
                    quality = move.label?.let(GameLabels::quality), evaluation = evals[move.fenAfter]?.evaluation?.shortLabel(),
                    pending = isActive && move.label == null && move.fenAfter !in evals,
                    passed = move.passed, depth = row.depth, branch = row.branch,
                    current = isActive && row.node.id == b.model.currentId,
                    pendingLabel = stringResource(R.string.review_explore_pending),
                    passedLabel = stringResource(R.string.lesson_x_passed),
                )
            },
            onSelect = { nodeId ->
                if (!saving) updateSession(session.selectNode(b.anchor, nodeId))
            },
        )
    }
    if (exploring && activeBranch != null) activeBranch.current?.explanation?.let { explanation ->
        Text(coachText(explanation.short.text, null), color = ShahTheme.colors.textPrimary)
        if (explanation.rows.isNotEmpty() || explanation.lines.isNotEmpty()) {
            TextButton({ full = !full }) {
                Text(stringResource(if (full) R.string.cm_less else R.string.cm_more))
            }
            if (full) {
                val coach = TemplateCoach(if (arabic) io.miro.shah.core.coach.config.CoachLanguage.AR else io.miro.shah.core.coach.config.CoachLanguage.EN)
                for (row in explanation.rows) {
                    Text(row.kind.label(coach), style = ShahTheme.type.label, color = ShahTheme.colors.textSecondary)
                    for (sentence in row.sentences) {
                        Text(coachText(sentence.text, null), color = ShahTheme.colors.textPrimary)
                    }
                }
                for (verified in explanation.lines) {
                    TextButton({ shownLine = verified }) { Text(verified.title) }
                }
            }
        }
    }
    shownLine?.let { verified ->
        Dialog(onDismissRequest = { shownLine = null }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            RepertoirePage(verified.title, { shownLine = null }) {
                var step by remember(verified) { mutableIntStateOf(0) }
                val current = verified.steps.getOrNull(step - 1)
                val board = Position.fromFen(current?.fenAfter ?: verified.startFen)
                RepertoireBoard(board, line.side, current?.uci, enabled = false) {}
                current?.let {
                    Text(ltrIsolate(it.numbered), style = ShahTheme.type.titleSmall, color = ShahTheme.colors.textPrimary)
                    it.caption?.let { caption -> Text(caption, color = ShahTheme.colors.textSecondary) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm)) {
                    TextButton({ step-- }, enabled = step > 0) { Text(stringResource(R.string.review_nav_prev)) }
                    TextButton({ step++ }, enabled = step < verified.steps.size) { Text(stringResource(R.string.review_nav_next)) }
                }
            }
        }
    }
}
