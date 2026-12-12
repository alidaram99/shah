package io.miro.shah.core.designsystem.board

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.InfiniteRepeatableSpec
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.miro.shah.core.chess.Move
import io.miro.shah.core.chess.Piece
import io.miro.shah.core.chess.Side
import io.miro.shah.core.chess.Squares
import io.miro.shah.core.designsystem.ArrowGeometry
import io.miro.shah.core.designsystem.ArrowKind
import io.miro.shah.core.designsystem.BadgeTokens
import io.miro.shah.core.designsystem.BoardMark
import io.miro.shah.core.designsystem.BoardOverlay
import io.miro.shah.core.designsystem.BoardTheme
import io.miro.shah.core.designsystem.InterFamily
import io.miro.shah.core.designsystem.R
import io.miro.shah.core.designsystem.ShahEasing
import io.miro.shah.core.designsystem.ShahHaptic
import io.miro.shah.core.designsystem.ShahMotion
import io.miro.shah.core.designsystem.ShahShape
import io.miro.shah.core.designsystem.ShahTheme
import io.miro.shah.core.designsystem.ShahHaptics
import io.miro.shah.core.designsystem.colorLabelRes
import io.miro.shah.core.designsystem.isArabic
import io.miro.shah.core.designsystem.labelRes
import io.miro.shah.core.designsystem.moveAnnouncement
import io.miro.shah.core.designsystem.nameRes
import io.miro.shah.core.designsystem.rememberShahHaptics
import io.miro.shah.core.designsystem.squareLabel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Shah's one and only chessboard (BOARD.md). Everything is drawn in a single Canvas pass
 * (squares → highlights → coordinates → pieces → arrows → badges → drag ghost). Animations and the
 * drag pointer are read only in the draw phase, so a frame never recomposes the 64 squares.
 *
 * The board never mirrors in RTL: its subtree is forced to LTR and its geometry ignores layout
 * direction. Only [ChessBoardState.orientation] (Flip) changes orientation.
 *
 * @param legalMoves legal moves per origin square; the board knows no chess rules itself.
 * @param onMove called with a legal move made by tap, drag, keyboard, TalkBack or the promotion
 *   picker. Answer with [ChessBoardState.setPosition] (lastMove = that move).
 * @param inset inset style (thumbnails, coach mini-board): radius `sm`, 1dp outline, clipped.
 * @param onRequestMoveInput opens the accessible "Enter move" sheet ([MoveInputSheet]); exposed as a
 *   TalkBack custom action on every square.
 * @param onSquareTap set while the board asks for a square ("tap the piece"): a tap (also a hold, a drag put
 *   back where it started, the keyboard or TalkBack) reports the square instead of selecting a piece. Dragging a
 *   piece to a legal square still moves it.
 */
