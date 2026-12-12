package io.miro.shah.feature.majlis

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import io.miro.shah.feature.coach.InlineCoach
import io.miro.shah.feature.learn.LessonExplanation
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.miro.shah.R
import io.miro.shah.core.chess.Move
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Side
import io.miro.shah.core.chess.Squares
import io.miro.shah.core.designsystem.ShahLayout
import io.miro.shah.core.designsystem.ShahSpace
import io.miro.shah.core.designsystem.ShahTheme
import io.miro.shah.core.designsystem.ArrowKind
import io.miro.shah.core.designsystem.board.BoardArrow
import io.miro.shah.core.designsystem.board.BoardBadge
import io.miro.shah.core.designsystem.board.BoardCircle
import io.miro.shah.core.designsystem.board.BoardDecorations
import io.miro.shah.core.designsystem.board.BoardPosition
import io.miro.shah.core.designsystem.board.ChessBoard
import io.miro.shah.core.designsystem.board.rememberChessBoardState
import io.miro.shah.core.designsystem.components.ButtonVariant
import io.miro.shah.core.designsystem.components.CoachLine
import io.miro.shah.core.designsystem.components.ErrorState
import io.miro.shah.core.designsystem.components.GameResultKind
import io.miro.shah.core.designsystem.components.GameRow
import io.miro.shah.core.designsystem.components.RailTile
import io.miro.shah.core.designsystem.components.ShahButton
import io.miro.shah.core.designsystem.components.ShahIconButton
import io.miro.shah.core.designsystem.components.SkeletonCard
import io.miro.shah.core.designsystem.components.StatusChip
import io.miro.shah.core.designsystem.formatGameCount
import io.miro.shah.core.designsystem.icons.ShahIcons
import io.miro.shah.core.designsystem.ltrIsolate
import io.miro.shah.core.designsystem.mqText
import io.miro.shah.feature.games.GameLabels
import io.miro.shah.feature.games.dayLabel
import io.miro.shah.feature.games.opponentName
import io.miro.shah.core.data.learning.NemesisRules
import io.miro.shah.feature.me.nemesisPrimaryPuzzleTheme
import io.miro.shah.feature.memory.patternName
import io.miro.shah.feature.today.hookText
import io.miro.shah.feature.today.isArabicUi
import io.miro.shah.feature.today.opponentLine
import io.miro.shah.feature.today.themeName
import io.miro.shah.feature.today.tr

/** Where the home's taps go (the shell wires them to routes). */
data class MajlisActions(
    val showWhy: (gameKey: String, ply: Int) -> Unit,
    val letMeTry: (gameKey: String, ply: Int) -> Unit,
    val playFrom: (fen: String, side: Side) -> Unit,
    val openGame: (gameKey: String) -> Unit,
    val allGames: () -> Unit,
    val openMe: () -> Unit,
    val search: () -> Unit,
    val board: () -> Unit,
    val pattern: (key: String) -> Unit,
    val review: () -> Unit,
    val puzzles: (theme: String?) -> Unit,
    val linkAccount: () -> Unit,
    val addGames: () -> Unit,
    val playEngine: () -> Unit,
    val sync: () -> Unit,
    val update: () -> Unit,
    val lesson: (lessonId: String) -> Unit,
    val repertoire: (() -> Unit)? = null,
    val repertoireDue: Int = 0,
    val faceNemesis: (patternKey: String) -> Unit = {},
    val masterGame: (gameId: String) -> Unit = {},
)

