package io.miro.shah.feature.majlis

import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.miro.shah.R
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Side
import io.miro.shah.core.data.learning.NemesisRules
import io.miro.shah.core.data.profile.OpeningRecord
import io.miro.shah.core.designsystem.ShahLayout
import io.miro.shah.core.designsystem.ShahShape
import io.miro.shah.core.designsystem.ShahSpace
import io.miro.shah.core.designsystem.ShahTheme
import io.miro.shah.core.designsystem.board.BoardPosition
import io.miro.shah.core.designsystem.board.ChessBoard
import io.miro.shah.core.designsystem.board.ChessBoardState
import io.miro.shah.core.designsystem.components.ButtonSize
import io.miro.shah.core.designsystem.components.ButtonVariant
import io.miro.shah.core.designsystem.components.ChipRow
import io.miro.shah.core.designsystem.components.CoachLine
import io.miro.shah.feature.coach.InlineCoach
import io.miro.shah.core.designsystem.components.ErrorState
import io.miro.shah.core.designsystem.components.GameResultKind
import io.miro.shah.core.designsystem.components.GameRow
import io.miro.shah.core.designsystem.components.ShahButton
import io.miro.shah.core.designsystem.components.ShahCard
import io.miro.shah.core.designsystem.components.ShahFilterChip
import io.miro.shah.core.designsystem.components.ShahSuggestionChip
import io.miro.shah.core.designsystem.components.SkeletonBlock
import io.miro.shah.core.designsystem.components.SkeletonCard
import io.miro.shah.core.designsystem.formatGameCount
import io.miro.shah.core.designsystem.icons.ShahIcons
import io.miro.shah.core.designsystem.ltrIsolate
import io.miro.shah.feature.games.GameLabels
import io.miro.shah.feature.games.dayLabel
import io.miro.shah.feature.games.formatPercent
import io.miro.shah.feature.games.opponentName
import io.miro.shah.feature.memory.patternName
import io.miro.shah.feature.play.PlaySettings
import io.miro.shah.feature.today.MomentKey
import io.miro.shah.feature.today.TrainingMoment
import io.miro.shah.feature.today.hookText
import io.miro.shah.feature.today.opponentLine
import io.miro.shah.feature.today.themeName
import io.miro.shah.feature.today.tr
import kotlin.math.roundToInt

/*
 * The hub roots of Navigation v2 (العب · تعلّم · افتتاحيات), wave 11, after the «المجلس» renders (learn-*, play-*,
 * explorer-*): a large title, Nadeem's line about this hub, then sections of cards with one purpose each. Cards open
 * features Shah already has; bot personas, explorer arrows, repertoire and prep from the renders are later roadmap
 * items and are not faked here (the course ladder lives in feature/learn). Nothing on a hub counts down, caps or
 * schedules.
 */

data class LearnActions(
    val openMoment: (MomentKey) -> Unit,
    val review: () -> Unit,
    val pattern: (String) -> Unit,
    val puzzles: (theme: String?) -> Unit,
    val memory: () -> Unit,
    val addGames: () -> Unit,
)

data class PlayActions(
    val playLevel: (Int) -> Unit,
    /** Play on from a position at the strength picked on the hub. */
    val playFrom: (fen: String, level: Int) -> Unit,
    val puzzles: (theme: String?) -> Unit,
    val openGame: (String) -> Unit,
    val addGames: () -> Unit,
    val playNemesis: (patternKey: String) -> Unit = {},
)

data class OpeningsActions(
    val openGames: (opening: String, color: String) -> Unit,
    val board: () -> Unit,
    val importGames: () -> Unit,
)

// ------------------------------------------------------------------------------------------------ frame