@Composable
fun ChessBoard(
    state: ChessBoardState,
    modifier: Modifier = Modifier,
    legalMoves: LegalMoveProvider = NoLegalMoves,
    onMove: (Move) -> Unit = {},
    interaction: BoardInteraction = BoardInteraction.ReadOnly,
    decorations: BoardDecorations = BoardDecorations.None,
    pieceSet: PieceSet = PieceSet.Default,
    theme: BoardTheme = ShahTheme.board,
    inset: Boolean = false,
    onRequestMoveInput: (() -> Unit)? = null,
    onSquareTap: ((Int) -> Unit)? = null,
) {
    val reduceMotion = ShahTheme.reduceMotion
    val colors = ShahTheme.colors
    SideEffect { state.reduceMotion = reduceMotion }

    val frame = if (inset) {
        Modifier.clip(ShahShape.boardInset).border(1.dp, colors.outline, ShahShape.boardInset)
    } else Modifier

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        BoxWithConstraints(modifier.aspectRatio(1f).then(frame)) {
            val sizePx = minOf(constraints.maxWidth, constraints.maxHeight).toFloat()
            val orientation = state.orientation
            val geometry = remember(sizePx, orientation) { BoardGeometry(sizePx, orientation) }
            val density = LocalDensity.current
            val context = LocalContext.current
            val haptics = rememberShahHaptics()

            val painters = rememberPiecePainters(pieceSet)
            val squareInt = geometry.squarePx.toInt()
            val bitmaps = remember(painters, squareInt, density) { rasterizePieces(painters, squareInt, density) }
            val coordLabels = rememberCoordinateLabels(geometry.squarePx)
            val badgeDiameter = max(BadgeTokens.sizeOfSquare * geometry.squarePx, with(density) { BadgeTokens.minSize.toPx() })
            val badgeGlyphs = rememberBadgeGlyphs(badgeDiameter)

            val currentLegal by rememberUpdatedState(legalMoves)
            val currentInteraction by rememberUpdatedState(interaction)
            val currentOnMove by rememberUpdatedState(onMove)
            val currentGeometry by rememberUpdatedState(geometry)
            val currentSquareTap by rememberUpdatedState(onSquareTap)

            val handle: (BoardTapOutcome) -> Unit = remember(state, haptics) {
                { outcome -> handleOutcome(outcome, haptics) { currentOnMove(it) } }
            }

            // ---- animations (values are read in draw only) ----------------------------------
            LaunchedEffect(state.transitionId) {
                if (state.moveProgress < 1f) {
                    val easing = if (state.transitionMs == BoardAnimation.UserDrag.durationMs) ShahEasing.Enter else ShahEasing.Standard
                    animate(state.moveProgress, 1f, animationSpec = tween(state.transitionMs, easing = easing)) { v, _ -> state.moveProgress = v }
                }
            }
            LaunchedEffect(state.flipId) {
                if (state.flipProgress < 1f) {
                    animate(0f, 1f, animationSpec = tween(ShahMotion.boardFlipMs, easing = ShahEasing.Standard)) { v, _ -> state.flipProgress = v }
                }
            }
            LaunchedEffect(state.returnId) {
                if (state.returning != null) {
                    if (state.returnProgress < 1f) {
                        animate(0f, 1f, animationSpec = ShahMotion.snapBack(reduceMotion)) { v, _ -> state.returnProgress = v }
                    }
                    state.returning = null
                }
            }
            LaunchedEffect(state.pendingUserMove) {
                if (state.pendingUserMove != null) {
                    delay(ShahMotion.wrongMoveUndoDelayMs.toLong())
                    state.abandonPendingMove()
                }
            }
            val blinkAlpha = remember { mutableFloatStateOf(0f) }
            LaunchedEffect(state.blinkId) {
                if (state.blinkSquare != null) {
                    if (!reduceMotion) {
                        animate(0f, 0f, animationSpec = keyframes {
                            durationMillis = 600
                            1f at 75; 0f at 150; 1f at 225; 0f at 300; 1f at 375; 0f at 450
                        }) { v, _ -> blinkAlpha.floatValue = v }
                    }
                    state.blinkSquare = null
                }
            }
            // Badge pops in after the piece lands.
            val badge = decorations.badge
            val badgeScale = remember { Animatable(1f) }
            val shownBadge = remember { mutableStateOf<BoardBadge?>(null) }
            LaunchedEffect(badge, state.transitionId) {
                shownBadge.value = null
                if (badge == null) return@LaunchedEffect
                snapshotFlow { state.moveProgress }.first { it >= 1f }
                badgeScale.snapTo(if (reduceMotion) 1f else ShahMotion.badgePopFromScale)
                shownBadge.value = badge
                badgeScale.animateTo(1f, ShahMotion.badgePop(reduceMotion))
            }
            // Coach/engine arrows grow over 180 ms when they change.
            val arrows = ArrowLayouts.visibleArrows(decorations.arrows, state.lastMove)
            val arrowGrow = remember { Animatable(1f) }
            val grownFor = remember { mutableStateOf<List<BoardArrow>>(emptyList()) }
            LaunchedEffect(arrows) {
                if (!reduceMotion && arrows.isNotEmpty()) {
                    arrowGrow.snapTo(0f)
                    grownFor.value = arrows
                    arrowGrow.animateTo(1f, tween(ArrowGeometry.growMs, easing = ShahEasing.Standard))
                } else {
                    arrowGrow.snapTo(1f)
                    grownFor.value = arrows
                }
            }
            val hintPulse: State<Float>? = if (decorations.hint != null && !reduceMotion) {
                rememberInfiniteTransition(label = "hint").animateFloat(
                    initialValue = 1f,
                    targetValue = BoardOverlay.hintPulseMinAlpha,
                    animationSpec = InfiniteRepeatableSpec(tween(BoardOverlay.hintPulsePeriodMs / 2), RepeatMode.Reverse),
                    label = "hintPulse",
                )
            } else null
            val markPulse: State<Float>? = if (decorations.pulse != null && !reduceMotion) {
                rememberInfiniteTransition(label = "mark").animateFloat(
                    initialValue = 1f,
                    targetValue = BoardMark.pulseMinAlpha,
                    animationSpec = InfiniteRepeatableSpec(tween(BoardMark.pulsePeriodMs / 2, easing = FastOutSlowInEasing), RepeatMode.Reverse),
                    label = "markPulse",
                )
            } else null

            // Legal targets of the selected/dragged piece (recomposes once per selection, not per frame).
            val selected = state.selected
            val position = state.position
            val targets: List<Int> = remember(selected, position, legalMoves, interaction) {
                val piece = selected?.let { position[it] }
                if (selected == null || piece == null || !interaction.canMove(piece.side, position.sideToMove)) emptyList()
                else legalMoves(selected).map { it.to }.distinct()
            }

            var focused by remember { mutableStateOf(false) }

            val render = BoardRender(
                state = state, geometry = geometry, theme = theme, bitmaps = bitmaps, painters = painters,
                coordLabels = coordLabels, targets = if (interaction.showLegalMoves) targets else emptyList(), decorations = decorations, arrows = arrows,
                arrowGrow = arrowGrow, grownFor = grownFor, badgeScale = badgeScale, shownBadge = shownBadge,
                badgeDiameter = badgeDiameter, badgeGlyphs = badgeGlyphs, badgeRing = if (colors.isDark) BadgeTokens.ringDark else BadgeTokens.ringLight,
                hintPulse = hintPulse, markPulse = markPulse, blinkAlpha = blinkAlpha, focusRing = colors.focusRing,
                showFocus = focused, coordinates = interaction.coordinates,
                px1 = with(density) { 1.dp.toPx() },
            )
            val caches = remember { DrawCaches() }

            Spacer(
                Modifier
                    .fillMaxSize()
                    .drawBehind { render.draw(this, caches) }
                    .pointerInput(state, haptics) {
                        boardGestures(
                            state = state,
                            geometry = { currentGeometry },
                            interaction = { currentInteraction },
                            legal = { currentLegal },
                            haptics = haptics,
                            squareTap = { currentSquareTap },
                            onOutcome = handle,
                        )
                    }
                    .onFocusChanged { focused = it.isFocused }
                    .onPreviewKeyEvent { e ->
                        if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        val cur = state.keyboardCursor ?: geometry.squareAtCell(0, 7)
                        val col = geometry.column(cur)
                        val row = geometry.row(cur)
                        val next = when (e.key) {
                            Key.DirectionLeft -> geometry.squareAtCell((col - 1).coerceAtLeast(0), row)
                            Key.DirectionRight -> geometry.squareAtCell((col + 1).coerceAtMost(7), row)
                            Key.DirectionUp -> geometry.squareAtCell(col, (row - 1).coerceAtLeast(0))
                            Key.DirectionDown -> geometry.squareAtCell(col, (row + 1).coerceAtMost(7))
                            Key.Enter, Key.NumPadEnter, Key.Spacebar -> {
                                currentSquareTap?.invoke(cur) ?: handle(state.tap(cur, interaction, legalMoves)); cur
                            }
                            Key.Escape -> { state.clearSelection(); cur }
                            else -> return@onPreviewKeyEvent false
                        }
                        state.keyboardCursor = next
                        true
                    }
                    .focusable(),
            )

            BoardSquaresSemantics(
                state = state,
                geometry = geometry,
                targets = targets,
                legalMoves = legalMoves,
                interaction = interaction,
                onActivate = { sq -> currentSquareTap?.invoke(sq) ?: handle(state.tap(sq, interaction, legalMoves)) },
                onRequestMoveInput = onRequestMoveInput,
                asksForSquare = onSquareTap != null,
            )

            state.pendingPromotion?.let { req ->
                PromotionPicker(
                    request = req,
                    geometry = geometry,
                    painters = painters,
                    onChoose = { kind -> handle(state.choosePromotion(kind, interaction)) },
                )
            }

            // Polite live region for move announcements.
            val announcement = state.announcement ?: state.spokenMove?.let { moveAnnouncement(context, it) }
            Box(
                Modifier
                    .size(1.dp)
                    .semantics {
                        liveRegion = LiveRegionMode.Polite
                        if (announcement != null) contentDescription = announcement
                    },
            )
        }
    }
}

