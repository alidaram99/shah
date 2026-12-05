package io.miro.shah.core.sources.puzzles

/**
 * One puzzle from the Lichess puzzle database (CC0). Field semantics follow https://database.lichess.org/#puzzles:
 * [fen] is the position *before the opponent's move*; [moves] are UCI; `moves[0]` is the opponent's move that
 * sets up the puzzle and the player solves with `moves[1]`, `moves[3]`, … (`moves[2]`, … are forced replies).
 */
data class LichessPuzzle(
    val id: String,
    val fen: String,
    val moves: List<String>,
    val rating: Int,
    val ratingDeviation: Int,
    val popularity: Int,
    val nbPlays: Int,
    val themes: List<String>,
    val gameUrl: String?,
    val openingTags: List<String>,
) {
    /** The opponent move played on [fen] before the puzzle starts. */
    val setupMove: String get() = moves.first()

    /** Moves after the setup move: player, reply, player, … (the player's moves are at even indices). */
    val solution: List<String> get() = moves.drop(1)

    /** The player's own moves only. */
    val playerMoves: List<String> get() = solution.filterIndexed { i, _ -> i % 2 == 0 }

    /** Side that solves the puzzle: the side NOT to move in [fen]. */
    val solverIsWhite: Boolean get() = fen.split(' ').getOrNull(1) == "b"

    fun hasTheme(theme: String): Boolean = theme in themes
}