@Composable
private fun HubFrame(
    title: String, vm: HubsViewModel, onBack: (() -> Unit)? = null, content: @Composable ColumnScope.(HubFacts) -> Unit,
) {
    val state by vm.state.collectAsStateWithLifecycle()
    Column(
        Modifier.fillMaxSize().background(ShahTheme.colors.bg).verticalScroll(rememberScrollState())
            .padding(top = ShahSpace.lg, bottom = ShahSpace.xl),
        verticalArrangement = Arrangement.spacedBy(ShahLayout.itemGap),
    ) {
        if (onBack != null) io.miro.shah.core.designsystem.components.ShahTopBar(title, onBack = onBack)
        else Text(title, style = ShahTheme.type.headline, color = ShahTheme.colors.textPrimary,
            modifier = Modifier.padding(horizontal = ShahLayout.screenPadding).semantics { heading() })
        when (val s = state) {
            // The shape of the page to come: Nadeem's bubble, then two cards.
            HubsUi.Loading -> Column(Modifier.padding(horizontal = ShahLayout.screenPadding), verticalArrangement = Arrangement.spacedBy(ShahSpace.md)) {
                Row(horizontalArrangement = Arrangement.spacedBy(ShahSpace.md), verticalAlignment = Alignment.Top) {
                    SkeletonBlock(54.dp, 54.dp, shape = CircleShape)
                    SkeletonCard(Modifier.weight(1f))
                }
                SkeletonCard(Modifier.fillMaxWidth()); SkeletonCard(Modifier.fillMaxWidth())
            }
            HubsUi.Failed -> ErrorState(tr(R.string.hub_error_title), tr(R.string.hub_error_body), vm::retry,
                Modifier.padding(ShahLayout.screenPadding))
            is HubsUi.Ready -> content(s.facts)
        }
    }
}

/** Nadeem's line on a hub, with an optional "Ask Nadeem" reply under the bubble. */
@Composable
private fun HubNadeem(text: AnnotatedString, kicker: String, question: String? = null) {
    Column(Modifier.padding(horizontal = ShahLayout.screenPadding), verticalArrangement = Arrangement.spacedBy(ShahSpace.xs)) {
        CoachLine(text, kicker = kicker, maxLines = 6)
        if (question != null) {
            // Under the bubble: avatar (54) + gap (10).
            Column(Modifier.padding(start = 64.dp)) {
                InlineCoach(null, question = question, label = tr(R.string.hub_ask_nadeem))
            }
        }
    }
}

@Composable
private fun HubSection(text: String) {
    Text(text, style = ShahTheme.type.title, color = ShahTheme.colors.textPrimary,
        modifier = Modifier.padding(horizontal = ShahLayout.screenPadding).padding(top = ShahSpace.md).semantics { heading() })
}

/** Bold the given parts of [text] (names, numbers) the way the renders do. */
private fun emphasis(text: String, vararg parts: String): AnnotatedString = buildAnnotatedString {
    append(text)
    parts.filter { it.isNotBlank() }.forEach { p ->
        val i = text.indexOf(p)
        if (i >= 0) addStyle(SpanStyle(fontWeight = FontWeight.Bold), i, i + p.length)
    }
}

/**
 * A full-width hub card with one purpose: an 84dp mini board (or a 56dp icon tile) at the start, kicker, title,
 * subtitle, an optional extra slot, and a chevron at the end. The whole card is one button; the board is decorative.
 */
@Composable
private fun HubCard(
    title: String,
    onClick: () -> Unit,
    kicker: String? = null,
    subtitle: String? = null,
    meta: String? = null,
    board: BoardPosition? = null,
    orientation: Side = Side.WHITE,
    icon: ImageVector? = null,
    iconTint: Boolean = false,
    extra: (@Composable () -> Unit)? = null,
) {
    val c = ShahTheme.colors
    Box(Modifier.padding(horizontal = ShahLayout.screenPadding)) {
        ShahCard(Modifier.fillMaxWidth().border(1.dp, c.outline, ShahShape.card), onClick = onClick) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(ShahSpace.md)) {
                when {
                    board != null -> Box(Modifier.size(ShahLayout.railTileBoard)) {
                        val state = remember(board, orientation) { ChessBoardState(board, orientation) }
                        ChessBoard(state, Modifier.size(ShahLayout.railTileBoard).clearAndSetSemantics {}, inset = true)
                        Box(Modifier.matchParentSize().pointerInput(Unit) {})
                    }
                    icon != null -> Box(
                        Modifier.size(56.dp).clip(RoundedCornerShape(ShahSpace.md))
                            .background(if (iconTint) c.dangerContainer else c.primaryContainer),
                        contentAlignment = Alignment.Center,
                    ) { Icon(icon, null, tint = if (iconTint) c.onDangerContainer else c.onPrimaryContainer, modifier = Modifier.size(28.dp)) }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    if (kicker != null) Text(kicker, style = ShahTheme.type.caption.copy(fontWeight = FontWeight.Bold), color = c.primary,
                        maxLines = if (LocalDensity.current.fontScale > 1f) Int.MAX_VALUE else 1, overflow = TextOverflow.Ellipsis)
                    Text(title, style = ShahTheme.type.titleSmall.copy(fontWeight = FontWeight.Bold), color = c.textPrimary,
                        maxLines = if (LocalDensity.current.fontScale > 1f) Int.MAX_VALUE else 2, overflow = TextOverflow.Ellipsis)
                    if (meta != null) Text(meta, style = ShahTheme.type.bodySmall, color = c.textSecondary)
                    // Hub copy is short; at large font sizes it wraps rather than being cut mid-sentence.
                    if (subtitle != null) Text(subtitle, style = ShahTheme.type.bodySmall, color = c.textSecondary)
                    extra?.invoke()
                }
                Icon(ShahIcons.ChevronEnd, null, tint = c.textSecondary)
            }
        }
    }
}