val NoLegalMoves: LegalMoveProvider = { emptyList() }

private fun handleOutcome(outcome: BoardTapOutcome, haptics: ShahHaptics, onMove: (Move) -> Unit) {
    when (outcome) {
        is BoardTapOutcome.Selected -> haptics.perform(ShahHaptic.PickUp)
        is BoardTapOutcome.Moved -> {
            haptics.perform(if (outcome.capture) ShahHaptic.Capture else ShahHaptic.MoveCommitted)
            onMove(outcome.move)
        }
        BoardTapOutcome.Rejected -> haptics.perform(ShahHaptic.Illegal)
        is BoardTapOutcome.PromotionRequested, BoardTapOutcome.Cleared, BoardTapOutcome.Ignored -> Unit
    }
}

// -------------------------------------------------------------------------------------------------
// Gestures: tap, drag (8dp slop or 120 ms hold), long-press arrows (300 ms)
// -------------------------------------------------------------------------------------------------

private suspend fun androidx.compose.ui.input.pointer.PointerInputScope.boardGestures(
    state: ChessBoardState,
    geometry: () -> BoardGeometry,
    interaction: () -> BoardInteraction,
    legal: () -> LegalMoveProvider,
    haptics: ShahHaptics,
    squareTap: () -> ((Int) -> Unit)?,
    onOutcome: (BoardTapOutcome) -> Unit,
) {
    val slop = ShahMotion.dragStartSlopDp.dp.toPx()
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        if (state.pendingPromotion != null) return@awaitEachGesture
        val g = geometry()
        val inter = interaction()
        val sq = g.squareAt(down.position)
        val canDrag = sq != null && state.canPickUp(sq, inter, legal())
        val arrowsAllowed = inter.allowArrowDrawing && sq != null
        val ask = squareTap()
        // In Review (arrows allowed) a still hold means "draw an arrow", so drag starts on movement only. While the
        // board asks for a square a still hold is a slow tap.
        val holdToDrag = canDrag && !arrowsAllowed && ask == null
        var dragging = false
        var arrowMode = false
        val start = down.uptimeMillis
        var now = start
        var last = down.position
        while (true) {
            val waitMs: Long = when {
                dragging || arrowMode -> Long.MAX_VALUE
                holdToDrag -> ShahMotion.dragHoldMs - (now - start)
                arrowsAllowed -> ShahMotion.longPressArrowMs - (now - start)
                else -> Long.MAX_VALUE
            }
            val event = if (waitMs == Long.MAX_VALUE) awaitPointerEvent()
            else withTimeoutOrNull(waitMs.coerceAtLeast(1L)) { awaitPointerEvent() }
            if (event == null) {
                if (holdToDrag && !dragging) {
                    if (state.startDrag(sq!!, inter, legal(), last)) {
                        dragging = true
                        haptics.perform(ShahHaptic.PickUp)
                    }
                } else if (arrowsAllowed && !arrowMode) {
                    arrowMode = true
                    state.arrowDraftFrom = sq
                    state.arrowDraftTo = sq
                    haptics.perform(ShahHaptic.LongPress)
                }
                continue
            }
            val change = event.changes.firstOrNull { it.id == down.id } ?: break
            if (change.changedToUp()) {
                val up = change.position
                when {
                    // Asked for a square: a piece put back where it was is a tap on it.
                    ask != null && sq != null && g.squareAt(up) == sq -> {
                        change.consume()
                        state.cancelDrag()
                        state.clearSelection()
                        dragging = false
                        ask(sq)
                    }
                    dragging -> {
                        change.consume()
                        val lifted = up - Offset(0f, ShahMotion.dragLiftOffsetSquares * g.squarePx)
                        onOutcome(state.endDrag(g.squareAt(up), g.boardPointOf(lifted), legal(), interaction()))
                    }
                    arrowMode -> {
                        change.consume()
                        val to = g.squareAt(up)
                        val from = state.arrowDraftFrom
                        state.arrowDraftFrom = null
                        state.arrowDraftTo = null
                        if (from != null && to != null) state.toggleUserArrow(from, to)
                    }
                    sq != null && ask == null -> {
                        change.consume()
                        if (inter.allowArrowDrawing && (state.userArrows.isNotEmpty() || state.userCircles.isNotEmpty())) state.clearUserArrows()
                        onOutcome(state.tap(sq, inter, legal()))
                    }
                }
                break
            }
            if (change.isConsumed && !dragging && !arrowMode) break // a parent (e.g. a scroller) took it
            last = change.position
            now = change.uptimeMillis
            if (!dragging && !arrowMode && (last - down.position).getDistance() > slop) {
                if (canDrag && state.startDrag(sq!!, inter, legal(), last)) {
                    dragging = true
                    haptics.perform(ShahHaptic.PickUp)
                } else if (ask == null && (!arrowsAllowed || (change.uptimeMillis - start) < ShahMotion.longPressArrowMs)) {
                    // A swipe that isn't a drag: let scrollers have it.
                    break
                }
            }
            if (dragging) {
                state.dragPointer = last
                change.consume()
            } else if (arrowMode) {
                state.arrowDraftTo = g.squareAt(last)
                change.consume()
            }
        }
        if (dragging && state.dragFrom != null) state.cancelDrag()
        if (arrowMode) {
            state.arrowDraftFrom = null
            state.arrowDraftTo = null
        }
    }
}