@Composable
fun MajlisScreen(
    viewModel: MajlisViewModel,
    actions: MajlisActions,
    updateNotes: (@Composable () -> Unit)? = null,
    progress: @Composable () -> Unit = {},
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val top by viewModel.top.collectAsStateWithLifecycle()
    LaunchedEffect(state) { if (state is MajlisUi.Ready) viewModel.markSeen() }
    Column(Modifier.fillMaxSize().background(ShahTheme.colors.bg)) {
        TopRow(top, actions)
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = ShahSpace.xl),
            verticalArrangement = Arrangement.spacedBy(ShahLayout.itemGap),
        ) {
            updateNotes?.let { Box(Modifier.padding(horizontal = ShahLayout.screenPadding)) { it() } }
            when (val s = state) {
                MajlisUi.Loading -> Column(Modifier.padding(ShahLayout.screenPadding), verticalArrangement = Arrangement.spacedBy(ShahSpace.md)) {
                    SkeletonCard(Modifier.fillMaxWidth()); SkeletonCard(Modifier.fillMaxWidth())
                }
                MajlisUi.Failed -> ErrorState(tr(R.string.majlis_error_title), tr(R.string.majlis_error_body), viewModel::retry,
                    Modifier.padding(ShahLayout.screenPadding))
                is MajlisUi.Welcome -> Welcome(s, actions)
                is MajlisUi.Preparing -> Preparing(s, actions)
                is MajlisUi.Ready -> Ready(s, actions)
            }
            // The coach and the next game lead the home; the skill summary follows them.
            progress()
        }
    }
}

// ------------------------------------------------------------------------------------------------ top bar

@Composable
private fun TopRow(top: MajlisTop, actions: MajlisActions) {
    val c = ShahTheme.colors
    Row(
        Modifier.fillMaxWidth().padding(horizontal = ShahLayout.screenPadding, vertical = ShahSpace.sm),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm),
    ) {
        val meCd = tr(R.string.majlis_me_cd)
        Box(
            Modifier.size(48.dp).clip(CircleShape).background(c.primaryContainer)
                .clickable(role = Role.Button, onClick = actions.openMe).semantics { contentDescription = meCd },
            contentAlignment = Alignment.Center,
        ) {
            val initial = top.username?.firstOrNull()?.uppercase()
            if (initial != null) Text(initial, style = ShahTheme.type.title, color = c.onPrimaryContainer,
                modifier = Modifier.clearAndSetSemantics {})
            else Icon(ShahIcons.Me, null, tint = c.onPrimaryContainer)
        }
        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm),
            verticalAlignment = Alignment.CenterVertically) {
            top.rating?.let { r ->
                StatusChip(ltrIsolate(r.toString()), icon = ShahIcons.Bolt, modifier = Modifier.semanticsRating(r))
            }
            when {
                top.updateAvailable -> StatusChip(tr(R.string.majlis_update), dotColor = c.accent, onClick = actions.update)
                top.newGame -> StatusChip(tr(R.string.majlis_new_game), dotColor = c.success, onClick = actions.sync)
                top.analysing -> StatusChip(tr(R.string.majlis_analysing), dotColor = c.accent, onClick = actions.sync)
                top.lastSyncMs != null -> StatusChip(tr(R.string.majlis_synced, agoLabel(top.lastSyncMs)), onClick = actions.sync)
                top.username != null -> StatusChip(tr(R.string.majlis_sync_now), onClick = actions.sync)
            }
        }
        ShahIconButton(ShahIcons.Search, tr(R.string.majlis_search_cd), actions.search)
        ShahIconButton(ShahIcons.AnalysisBoard, tr(R.string.majlis_board_cd), actions.board)
    }
}

@Composable
private fun Modifier.semanticsRating(r: Int): Modifier {
    val cd = tr(R.string.majlis_rating_cd, r)
    return this.semantics { contentDescription = cd }
}

@Composable
private fun agoLabel(ms: Long): String {
    val minutes = ((System.currentTimeMillis() - ms) / 60_000L).coerceAtLeast(0)
    return when {
        minutes < 2 -> tr(R.string.majlis_ago_now)
        minutes < 60 -> tr(R.string.majlis_ago_minutes, minutes.toInt())
        minutes < 24 * 60 -> tr(R.string.majlis_ago_hours, (minutes / 60).toInt())
        else -> dayLabel(ms) ?: ""
    }
}

// ------------------------------------------------------------------------------------------------ states