private fun boardOf(fen: String): BoardPosition? = runCatching { BoardPosition.fromPosition(Position.fromFen(fen)) }.getOrNull()

@Composable
private fun momentMeta(m: TrainingMoment): String = listOfNotNull(
    m.opponent?.let { opponentLine(it, m.opponentRating) },
    tr(R.string.majlis_move_n, ltrIsolate(m.moveNumber.toString())).replace(' ', Char(0x00A0)),
).joinToString(" · ")

@Composable
private fun AddGamesCard(subtitle: String, onClick: () -> Unit) = HubCard(
    title = tr(R.string.hub_add_games_title), onClick = onClick, subtitle = subtitle, icon = ShahIcons.Plus,
)

@Composable
private fun PuzzlesCard(onPuzzles: (String?) -> Unit) = HubCard(
    title = tr(R.string.hub_puzzles_level), onClick = { onPuzzles(null) }, subtitle = tr(R.string.hub_puzzles_level_sub), icon = ShahIcons.Hint,
)

// ------------------------------------------------------------------------------------------------ Learn

@Composable
fun GamePracticeHub(
    vm: HubsViewModel,
    actions: LearnActions,
    back: () -> Unit,
) = HubFrame(tr(R.string.hub_section_from_games), vm, onBack = back) { f ->
    val line = HubsLogic.learnLine(f)
    val text = when (line) {
        is LearnLine.Pattern -> {
            val name = patternName(line.key)
            val games = formatGameCount(line.games)
            emphasis(tr(R.string.hub_learn_line_pattern, name, games), name, games)
        }
        LearnLine.Moments -> AnnotatedString(tr(R.string.hub_learn_line_moments))
        LearnLine.Ready -> AnnotatedString(tr(R.string.hub_learn_line_ready))
        is LearnLine.Reading -> AnnotatedString(tr(R.string.hub_learn_line_reading, line.analysed, line.games))
        LearnLine.NoGames -> AnnotatedString(tr(R.string.hub_learn_line_empty))
    }
    val askPrompt = tr(R.string.hub_ask_learn_prompt)
    HubNadeem(text, tr(R.string.hub_learn_kicker), question = askPrompt.takeIf { f.hasGames })

    if (f.hasGames) {
        val moment = f.nextMoments.firstOrNull() ?: f.decisive
        if (moment != null) HubCard(
            title = tr(R.string.hub_learn_moments), onClick = { actions.openMoment(moment.key) },
            kicker = tr(R.string.hub_moment_kicker), meta = momentMeta(moment), subtitle = hookText(moment.hook),
            board = remember(moment.fen) { boardOf(moment.fen) }, orientation = moment.mySide,
        )
        f.pattern?.let { (key, games) ->
            val theme = f.patternTheme
            HubCard(
                title = patternName(key), onClick = { actions.pattern(key) }, kicker = tr(R.string.hub_pattern_kicker),
                subtitle = tr(R.string.hub_pattern_sub, formatGameCount(games)), icon = ShahIcons.KeyMoment, iconTint = true,
                extra = theme?.let { t ->
                    @Composable {
                        ShahButton(tr(R.string.hub_pattern_puzzles), { actions.puzzles(t) }, variant = ButtonVariant.Secondary,
                            size = ButtonSize.Small, modifier = Modifier.padding(top = ShahSpace.xs))
                    }
                },
            )
        }
        if (f.hasCards) HubCard(
            title = tr(R.string.practice_title), onClick = actions.review, kicker = tr(R.string.hub_review_kicker),
            subtitle = tr(if (f.dueNow) R.string.majlis_tile_review_due else R.string.majlis_tile_review_ahead), icon = ShahIcons.Replay,
        )
        HubCard(title = tr(R.string.hub_learn_memory), onClick = actions.memory, subtitle = tr(R.string.hub_learn_memory_sub), icon = ShahIcons.Coach)
    } else {
        AddGamesCard(tr(R.string.hub_add_games_sub), actions.addGames)
    }

    HubSection(tr(R.string.hub_play_puzzles))
    PuzzlesCard(actions.puzzles)
    Text(tr(R.string.hub_puzzles_themes), style = ShahTheme.type.labelSmall, color = ShahTheme.colors.textSecondary,
        modifier = Modifier.padding(horizontal = ShahLayout.screenPadding))
    ChipRow {
        HubsLogic.themes(f).forEach { t -> ShahSuggestionChip(themeName(t), { actions.puzzles(t) }) }
    }

}