// -------------------------------------------------------------------------------------------------
// Accessibility: one invisible semantics node per square (static between moves)
// -------------------------------------------------------------------------------------------------

@Composable
private fun BoardSquaresSemantics(
    state: ChessBoardState,
    geometry: BoardGeometry,
    targets: List<Int>,
    legalMoves: LegalMoveProvider,
    interaction: BoardInteraction,
    onActivate: (Int) -> Unit,
    onRequestMoveInput: (() -> Unit)?,
    asksForSquare: Boolean,
) {
    val context = LocalContext.current
    val position = state.position
    val selected = state.selected
    val lastMove = state.lastMove
    val selectedWord = context.getString(R.string.a11y_selected)
    val legalWord = context.getString(R.string.a11y_legal_move)
    val lastWord = context.getString(R.string.a11y_last_move)
    val checkWord = context.getString(R.string.a11y_in_check)
    val describeLabel = context.getString(R.string.a11y_describe_position)
    val showLegalLabel = context.getString(R.string.a11y_show_legal_moves)
    val enterLabel = context.getString(R.string.a11y_enter_move_by_list)
    val separator = context.getString(R.string.a11y_board_separator)
    val order = remember(geometry.orientation) { (0..7).flatMap { row -> (0..7).map { col -> geometry.squareAtCell(col, row) } } }

    Layout(
        modifier = Modifier.semantics { isTraversalGroup = true },
        content = {
            for ((index, sq) in order.withIndex()) {
                val piece = position[sq]
                val label = squareLabel(context, sq, piece)
                val stateWords = buildList {
                    if (sq == selected) add(selectedWord)
                    if (sq in targets) add(legalWord)
                    if (lastMove != null && (sq == lastMove.from || sq == lastMove.to)) add(lastWord)
                    if (sq == position.checkSquare) add(checkWord)
                }.joinToString(separator)
                val canActivate = state.pendingPromotion == null && state.pendingUserMove == null &&
                    (asksForSquare || sq == selected || sq in targets || state.canPickUp(sq, interaction, legalMoves))
                Box(
                    Modifier.semantics {
                        contentDescription = label
                        if (stateWords.isNotEmpty()) stateDescription = stateWords
                        traversalIndex = index.toFloat()
                        if (canActivate) {
                            role = Role.Button
                            onClick { onActivate(sq); true }
                        }
                        customActions = buildList {
                            add(CustomAccessibilityAction(describeLabel) {
                                state.announcement = describePosition(context, state.position); true
                            })
                            if (piece != null && interaction.canMove(piece.side, position.sideToMove)) {
                                add(CustomAccessibilityAction(showLegalLabel) {
                                    state.announcement = describeLegalMoves(context, sq, piece, legalMoves(sq)); true
                                })
                            }
                            if (onRequestMoveInput != null) add(CustomAccessibilityAction(enterLabel) { onRequestMoveInput(); true })
                        }
                    },
                )
            }
        },
    ) { measurables, constraints ->
        val boxes = order.map { sq ->
            val topLeft = geometry.topLeft(sq)
            val left = topLeft.x.roundToInt()
            val top = topLeft.y.roundToInt()
            val width = (topLeft.x + geometry.squarePx).roundToInt() - left
            val height = (topLeft.y + geometry.squarePx).roundToInt() - top
            IntOffset(left, top) to Constraints.fixed(width, height)
        }
        val placeables = measurables.mapIndexed { i, measurable -> measurable.measure(boxes[i].second) }
        layout(constraints.maxWidth, constraints.maxHeight) {
            placeables.forEachIndexed { i, placeable ->
                val offset = boxes[i].first
                placeable.place(offset.x, offset.y)
            }
        }
    }
}