@Composable
private fun Welcome(s: MajlisUi.Welcome, actions: MajlisActions) {
    Column(Modifier.padding(horizontal = ShahLayout.screenPadding), verticalArrangement = Arrangement.spacedBy(ShahLayout.itemGap)) {
        CoachLine(AnnotatedString(tr(if (s.linked) R.string.majlis_welcome_syncing else R.string.majlis_welcome_line)), kicker = tr(R.string.majlis_nadeem))
        if (s.linked) LinearProgressIndicator(Modifier.fillMaxWidth())
        BoardPreview(Position.START_FEN, Side.WHITE, BoardDecorations.None)
        if (!s.linked) ShahButton(tr(R.string.majlis_link), actions.linkAccount, fullWidth = true)
        ShahButton(tr(R.string.majlis_add_games), actions.addGames, variant = if (s.linked) ButtonVariant.Primary else ButtonVariant.Secondary, fullWidth = true)
        ShahButton(tr(R.string.majlis_play_engine), actions.playEngine, variant = ButtonVariant.Ghost, fullWidth = true)
    }
    // Learning does not need an account or games.
    Rail(listOfNotNull(s.course?.let { Suggestion.Course(it) }), actions)
}

@Composable
private fun Preparing(s: MajlisUi.Preparing, actions: MajlisActions) {
    val p = s.progress
    Column(Modifier.padding(horizontal = ShahLayout.screenPadding), verticalArrangement = Arrangement.spacedBy(ShahLayout.itemGap)) {
        CoachLine(AnnotatedString(tr(R.string.majlis_preparing_line, p.analysed, p.games)), kicker = tr(R.string.majlis_nadeem))
        s.latest?.let { Text(metaLine(it, null), style = ShahTheme.type.bodySmall, color = ShahTheme.colors.textSecondary) }
        Box(contentAlignment = Alignment.BottomCenter) {
            BoardPreview(Position.START_FEN, Side.WHITE, BoardDecorations.None)
            LinearProgressIndicator(
                progress = { if (p.games == 0) 0f else p.analysed.toFloat() / p.games },
                modifier = Modifier.fillMaxWidth().padding(ShahSpace.md),
            )
        }
        if (p.failed > 0 && p.running == 0) Text(tr(R.string.majlis_preparing_failed), style = ShahTheme.type.bodySmall, color = ShahTheme.colors.warning)
        s.latest?.let { ShahButton(tr(R.string.majlis_review_game), { actions.openGame(it.key) }, variant = ButtonVariant.Secondary, fullWidth = true) }
    }
    Rail(s.suggestions, actions)
}

@Composable
private fun Ready(s: MajlisUi.Ready, actions: MajlisActions) {
    val m = s.moment
    Column(Modifier.padding(horizontal = ShahLayout.screenPadding), verticalArrangement = Arrangement.spacedBy(ShahSpace.md)) {
        CoachLine(nadeemLine(s.latest, m), kicker = tr(R.string.majlis_nadeem), maxLines = 5)
        Text(metaLine(s.latest, m?.moveNumber), style = ShahTheme.type.bodySmall, color = ShahTheme.colors.textSecondary)
    }
    if (m != null) {
        BoardPreview(m.fenAfter, m.moment.mySide, decorations(m), Modifier.padding(horizontal = ShahSpace.sm), lastMove = m.moment.playedUci)
        Column(Modifier.padding(horizontal = ShahLayout.screenPadding), verticalArrangement = Arrangement.spacedBy(ShahSpace.sm)) {
            val context = remember(m) { m.moment.recordedMove() }
            InlineCoach(m.moment.coachAttachment(context))
            LessonExplanation(context, isArabicUi())
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = ShahLayout.screenPadding),
            horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm), verticalAlignment = Alignment.CenterVertically,
        ) {
            ShahButton(tr(R.string.majlis_review_game), { actions.showWhy(m.key.gameKey, m.key.ply) }, Modifier.weight(1f))
            ShahButton(tr(R.string.majlis_let_me_try), { actions.letMeTry(m.key.gameKey, m.key.ply) }, Modifier.weight(1f), variant = ButtonVariant.Secondary)
            Box(
                Modifier.size(52.dp).clip(CircleShape).border(1.dp, ShahTheme.colors.outlineStrong, CircleShape)
                    .clickable(role = Role.Button, onClickLabel = tr(R.string.majlis_play_from_here)) { actions.playFrom(m.moment.fen, m.moment.mySide) }
                    .semantics { },
                contentAlignment = Alignment.Center,
            ) { Icon(ShahIcons.Play, tr(R.string.majlis_play_from_here), tint = ShahTheme.colors.textPrimary) }
        }
    } else {
        Row(Modifier.fillMaxWidth().padding(horizontal = ShahLayout.screenPadding), horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm)) {
            ShahButton(tr(R.string.majlis_review_game), { actions.openGame(s.latest.key) }, Modifier.weight(1f))
            ShahButton(tr(R.string.majlis_play_engine), actions.playEngine, Modifier.weight(1f), variant = ButtonVariant.Secondary)
        }
    }
    if (s.progress.running > 0) {
        Text(tr(R.string.majlis_still_analysing, s.progress.analysed, s.progress.games), style = ShahTheme.type.bodySmall,
            color = ShahTheme.colors.textSecondary, modifier = Modifier.padding(horizontal = ShahLayout.screenPadding))
    }
    Rail(s.suggestions, actions)
    Recent(s.recent, actions)
}

