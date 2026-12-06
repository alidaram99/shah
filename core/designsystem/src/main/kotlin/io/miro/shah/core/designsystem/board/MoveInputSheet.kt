package io.miro.shah.core.designsystem.board

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import io.miro.shah.core.chess.Move
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Squares
import io.miro.shah.core.designsystem.R
import io.miro.shah.core.designsystem.ShahSpace
import io.miro.shah.core.designsystem.ShahTheme
import io.miro.shah.core.designsystem.components.ButtonVariant
import io.miro.shah.core.designsystem.components.ShahButton
import io.miro.shah.core.designsystem.components.ShahFilterChip
import io.miro.shah.core.designsystem.components.ShahSheetContent
import io.miro.shah.core.designsystem.components.ShahTextField
import io.miro.shah.core.designsystem.labelRes
import io.miro.shah.core.designsystem.ltrIsolate

/** Parses SAN ("Nf3", "exd5", "O-O", "e8=Q") or UCI ("g1f3", "e7e8q"); null if not legal here. */
fun parseTypedMove(position: Position, text: String): Move? {
    val t = text.trim()
    if (t.isEmpty()) return null
    Move.parse(t.lowercase())?.let { if (position.isLegal(it)) return it }
    return runCatching { position.moveFromSan(t) }.getOrNull()?.takeIf { position.isLegal(it) }
}

/**
 * Accessible move input (BOARD.md §7.4), opened from the board's ⋮ "Enter move" and from the
 * TalkBack custom action. Step 1: choose a piece (with its square). Step 2: choose a destination
 * (only legal ones, labelled in SAN). Or type SAN/UCI. Put it inside [io.miro.shah.core.designsystem.components.ShahModalBottomSheet].
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MoveInputSheet(
    position: Position,
    onMove: (Move) -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val c = ShahTheme.colors
    val legal = remember(position) { position.legalMoves() }
    val origins = remember(legal) { legal.map { it.from }.distinct().sortedWith(compareBy({ -(position[it]?.kind?.value ?: 0) }, { it })) }
    var from by rememberSaveable(position.fen) { mutableStateOf<Int?>(null) }
    var chosen by remember(position) { mutableStateOf<Move?>(null) }
    var typed by rememberSaveable(position.fen) { mutableStateOf("") }
    var typedError by remember(position) { mutableStateOf(false) }
    val invalid = stringResource(R.string.move_input_invalid)

    ShahSheetContent(
        title = stringResource(R.string.move_input_title),
        modifier = modifier,
        actions = {
            val typedMove = parseTypedMove(position, typed)
            val move = chosen ?: typedMove
            ShahButton(
                stringResource(R.string.move_input_play),
                onClick = {
                    if (move != null) onMove(move) else typedError = true
                },
                enabled = move != null || typed.isNotBlank(),
                fullWidth = true,
            )
            ShahButton(stringResource(R.string.action_cancel), onCancel, variant = ButtonVariant.Ghost, fullWidth = true)
        },
    ) {
        Text(stringResource(R.string.move_input_piece), style = ShahTheme.type.labelSmall, color = c.textSecondary, modifier = Modifier.semantics { heading() })
        Spacer(Modifier.height(ShahSpace.xs))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm)) {
            for (sq in origins) {
                val p = position[sq] ?: continue
                val label = context.getString(p.kind.labelRes) + " " + ltrIsolate(Squares.name(sq))
                ShahFilterChip(label, selected = from == sq, onClick = { from = sq; chosen = null })
            }
        }
        val f = from
        if (f != null) {
            Spacer(Modifier.height(ShahSpace.lg))
            Text(stringResource(R.string.move_input_destination), style = ShahTheme.type.labelSmall, color = c.textSecondary, modifier = Modifier.semantics { heading() })
            Spacer(Modifier.height(ShahSpace.xs))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm)) {
                for (m in legal.filter { it.from == f }) {
                    val san = position.san(m)
                    ShahFilterChip(ltrIsolate(san), selected = chosen == m, onClick = { chosen = m; typed = "" })
                }
            }
        }
        Spacer(Modifier.height(ShahSpace.lg))
        ShahTextField(
            value = typed,
            onValueChange = { typed = it; typedError = false; if (it.isNotEmpty()) chosen = null },
            label = stringResource(R.string.move_input_text_label),
            placeholder = stringResource(R.string.move_input_text_hint),
            error = if (typedError) invalid else null,
            ltr = true,
            onImeAction = { parseTypedMove(position, typed)?.let(onMove) ?: run { typedError = true } },
        )
    }
}
