package io.miro.shah.feature.report

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.miro.shah.R
import io.miro.shah.core.analysis.Phase
import io.miro.shah.core.chess.Move
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Side
import io.miro.shah.core.designsystem.ShahLayout
import io.miro.shah.core.designsystem.ShahShape
import io.miro.shah.core.designsystem.ShahSpace
import io.miro.shah.core.designsystem.ShahTheme
import io.miro.shah.core.designsystem.board.BoardBadge
import io.miro.shah.core.designsystem.board.BoardDecorations
import io.miro.shah.core.designsystem.board.BoardPosition
import io.miro.shah.core.designsystem.board.ChessBoard
import io.miro.shah.core.designsystem.MoveQuality
import io.miro.shah.core.designsystem.board.MoveQualityBadge
import io.miro.shah.core.designsystem.board.rememberChessBoardState
import io.miro.shah.core.designsystem.components.BannerKind
import io.miro.shah.core.designsystem.components.ButtonSize
import io.miro.shah.core.designsystem.components.ButtonVariant
import io.miro.shah.core.designsystem.components.CoachMessage
import io.miro.shah.core.designsystem.components.EmptyState
import io.miro.shah.core.designsystem.components.ErrorState
import io.miro.shah.core.designsystem.components.EvalGraph
import io.miro.shah.core.designsystem.components.InlineBanner
import io.miro.shah.core.designsystem.components.SectionHeader
import io.miro.shah.core.designsystem.components.ShahButton
import io.miro.shah.core.designsystem.components.ShahCard
import io.miro.shah.core.designsystem.components.ShahTopBar
import io.miro.shah.core.designsystem.components.SkeletonBlock
import io.miro.shah.core.designsystem.icons.ShahIcons
import io.miro.shah.core.designsystem.label
import io.miro.shah.core.designsystem.ltrIsolate
import io.miro.shah.feature.games.GameLabels
import io.miro.shah.feature.games.dayLabel
import io.miro.shah.feature.games.formatPercent
import io.miro.shah.feature.games.opponentName
import io.miro.shah.feature.games.outcomeWord
import io.miro.shah.feature.games.timeClassLabel
import io.miro.shah.feature.majlis.HomeLineText
import io.miro.shah.feature.me.phaseName
import io.miro.shah.feature.review.LabelSource
import io.miro.shah.feature.review.MoveLabel
import io.miro.shah.feature.review.ReviewGame
import io.miro.shah.feature.review.ReviewHeader
import io.miro.shah.feature.review.ReviewMoment
import io.miro.shah.feature.review.numberedMove
import io.miro.shah.feature.today.NoSanAction
import io.miro.shah.ui.common.InitialAvatar
import kotlin.math.roundToInt

/**
 * Game report (design-majlis `report`): Nadeem's summary, the evaluation graph with its phases, both accuracies, the
 * 10-class table (a row opens the first example), per-phase badges, key moments and two ways into the Review.
 * [openReview] is called with the ply to open at (0 = from the start).
 */
@Composable
fun ReportScreen(
    viewModel: ReportViewModel,
    openReview: (ply: Int) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    Column(modifier.fillMaxSize().background(ShahTheme.colors.bg)) {
        when (val s = state) {
            ReportUi.Loading -> { ReportBar(null, onBack); ReportLoading() }
            ReportUi.NotFound -> {
                ReportBar(null, onBack)
                ErrorState(
                    title = stringResource(R.string.review_not_found_title), body = stringResource(R.string.review_not_found_body),
                    onRetry = onBack, modifier = Modifier.fillMaxSize(),
                )
            }
            is ReportUi.Unreadable -> {
                ReportBar(s.header, onBack)
                if (s.corrupt) ErrorState(
                    title = stringResource(R.string.review_corrupt_title), body = stringResource(R.string.review_corrupt_body),
                    onRetry = onBack, modifier = Modifier.fillMaxSize(),
                ) else EmptyState(
                    icon = ShahIcons.Games, title = stringResource(R.string.review_no_moves_title),
                    body = stringResource(R.string.review_no_moves_body), modifier = Modifier.fillMaxSize(),
                )
            }
            is ReportUi.Ready -> {
                ReportBar(s.game.header, onBack)
                ReportBody(s, openReview, Modifier.weight(1f))
                ReportActions(s, openReview)
            }
        }
    }
}