internal fun describePosition(context: android.content.Context, position: BoardPosition): String =
    Side.entries.joinToString(". ") { side ->
        val pieces = position.occupied().filter { position[it]!!.side == side }
            .sortedBy { -position[it]!!.kind.value }
            .joinToString(", ") { sq -> context.getString(position[sq]!!.kind.labelRes) + " " + BoardSpeechNames.coordinate(sq, isArabic(context)) }
        context.getString(R.string.a11y_position_side, context.getString(side.nameRes), pieces.ifEmpty { context.getString(R.string.a11y_none) })
    }

internal fun describeLegalMoves(context: android.content.Context, square: Int, piece: Piece, moves: List<Move>): String {
    if (moves.isEmpty()) return context.getString(R.string.a11y_no_legal_moves)
    val who = context.getString(piece.kind.labelRes) + " " + BoardSpeechNames.coordinate(square, isArabic(context))
    val targets = moves.map { BoardSpeechNames.coordinate(it.to, isArabic(context)) }.distinct()
    return context.getString(R.string.a11y_legal_moves_for, who, targets.joinToString(context.getString(R.string.a11y_board_separator)))
}

// -------------------------------------------------------------------------------------------------
// Coordinates
// -------------------------------------------------------------------------------------------------

/** Canonical board canvas draw order (BOARD.md §1.4): coordinates sit over pieces and under arrows. */
internal enum class BoardDrawLayer { Squares, Highlights, Pieces, Coordinates, Arrows, Badges, DragGhost }

internal val BoardDrawOrder: List<BoardDrawLayer> = listOf(
    BoardDrawLayer.Squares,
    BoardDrawLayer.Highlights,
    BoardDrawLayer.Pieces,
    BoardDrawLayer.Coordinates,
    BoardDrawLayer.Arrows,
    BoardDrawLayer.Badges,
    BoardDrawLayer.DragGhost,
)

/** True when inside coordinates should be drawn (hidden below [BoardOverlay.coordMinSquare]). */
internal fun shouldDrawCoordinates(mode: CoordinatesMode, squarePx: Float, minSquarePx: Float): Boolean =
    mode == CoordinatesMode.Inside && squarePx >= minSquarePx

/** Top-left draw offset for a bottom-right file coordinate label inside a square of [squarePx]. */
internal fun coordinateFileOffset(squareTopLeft: Offset, squarePx: Float, textWidthPx: Int, textHeightPx: Int): Offset {
    val pad = squarePx * BoardOverlay.coordPadOfSquare
    return Offset(
        squareTopLeft.x + squarePx - pad - textWidthPx,
        squareTopLeft.y + squarePx - pad * 0.5f - textHeightPx,
    )
}

/** Top-left draw offset for a top-left rank coordinate label inside a square of [squarePx]. */
internal fun coordinateRankOffset(squareTopLeft: Offset, squarePx: Float): Offset {
    val pad = squarePx * BoardOverlay.coordPadOfSquare
    return Offset(squareTopLeft.x + pad, squareTopLeft.y + pad * 0.5f)
}

internal class CoordinateLabels(val files: List<TextLayoutResult>, val ranks: List<TextLayoutResult>)

@Composable
private fun rememberCoordinateLabels(squarePx: Float): CoordinateLabels {
    val measurer = rememberTextMeasurer(cacheSize = 16)
    val density = LocalDensity.current
    return remember(squarePx, density, measurer) {
        val minPx = with(density) { BoardOverlay.coordMinSize.toPx() }
        val px = max(squarePx * BoardOverlay.coordSizeOfSquare, minPx)
        // Size is a fraction of the square, so it must not grow again with the font scale.
        val size = with(density) { (px / fontScale).toDp().value }.sp
        val style = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.Bold, fontSize = size, lineHeight = size)
        CoordinateLabels(
            files = ('a'..'h').map { measurer.measure(it.toString(), style, layoutDirection = LayoutDirection.Ltr) },
            ranks = ('1'..'8').map { measurer.measure(it.toString(), style, layoutDirection = LayoutDirection.Ltr) },
        )
    }
}

// -------------------------------------------------------------------------------------------------
// Rendering
// -------------------------------------------------------------------------------------------------

internal class DrawCaches {
    val shaft = Path()
    val arrowLabel = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.WHITE
        textAlign = android.graphics.Paint.Align.CENTER
        typeface = android.graphics.Typeface.DEFAULT_BOLD
    }
    val head = Path()
    val layerPaint = Paint()
    var dashFor = -1f
    var dash: PathEffect? = null
    var checkFor = -1f
    var checkBrush: Brush? = null
    var shadowFor = -1f
    var shadowBrush: Brush? = null
}

