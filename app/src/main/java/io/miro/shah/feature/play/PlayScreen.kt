package io.miro.shah.feature.play

import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.platform.LocalDensity
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.miro.shah.R
import io.miro.shah.core.chess.Move
import io.miro.shah.core.chess.Notation
import io.miro.shah.core.chess.PieceKind
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Side
import io.miro.shah.core.chess.TimeControl
import io.miro.shah.core.designsystem.ArrowKind
import io.miro.shah.core.designsystem.ShahLayout
import io.miro.shah.core.designsystem.ShahShape
import io.miro.shah.core.designsystem.ShahSpace
import io.miro.shah.core.designsystem.ShahTheme
import io.miro.shah.core.designsystem.board.BoardArrow
import io.miro.shah.core.designsystem.board.BoardDecorations
import io.miro.shah.core.designsystem.board.BoardInteraction
import io.miro.shah.core.designsystem.board.BoardPosition
import io.miro.shah.core.designsystem.board.ChessBoard
import io.miro.shah.core.designsystem.board.LegalMoveProvider
import io.miro.shah.core.designsystem.board.NoLegalMoves
import io.miro.shah.core.designsystem.board.legalMovesOf
import io.miro.shah.core.designsystem.board.rememberChessBoardState
import io.miro.shah.core.designsystem.components.ButtonSize
import io.miro.shah.core.designsystem.components.ButtonVariant
import io.miro.shah.core.designsystem.components.CardStyle
import io.miro.shah.core.designsystem.components.ClockState
import io.miro.shah.core.designsystem.components.NadeemAvatar
import io.miro.shah.core.designsystem.components.NadeemState
import io.miro.shah.core.designsystem.components.PlayerStrip
import io.miro.shah.core.designsystem.components.SectionHeader
import io.miro.shah.core.designsystem.components.ShahButton
import io.miro.shah.core.designsystem.components.ShahCard
import io.miro.shah.core.designsystem.components.ShahFilterChip
import io.miro.shah.core.designsystem.components.ShahSegmentedControl
import io.miro.shah.core.designsystem.components.ShahSlider
import io.miro.shah.core.designsystem.components.ShahSwitchRow
import io.miro.shah.core.designsystem.components.ShahTopBar
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import io.miro.shah.AppContainer
import io.miro.shah.core.chess.Game
import io.miro.shah.core.designsystem.icons.ShahIcons
import io.miro.shah.core.designsystem.components.ShahListRow
import io.miro.shah.core.designsystem.formatGameCount
import io.miro.shah.core.designsystem.formatMoveCount
import io.miro.shah.core.designsystem.ltrIsolate
import io.miro.shah.core.sources.chesscom.ChessComClient
import io.miro.shah.feature.games.GameLabels
import io.miro.shah.feature.games.botPersonaNameRes
import io.miro.shah.feature.games.formatPercent
import io.miro.shah.feature.games.formatPercentText
import io.miro.shah.core.data.learning.NemesisRules
import io.miro.shah.core.data.learning.NemesisState
import io.miro.shah.feature.memory.patternName
import io.miro.shah.feature.prep.PrepArchive
import io.miro.shah.feature.prep.SavedOpponents
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

private val clocks = listOf(null, TimeControl(600, 5), TimeControl(900, 10), TimeControl(1800, 0))

