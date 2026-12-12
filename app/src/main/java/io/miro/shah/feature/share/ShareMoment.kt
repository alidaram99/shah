package io.miro.shah.feature.share

import io.miro.shah.R
import io.miro.shah.core.chess.Game
import io.miro.shah.core.chess.GameMove
import io.miro.shah.core.chess.GameResult
import io.miro.shah.core.chess.Move
import io.miro.shah.core.chess.Outcome
import io.miro.shah.core.chess.Pgn
import io.miro.shah.core.chess.PgnTag
import io.miro.shah.core.chess.Piece
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Side
import io.miro.shah.core.chess.Squares
import io.miro.shah.core.designsystem.components.Evaluation
import io.miro.shah.core.designsystem.labelRes
import io.miro.shah.feature.games.GameLabels
import io.miro.shah.feature.mastergames.MasterGameStudyUi
import io.miro.shah.feature.review.ReviewGame

internal data class MomentFrame(
    val fen: String,
    val lastMove: Move?,
    val orientation: Side,
    val verdictRes: Int,
    val evaluation: Evaluation? = null,
    val san: String? = null,
)

internal data class ShareMoment(val game: Game, val ply: Int, val frame: MomentFrame) {
    fun pgn(upToMoment: Boolean): String {
        val moves = if (upToMoment) game.moves.take(ply) else game.moves
        // Rebuild from chess data. Imported headers, comments, commands and variations can contain arbitrary text.
        return Pgn.write(Game(
            tags = game.tags,
            startFen = Position.fromFen(game.startFen).fen,
            moves = moves.map { GameMove(it.uci, it.san) },
            result = if (moves.size == game.plyCount) game.result else GameResult.UNFINISHED,
        ))
    }
}

/** Same owner error as the Review summary, then other curated moments or the final recorded move. */
internal fun decisivePly(game: ReviewGame): Int? =
    game.moments.filter { it.mine && it.label?.isError == true }.minOfOrNull { it.ply }
        ?: game.moments.firstOrNull()?.ply
        ?: game.plyCount.takeIf { it > 0 }

internal fun ReviewGame.momentFrame(ply: Int, orientation: Side = header.me): MomentFrame {
    val move = plies.getOrNull(ply - 1)
    return MomentFrame(
        fenAt(ply), move?.move, orientation,
        (move?.label ?: moments.firstOrNull { it.ply == ply }?.label)
            ?.let { GameLabels.quality(it).labelRes } ?: R.string.share_unclassified,
        evals.getOrNull(ply), move?.san,
    )
}

internal fun ReviewGame.shareMoment(ply: Int, orientation: Side): ShareMoment {
    val moves = plies.map { GameMove(it.uci, it.san) }
    return ShareMoment(
        Game(emptyList(), startFen, moves, result),
        ply, momentFrame(ply, orientation),
    )
}

internal fun MasterGameStudyUi.Ready.shareMoment(): ShareMoment {
    val ply = currentPly
    val moves = game.movesUci.zip(sanMoves) { uci, san -> GameMove(uci, san) }
    val frame = MomentFrame(
        mainPosition.fen, moves.getOrNull(ply - 1)?.move, orientation,
        if (game.momentAt(ply) != null) R.string.share_master_key_move else R.string.share_master_position,
        san = sanMoves.getOrNull(ply - 1),
    )
    val tags = listOf(
        PgnTag("White", game.white), PgnTag("Black", game.black),
        PgnTag("Event", game.event), PgnTag("Date", "${game.year}.??.??"),
    )
    val end = positions.last()
    val result = if (end.status().outcome == Outcome.CHECKMATE) {
        if (end.sideToMove == Side.BLACK) GameResult.WHITE_WINS else GameResult.BLACK_WINS
    } else GameResult.UNFINISHED
    return ShareMoment(Game(tags, positions.first().fen, moves, result), ply, frame)
}

internal data class FrameSquare(val square: Int, val piece: Piece?, val light: Boolean, val highlighted: Boolean)

internal fun MomentFrame.squares(): List<FrameSquare> {
    val position = Position.fromFen(fen)
    return List(64) { cell ->
        val screenFile = cell % 8
        val screenRank = cell / 8
        val square = if (orientation == Side.WHITE) Squares.of(screenFile, 7 - screenRank)
        else Squares.of(7 - screenFile, screenRank)
        FrameSquare(square, position[square], (screenFile + screenRank) % 2 == 0,
            square == lastMove?.from || square == lastMove?.to)
    }
}