// ------------------------------------------------------------------------------------------------ pieces

@Composable
private fun BoardPreview(fen: String, side: Side, decorations: BoardDecorations, modifier: Modifier = Modifier, lastMove: String? = null) {
    val position = remember(fen) { runCatching { BoardPosition.fromPosition(Position.fromFen(fen)) }.getOrDefault(BoardPosition.Start) }
    val state = rememberChessBoardState(position, side, lastMove?.let(Move::parse))
    LaunchedEffect(position) { state.setPosition(position, lastMove?.let(Move::parse)) }
    ChessBoard(state, modifier.fillMaxWidth(), decorations = decorations)
}

private fun decorations(m: DecisiveMoment): BoardDecorations {
    val played = m.moment.playedUci?.let(Move::parse)
    val threat = m.threatUci?.let(Move::parse)
    val quality = m.label?.let(GameLabels::quality)
    val keys = m.keySquares.mapNotNull { runCatching { Squares.sq(it) }.getOrNull() }
    val pulse = threat?.to ?: keys.firstOrNull()
    return BoardDecorations(
        arrows = listOfNotNull(threat?.let { BoardArrow(it.from, it.to, ArrowKind.Threat) }),
        circles = keys.filter { it != pulse }.take(2).map { BoardCircle(it, ArrowKind.Threat) },
        badge = if (played != null && quality != null) BoardBadge(played.to, quality) else null,
        pulse = pulse,
    )
}

@Composable
private fun nadeemLine(g: HomeGame, m: DecisiveMoment?): AnnotatedString {
    val opp = g.opponent?.let { opponentName(it) } ?: tr(R.string.majlis_opponent_unknown)
    val first = tr(when (g.outcome) {
        Outcome.WIN -> R.string.majlis_line_win
        Outcome.LOSS -> R.string.majlis_line_loss
        Outcome.DRAW -> R.string.majlis_line_draw
        Outcome.UNKNOWN -> R.string.majlis_line_game
    }, opp)
    val c = ShahTheme.colors
    return buildAnnotatedString {
        append(first)
        append("\n")
        if (m == null) { append(tr(R.string.majlis_line_clean)); return@buildAnnotatedString }
        if (m.moment.playedSan == null) {
            append(tr(R.string.majlis_line_position))
            return@buildAnnotatedString
        }
        val move = ltrIsolate(m.moveNumber.toString())
        val reason = HomeLineText.shortenMoveList(m.nadeemShort ?: hookText(m.moment.hook))
        val template = tr(if (g.outcome == Outcome.WIN) R.string.majlis_line_costliest else R.string.majlis_line_turned, "\u0000", reason)
        val parts = template.split("\u0000")
        append(parts.first())
        withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = m.label?.let { c.mqText(GameLabels.quality(it)) } ?: c.textPrimary)) {
            append(tr(R.string.majlis_move_n, move))
        }
        if (parts.size > 1) append(parts[1])
    }
}

