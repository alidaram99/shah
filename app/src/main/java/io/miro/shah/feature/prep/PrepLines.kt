package io.miro.shah.feature.prep

import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Side
import io.miro.shah.core.data.learning.RepertoireLine
import io.miro.shah.feature.review.MoveLabel
import io.miro.shah.feature.review.VarMove
import kotlin.math.roundToInt

internal data class PrepReply(val uci: String, val count: Int, val total: Int) {
    val percent: Int get() = (100.0 * count / total).roundToInt()
}

/** Exact move-order sample. Each percentage is conditional on games with a next move at this position. */
internal fun replies(games: List<PrepGame>, path: List<String>): List<PrepReply> {
    val counts = games.asSequence().filter { game ->
        game.moves.size > path.size && path.indices.all { game.moves[it] == path[it] }
    }.groupingBy { it.moves[path.size] }.eachCount()
    val total = counts.values.sum()
    return counts.map { (uci, count) -> PrepReply(uci, count, total) }
        .sortedWith(compareByDescending<PrepReply> { it.count }.thenBy { it.uci })
}

/** Your repertoire guides your turns when it reaches the current position. The archive supplies the other turns. */
internal fun expectedLine(
    games: List<PrepGame>,
    prefix: List<String>,
    you: Side,
    repertoire: List<RepertoireLine>,
): List<String> {
    val path = prefix.toMutableList()
    var position = path.fold(Position.fromFen(Position.START_FEN)) { p, move -> p.play(move) }
    val known = repertoire.filter { it.side == you }.flatMap { line ->
        line.answers.map { line.positions[it].key to line.moves[it] }
    }.toMap()
    while (path.size < maxOf(12, prefix.size + 2)) {
        val observed = replies(games, path.toList())
        val knownMove = known[position.key]?.takeIf { candidate -> observed.any { it.uci == candidate } }
        val next = (if (position.sideToMove == you) knownMove else null) ?: observed.firstOrNull()?.uci ?: break
        path += next
        position = position.play(next)
    }
    return path
}

private val significantErrors = setOf(MoveLabel.MISTAKE, MoveLabel.BLUNDER, MoveLabel.MISS)

internal fun firstOpponentError(graded: List<VarMove>, you: Side): IndexedValue<VarMove>? =
    graded.withIndex().firstOrNull { (_, move) -> move.side != you && move.label in significantErrors }

internal data class ClockHabit(val medianSeconds: Double, val count: Int)

internal fun clockHabit(games: List<PrepGame>, moves: IntRange): ClockHabit? {
    val values = games.flatMap { it.clock }.filter { it.move in moves }.map { it.spentMs }.sorted()
    if (values.isEmpty()) return null
    val midpoint = values.size / 2
    val median = if (values.size % 2 == 0) (values[midpoint - 1] + values[midpoint]) / 2.0 else values[midpoint].toDouble()
    return ClockHabit(median / 1000, values.size)
}