@Composable
fun PlayScreen(
    viewModel: PlayViewModel,
    onReviewGame: (String) -> Unit,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    savedShadows: List<SavedShadowItem> = emptyList(),
    onSelectSavedShadow: ((String) -> Unit)? = null,
    activeNemeses: List<NemesisState> = emptyList(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val session = state.session
    var resign by remember { mutableStateOf(false) }

    BackHandler(session != null && session.result == null) { resign = true }
    if (resign && session?.result == null) {
        AlertDialog(
            onDismissRequest = { resign = false },
            title = { Text(stringResource(R.string.play_resign_confirm)) },
            confirmButton = {
                TextButton(onClick = { resign = false; viewModel.resign() }) { Text(stringResource(R.string.play_resign)) }
            },
            dismissButton = {
                TextButton(onClick = { resign = false }) { Text(stringResource(R.string.play_cancel)) }
            },
        )
    }
    LaunchedEffect(session?.result) { if (session?.result != null) resign = false }

    val opponentName = opponentDisplayName(state.settings)
    val title = if (session == null) stringResource(R.string.play_title) else opponentName
    val subtitle = when {
        session != null && session.mode == PlayMode.COACHED -> stringResource(R.string.play_mode_coached)
        session != null -> ltrIsolate(stringResource(R.string.play_bot_rating_badge, state.settings.approximateRating))
        else -> null
    }

    Column(modifier.fillMaxSize().background(ShahTheme.colors.bg)) {
        ShahTopBar(
            title = title,
            subtitle = subtitle,
            onBack = if (session != null && session.result == null) ({ resign = true }) else onBack,
        )
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
            when {
                session == null -> PlaySetup(
                    settings = state.settings,
                    configure = viewModel::configure,
                    selectPersona = viewModel::selectPersona,
                    selectCustomLevel = viewModel::selectCustomLevel,
                    setTalkLevel = viewModel::setTalkLevel,
                    start = viewModel::start,
                    savedShadows = savedShadows,
                    onSelectSavedShadow = onSelectSavedShadow,
                    activeNemeses = activeNemeses,
                    selectNemesis = viewModel::selectNemesis,
                )
                session.result != null -> PlayFinished(state.settings, session, session.result, viewModel, onReviewGame)
                else -> PlayBoard(state, session, viewModel) { resign = true }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlaySetup(
    settings: PlaySettings,
    configure: (PlaySettings) -> Unit,
    selectPersona: (BotPersona) -> Unit,
    selectCustomLevel: (Int) -> Unit,
    setTalkLevel: (CoachTalkLevel) -> Unit,
    start: () -> Unit,
    savedShadows: List<SavedShadowItem> = emptyList(),
    onSelectSavedShadow: ((String) -> Unit)? = null,
    activeNemeses: List<NemesisState> = emptyList(),
    selectNemesis: (String?) -> Unit = {},
) {
    val c = ShahTheme.colors
    Column(
        Modifier.fillMaxWidth().padding(horizontal = ShahLayout.screenPadding, vertical = ShahSpace.md),
        verticalArrangement = Arrangement.spacedBy(ShahSpace.md),
    ) {
        // 0. Active shadow opponent card (when launched from Opponent Prep or Play Hub shadows)
        settings.shadow?.let { shadow ->
            SelectedShadowCard(
                shadow = shadow,
                chosenSide = settings.color,
                startLineUci = settings.startLineUci,
            )
        }

        // 0b. Selected Nemesis banner + active Nemeses selector (P1 #12)
        settings.nemesisPatternKey?.let { key ->
            SelectedNemesisBanner(
                patternKey = key,
                onClear = { selectNemesis(null) },
            )
        }
        if (activeNemeses.isNotEmpty() && settings.shadow == null) {
            NemesisSetupSelector(
                nemeses = activeNemeses,
                selectedKey = settings.nemesisPatternKey,
                onSelect = selectNemesis,
            )
        }

        // 1. Mode selector: «مباراة مع نديم» (Coached Game) vs «مباراة عادية» (Standard)
        SectionHeader(stringResource(R.string.play_mode_section))
        ModeSelectorCard(
            settings = settings,
            onSelectMode = { configure(settings.copy(mode = it)) },
            onSelectTalkLevel = setTalkLevel,
        )

        // 2. Saved opponent shadows (quick switch)
        if (savedShadows.isNotEmpty() && onSelectSavedShadow != null) {
            OpponentShadowsSection(
                items = savedShadows,
                onSelectShadow = onSelectSavedShadow,
                selectedUsername = settings.shadow?.username,
            )
        }

        // 3. Bot personas + Custom level
        SectionHeader(stringResource(R.string.play_bots_section))
        Column(verticalArrangement = Arrangement.spacedBy(ShahSpace.sm)) {
            BotCatalog.all.forEach { persona ->
                BotPersonaCard(
                    persona = persona,
                    selected = settings.shadow == null && settings.personaId == persona.id,
                    onClick = { selectPersona(persona) },
                )
            }
            CustomLevelCard(
                settings = settings,
                selected = settings.shadow == null && settings.personaId == null,
                onSelectCustom = { selectCustomLevel(settings.level) },
                onLevelChange = selectCustomLevel,
            )
        }

        // 3. Colour & Time control
        ShahCard {
            Column(verticalArrangement = Arrangement.spacedBy(ShahSpace.md)) {
                Column(verticalArrangement = Arrangement.spacedBy(ShahSpace.sm)) {
                    Text(stringResource(R.string.play_color), style = ShahTheme.type.titleSmall, color = c.textPrimary)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm),
                        verticalArrangement = Arrangement.spacedBy(ShahSpace.sm),
                    ) {
                        listOf(
                            Side.WHITE to R.string.games_white,
                            null to R.string.play_random,
                            Side.BLACK to R.string.games_black,
                        ).forEach { (side, label) ->
                            ShahFilterChip(
                                label = stringResource(label),
                                selected = settings.color == side,
                                onClick = { configure(settings.copy(color = side)) },
                            )
                        }
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(ShahSpace.sm)) {
                    Text(stringResource(R.string.play_clock), style = ShahTheme.type.titleSmall, color = c.textPrimary)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm),
                        verticalArrangement = Arrangement.spacedBy(ShahSpace.sm),
                    ) {
                        clocks.forEach { clock ->
                            val label = clock?.let { GameLabels.timeControl(it.pgn) }?.let(::ltrIsolate)
                                ?: stringResource(R.string.games_time_none)
                            ShahFilterChip(
                                label = label,
                                selected = settings.time == clock,
                                onClick = { configure(settings.copy(time = clock)) },
                            )
                        }
                    }
                }
            }
        }

        // 4. Assistance toggles
        SectionHeader(stringResource(R.string.play_assistance_section))
        ShahCard(contentPadding = ShahSpace.sm) {
            ShahSwitchRow(
                title = stringResource(R.string.play_threat_eye),
                summary = stringResource(R.string.play_threat_eye_sub),
                checked = settings.threatEye,
                onCheckedChange = { configure(settings.copy(threatEye = it)) },
            )
            ShahSwitchRow(
                title = stringResource(R.string.play_hints_toggle),
                summary = stringResource(R.string.play_hints_toggle_sub),
                checked = settings.hintsEnabled,
                onCheckedChange = { configure(settings.copy(hintsEnabled = it)) },
            )
            ShahSwitchRow(
                title = stringResource(R.string.play_takebacks),
                summary = stringResource(R.string.play_takebacks_sub),
                checked = settings.takebacks,
                onCheckedChange = { configure(settings.copy(takebacks = it)) },
            )
            ShahSwitchRow(
                title = stringResource(R.string.play_move_confirm),
                summary = stringResource(R.string.play_move_confirm_sub),
                checked = settings.moveConfirmation,
                onCheckedChange = { configure(settings.copy(moveConfirmation = it)) },
            )
            ShahSwitchRow(
                title = stringResource(R.string.play_auto_queen),
                summary = stringResource(R.string.play_auto_queen_sub),
                checked = settings.autoQueen,
                onCheckedChange = { configure(settings.copy(autoQueen = it)) },
            )
        }

        val startLabel = when {
            settings.shadow != null -> stringResource(R.string.play_start_vs, opponentDisplayName(settings))
            settings.nemesisPatternKey != null -> stringResource(
                R.string.nemesis_play_start_btn,
                patternName(settings.nemesisPatternKey),
            )
            settings.persona != null -> stringResource(R.string.play_start_vs, stringResource(botPersonaNameRes(settings.persona!!)))
            else -> stringResource(R.string.play_start)
        }
        ShahButton(startLabel, onClick = start, size = ButtonSize.Large, fullWidth = true)
        Spacer(Modifier.height(ShahSpace.md))
    }
}

@Composable
private fun ModeSelectorCard(
    settings: PlaySettings,
    onSelectMode: (PlayMode) -> Unit,
    onSelectTalkLevel: (CoachTalkLevel) -> Unit,
) {
    val c = ShahTheme.colors
    val coached = settings.mode == PlayMode.COACHED
    val shape = ShahShape.coachCard
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .then(
                if (coached) Modifier.background(c.coachSurfaceBrush).border(1.5.dp, c.coachEdge, shape)
                else Modifier.background(c.surface).border(1.dp, c.outline, shape),
            )
            .padding(ShahLayout.cardPadding),
        verticalArrangement = Arrangement.spacedBy(ShahSpace.md),
    ) {
        ShahSegmentedControl(
            options = listOf(
                stringResource(R.string.play_mode_coached),
                stringResource(R.string.play_mode_standard),
            ),
            selectedIndex = if (coached) 0 else 1,
            onSelect = { idx -> onSelectMode(if (idx == 0) PlayMode.COACHED else PlayMode.STANDARD) },
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(ShahSpace.md),
        ) {
            if (coached) {
                NadeemAvatar(size = 40.dp, state = NadeemState.Idle, contentDescription = null)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    stringResource(if (coached) R.string.play_mode_coached else R.string.play_mode_standard),
                    style = ShahTheme.type.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = c.textPrimary,
                )
                Text(
                    stringResource(if (coached) R.string.play_mode_coached_sub else R.string.play_mode_standard_sub),
                    style = ShahTheme.type.bodySmall,
                    color = c.textSecondary,
                )
            }
        }
        if (coached) {
            Column(verticalArrangement = Arrangement.spacedBy(ShahSpace.xs)) {
                Text(
                    stringResource(R.string.play_talk_section),
                    modifier = Modifier.semantics { heading() },
                    style = ShahTheme.type.labelSmall,
                    color = c.primary,
                )
                TalkLevelControl(
                    talkLevel = settings.talkLevel,
                    onSelect = onSelectTalkLevel,
                )
            }
        }
    }
}

