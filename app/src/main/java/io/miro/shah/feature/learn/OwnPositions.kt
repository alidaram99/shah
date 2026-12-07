package io.miro.shah.feature.learn

import io.miro.shah.core.chess.Side

/*
 * A position from his own analysed games at the end of a lesson that trains the mistake he made there. The position,
 * the move he played and the better move all come from the stored engine analysis; the words around them are fixed.
 */

/** One of his mistakes, as a lesson can ask it again. */
data class OwnPosition(
    val gameKey: String,
    val ply: Int,
    /** Before his move: his side to move. */
    val fen: String,
    val side: Side,
    val playedSan: String,
    /** The engine's move(s) from the analysis, best first (UCI). */
    val moves: List<String>,
    val opponent: String?,
    val moveNumber: Int,
    /** Pattern keys of the player model this mistake shows. */
    val patterns: Set<String>,
    val endMs: Long,
)

object OwnSteps {

    /**
     * Lessons that ask for moves get one of his positions. Tests keep their fixed items, model games stay model games,
     * and reading-notation lessons are not about the best move.
     */
    fun applies(lesson: Lesson): Boolean = !lesson.isTest &&
        lesson.steps.none { it.type == StepType.GUESS_MOVE } &&
        lesson.steps.any { it.type == StepType.FIND_MOVE && it.accept?.rule?.judge != "exact" }

    /** His newest matching mistakes first; [lessonNumber] rotates them so one course does not repeat one position. */
    fun pick(lesson: Lesson, positions: List<OwnPosition>, lessonNumber: Int): OwnPosition? {
        if (!applies(lesson)) return null
        val matching = positions.filter { p -> p.patterns.any(lesson.patterns::contains) }
            .sortedWith(compareByDescending<OwnPosition> { it.endMs }.thenBy { it.gameKey }.thenBy { it.ply })
        if (matching.isEmpty()) return null
        return matching[(lessonNumber - 1).coerceAtLeast(0) % matching.size]
    }

    fun step(p: OwnPosition, formatSan: (String) -> String): Step {
        val played = formatSan(p.playedSan)
        val opponent = p.opponent?.let(formatSan)
        return Step(
            type = StepType.FIND_MOVE,
            id = "own:${p.gameKey}:${p.ply}",
            fen = p.fen,
            orientation = if (p.side == Side.WHITE) "white" else "black",
            prompt = LText(
                ar = "من مباراتك أنت" + (opponent?.let { " ضد $it" } ?: "") + "، النقلة ${p.moveNumber}: لعبت $played. جد نقلة أفضل.",
                en = "From your own game" + (opponent?.let { " against $it" } ?: "") + ", move ${p.moveNumber}: you played $played. Find a better move.",
            ),
            solution = listOf(p.moves.first()),
            accept = Accept(moves = p.moves, rule = AcceptRule(maxDrop = MAX_DROP)),
            hints = listOf(Hint(level = 1, kind = "piece", square = p.moves.first().take(2)), Hint(level = 2, kind = "reveal")),
            hintCredit = listOf(1.0, 0.75, 0.5),
            explain = LText(
                ar = "{sol0} هي نقلة المحرك في ذلك الموقف. اسأل نديم إن أردت أن تعرف لماذا.",
                en = "{sol0} was the engine's move there. Ask Nadeem if you want to know why.",
            ),
        )
    }

    private const val MAX_DROP = 5.0
}
