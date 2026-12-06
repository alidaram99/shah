package io.miro.shah.core.designsystem.board

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import io.miro.shah.core.chess.Piece
import io.miro.shah.core.chess.PieceKind
import io.miro.shah.core.designsystem.R
import io.miro.shah.core.designsystem.ShahElevation
import io.miro.shah.core.designsystem.ShahRadius
import io.miro.shah.core.designsystem.ShahTheme
import io.miro.shah.core.designsystem.labelRes
import androidx.compose.foundation.shape.RoundedCornerShape
import kotlin.math.roundToInt

/**
 * Promotion picker (DESIGN-SYSTEM §8.12): four board-square tiles (Q, R, B, N) stacked from the
 * promotion square toward the board centre, queen nearest the pawn, on `surface` with e4. Tapping
 * outside cancels (the pawn returns).
 */
@Composable
internal fun PromotionPicker(
    request: PromotionRequest,
    geometry: BoardGeometry,
    painters: PiecePainters,
    onChoose: (PieceKind?) -> Unit,
) {
    val density = LocalDensity.current
    val context = LocalContext.current
    val colors = ShahTheme.colors
    val sq = geometry.squarePx
    val squareDp = with(density) { sq.toDp() }
    val col = geometry.column(request.to)
    val row = geometry.row(request.to)
    val downward = row <= 3
    val kinds = remember(request) {
        PieceKind.promotions.filter { k -> request.options.any { it.promotion == k } }
    }
    Box(
        Modifier
            .fillMaxSize()
            .background(colors.scrim.copy(alpha = 0.25f))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onChoose(null) }
            .semantics { contentDescription = context.getString(R.string.action_cancel) },
    ) {
        kinds.forEachIndexed { i, kind ->
            val r = if (downward) row + i else row - i
            val x = geometry.inset + col * sq
            val y = geometry.inset + r * sq
            val label = context.getString(R.string.promote_to, context.getString(kind.labelRes))
            Box(
                Modifier
                    .offset { IntOffset(x.roundToInt(), y.roundToInt()) }
                    .size(squareDp)
                    .shadow(ShahElevation.e4, RoundedCornerShape(ShahRadius.xs))
                    .background(colors.surfaceRaised, RoundedCornerShape(ShahRadius.xs))
                    .clickable { onChoose(kind) }
                    .semantics {
                        contentDescription = label
                        role = Role.Button
                    },
            ) {
                Image(
                    painter = painters[Piece(request.side, kind)],
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize().padding(2.dp),
                )
            }
        }
    }
}