@Composable
private fun TalkLevelControl(
    talkLevel: CoachTalkLevel,
    onSelect: (CoachTalkLevel) -> Unit,
    modifier: Modifier = Modifier,
) {
    val levels = CoachTalkLevel.entries
    ShahSegmentedControl(
        options = listOf(
            stringResource(R.string.play_talk_silent),
            stringResource(R.string.play_talk_at_danger),
            stringResource(R.string.play_talk_explains),
        ),
        selectedIndex = levels.indexOf(talkLevel).coerceAtLeast(0),
        onSelect = { idx -> onSelect(levels[idx]) },
        modifier = modifier,
    )
}

@Composable
private fun BotPersonaCard(
    persona: BotPersona,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val c = ShahTheme.colors
    val shape = ShahShape.card
    val fill = if (selected) c.primaryContainer else c.surface
    val border = if (selected) BorderStroke(2.dp, c.primary) else BorderStroke(1.dp, c.outline)
    val name = stringResource(botPersonaNameRes(persona))
    val initial = name.firstOrNull()?.uppercaseChar()?.toString() ?: "?"
    val avatarBg = when (persona.style) {
        BotStyle.BEGINNER -> c.successContainer
        BotStyle.CASUAL -> c.primaryContainer
        BotStyle.CLUB -> c.coachSurface
        BotStyle.TACTICAL -> c.warningContainer
        BotStyle.POSITIONAL -> c.surfaceSunken
        BotStyle.ENDGAME -> c.primaryContainer
        BotStyle.MASTER -> c.dangerContainer
    }
    val avatarFg = when (persona.style) {
        BotStyle.BEGINNER -> c.onSuccessContainer
        BotStyle.CASUAL -> c.onPrimaryContainer
        BotStyle.CLUB -> c.primary
        BotStyle.TACTICAL -> c.onWarningContainer
        BotStyle.POSITIONAL -> c.textPrimary
        BotStyle.ENDGAME -> c.onPrimaryContainer
        BotStyle.MASTER -> c.onDangerContainer
    }

    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(fill)
            .border(border, shape)
            .clickable(role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = ShahSpace.md, vertical = ShahSpace.sm + 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ShahSpace.md),
    ) {
        Box(
            Modifier.size(42.dp).clip(CircleShape).background(avatarBg),
            contentAlignment = Alignment.Center,
        ) {
            Text(initial, style = ShahTheme.type.titleSmall.copy(fontWeight = FontWeight.Bold), color = avatarFg)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm),
            ) {
                Text(
                    name,
                    style = ShahTheme.type.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = if (selected) c.onPrimaryContainer else c.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    stringResource(styleTagRes(persona.style)),
                    style = ShahTheme.type.labelSmall,
                    color = c.primary,
                    modifier = Modifier
                        .clip(ShahShape.chip)
                        .background(c.surface)
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                )
            }
            Text(
                stringResource(personaStyleRes(persona)),
                style = ShahTheme.type.bodySmall,
                color = if (selected) c.onPrimaryContainer.copy(alpha = 0.85f) else c.textSecondary,
                maxLines = if (LocalDensity.current.fontScale > 1f) Int.MAX_VALUE else 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            ltrIsolate(stringResource(R.string.play_bot_rating_badge, persona.rating)),
            style = ShahTheme.type.label.copy(fontWeight = FontWeight.SemiBold),
            color = if (selected) c.onPrimaryContainer else c.textPrimary,
            modifier = Modifier
                .clip(ShahShape.chip)
                .background(if (selected) c.surface else c.surfaceSunken)
                .padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun CustomLevelCard(
    settings: PlaySettings,
    selected: Boolean,
    onSelectCustom: () -> Unit,
    onLevelChange: (Int) -> Unit,
) {
    val c = ShahTheme.colors
    val shape = ShahShape.card
    val fill = if (selected) c.primaryContainer else c.surface
    val border = if (selected) BorderStroke(2.dp, c.primary) else BorderStroke(1.dp, c.outline)

    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(fill)
            .border(border, shape)
            .clickable(role = Role.RadioButton, onClick = onSelectCustom)
            .padding(ShahLayout.cardPadding),
        verticalArrangement = Arrangement.spacedBy(ShahSpace.sm),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    stringResource(R.string.play_bot_custom),
                    style = ShahTheme.type.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = if (selected) c.onPrimaryContainer else c.textPrimary,
                )
                Text(
                    stringResource(R.string.play_bot_custom_sub),
                    style = ShahTheme.type.bodySmall,
                    color = if (selected) c.onPrimaryContainer.copy(alpha = 0.85f) else c.textSecondary,
                )
            }
            if (selected) {
                Text(
                    ltrIsolate(stringResource(R.string.play_bot_rating_badge, settings.approximateRating)),
                    style = ShahTheme.type.label.copy(fontWeight = FontWeight.SemiBold),
                    color = c.onPrimaryContainer,
                    modifier = Modifier
                        .clip(ShahShape.chip)
                        .background(c.surface)
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        }
        if (selected) {
            ShahSlider(
                value = settings.level.toFloat(),
                onValueChange = { onLevelChange(it.roundToInt()) },
                valueRange = 1f..10f,
                steps = 8,
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(
                    stringResource(R.string.play_level, settings.level),
                    style = ShahTheme.type.bodySmall,
                    color = c.onPrimaryContainer,
                )
                Text(
                    stringResource(R.string.play_rating, settings.approximateRating),
                    style = ShahTheme.type.bodySmall,
                    color = c.onPrimaryContainer,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlayBoard(state: PlayState, session: PlaySession, vm: PlayViewModel, onResign: () -> Unit) {
    val c = ShahTheme.colors
    val turn = session.turn
    val position = turn.position
    val bottom = if (session.flipped) session.side.opposite else session.side
    val board = rememberChessBoardState(BoardPosition.fromPosition(position), bottom, turn.move?.move)
    LaunchedEffect(turn, bottom) {
        board.orientation = bottom
        board.setPosition(BoardPosition.fromPosition(position), turn.move?.move)
    }

    val canMove = session.humanTurn && session.pendingBlunderGate == null
    val autoQueen = state.settings.autoQueen
    val legal: LegalMoveProvider = remember(position, canMove, autoQueen) {
        if (!canMove) {
            NoLegalMoves
        } else if (!autoQueen) {
            legalMovesOf(position)
        } else {
            val base = legalMovesOf(position)
            val provider: LegalMoveProvider = { from -> base(from).filter { it.promotion == null || it.promotion == PieceKind.QUEEN } }
            provider
        }
    }

    val decorations = remember(
        session.hintMove,
        session.threatEye,
        session.threatOverlay,
        session.pendingBlunderGate,
        session.pendingConfirmMove,
    ) {
        val arrows = mutableListOf<BoardArrow>()
        var pulse: Int? = null
        var hintSq: Int? = null

        if (session.threatEye && !session.threatOverlay.isEmpty) {
            session.threatOverlay.arrows.forEach { t ->
                arrows += BoardArrow(t.from, t.to, if (t.isUrgent) ArrowKind.Danger else ArrowKind.Threat)
            }
            pulse = session.threatOverlay.pulseSquare
        }
        session.hintMove?.let { hm ->
            arrows += BoardArrow(hm.from, hm.to, ArrowKind.Best)
            hintSq = hm.from
        }
        val pausedUci = session.pendingBlunderGate?.uci ?: session.pendingConfirmMove?.uci
        pausedUci?.let(Move::parse)?.let { pm ->
            arrows += BoardArrow(pm.from, pm.to, ArrowKind.User)
        }
        BoardDecorations(arrows = arrows, hint = hintSq, pulse = pulse)
    }

    session.nemesisPatternKey?.let { nemesisKey ->
        ActiveNemesisBanner(
            patternKey = nemesisKey,
            repeatedMoves = session.nemesisRepeatedMoves,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = ShahLayout.screenPadding, vertical = ShahSpace.xs),
        )
    }

    if (session.mode == PlayMode.COACHED) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = ShahLayout.screenPadding, vertical = ShahSpace.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm),
        ) {
            NadeemAvatar(
                size = 28.dp,
                state = if (session.pendingBlunderGate != null) NadeemState.Talking else NadeemState.Idle,
                contentDescription = null,
            )
            TalkLevelControl(
                talkLevel = session.talkLevel,
                onSelect = vm::setTalkLevel,
                modifier = Modifier.weight(1f),
            )
        }
    }

    PlayPlayer(state, session, bottom.opposite)
    ChessBoard(
        state = board,
        modifier = Modifier.fillMaxWidth(),
        legalMoves = legal,
        interaction = if (canMove) BoardInteraction(movableSides = setOf(session.side)) else BoardInteraction.ReadOnly,
        decorations = decorations,
        onMove = { vm.move(it.uci) },
    )
    PlayPlayer(state, session, bottom)

    Column(
        Modifier.fillMaxWidth().padding(horizontal = ShahLayout.screenPadding, vertical = ShahSpace.sm),
        verticalArrangement = Arrangement.spacedBy(ShahSpace.sm),
    ) {
        // Inline D4 Blunder-Check Gate card (COACH-BRAIN §4.2) — never spoils the opponent's reply.
        session.pendingBlunderGate?.let { gate ->
            BlunderGateCard(
                san = gate.san,
                onTakeBack = vm::blunderGateTakeBack,
                onPlayAnyway = vm::blunderGatePlayAnyway,
            )
        }

        // Inline Move Confirmation card
        if (session.pendingBlunderGate == null) {
            session.pendingConfirmMove?.let { pending ->
                MoveConfirmCard(
                    san = pending.san,
                    onConfirm = vm::confirmPendingMove,
                    onCancel = vm::cancelPendingMove,
                )
            }
        }

        // Transparent Shadow Bot move-source attribution (archive -> Lichess band prior -> Stockfish)
        session.shadow?.let { shadow ->
            ShadowSourceCard(
                shadow = shadow,
                lastSan = session.lastShadowMoveSan,
                lastSource = session.lastShadowSource,
            )
        }

        // Inline EXPLAINS coaching banner grounded strictly in cheap board facts
        if (session.mode == PlayMode.COACHED &&
            session.talkLevel == CoachTalkLevel.EXPLAINS &&
            session.pendingBlunderGate == null
        ) {
            session.previousCoachNote?.let { note ->
                CoachNoteBanner(note = note)
            }
            session.coachNote?.let { note ->
                CoachNoteBanner(note = note)
            }
        }

        if (session.moves.isNotEmpty()) {
            val scroll = rememberScrollState()
            LaunchedEffect(scroll.maxValue) { scroll.scrollTo(scroll.maxValue) }
            val san = remember(session.turns) {
                Notation.numbered(Position.fromFen(state.settings.startFen), session.moves.map { it.san })
            }
            Text(
                ltrIsolate(san),
                Modifier.fillMaxWidth().horizontalScroll(scroll),
                style = ShahTheme.type.notation,
                color = c.textSecondary,
                maxLines = 1,
            )
        }

        val botName = opponentDisplayName(state.settings)
        val statusText = when {
            session.engineError -> stringResource(R.string.play_engine_error)
            session.drawOfferStatus == DrawOfferStatus.CHECKING -> stringResource(R.string.play_draw_checking)
            session.drawOfferStatus == DrawOfferStatus.DECLINED -> stringResource(R.string.play_draw_declined)
            session.hintLoading -> stringResource(R.string.play_hint_loading)
            !session.humanTurn -> stringResource(R.string.play_thinking_bot, botName)
            position.inCheck -> stringResource(R.string.play_check)
            else -> stringResource(R.string.play_your_move)
        }
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(statusText, style = ShahTheme.type.titleSmall, color = c.textPrimary, modifier = Modifier.weight(1f, fill = false))
            if (session.threatEye && session.humanTurn) {
                Text(
                    stringResource(
                        if (session.threatOverlay.isEmpty) R.string.play_threat_none else R.string.play_threat_active,
                    ),
                    style = ShahTheme.type.caption,
                    color = if (session.threatOverlay.isEmpty) c.textSecondary else c.warning,
                )
            }
        }

        if (session.engineError) {
            ShahButton(stringResource(R.string.games_retry), onClick = vm::retryEngine, size = ButtonSize.Small)
        }

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm),
            verticalArrangement = Arrangement.spacedBy(ShahSpace.sm),
        ) {
            ShahFilterChip(
                label = stringResource(R.string.play_threat_eye),
                selected = session.threatEye,
                onClick = vm::toggleThreatEye,
            )
            if (state.settings.hintsEnabled) {
                ShahButton(
                    text = stringResource(R.string.play_hint),
                    onClick = vm::requestHint,
                    variant = ButtonVariant.Secondary,
                    size = ButtonSize.Small,
                    enabled = canMove && !session.hintLoading,
                    loading = session.hintLoading,
                )
            }
            if (state.settings.takebacks) {
                val canUndo = session.pendingBlunderGate != null ||
                    session.turns.dropLast(1).withIndex().any { (i, t) -> i >= session.minTurnIndex && t.position.sideToMove == session.side }
                val undoLabel = if (session.takebacksUsed > 0) {
                    stringResource(R.string.play_undo_counted, ltrIsolate(session.takebacksUsed.toString()))
                } else {
                    stringResource(R.string.play_undo)
                }
                ShahButton(
                    text = undoLabel,
                    onClick = vm::takeback,
                    variant = ButtonVariant.Secondary,
                    size = ButtonSize.Small,
                    enabled = canUndo,
                )
            }
            val drawAllowed = position.fullmoveNumber >= PlayCoach.MIN_DRAW_OFFER_MOVE
            ShahButton(
                text = if (drawAllowed) {
                    stringResource(R.string.play_offer_draw)
                } else {
                    stringResource(R.string.play_offer_draw_later, ltrIsolate(PlayCoach.MIN_DRAW_OFFER_MOVE.toString()))
                },
                onClick = vm::offerDraw,
                variant = ButtonVariant.Outline,
                size = ButtonSize.Small,
                enabled = canMove && drawAllowed && session.drawOfferStatus != DrawOfferStatus.CHECKING,
            )
            ShahButton(
                text = stringResource(R.string.play_flip),
                onClick = vm::flip,
                variant = ButtonVariant.Ghost,
                size = ButtonSize.Small,
            )
            ShahButton(
                text = stringResource(R.string.play_resign),
                onClick = onResign,
                variant = ButtonVariant.Ghost,
                size = ButtonSize.Small,
                contentColor = c.danger,
            )
        }
    }
}