@Composable
private fun metaLine(g: HomeGame, moveNumber: Int?): String = listOfNotNull(
    dayLabel(g.endMs),
    g.opponent?.let { opponentLine(it, g.opponentRating) },
    GameLabels.timeControl(g.timeControl)?.let(::ltrIsolate),
    // No-break space keeps "move 5" together when the line wraps at large font sizes (wave9 check D3).
    moveNumber?.let { tr(R.string.majlis_move_n, ltrIsolate(it.toString())).replace(' ', Char(0x00A0)) },
).joinToString(" · ")

@Composable
private fun Rail(items: List<Suggestion>, actions: MajlisActions) {
    if (items.isEmpty() && actions.repertoire == null) return
    val arabic = isArabicUi()
    Text(tr(R.string.majlis_rail_title), style = ShahTheme.type.title, color = ShahTheme.colors.textPrimary,
        modifier = Modifier.padding(horizontal = ShahLayout.screenPadding).padding(top = ShahSpace.md).semantics { heading() })
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = ShahLayout.screenPadding),
        horizontalArrangement = Arrangement.spacedBy(ShahSpace.md),
    ) {
        actions.repertoire?.let { open ->
            RailTile(title = tr(R.string.rep_title), subtitle = androidx.compose.ui.res.stringResource(R.string.rep_due, actions.repertoireDue),
                onClick = open, icon = ShahIcons.Branch)
        }
        items.forEach { s ->
            when (s) {
                is Suggestion.Course -> RailTile(
                    title = s.next.lesson.get(arabic), onClick = { actions.lesson(s.next.lessonId) },
                    kicker = tr(if (s.next.started) R.string.majlis_tile_course_resume else R.string.majlis_tile_course),
                    subtitle = tr(R.string.majlis_tile_course_sub, s.next.course.get(arabic), s.next.number, s.next.total),
                    icon = ShahIcons.BookOpen,
                )
                is Suggestion.Nemesis -> {
                    val powerFraction = ltrIsolate(
                        androidx.compose.ui.res.stringResource(
                            R.string.nemesis_power_fraction,
                            s.state.power.toString(),
                            NemesisRules.MAX_POWER.toString(),
                        ),
                    )
                    val nextAction = MajlisLogic.nemesisNextAction(s.state)
                    val theme = nemesisPrimaryPuzzleTheme(s.state)
                    val subtitle = when (nextAction) {
                        NemesisRailAction.FACE_BOT -> tr(R.string.nemesis_rail_face_sub)
                        NemesisRailAction.SOLVE_PUZZLE -> tr(R.string.nemesis_rail_puzzle_sub)
                        NemesisRailAction.VIEW_PATTERN -> tr(R.string.nemesis_rail_real_sub)
                    }
                    RailTile(
                        title = patternName(s.state.patternKey),
                        onClick = {
                            when (nextAction) {
                                NemesisRailAction.FACE_BOT -> actions.faceNemesis(s.state.patternKey)
                                NemesisRailAction.SOLVE_PUZZLE ->
                                    if (theme != null) actions.puzzles(theme) else actions.faceNemesis(s.state.patternKey)
                                NemesisRailAction.VIEW_PATTERN -> actions.pattern(s.state.patternKey)
                            }
                        },
                        kicker = tr(R.string.nemesis_rail_kicker, powerFraction),
                        subtitle = subtitle,
                        icon = ShahIcons.Knight,
                    )
                }
                is Suggestion.Pattern -> RailTile(
                    title = patternName(s.key), onClick = { actions.pattern(s.key) }, kicker = tr(R.string.majlis_tile_pattern),
                    subtitle = tr(R.string.majlis_tile_pattern_sub, formatGameCount(s.games)), icon = ShahIcons.KeyMoment,
                )
                is Suggestion.MasterGamePick -> RailTile(
                    title = if (arabic) s.recommended.game.titleAr else s.recommended.game.titleEn,
                    onClick = { actions.masterGame(s.recommended.game.id) },
                    kicker = tr(R.string.mg_majlis_kicker),
                    subtitle = tr(
                        R.string.mg_majlis_sub,
                        ltrIsolate("${s.recommended.game.white} – ${s.recommended.game.black}"),
                        ltrIsolate(s.recommended.game.year.toString()),
                    ),
                    icon = ShahIcons.CrownDome,
                )
                is Suggestion.NextMoment -> RailTile(
                    title = s.moment.opponent?.let { opponentLine(it, s.moment.opponentRating) } ?: tr(R.string.majlis_tile_moment_title),
                    onClick = { actions.letMeTry(s.moment.key.gameKey, s.moment.key.ply) }, kicker = tr(R.string.majlis_tile_moment),
                    subtitle = hookText(s.moment.hook),
                    board = remember(s.moment.fen) { runCatching { BoardPosition.fromPosition(Position.fromFen(s.moment.fen)) }.getOrNull() },
                )
                is Suggestion.Review -> RailTile(
                    title = tr(R.string.practice_title), onClick = actions.review, kicker = tr(R.string.majlis_tile_review),
                    subtitle = tr(if (s.due) R.string.majlis_tile_review_due else R.string.majlis_tile_review_ahead), icon = ShahIcons.Replay,
                )
                is Suggestion.Puzzles -> RailTile(
                    title = s.theme?.let { themeName(it) } ?: tr(R.string.majlis_tile_puzzles_title), onClick = { actions.puzzles(s.theme) },
                    kicker = tr(R.string.majlis_tile_puzzles), subtitle = tr(R.string.majlis_tile_puzzles_sub), icon = ShahIcons.Hint,
                )
                Suggestion.Board -> RailTile(
                    title = tr(R.string.majlis_board_cd), onClick = actions.board, kicker = tr(R.string.majlis_tile_board),
                    subtitle = tr(R.string.majlis_tile_board_sub), icon = ShahIcons.AnalysisBoard,
                )
            }
        }
        Spacer(Modifier.width(ShahSpace.xs))
    }
}

