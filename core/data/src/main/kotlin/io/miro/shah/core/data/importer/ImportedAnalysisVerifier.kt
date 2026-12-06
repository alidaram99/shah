package io.miro.shah.core.data.importer

import io.miro.shah.core.chess.Pgn
import io.miro.shah.core.chess.PgnReadResult
import io.miro.shah.core.data.db.AnalysisEntity
import io.miro.shah.core.data.db.AnalysisSource
import io.miro.shah.core.data.db.AnalysisStatus
import io.miro.shah.core.data.db.GameEntity
import io.miro.shah.core.data.db.MoveEntity
import io.miro.shah.core.data.db.ShahDatabase

/**
 * FORMAT §7.3/§7.4: an imported analysis becomes usable only once the game's PGN is known and matches it:
 * every owner move's ply exists and its mover (by parity) is the owner's colour; at `full` level every played
 * `uci` equals the PGN main line. A mismatch rejects that game's analysis only (kept for audit, never shown).
 */
object ImportedAnalysisVerifier {

    /** Null when [moves] fit [game]'s PGN, else the reason. */
    fun check(game: GameEntity, analysis: AnalysisEntity, moves: List<MoveEntity>): String? {
        val pgn = game.pgn ?: return "no PGN"
        val parsed = Pgn.read(pgn).firstOrNull()
        val g = when (parsed) {
            is PgnReadResult.Ok -> parsed.game
            is PgnReadResult.Failed -> return "PGN unreadable (${parsed.code})"
            null -> return "PGN empty"
        }
        val myColor = game.myColor ?: return "owner colour unknown"
        for (m in moves) {
            if (m.ply < 1 || m.ply > g.plyCount) return "ply ${m.ply} outside the game (${g.plyCount} plies)"
            val mover = g.sideAt(m.ply).name.lowercase()
            if (m.side != mover) return "ply ${m.ply}: side ${m.side} but $mover moved"
            if (m.owner && mover != myColor) return "ply ${m.ply}: owner move but the owner plays $myColor"
            if (analysis.level == "full" && m.uci != null && g.moves[m.ply - 1].uci != m.uci) {
                return "ply ${m.ply}: ${m.uci} differs from the PGN move ${g.moves[m.ply - 1].uci}"
            }
        }
        return null
    }

    /**
     * Re-checks the imported analysis of [gameKey] if it is waiting for a PGN (or was rejected for a PGN that has
     * since changed). Returns the new status, or null if there is nothing to verify.
     */
    suspend fun verifyPending(db: ShahDatabase, gameKey: String): String? {
        val analysis = db.analyses().get(gameKey, AnalysisSource.CHESSKEY_IMPORT) ?: return null
        if (analysis.status != AnalysisStatus.PENDING_PGN) return null
        val game = db.games().get(gameKey) ?: return null
        if (game.pgn == null) return null
        val reason = check(game, analysis, db.analyses().moves(analysis.id))
        val status = if (reason == null) AnalysisStatus.READY else AnalysisStatus.REJECTED
        db.analyses().update(analysis.copy(status = status, statusReason = reason))
        return status
    }
}