// ------------------------------------------------------------------------------------------------ Play

@Composable
fun PlayHub(vm: HubsViewModel, actions: PlayActions, shadows: @Composable () -> Unit = {}, progress: @Composable () -> Unit = {}) = HubFrame(tr(R.string.tab_play), vm) { f ->
    val text = when (val line = HubsLogic.playLine(f)) {
        is PlayLine.Rematch -> {
            val opp = line.opponent?.let { ltrIsolate(opponentName(it)) } ?: tr(R.string.majlis_opponent_unknown)
            val move = ltrIsolate(line.moveNumber.toString())
            emphasis(tr(R.string.hub_play_line_rematch, opp, move), opp, move)
        }
        is PlayLine.Level -> {
            val r = ltrIsolate(line.rating.toString()); val e = ltrIsolate(line.engineRating.toString())
            emphasis(tr(R.string.hub_play_line_level, r, e), r, e)
        }
        PlayLine.Start -> AnnotatedString(tr(R.string.hub_play_line_start))
    }
    HubNadeem(text, tr(R.string.hub_play_kicker))

    // Engine game: quick strength picks around his rating; colour and clock are chosen on the next screen.
    val suggested = remember(f.rating) { HubsLogic.levelFor(f.rating) }
    var level by rememberSaveable(suggested) { mutableIntStateOf(suggested) }
    Box(Modifier.padding(horizontal = ShahLayout.screenPadding)) {
        ShahCard(Modifier.fillMaxWidth().border(1.dp, ShahTheme.colors.outline, ShahShape.card)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(ShahSpace.md)) {
                Box(Modifier.size(56.dp).clip(RoundedCornerShape(ShahSpace.md)).background(ShahTheme.colors.primaryContainer),
                    contentAlignment = Alignment.Center) {
                    Icon(ShahIcons.Knight, null, tint = ShahTheme.colors.onPrimaryContainer, modifier = Modifier.size(28.dp))
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(tr(R.string.hub_play_engine), style = ShahTheme.type.titleSmall.copy(fontWeight = FontWeight.Bold), color = ShahTheme.colors.textPrimary)
                    Text(tr(R.string.hub_play_engine_pick), style = ShahTheme.type.bodySmall, color = ShahTheme.colors.textSecondary)
                }
            }
        }
    }
    // Four chips wrap onto a second line at large font sizes instead of hiding one off the edge.
    @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
    androidx.compose.foundation.layout.FlowRow(
        Modifier.padding(horizontal = ShahLayout.screenPadding),
        horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm), verticalArrangement = Arrangement.spacedBy(ShahSpace.sm),
    ) {
        HubsLogic.levelsAround(suggested).forEach { l ->
            val rating = PlaySettings(level = l).approximateRating
            val cd = tr(R.string.hub_play_level_cd, rating)
            ShahFilterChip(ltrIsolate(tr(R.string.hub_play_level_chip, rating)), l == level, { level = l },
                Modifier.semantics { contentDescription = cd })
        }
    }
    // The "~" sits inside the LTR isolate, or RTL would draw it after the number ("1000~").
    ShahButton(tr(R.string.hub_play_start, ltrIsolate(tr(R.string.hub_play_level_chip, PlaySettings(level = level).approximateRating))),
        { actions.playLevel(level) },
        Modifier.padding(horizontal = ShahLayout.screenPadding), icon = ShahIcons.Play, fullWidth = true)

    if (f.activeNemeses.isNotEmpty()) {
        val topNemesis = f.activeNemeses.first()
        val powerFraction = ltrIsolate(
            androidx.compose.ui.res.stringResource(
                R.string.nemesis_power_fraction,
                topNemesis.power.toString(),
                NemesisRules.MAX_POWER.toString(),
            ),
        )
        HubSection(tr(R.string.nemesis_play_section))
        HubCard(
            title = patternName(topNemesis.patternKey),
            onClick = { actions.playNemesis(topNemesis.patternKey) },
            kicker = tr(R.string.nemesis_rail_kicker, powerFraction),
            subtitle = tr(R.string.nemesis_play_section_sub),
            icon = ShahIcons.Knight,
            iconTint = true,
            extra = {
                ShahButton(
                    text = tr(R.string.nemesis_action_face),
                    onClick = { actions.playNemesis(topNemesis.patternKey) },
                    variant = ButtonVariant.Primary,
                    size = ButtonSize.Small,
                    modifier = Modifier.padding(top = ShahSpace.xs),
                )
            },
        )
    }

    shadows()

    HubSection(tr(R.string.hub_section_purpose))
    if (!f.hasGames) {
        AddGamesCard(tr(R.string.hub_purpose_empty_sub), actions.addGames)
    } else {
        HubsLogic.rematches(f).forEach { m ->
            HubCard(
                title = m.opponent?.let { opponentLine(it, m.opponentRating) } ?: tr(R.string.majlis_tile_moment_title),
                onClick = { actions.playFrom(m.fen, level) },
                kicker = tr(R.string.hub_rematch_kicker, ltrIsolate(m.moveNumber.toString())),
                subtitle = tr(R.string.hub_rematch_sub), board = remember(m.fen) { boardOf(m.fen) }, orientation = m.mySide,
            )
        }
        val theme = f.patternTheme
        f.pattern?.let { (key, _) ->
            if (theme != null) HubCard(
                title = patternName(key), onClick = { actions.puzzles(theme) }, kicker = tr(R.string.hub_pattern_kicker),
                subtitle = tr(R.string.hub_pattern_play_sub), icon = ShahIcons.KeyMoment, iconTint = true,
            )
        }
    }
    PuzzlesCard(actions.puzzles)
    progress()

    if (f.practiceGames.isNotEmpty()) {
        HubSection(tr(R.string.hub_section_practice_games))
        Column(Modifier.padding(horizontal = ShahLayout.screenPadding), verticalArrangement = Arrangement.spacedBy(ShahSpace.sm)) {
            f.practiceGames.forEach { g ->
                val opp = g.opponent?.let { opponentName(it) } ?: tr(R.string.majlis_opponent_unknown)
                GameRow(
                    title = tr(when (g.outcome) {
                        Outcome.WIN -> R.string.majlis_row_win; Outcome.LOSS -> R.string.majlis_row_loss
                        Outcome.DRAW -> R.string.majlis_row_draw; Outcome.UNKNOWN -> R.string.majlis_row_game
                    }, ltrIsolate(opp)),
                    subtitle = listOfNotNull(GameLabels.timeControl(g.timeControl)?.let(::ltrIsolate), dayLabel(g.endMs)).joinToString(" · "),
                    result = when (g.outcome) {
                        Outcome.WIN -> GameResultKind.Win; Outcome.LOSS -> GameResultKind.Loss
                        Outcome.DRAW -> GameResultKind.Draw; Outcome.UNKNOWN -> GameResultKind.Unknown
                    },
                    onClick = { actions.openGame(g.key) },
                    trailing = g.accuracy?.let { formatPercent(it, decimals = 1) },
                )
            }
        }
    }
}