@Composable
private fun BlunderGateCard(
    san: String,
    onTakeBack: () -> Unit,
    onPlayAnyway: () -> Unit,
) {
    val c = ShahTheme.colors
    val shape = ShahShape.coachCard
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(c.coachSurfaceBrush)
            .border(2.dp, c.warning, shape)
            .padding(ShahLayout.cardPadding),
        verticalArrangement = Arrangement.spacedBy(ShahSpace.sm),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm),
        ) {
            NadeemAvatar(size = 36.dp, state = NadeemState.Talking, contentDescription = null)
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.play_blunder_gate_title),
                    style = ShahTheme.type.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = c.warning,
                )
                Text(
                    stringResource(R.string.play_blunder_gate_body),
                    style = ShahTheme.type.body,
                    color = c.textPrimary,
                )
            }
            Text(
                ltrIsolate(san),
                style = ShahTheme.type.notation.copy(fontWeight = FontWeight.SemiBold),
                color = c.textPrimary,
                modifier = Modifier
                    .clip(ShahShape.chip)
                    .background(c.surface)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm),
        ) {
            ShahButton(
                text = stringResource(R.string.play_blunder_gate_takeback),
                onClick = onTakeBack,
                variant = ButtonVariant.Primary,
                size = ButtonSize.Small,
                modifier = Modifier.weight(1f),
            )
            ShahButton(
                text = stringResource(R.string.play_blunder_gate_play),
                onClick = onPlayAnyway,
                variant = ButtonVariant.Outline,
                size = ButtonSize.Small,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MoveConfirmCard(
    san: String,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
) {
    val c = ShahTheme.colors
    ShahCard(style = CardStyle.Hero) {
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                stringResource(R.string.play_confirm_prompt, ltrIsolate(san)),
                style = ShahTheme.type.titleSmall,
                color = c.textPrimary,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm)) {
                ShahButton(
                    text = stringResource(R.string.play_cancel),
                    onClick = onCancel,
                    variant = ButtonVariant.Ghost,
                    size = ButtonSize.Small,
                )
                ShahButton(
                    text = stringResource(R.string.play_confirm_btn),
                    onClick = onConfirm,
                    variant = ButtonVariant.Primary,
                    size = ButtonSize.Small,
                )
            }
        }
    }
}