@Composable
private fun ReportBar(header: ReviewHeader?, onBack: () -> Unit) {
    if (header == null) {
        ShahTopBar(title = stringResource(R.string.report_title), onBack = onBack)
        return
    }
    val sub = buildString {
        append(stringResource(R.string.review_vs, opponentName(header.opponent)))
        outcomeWord(header.outcome)?.let { append(" · ").append(it) }
        val tc = timeClassLabel(header.timeClass) + (GameLabels.timeControl(header.timeControl)?.let { " " + ltrIsolate(it) } ?: "")
        if (tc.isNotBlank()) append(" · ").append(tc)
        dayLabel(header.endTimeMs)?.takeIf { it.isNotBlank() }?.let { append(" · ").append(it) }
    }
    ShahTopBar(title = stringResource(R.string.report_title), subtitle = sub, onBack = onBack)
}

@Composable
private fun ReportLoading() {
    Column(Modifier.fillMaxWidth().padding(ShahLayout.screenPadding), verticalArrangement = Arrangement.spacedBy(ShahSpace.md)) {
        SkeletonBlock(width = 400.dp, height = 112.dp, modifier = Modifier.fillMaxWidth())
        SkeletonBlock(width = 400.dp, height = 96.dp, modifier = Modifier.fillMaxWidth())
        SkeletonBlock(width = 400.dp, height = 84.dp, modifier = Modifier.fillMaxWidth())
        SkeletonBlock(width = 400.dp, height = 240.dp, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun ReportBody(s: ReportUi.Ready, openReview: (Int) -> Unit, modifier: Modifier) {
    val game = s.game
    val r = s.report
    val pad = Modifier.padding(horizontal = ShahLayout.screenPadding)
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(ShahSpace.lg)) {
        Spacer(Modifier.height(ShahSpace.xs))
        Box(pad) { NadeemSummary(s) }
        if (game.hasEvals()) {
            Column(pad, verticalArrangement = Arrangement.spacedBy(ShahSpace.xs)) {
                val moments = game.moments.mapNotNull { m -> m.label?.let { m.ply to GameLabels.quality(it) } }.toMap()
                EvalGraph(
                    evaluations = game.evals,
                    keyMoments = moments,
                    onScrub = { openReview(it) },
                    onOpenMoves = { openReview(r.decisivePly ?: 0) },
                    stoppedAtMateLabel = stringResource(R.string.review_graph_stopped_mate),
                    stoppedLabel = stringResource(R.string.review_graph_stopped),
                    modifier = Modifier.fillMaxWidth().height(120.dp),
                )
                PhaseChapters(r.phases, game.plyCount)
            }
        }
        Row(pad.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ShahSpace.md)) {
            StatBox(stringResource(R.string.report_accuracy_you), r.myAccuracy, Modifier.weight(1f))
            StatBox(stringResource(R.string.report_accuracy_opponent, opponentName(game.header.opponent)), r.opponentAccuracy, Modifier.weight(1f))
        }
        if (r.hasLabels) {
            Box(pad) { ClassTable(r, game, openReview) }
            if (r.phases.isNotEmpty()) {
                SectionHeader(stringResource(R.string.report_phases))
                Box(pad) { PhaseTable(r, game) }
            }
        }
        if (r.moments.isNotEmpty()) {
            SectionHeader(stringResource(R.string.review_key_moments))
            MomentCards(game, r.moments, openReview)
        }
        if (game.labelSource == LabelSource.CHESSKEY) {
            Text(stringResource(R.string.review_labels_chesskey), pad, style = ShahTheme.type.caption, color = ShahTheme.colors.textSecondary)
        }
        Spacer(Modifier.height(ShahSpace.sm))
    }
}

/** Nadeem's «الخلاصة»: accuracy, then the decisive moment from a verified fact; honest when there is no analysis. */
@Composable
private fun NadeemSummary(s: ReportUi.Ready) {
    val game = s.game
    val r = s.report
    val text = buildString {
        r.myAccuracy?.roundToInt()?.let { append(stringResource(R.string.report_summary_accuracy, formatPercent(it))).append(' ') }
        val ply = r.decisivePly?.takeIf { s.decisiveText != null }
        when {
            ply != null -> {
                val p = game.plies[ply - 1]
                append(stringResource(R.string.review_summary_key_moment, ltrIsolate(numberedMove(p.fenBefore, p.san))))
                append(' ').append(HomeLineText.shortenMoveList(s.decisiveText.orEmpty()))
            }
            game.shahAnalysed && game.moments.none { it.mine && it.label?.isError == true } -> append(stringResource(R.string.review_summary_clean))
            game.labelSource == LabelSource.CHESSKEY ->
                append(game.plies.count { it.owner && it.label?.isError == true }.let { pluralStringResource(R.plurals.review_summary_chesskey, it, it) })
            !r.hasLabels -> append(stringResource(R.string.report_not_analysed))
            else -> append(stringResource(R.string.review_summary_none))
        }
    }.trim()
    CoachMessage(text = text, checkedByEngine = game.shahAnalysed, onSanClick = NoSanAction)
}

/** Opening / middlegame / endgame under the graph, as wide as each phase is long. */
@Composable
private fun PhaseChapters(phases: List<PhaseRow>, total: Int) {
    if (phases.isEmpty() || total <= 0) return
    Row(Modifier.fillMaxWidth()) {
        phases.forEach { p ->
            Text(
                phaseName(p.phase.name), Modifier.weight(p.plies.toFloat().coerceAtLeast(1f)),
                style = ShahTheme.type.caption, color = ShahTheme.colors.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun StatBox(label: String, value: Double?, modifier: Modifier) {
    ShahCard(modifier) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            if (value != null) Text(formatPercent(value, decimals = 1), style = ShahTheme.type.number, color = ShahTheme.colors.textPrimary)
            else Text("—", style = ShahTheme.type.number, color = ShahTheme.colors.textSecondary)
            Text(label, style = ShahTheme.type.bodySmall, color = ShahTheme.colors.textSecondary, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** All ten classes, both sides; a row with moves opens the review at its first example (his, else the opponent's). */
@Composable
private fun ClassTable(r: ReportModel, game: ReviewGame, openReview: (Int) -> Unit) {
    val c = ShahTheme.colors
    ShahCard(contentPadding = ShahSpace.none) {
        Row(Modifier.fillMaxWidth().padding(horizontal = ShahSpace.md, vertical = ShahSpace.sm), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.review_move_types), Modifier.weight(1f).semantics { heading() }, style = ShahTheme.type.titleSmall, color = c.textPrimary)
            ColumnHead(stringResource(R.string.review_you))
            ColumnHead(opponentName(game.header.opponent))
        }
        r.classes.forEach { row ->
            val target = row.target
            val name = GameLabels.quality(row.label).label()
            val cd = stringResource(R.string.report_row_cd_yours, name, row.mine, row.theirs)
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .then(if (target != null) Modifier.clickable(role = Role.Button, onClickLabel = stringResource(R.string.report_row_open)) { openReview(target) } else Modifier)
                    .semantics(mergeDescendants = true) { contentDescription = cd }
                    .padding(horizontal = ShahSpace.md),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MoveQualityBadge(GameLabels.quality(row.label))
                Spacer(Modifier.width(ShahSpace.md))
                Text(name, Modifier.weight(1f), style = ShahTheme.type.body, color = c.textPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Count(row.mine, strong = true)
                Count(row.theirs, strong = false)
            }
        }
        Text(stringResource(R.string.report_table_hint), Modifier.padding(ShahSpace.md), style = ShahTheme.type.caption, color = c.textSecondary)
    }
}

@Composable
private fun ColumnHead(text: String) {
    Text(text, Modifier.width(COUNT_WIDTH), style = ShahTheme.type.labelSmall, color = ShahTheme.colors.textSecondary, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun Count(n: Int, strong: Boolean) {
    Text(
        ltrIsolate(n.toString()), Modifier.width(COUNT_WIDTH).then(if (n == 0) Modifier.alpha(0.6f) else Modifier),
        style = ShahTheme.type.notation, textAlign = TextAlign.Center,
        color = if (strong && n > 0) ShahTheme.colors.textPrimary else ShahTheme.colors.textSecondary,
    )
}

private val COUNT_WIDTH = 64.dp

@Composable
private fun PhaseTable(r: ReportModel, game: ReviewGame) {
    val c = ShahTheme.colors
    ShahCard(contentPadding = ShahSpace.none) {
        Row(Modifier.fillMaxWidth().padding(horizontal = ShahSpace.md, vertical = ShahSpace.sm), verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.weight(1f))
            ColumnHead(stringResource(R.string.review_you))
            ColumnHead(opponentName(game.header.opponent))
        }
        r.phases.forEach { p ->
            val mine = p.mine?.let { GameLabels.quality(it).label() } ?: "—"
            val theirs = p.theirs?.let { GameLabels.quality(it).label() } ?: "—"
            val cd = stringResource(R.string.report_phase_cd_yours, phaseName(p.phase.name), mine, theirs)
            Row(
                Modifier.fillMaxWidth().heightIn(min = 52.dp).semantics(mergeDescendants = true) { contentDescription = cd }.padding(horizontal = ShahSpace.md),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(phaseName(p.phase.name), Modifier.weight(1f), style = ShahTheme.type.body, color = c.textPrimary)
                Box(Modifier.width(COUNT_WIDTH), contentAlignment = Alignment.Center) { p.mine?.let { MoveQualityBadge(GameLabels.quality(it)) } ?: Text("—", color = c.textSecondary) }
                Box(Modifier.width(COUNT_WIDTH), contentAlignment = Alignment.Center) { p.theirs?.let { MoveQualityBadge(GameLabels.quality(it)) } ?: Text("—", color = c.textSecondary) }
            }
        }
    }
}

@Composable
private fun MomentCards(game: ReviewGame, moments: List<ReviewMoment>, openReview: (Int) -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = ShahLayout.screenPadding),
        horizontalArrangement = Arrangement.spacedBy(ShahSpace.md),
    ) {
        moments.forEach { m -> MomentCard(game, m) { openReview(m.ply) } }
    }
}

@Composable
private fun MomentCard(game: ReviewGame, m: ReviewMoment, onClick: () -> Unit) {
    val c = ShahTheme.colors
    val p = game.plies[m.ply - 1]
    val move = numberedMove(p.fenBefore, p.san)
    val reason = momentReasonText(m)
    val quality = m.label?.let(GameLabels::quality)
    ShahCard(Modifier.width(280.dp), onClick = onClick) {
        Row(horizontalArrangement = Arrangement.spacedBy(ShahSpace.md)) {
            Box(Modifier.size(104.dp)) { MiniBoard(p.fenAfter, p.uci, quality) }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(ShahSpace.xs)) {
                quality?.let { Text(it.label(), style = ShahTheme.type.labelSmall, color = c.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                Text(ltrIsolate(move), style = ShahTheme.type.notation, color = c.textPrimary)
                Text(reason, style = ShahTheme.type.bodySmall, color = c.textSecondary, maxLines = 4, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun MiniBoard(fen: String, uci: String, quality: MoveQuality?) {
    val position = remember(fen) { runCatching { BoardPosition.fromPosition(Position.fromFen(fen)) }.getOrDefault(BoardPosition.Start) }
    val last = remember(uci) { Move.parse(uci) }
    val state = rememberChessBoardState(position, Side.WHITE, last)
    LaunchedEffect(position) { state.setPosition(position, last) }
    val decorations = remember(uci, quality) { BoardDecorations(badge = if (quality != null && last != null) BoardBadge(last.to, quality) else null) }
    ChessBoard(state, Modifier.fillMaxWidth(), decorations = decorations)
}

@Composable
private fun momentReasonText(m: ReviewMoment): String = io.miro.shah.feature.review.momentReason(m)

/** Two ways in: from the start, or at the decisive moment. */
@Composable
private fun ReportActions(s: ReportUi.Ready, openReview: (Int) -> Unit) {
    val decisive = s.report.decisivePly
    Column(Modifier.fillMaxWidth().background(ShahTheme.colors.surface)) {
        if (!s.report.hasLabels && s.game.labelSource == null) {
            InlineBanner(stringResource(R.string.review_not_analysed), Modifier.padding(horizontal = ShahLayout.screenPadding, vertical = ShahSpace.xs), kind = BannerKind.Info)
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = ShahLayout.screenPadding, vertical = ShahSpace.sm),
            horizontalArrangement = Arrangement.spacedBy(ShahSpace.md), verticalAlignment = Alignment.CenterVertically,
        ) {
            if (decisive != null) {
                ShahButton(stringResource(R.string.report_from_start), { openReview(0) }, variant = ButtonVariant.Secondary, size = ButtonSize.Large, fullWidth = true, modifier = Modifier.weight(0.8f))
                ShahButton(stringResource(R.string.report_from_decisive), { openReview(decisive) }, size = ButtonSize.Large, fullWidth = true, modifier = Modifier.weight(1.2f))
            } else {
                ShahButton(
                    stringResource(if (s.report.hasLabels) R.string.report_from_start else R.string.report_open_review),
                    { openReview(0) }, size = ButtonSize.Large, fullWidth = true,
                )
            }
        }
    }
}