// ------------------------------------------------------------------------------------------------ Openings

@Composable
fun OpeningsHub(
    vm: HubsViewModel,
    actions: OpeningsActions,
    openingLibrary: @Composable () -> Unit,
    onBack: (() -> Unit)? = null,
    progress: @Composable () -> Unit = {},
) = HubFrame(tr(R.string.tab_openings), vm, onBack = onBack) { f ->
    val line = HubsLogic.openingsLine(f.openingsWhite, f.openingsBlack)
    val focus = when (line) { is OpeningsLine.Hardest -> line.record; is OpeningsLine.Most -> line.record; OpeningsLine.Empty -> null }
    val text = when (line) {
        is OpeningsLine.Hardest -> {
            val r = line.record
            val name = ltrIsolate(r.name)
            val pct = ltrIsolate((r.score * 100).roundToInt().toString())
            val games = formatGameCount(r.games)
            emphasis(tr(R.string.hub_open_line_hardest, name, asColor(r.color), pct, games), name)
        }
        is OpeningsLine.Most -> {
            val r = line.record
            val name = ltrIsolate(r.name)
            emphasis(tr(R.string.hub_open_line_most, name, asColor(r.color), formatGameCount(r.games)), name)
        }
        OpeningsLine.Empty -> AnnotatedString(tr(if (f.hasGames) R.string.hub_open_line_unnamed else R.string.hub_open_line_empty))
    }
    // The offline coach answers from his own record in the opening (and the analysed games); with a key the chat uses the AI.
    val askPrompt = focus?.let { tr(R.string.hub_ask_open_prompt, ltrIsolate(it.name), asColor(it.color)) }
    HubNadeem(text, tr(R.string.hub_open_kicker), question = askPrompt)

    openingLibrary()
    progress()
    if (line == OpeningsLine.Empty) {
        HubCard(title = tr(R.string.hub_open_empty_title), onClick = actions.importGames, subtitle = tr(R.string.hub_open_empty_sub),
            icon = ShahIcons.Branch)
    } else {
        listOf("white" to f.openingsWhite, "black" to f.openingsBlack).forEach { (color, list) ->
            if (list.isEmpty()) return@forEach
            HubSection(tr(if (color == "white") R.string.hub_open_section_white else R.string.hub_open_section_black))
            Column(Modifier.padding(horizontal = ShahLayout.screenPadding), verticalArrangement = Arrangement.spacedBy(ShahSpace.sm)) {
                list.take(HubsLogic.OPENINGS_SHOWN).forEach { r -> OpeningRow(r, focus == r) { actions.openGames(r.name, r.color) } }
            }
        }
    }

    HubSection(tr(R.string.hub_section_tools))
    HubCard(title = tr(R.string.majlis_board_cd), onClick = actions.board, subtitle = tr(R.string.hub_openings_board_sub), icon = ShahIcons.AnalysisBoard)
    // With no openings yet the card above already leads to the import.
    if (line != OpeningsLine.Empty) HubCard(title = tr(R.string.hub_openings_import), onClick = actions.importGames,
        subtitle = tr(R.string.hub_openings_import_sub), icon = ShahIcons.BookOpen)
}