@Composable
private fun CoachNoteBanner(note: CoachNote) {
    val c = ShahTheme.colors
    val shape = ShahShape.coachCard
    val message = formatCoachNote(note)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(c.coachSurfaceBrush)
            .border(1.dp, c.coachEdge, shape)
            .padding(horizontal = ShahSpace.md, vertical = ShahSpace.sm + 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm),
    ) {
        NadeemAvatar(size = 28.dp, state = NadeemState.Idle, contentDescription = null)
        Text(message, style = ShahTheme.type.bodySmall, color = c.textPrimary, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun PlayPlayer(state: PlayState, session: PlaySession, side: Side) {
    val name = if (side == session.side) stringResource(R.string.review_you) else opponentDisplayName(state.settings)
    val captured = remember(session.turn) { GameLabels.captured(session.turn.position.fen) }
    val clock = session.turn.remaining(side)?.let { ms ->
        val active = session.turn.position.sideToMove == side && !session.engineError
        ClockState((ms - if (active) state.elapsedMs else 0).coerceAtLeast(0), active)
    }
    PlayerStrip(
        name = name,
        rating = state.settings.approximateRating.takeIf { side != session.side },
        isEngine = side != session.side,
        captured = captured.by(side),
        materialAdvantage = captured.advantage(side),
        clock = clock,
    )
}

@Composable
private fun PlayFinished(
    settings: PlaySettings,
    session: PlaySession,
    result: PlayResult,
    vm: PlayViewModel,
    onReviewGame: (String) -> Unit,
) {
    val c = ShahTheme.colors
    val opponentName = opponentDisplayName(settings)
    val title = when (result.winner) {
        null -> stringResource(R.string.play_draw)
        session.side -> stringResource(R.string.play_win)
        else -> stringResource(R.string.play_loss_bot, opponentName)
    }
    val reason = when (result.reason) {
        FinishReason.CHECKMATE -> R.string.play_checkmate
        FinishReason.RESIGNED -> R.string.play_resigned
        FinishReason.TIMEOUT -> R.string.play_timeout
        FinishReason.STALEMATE -> R.string.play_stalemate
        FinishReason.MATERIAL -> R.string.play_material
        FinishReason.REPETITION -> R.string.play_repetition
        FinishReason.MOVE_LIMIT -> R.string.play_move_limit
        FinishReason.DRAW_AGREED -> R.string.play_draw_agreed
    }

    Column(
        Modifier.fillMaxWidth().padding(ShahLayout.screenPadding),
        verticalArrangement = Arrangement.spacedBy(ShahSpace.md),
    ) {
        ShahCard(style = CardStyle.Hero) {
            Column(verticalArrangement = Arrangement.spacedBy(ShahSpace.xs)) {
                Text(title, style = ShahTheme.type.headline, color = c.textPrimary)
                Text(
                    stringResource(reason) + " · " + formatMoveCount(session.moves.size),
                    style = ShahTheme.type.body,
                    color = c.textSecondary,
                )
                Text(
                    opponentName + " · " + ltrIsolate(stringResource(R.string.play_bot_rating_badge, settings.approximateRating)),
                    style = ShahTheme.type.bodySmall,
                    color = c.textSecondary,
                )
            }
        }

        // Nemesis seal confirmation card (P1 #12)
        if (session.nemesisPatternKey != null && result.nemesisOutcome != null) {
            NemesisSummaryCard(
                patternKey = session.nemesisPatternKey,
                outcome = result.nemesisOutcome,
                powerAfter = result.nemesisPowerAfter,
                repeatedMoves = session.nemesisRepeatedMoves,
            )
        }

        // Post-game practice summary counters
        ShahCard {
            Column(verticalArrangement = Arrangement.spacedBy(ShahSpace.sm)) {
                Text(
                    stringResource(R.string.play_summary_title),
                    style = ShahTheme.type.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = c.textPrimary,
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm)) {
                    SummaryStatTile(
                        value = session.takebacksUsed,
                        label = stringResource(R.string.play_summary_takebacks),
                        modifier = Modifier.weight(1f),
                    )
                    SummaryStatTile(
                        value = session.hintsUsed,
                        label = stringResource(R.string.play_summary_hints),
                        modifier = Modifier.weight(1f),
                    )
                }
                if (session.mode == PlayMode.COACHED) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm)) {
                        SummaryStatTile(
                            value = session.blunderGateTriggers,
                            label = stringResource(R.string.play_summary_gate_triggers),
                            modifier = Modifier.weight(1f),
                        )
                        SummaryStatTile(
                            value = session.blunderGateTakebacks,
                            label = stringResource(R.string.play_summary_gate_saved),
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }

        val savedId = result.savedId
        when {
            result.saveFailed -> {
                Text(stringResource(R.string.play_save_error), color = c.danger)
                ShahButton(stringResource(R.string.games_retry), onClick = vm::save, fullWidth = true)
            }
            savedId == null -> Text(stringResource(R.string.play_saving), color = c.textSecondary)
            else -> {
                if (session.moves.isEmpty()) Text(stringResource(R.string.play_no_moves), color = c.textSecondary)
                ShahButton(stringResource(R.string.play_review), onClick = { onReviewGame(savedId) }, fullWidth = true)
                ShahButton(stringResource(R.string.play_rematch), onClick = vm::start, variant = ButtonVariant.Secondary, fullWidth = true)
                ShahButton(stringResource(R.string.play_new_settings), onClick = vm::setup, variant = ButtonVariant.Ghost, fullWidth = true)
            }
        }
    }
}

@Composable
private fun SummaryStatTile(value: Int, label: String, modifier: Modifier = Modifier) {
    val c = ShahTheme.colors
    Column(
        modifier
            .clip(ShahShape.card)
            .background(c.surfaceSunken)
            .padding(horizontal = ShahSpace.sm, vertical = ShahSpace.sm + 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            ltrIsolate(value.toString()),
            style = ShahTheme.type.title.copy(fontWeight = FontWeight.Bold),
            color = c.textPrimary,
        )
        Text(
            label,
            style = ShahTheme.type.caption,
            color = c.textSecondary,
            maxLines = if (LocalDensity.current.fontScale > 1f) Int.MAX_VALUE else 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun opponentDisplayName(settings: PlaySettings): String = when {
    settings.shadow != null -> stringResource(R.string.play_shadow_name, ltrIsolate(settings.shadow.username))
    settings.persona != null -> stringResource(botPersonaNameRes(settings.persona!!))
    else -> stringResource(R.string.play_engine, settings.level)
}

@StringRes
private fun personaStyleRes(persona: BotPersona): Int = when (persona.id) {
    "layla" -> R.string.play_bot_layla_style
    "tareq" -> R.string.play_bot_tareq_style
    "reem" -> R.string.play_bot_reem_style
    "zaid" -> R.string.play_bot_zaid_style
    "salma" -> R.string.play_bot_salma_style
    "omar" -> R.string.play_bot_omar_style
    "harith" -> R.string.play_bot_harith_style
    else -> R.string.play_bot_reem_style
}

@StringRes
private fun styleTagRes(style: BotStyle): Int = when (style) {
    BotStyle.BEGINNER -> R.string.play_style_beginner
    BotStyle.CASUAL -> R.string.play_style_casual
    BotStyle.CLUB -> R.string.play_style_club
    BotStyle.TACTICAL -> R.string.play_style_tactical
    BotStyle.POSITIONAL -> R.string.play_style_positional
    BotStyle.ENDGAME -> R.string.play_style_endgame
    BotStyle.MASTER -> R.string.play_style_master
}

@StringRes
private fun pieceNameRes(kind: PieceKind): Int = when (kind) {
    PieceKind.PAWN -> R.string.play_piece_pawn
    PieceKind.KNIGHT -> R.string.play_piece_knight
    PieceKind.BISHOP -> R.string.play_piece_bishop
    PieceKind.ROOK -> R.string.play_piece_rook
    PieceKind.QUEEN -> R.string.play_piece_queen
    PieceKind.KING -> R.string.play_piece_king
}

@Composable
private fun formatCoachNote(note: CoachNote): String = when (note) {
    is CoachNote.PlayerCheck -> stringResource(R.string.play_note_player_check, ltrIsolate(note.san))
    is CoachNote.PlayerCastled -> stringResource(
        if (note.kingSide) R.string.play_note_player_castle_k else R.string.play_note_player_castle_q,
        ltrIsolate(note.san),
    )
    is CoachNote.PlayerCaptured -> stringResource(
        R.string.play_note_player_capture,
        ltrIsolate(note.san),
        stringResource(pieceNameRes(note.capturedKind)),
    )
    is CoachNote.PlayerLeftHanging -> stringResource(
        R.string.play_note_player_hanging,
        ltrIsolate(note.san),
        stringResource(pieceNameRes(note.pieceKind)),
        ltrIsolate(note.square),
    )
    is CoachNote.PlayerDeveloped -> stringResource(
        R.string.play_note_player_develop,
        ltrIsolate(note.san),
        stringResource(pieceNameRes(note.pieceKind)),
    )
    is CoachNote.PlayerQuiet -> stringResource(R.string.play_note_player_quiet, ltrIsolate(note.san))
    is CoachNote.OpponentCheck -> stringResource(R.string.play_note_opp_check, ltrIsolate(note.san))
    is CoachNote.OpponentThreatensHanging -> stringResource(
        R.string.play_note_opp_threat,
        ltrIsolate(note.san),
        stringResource(pieceNameRes(note.pieceKind)),
        ltrIsolate(note.square),
    )
    is CoachNote.OpponentCaptured -> stringResource(
        R.string.play_note_opp_capture,
        ltrIsolate(note.san),
        stringResource(pieceNameRes(note.capturedKind)),
    )
    is CoachNote.OpponentCastled -> stringResource(R.string.play_note_opp_castle, ltrIsolate(note.san))
    is CoachNote.OpponentMoved -> stringResource(R.string.play_note_opp_moved, ltrIsolate(note.san))
}

/** Summary of a saved opponent available as a Shadow Bot in Play Hub and Play Setup. */
data class SavedShadowItem(
    val username: String,
    val totalGames: Int,
    val estimatedRating: Int?,
)

@Composable
fun rememberSavedShadows(container: AppContainer): List<SavedShadowItem> {
    val context = LocalContext.current
    val store = remember(container) { SavedOpponents(container.data.db) }
    val names by remember(store) { store.names.catch { emit(emptyList()) } }.collectAsState(emptyList())
    val archive = remember(container, context) { PrepArchive(container.chessCom, File(context.cacheDir, "opponent-prep-v1")) }
    val items by produceState<List<SavedShadowItem>>(emptyList(), names, archive) {
        value = withContext(Dispatchers.IO) {
            names.map { raw ->
                val key = ChessComClient.normalizeUsername(raw) ?: raw
                val cached = runCatching { archive.cachedGames(key).values.flatten() }.getOrDefault(emptyList())
                val median = ShadowOpponent.medianRating(cached)
                SavedShadowItem(username = raw, totalGames = cached.size, estimatedRating = median)
            }
        }
    }
    return items
}

/** Compact «ظلّ خصومك» / "Opponent shadows" section shared by Play Hub and Play Setup. */
@Composable
fun OpponentShadowsSection(
    items: List<SavedShadowItem>,
    onSelectShadow: (String) -> Unit,
    modifier: Modifier = Modifier,
    onOpenPrep: (() -> Unit)? = null,
    selectedUsername: String? = null,
    showEmptyCard: Boolean = false,
) {
    val c = ShahTheme.colors
    if (items.isEmpty() && !showEmptyCard) return
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(ShahSpace.sm)) {
        SectionHeader(stringResource(R.string.play_shadow_section))
        if (items.isEmpty()) {
            ShahCard {
                Column(verticalArrangement = Arrangement.spacedBy(ShahSpace.sm)) {
                    Text(
                        stringResource(R.string.play_shadow_empty_sub),
                        style = ShahTheme.type.bodySmall,
                        color = c.textSecondary,
                    )
                    if (onOpenPrep != null) {
                        ShahButton(
                            text = stringResource(R.string.play_shadow_open_prep),
                            onClick = onOpenPrep,
                            variant = ButtonVariant.Secondary,
                            size = ButtonSize.Small,
                        )
                    }
                }
            }
        } else {
            ShahCard(contentPadding = ShahSpace.sm) {
                items.forEach { item ->
                    val summary = if (item.totalGames > 0) {
                        val cachedText = stringResource(R.string.play_shadow_cached_games, formatGameCount(item.totalGames))
                        item.estimatedRating?.let { rating ->
                            "$cachedText · ${ltrIsolate(stringResource(R.string.play_bot_rating_badge, rating))}"
                        } ?: cachedText
                    } else {
                        stringResource(R.string.play_shadow_no_cache)
                    }
                    val isSelected = selectedUsername != null && selectedUsername.equals(item.username, ignoreCase = true)
                    ShahListRow(
                        title = stringResource(R.string.play_shadow_name, ltrIsolate(item.username)),
                        summary = summary,
                        leadingIcon = ShahIcons.Target,
                        trailing = if (isSelected) {
                            {
                                Text(
                                    stringResource(R.string.play_shadow_badge),
                                    style = ShahTheme.type.caption.copy(fontWeight = FontWeight.Bold),
                                    color = c.primary,
                                )
                            }
                        } else {
                            null
                        },
                        onClick = { onSelectShadow(item.username) },
                    )
                }
            }
        }
    }
}

@Composable
private fun SelectedShadowCard(
    shadow: ShadowOpponent,
    chosenSide: Side?,
    startLineUci: List<String>,
) {
    val c = ShahTheme.colors
    val shape = ShahShape.coachCard
    val sideGames = chosenSide?.let { side ->
        shadow.games.count { it.side == side.opposite }
    } ?: shadow.games.size
    val prefixSan = remember(startLineUci) {
        if (startLineUci.isEmpty()) null
        else runCatching {
            val sanMoves = Game.fromUci(startLineUci).sanMoves
            Notation.numbered(Position.fromFen(Position.START_FEN), sanMoves)
        }.getOrNull()
    }
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(c.primaryContainer)
            .border(1.5.dp, c.primary, shape)
            .padding(ShahLayout.cardPadding),
        verticalArrangement = Arrangement.spacedBy(ShahSpace.xs),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(R.string.play_shadow_name, ltrIsolate(shadow.username)),
                style = ShahTheme.type.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = c.onPrimaryContainer,
                modifier = Modifier.weight(1f),
            )
            Text(
                ltrIsolate(stringResource(R.string.play_bot_rating_badge, shadow.estimatedRating)),
                style = ShahTheme.type.caption.copy(fontWeight = FontWeight.SemiBold),
                color = c.onPrimaryContainer,
            )
        }
        Text(
            stringResource(R.string.play_shadow_card_sub, ltrIsolate(shadow.username), ltrIsolate(shadow.bandLabel)),
            style = ShahTheme.type.bodySmall,
            color = c.onPrimaryContainer,
        )
        Text(
            if (sideGames > 0) {
                stringResource(R.string.play_shadow_cached_games, formatGameCount(sideGames))
            } else {
                stringResource(R.string.play_shadow_no_cache)
            },
            style = ShahTheme.type.caption,
            color = c.onPrimaryContainer,
        )
        if (!prefixSan.isNullOrBlank()) {
            Text(
                stringResource(R.string.play_shadow_prefix_note, ltrIsolate(prefixSan)),
                style = ShahTheme.type.caption.copy(fontWeight = FontWeight.Medium),
                color = c.onPrimaryContainer,
            )
        }
    }
}

@Composable
private fun ShadowSourceCard(
    shadow: ShadowOpponent,
    lastSan: String?,
    lastSource: ShadowMoveSource?,
) {
    val c = ShahTheme.colors
    val shape = ShahShape.card
    val message = when (lastSource) {
        null -> {
            val sideCount = shadow.gamesForSide
            if (sideCount > 0) {
                stringResource(
                    R.string.play_shadow_intro_archive,
                    ltrIsolate(shadow.username),
                    formatGameCount(sideCount),
                )
            } else {
                stringResource(
                    R.string.play_shadow_intro_nocache,
                    ltrIsolate(shadow.username),
                    ltrIsolate(shadow.bandLabel),
                )
            }
        }
        is ShadowMoveSource.OpponentArchive -> stringResource(
            R.string.play_shadow_source_archive,
            ltrIsolate(lastSan.orEmpty()),
            lastSource.count,
            lastSource.total,
            formatPercent(lastSource.percent),
            ltrIsolate(lastSource.username),
        )
        is ShadowMoveSource.BandPrior -> {
            val pctText = if (lastSource.percent > 0) formatPercent(lastSource.percent) else formatPercentText("<1")
            val gamesText = formatGameCount(lastSource.games)
            stringResource(
                R.string.play_shadow_source_band,
                ltrIsolate(lastSan.orEmpty()),
                ltrIsolate(lastSource.bandLabel),
                pctText,
                gamesText,
            )
        }
        is ShadowMoveSource.Engine -> stringResource(
            R.string.play_shadow_source_engine,
            ltrIsolate(lastSan.orEmpty()),
            lastSource.estimatedRating,
        )
    }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(c.surface)
            .border(1.dp, c.outline, shape)
            .padding(horizontal = ShahSpace.md, vertical = ShahSpace.sm + 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm),
    ) {
        Text(
            stringResource(R.string.play_shadow_badge),
            style = ShahTheme.type.labelSmall.copy(fontWeight = FontWeight.Bold),
            color = c.primary,
            modifier = Modifier
                .clip(ShahShape.chip)
                .background(c.primaryContainer)
                .padding(horizontal = 8.dp, vertical = 3.dp),
        )
        Text(
            message,
            style = ShahTheme.type.bodySmall,
            color = c.textPrimary,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun SelectedNemesisBanner(
    patternKey: String,
    onClear: () -> Unit,
) {
    val c = ShahTheme.colors
    val shape = ShahShape.card
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(c.warningContainer)
            .border(1.5.dp, c.warning, shape)
            .padding(ShahLayout.cardPadding),
        verticalArrangement = Arrangement.spacedBy(ShahSpace.xs),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                stringResource(R.string.nemesis_play_selected_title, patternName(patternKey)),
                style = ShahTheme.type.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = c.onWarningContainer,
                modifier = Modifier.weight(1f),
            )
            ShahButton(
                text = stringResource(R.string.nemesis_play_clear),
                onClick = onClear,
                variant = ButtonVariant.Ghost,
                size = ButtonSize.Small,
            )
        }
        Text(
            stringResource(R.string.nemesis_play_selected_sub),
            style = ShahTheme.type.bodySmall,
            color = c.onWarningContainer,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NemesisSetupSelector(
    nemeses: List<NemesisState>,
    selectedKey: String?,
    onSelect: (String?) -> Unit,
) {
    val c = ShahTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(ShahSpace.xs)) {
        SectionHeader(stringResource(R.string.nemesis_play_section))
        Text(
            stringResource(R.string.nemesis_play_section_sub),
            style = ShahTheme.type.bodySmall,
            color = c.textSecondary,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm),
            verticalArrangement = Arrangement.spacedBy(ShahSpace.sm),
        ) {
            ShahFilterChip(
                label = stringResource(R.string.nemesis_play_none),
                selected = selectedKey == null,
                onClick = { onSelect(null) },
            )
            nemeses.forEach { nemesis ->
                val power = ltrIsolate(
                    stringResource(
                        R.string.nemesis_power_fraction,
                        nemesis.power.toString(),
                        NemesisRules.MAX_POWER.toString(),
                    ),
                )
                ShahFilterChip(
                    label = "${patternName(nemesis.patternKey)} · $power",
                    selected = selectedKey == nemesis.patternKey,
                    onClick = { onSelect(if (selectedKey == nemesis.patternKey) null else nemesis.patternKey) },
                )
            }
        }
    }
}

@Composable
private fun ActiveNemesisBanner(
    patternKey: String,
    repeatedMoves: List<String>,
    modifier: Modifier = Modifier,
) {
    val c = ShahTheme.colors
    val shape = ShahShape.chip
    val repeated = repeatedMoves.isNotEmpty()
    val bg = if (repeated) c.warningContainer else c.surfaceSunken
    val fg = if (repeated) c.onWarningContainer else c.textPrimary
    val statusColor = if (repeated) c.warning else c.success
    Row(
        modifier
            .clip(shape)
            .background(bg)
            .border(1.dp, if (repeated) c.warning else c.outline, shape)
            .padding(horizontal = ShahSpace.md, vertical = ShahSpace.xs + 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            stringResource(R.string.nemesis_play_banner, patternName(patternKey)),
            style = ShahTheme.type.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            color = fg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text(
            if (repeated) {
                stringResource(R.string.nemesis_play_banner_repeated, ltrIsolate(repeatedMoves.take(2).joinToString(", ")))
            } else {
                stringResource(R.string.nemesis_play_banner_clean)
            },
            style = ShahTheme.type.caption.copy(fontWeight = FontWeight.SemiBold),
            color = statusColor,
        )
    }
}

@Composable
private fun NemesisSummaryCard(
    patternKey: String,
    outcome: NemesisGameOutcome,
    powerAfter: Int?,
    repeatedMoves: List<String>,
) {
    val c = ShahTheme.colors
    val name = patternName(patternKey)
    val shape = ShahShape.card
    val (bg, border, titleColor, bodyColor) = when (outcome) {
        NemesisGameOutcome.SEAL_EARNED, NemesisGameOutcome.NEMESIS_BROKEN ->
            listOf(c.successContainer, c.success, c.onSuccessContainer, c.onSuccessContainer)
        NemesisGameOutcome.PATTERN_REPEATED ->
            listOf(c.warningContainer, c.warning, c.onWarningContainer, c.onWarningContainer)
        NemesisGameOutcome.ALREADY_EARNED, NemesisGameOutcome.TOO_SHORT ->
            listOf(c.surface, c.outline, c.textPrimary, c.textSecondary)
    }
    val title = when (outcome) {
        NemesisGameOutcome.SEAL_EARNED -> stringResource(R.string.nemesis_summary_earned_title)
        NemesisGameOutcome.NEMESIS_BROKEN -> stringResource(R.string.nemesis_summary_broken_title)
        NemesisGameOutcome.ALREADY_EARNED -> stringResource(R.string.nemesis_summary_already_title)
        NemesisGameOutcome.PATTERN_REPEATED -> stringResource(R.string.nemesis_summary_repeated_title)
        NemesisGameOutcome.TOO_SHORT -> stringResource(R.string.nemesis_summary_short_title)
    }
    val body = when (outcome) {
        NemesisGameOutcome.SEAL_EARNED -> {
            val fraction = ltrIsolate(
                stringResource(
                    R.string.nemesis_power_fraction,
                    (powerAfter ?: 0).toString(),
                    NemesisRules.MAX_POWER.toString(),
                ),
            )
            stringResource(R.string.nemesis_summary_earned_body, name, fraction)
        }
        NemesisGameOutcome.NEMESIS_BROKEN -> stringResource(R.string.nemesis_summary_broken_body, name)
        NemesisGameOutcome.ALREADY_EARNED -> stringResource(R.string.nemesis_summary_already_body, name)
        NemesisGameOutcome.PATTERN_REPEATED -> stringResource(
            R.string.nemesis_summary_repeated_body,
            name,
            ltrIsolate(repeatedMoves.take(3).joinToString(", ")),
        )
        NemesisGameOutcome.TOO_SHORT -> stringResource(
            R.string.nemesis_summary_short_body,
            formatMoveCount(NemesisSteering.MIN_CLEAN_HUMAN_MOVES),
            name,
        )
    }
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(bg)
            .border(1.5.dp, border, shape)
            .padding(ShahLayout.cardPadding),
        verticalArrangement = Arrangement.spacedBy(ShahSpace.xs),
    ) {
        Text(title, style = ShahTheme.type.titleSmall.copy(fontWeight = FontWeight.Bold), color = titleColor)
        Text(body, style = ShahTheme.type.bodySmall, color = bodyColor)
    }
}