@Composable
private fun Recent(games: List<HomeGame>, actions: MajlisActions) {
    if (games.isEmpty()) return
    Row(Modifier.fillMaxWidth().padding(horizontal = ShahLayout.screenPadding).padding(top = ShahSpace.md), verticalAlignment = Alignment.CenterVertically) {
        Text(tr(R.string.majlis_recent), style = ShahTheme.type.title, color = ShahTheme.colors.textPrimary,
            modifier = Modifier.weight(1f).semantics { heading() })
        ShahButton(tr(R.string.majlis_all), actions.allGames, variant = ButtonVariant.Ghost)
    }
    Column(Modifier.padding(horizontal = ShahLayout.screenPadding).heightIn(min = 0.dp), verticalArrangement = Arrangement.spacedBy(ShahSpace.sm)) {
        games.forEach { g ->
            val opp = g.opponent?.let { opponentName(it) + (g.opponentRating?.let { r -> " " + ltrIsolate("($r)") } ?: "") }
                ?: tr(R.string.majlis_opponent_unknown)
            GameRow(
                title = tr(when (g.outcome) {
                    Outcome.WIN -> R.string.majlis_row_win; Outcome.LOSS -> R.string.majlis_row_loss
                    Outcome.DRAW -> R.string.majlis_row_draw; Outcome.UNKNOWN -> R.string.majlis_row_game
                }, opp),
                subtitle = listOfNotNull(g.opening, GameLabels.timeControl(g.timeControl)?.let(::ltrIsolate), dayLabel(g.endMs)).joinToString(" · "),
                result = when (g.outcome) {
                    Outcome.WIN -> GameResultKind.Win; Outcome.LOSS -> GameResultKind.Loss
                    Outcome.DRAW -> GameResultKind.Draw; Outcome.UNKNOWN -> GameResultKind.Unknown
                },
                onClick = { actions.openGame(g.key) },
                trailing = g.accuracy?.let { ltrIsolate(String.format(java.util.Locale.ROOT, "%.1f", it)) },
            )
        }
    }
}