@Composable
private fun asColor(color: String) = tr(if (color == "white") R.string.hub_open_as_white else R.string.hub_open_as_black)

/** One opening: name, games and W·D·L, and a win/draw/loss bar (the text states the numbers; colour is not the only cue). */
@Composable
private fun OpeningRow(r: OpeningRecord, highlighted: Boolean, onClick: () -> Unit) {
    val c = ShahTheme.colors
    ShahCard(
        Modifier.fillMaxWidth().border(if (highlighted) 2.dp else 1.dp, if (highlighted) c.primary else c.outline, ShahShape.card),
        onClick = onClick,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(ShahSpace.md)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(ShahSpace.xs)) {
                Text(ltrIsolate(r.name), style = ShahTheme.type.titleSmall.copy(fontWeight = FontWeight.Bold), color = c.textPrimary,
                    maxLines = if (LocalDensity.current.fontScale > 1f) Int.MAX_VALUE else 2, overflow = TextOverflow.Ellipsis)
                // Each "label number" piece stays on one line at large font sizes; lines break only at the dots.
                val record = (listOf(formatGameCount(r.games)) + tr(R.string.hub_open_record, r.wins, r.draws, r.losses).split(" · "))
                    .joinToString(" · ") { it.replace(' ', Char(0x00A0)) }
                Text(record, style = ShahTheme.type.bodySmall, color = c.textSecondary)
                ResultBar(r)
            }
            Icon(ShahIcons.ChevronEnd, null, tint = c.textSecondary)
        }
    }
}

@Composable
private fun ResultBar(r: OpeningRecord) {
    val c = ShahTheme.colors
    if (r.games == 0) return
    Row(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).clearAndSetSemantics {},
        horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        listOf(r.wins to c.success, r.draws to c.outlineStrong, r.losses to c.danger).forEach { (n, color) ->
            if (n > 0) Box(Modifier.weight(n.toFloat()).height(6.dp).background(color))
        }
    }
}