private class BoardRender(
    val state: ChessBoardState,
    val geometry: BoardGeometry,
    val theme: BoardTheme,
    val bitmaps: PieceBitmaps,
    val painters: PiecePainters,
    val coordLabels: CoordinateLabels,
    val targets: List<Int>,
    val decorations: BoardDecorations,
    val arrows: List<BoardArrow>,
    val arrowGrow: Animatable<Float, *>,
    val grownFor: State<List<BoardArrow>>,
    val badgeScale: Animatable<Float, *>,
    val shownBadge: State<BoardBadge?>,
    val badgeDiameter: Float,
    val badgeGlyphs: BadgeGlyphs,
    val badgeRing: Color,
    val hintPulse: State<Float>?,
    val markPulse: State<Float>?,
    val blinkAlpha: androidx.compose.runtime.MutableFloatState,
    val focusRing: Color,
    val showFocus: Boolean,
    val coordinates: CoordinatesMode,
    val px1: Float,
) {
    fun draw(scope: DrawScope, c: DrawCaches) = with(scope) {
        val g = geometry
        val sq = g.squarePx
        if (sq <= 0f) return@with
        val squareSize = Size(sq, sq)
        val flip = state.flipProgress
        val rot = 180f * (1f - flip)
        val pivot = Offset(g.inset + g.boardPx / 2f, g.inset + g.boardPx / 2f)

        // 1. Squares (symmetric under the 180° flip, so they are never rotated).
        drawRect(theme.light, Offset(g.inset, g.inset), Size(g.boardPx, g.boardPx))
        for (s in 0 until 64) if (!g.isLightSquare(s)) drawRect(theme.dark, g.topLeft(s), squareSize)

        rotatedIf(rot, pivot) {
            // 2. Highlights, bottom → top: last move, check, premove, selected, hint, key squares, legal, drag target.
            state.lastMove?.let { m ->
                drawRect(BoardOverlay.lastMoveColor(theme, g.isLightSquare(m.from)), g.topLeft(m.from), squareSize)
                drawRect(BoardOverlay.lastMoveColor(theme, g.isLightSquare(m.to)), g.topLeft(m.to), squareSize)
            }
            state.position.checkSquare?.let { drawCheck(it, 1f, c) }
            state.blinkSquare?.let { b -> if (blinkAlpha.floatValue > 0f) drawCheck(b, blinkAlpha.floatValue, c) }
            decorations.premove?.let { m ->
                drawRect(BoardOverlay.premove, g.topLeft(m.from), squareSize)
                drawRect(BoardOverlay.premove, g.topLeft(m.to), squareSize)
            }
            (state.dragFrom ?: state.selected)?.let { sqIdx ->
                drawRect(BoardOverlay.selectedColor(theme, g.isLightSquare(sqIdx)), g.topLeft(sqIdx), squareSize)
            }
            decorations.hint?.let { h ->
                val a = hintPulse?.value ?: 1f
                innerStroke(h, BoardOverlay.hint.copy(alpha = a), BoardOverlay.hintStroke.toPx())
            }
            for (circle in decorations.circles) ring(circle.square, circle.kind.color)
            for (circle in state.userCircles) ring(circle.square, circle.kind.color)
            val draftFrom = state.arrowDraftFrom
            if (draftFrom != null && state.arrowDraftTo == draftFrom) ring(draftFrom, ArrowKind.User.color)
            for (t in targets) {
                val center = g.center(t)
                if (state.position[t] != null) {
                    val w = BoardOverlay.legalCaptureRingOfSquare * sq
                    drawCircle(BoardOverlay.legal, sq / 2f - w / 2f, center, style = Stroke(w))
                } else {
                    drawCircle(BoardOverlay.legal, BoardOverlay.legalDotDiameterOfSquare * sq / 2f, center)
                }
            }
            if (state.dragFrom != null && state.dragPointer.isSpecified) {
                g.squareAt(state.dragPointer)?.let { innerStroke(it, BoardOverlay.dragTarget, BoardOverlay.dragTargetStroke.toPx()) }
            }
            if (showFocus) state.keyboardCursor?.let { innerStroke(it, focusRing, 2.dp.toPx()) }
        }

        // 3. Pieces (BOARD.md §1.4: pieces draw under coordinates so piece bases never cover corner labels).
        rotatedIf(rot, pivot) {
            drawPieces(rot)
        }

        // 4. Coordinates (drawn above pieces, below arrows; never rotate; hidden on small boards < 28dp/sq).
        if (shouldDrawCoordinates(coordinates, sq, BoardOverlay.coordMinSquare.toPx())) {
            if (flip < 1f) drawCoordinates(g.copy(orientation = g.orientation.opposite), 1f - flip)
            drawCoordinates(g, flip)
        }

        // 5. Square marks (v1.1 pulse ring: over pieces, under arrows), then arrows.
        rotatedIf(rot, pivot) {
            decorations.pulse?.let { p ->
                drawCircle(
                    BoardMark.pulse.copy(alpha = markPulse?.value ?: 1f),
                    BoardMark.pulseRadius * sq,
                    g.center(p),
                    style = Stroke(BoardMark.pulseStroke * sq),
                )
            }
            val growing = grownFor.value == arrows
            val idx = ArrowLayouts.sharedTargetIndices(arrows.map { it.to } + state.userArrows.map { it.to })
            val growProgress = if (growing) arrowGrow.value else 0f
            val labelled = ArrayList<Pair<BoardArrow, ArrowLayout>>(arrows.size)
            arrows.forEachIndexed { i, a ->
                val layout = drawArrow(a, growProgress, idx[i], c)
                if (layout != null && a.label != null && growProgress >= 0.99f) labelled += a to layout
            }
            state.userArrows.forEachIndexed { i, a ->
                val layout = drawArrow(a, 1f, idx[arrows.size + i], c)
                if (layout != null && a.label != null) labelled += a to layout
            }
            val df = state.arrowDraftFrom
            val dt = state.arrowDraftTo
            if (df != null && dt != null && dt != df) drawArrow(BoardArrow(df, dt, ArrowKind.User), 1f, 0, c)
            if (labelled.isNotEmpty()) drawArrowLabels(labelled, c)
        }

        // 6. Badge (only once the board is upright and the piece has landed).
        val b = shownBadge.value
        if (b != null && flip >= 1f && state.moveProgress >= 1f) {
            val center = badgeCenter(g, b.square, badgeDiameter)
            drawQualityBadge(b.quality, center, badgeDiameter, badgeRing, BadgeTokens.ringWidth.toPx(), badgeGlyphs, badgeScale.value)
        }

        // 7. Drag ghost: 115%, lifted 0.25 square above the finger, e4 shadow.
        val from = state.dragFrom
        val pointer = state.dragPointer
        if (from != null && pointer.isSpecified) {
            val piece = state.position[from]
            if (piece != null) {
                val center = pointer - Offset(0f, ShahMotion.dragLiftOffsetSquares * sq)
                val size = sq * ShahMotion.dragLiftScale
                if (c.shadowFor != sq) {
                    c.shadowBrush = Brush.radialGradient(listOf(Color(0x401B1D24), Color(0x001B1D24)), Offset.Zero, size * 0.5f)
                    c.shadowFor = sq
                }
                translate(center.x, center.y + sq * 0.12f) { drawCircle(c.shadowBrush!!, size * 0.5f, Offset.Zero) }
                translate(center.x - size / 2f, center.y - size / 2f) {
                    with(painters[piece]) { draw(Size(size, size)) }
                }
            }
        }
    }

    private fun DrawScope.drawPieces(rot: Float) {
        val g = geometry
        val sq = g.squarePx
        val pos = state.position
        val animating = state.moveProgress < 1f
        val t = state.transition
        val promo = state.pendingPromotion
        val pending = state.pendingUserMove
        val returning = state.returning
        for (s in 0 until 64) {
            val piece = pos[s] ?: continue
            if (animating && s in t.animatedTargets) continue
            if (promo != null && (s == promo.from || s == promo.to)) continue
            if (pending?.dropPoint != null && s == pending.move.from) continue
            if (returning != null && s == returning.square) continue
            val alpha = if (s == state.dragFrom) 0.30f else 1f
            drawPiece(piece, g.center(s), alpha, rot)
        }
        if (animating) {
            val p = state.moveProgress
            val ms = state.transitionMs.coerceAtLeast(1)
            val fadeOut = (1f - p * ms / ShahMotion.captureFadeMs).coerceIn(0f, 1f)
            for ((s, piece) in t.vanished) if (fadeOut > 0f) drawPiece(piece, g.center(s), fadeOut, rot)
            for ((s, piece) in t.appeared) drawPiece(piece, g.center(s), p, rot)
            for (m in t.motions) {
                val center = lerp(g.centerOf(m.from), g.center(m.to), p)
                if (m.promotedTo != null) {
                    // Cross-fade to the promoted piece over the last 120 ms.
                    val k = ((p * ms - (ms - ShahMotion.captureFadeMs)) / ShahMotion.captureFadeMs).coerceIn(0f, 1f)
                    if (k < 1f) drawPiece(m.piece, center, 1f - k, rot)
                    if (k > 0f) drawPiece(m.promotedTo, center, k, rot)
                } else drawPiece(m.piece, center, 1f, rot)
            }
        }
        if (promo != null) pos[promo.from]?.let { drawPiece(it, g.center(promo.to), 1f, rot) }
        if (pending?.dropPoint != null) pos[pending.move.from]?.let { drawPiece(it, g.centerOf(pending.dropPoint), 1f, rot) }
        if (returning != null) pos[returning.square]?.let {
            drawPiece(it, lerp(g.centerOf(returning.from), g.center(returning.square), state.returnProgress), 1f, rot)
        }
    }

    private fun DrawScope.drawPiece(piece: Piece, center: Offset, alpha: Float, rot: Float) {
        val n = bitmaps.sizePx
        val dst = IntOffset((center.x - n / 2f).roundToInt(), (center.y - n / 2f).roundToInt())
        if (rot == 0f) {
            drawImage(bitmaps[piece], dstOffset = dst, dstSize = IntSize(n, n), alpha = alpha)
        } else {
            rotate(-rot, center) { drawImage(bitmaps[piece], dstOffset = dst, dstSize = IntSize(n, n), alpha = alpha) }
        }
    }

    private fun DrawScope.drawCoordinates(g: BoardGeometry, alpha: Float) {
        if (alpha <= 0f) return
        val sq = g.squarePx
        for (s in g.fileLabelSquares()) {
            val layout = coordLabels.files[Squares.file(s)]
            val tl = g.topLeft(s)
            val color = if (g.isLightSquare(s)) theme.coordOnLight else theme.coordOnDark
            drawText(layout, color, coordinateFileOffset(tl, sq, layout.size.width, layout.size.height), alpha = alpha)
        }
        for (s in g.rankLabelSquares()) {
            val layout = coordLabels.ranks[Squares.rank(s)]
            val tl = g.topLeft(s)
            val color = if (g.isLightSquare(s)) theme.coordOnLight else theme.coordOnDark
            drawText(layout, color, coordinateRankOffset(tl, sq), alpha = alpha)
        }
    }

    private fun DrawScope.drawCheck(square: Int, alpha: Float, c: DrawCaches) {
        val sq = geometry.squarePx
        if (c.checkFor != sq) {
            c.checkBrush = Brush.radialGradient(listOf(BoardOverlay.checkCenter, BoardOverlay.checkEdge), Offset(sq / 2f, sq / 2f), sq * 0.62f)
            c.checkFor = sq
        }
        val tl = geometry.topLeft(square)
        translate(tl.x, tl.y) {
            drawRect(c.checkBrush!!, Offset.Zero, Size(sq, sq), alpha = alpha)
            drawCircle(CheckRing, sq * 0.46f, Offset(sq / 2f, sq / 2f), alpha = alpha, style = Stroke(2.dp.toPx()))
        }
    }

    private fun DrawScope.innerStroke(square: Int, color: Color, width: Float) {
        val tl = geometry.topLeft(square)
        val sq = geometry.squarePx
        drawRect(color, tl + Offset(width / 2f, width / 2f), Size(sq - width, sq - width), style = Stroke(width))
    }

    private fun DrawScope.ring(square: Int, color: Color) {
        val sq = geometry.squarePx
        val w = max(3.dp.toPx(), sq * 0.075f)
        drawCircle(ArrowGeometry.halo, sq / 2f - w / 2f - px1, geometry.center(square), style = Stroke(w + 2 * ArrowGeometry.haloWidth.toPx()))
        drawCircle(color, sq / 2f - w / 2f - px1, geometry.center(square), style = Stroke(w))
    }

    private fun DrawScope.drawArrow(a: BoardArrow, progress: Float, sharedIndex: Int, c: DrawCaches): ArrowLayout? {
        if (progress <= 0f) return null
        val layout = ArrowLayouts.layout(geometry, a.from, a.to, progress, sharedIndex, a.kind.shaftOfSquare) ?: return null
        val sq = geometry.squarePx
        val halo = layout.haloWidth
        c.shaft.rewind()
        layout.shaft.forEachIndexed { i, p -> if (i == 0) c.shaft.moveTo(p.x, p.y) else c.shaft.lineTo(p.x, p.y) }
        c.head.rewind()
        c.head.moveTo(layout.headTip.x, layout.headTip.y)
        c.head.lineTo(layout.headLeft.x, layout.headLeft.y)
        c.head.lineTo(layout.headRight.x, layout.headRight.y)
        c.head.close()
        if (a.kind.dashed && c.dashFor != sq) {
            c.dash = PathEffect.dashPathEffect(floatArrayOf(ArrowGeometry.dash * sq, ArrowGeometry.gap * sq))
            c.dashFor = sq
        }
        val effect = if (a.kind.dashed) c.dash else null
        val hasShaft = layout.shaft.size >= 2 && layout.shaft.zipWithNext().any { (p, q) -> p != q }
        val bounds = Rect(0f, 0f, size.width, size.height)
        // Halo on every arrow (v1.1; one layer, so overlaps don't double the alpha).
        c.layerPaint.alpha = ArrowGeometry.halo.alpha
        drawContext.canvas.saveLayer(bounds, c.layerPaint)
        val haloColor = ArrowGeometry.halo.copy(alpha = 1f)
        if (hasShaft) drawPath(c.shaft, haloColor, style = Stroke(layout.shaftWidth + 2 * halo, cap = StrokeCap.Butt, join = StrokeJoin.Round, pathEffect = effect))
        drawPath(c.head, haloColor, style = Stroke(2 * halo, join = StrokeJoin.Round))
        drawPath(c.head, haloColor)
        drawContext.canvas.restore()
        // Arrow body.
        c.layerPaint.alpha = a.kind.color.alpha
        drawContext.canvas.saveLayer(bounds, c.layerPaint)
        val body = a.kind.color.copy(alpha = 1f)
        if (hasShaft) drawPath(c.shaft, body, style = Stroke(layout.shaftWidth, cap = StrokeCap.Butt, join = StrokeJoin.Round, pathEffect = effect))
        drawPath(c.head, body)
        drawContext.canvas.restore()
        return layout
    }

    private fun DrawScope.drawArrowLabels(items: List<Pair<BoardArrow, ArrowLayout>>, c: DrawCaches) {
        val sq = geometry.squarePx
        val paint = c.arrowLabel
        paint.textSize = sq * 0.29f
        val radius = sq * 0.05f
        val halfHeight = paint.textSize * 0.64f
        val halfWidths = FloatArray(items.size)
        val specs = items.mapIndexed { i, (arrow, layout) ->
            val hw = paint.measureText(arrow.label!!) / 2f + radius * 2f
            halfWidths[i] = hw
            LabelChipSpec(layout, widthPx = hw * 2f, heightPx = halfHeight * 2f)
        }
        val centers = ArrowLayouts.resolveLabelCenters(
            specs = specs,
            boardWidthPx = size.width,
            boardHeightPx = size.height,
            paddingPx = sq * 0.06f,
        )
        val textCenterOffset = (paint.ascent() + paint.descent()) / 2f
        val corner = androidx.compose.ui.geometry.CornerRadius(radius * 2f)
        items.forEachIndexed { i, (arrow, _) ->
            val point = centers[i]
            val hw = halfWidths[i]
            val body = arrow.kind.color.copy(alpha = 1f)
            drawRoundRect(
                color = body,
                topLeft = Offset(point.x - hw, point.y - halfHeight),
                size = androidx.compose.ui.geometry.Size(hw * 2f, halfHeight * 2f),
                cornerRadius = corner,
            )
            drawContext.canvas.nativeCanvas.drawText(
                arrow.label!!,
                point.x,
                point.y - textCenterOffset,
                paint,
            )
        }
    }

    private inline fun DrawScope.rotatedIf(deg: Float, pivot: Offset, block: DrawScope.() -> Unit) {
        if (deg == 0f) block() else rotate(deg, pivot, block)
    }

    private companion object {
        val CheckRing = Color(0xFFE5383B).copy(alpha = 0.60f)
    }
}

