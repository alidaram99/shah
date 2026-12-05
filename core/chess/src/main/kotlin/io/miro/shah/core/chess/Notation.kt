package io.miro.shah.core.chess

/**
 * Whole-line conversions. Every function validates each move in its own position, so a line returned
 * here is guaranteed legal from the start position (hard rule 1: every line shown is legal).
 */
object Notation {
    /** SAN for each UCI move of [uci] played from [start]; null if any move is malformed or illegal. */
    fun sanLine(start: Position, uci: List<String>): List<String>? {
        var pos = start
        val out = ArrayList<String>(uci.size)
        for (u in uci) {
            val m = Move.parse(u) ?: return null
            if (!pos.isLegal(m)) return null
            out += Rules.san(pos, m)
            pos = Rules.play(pos, m)
        }
        return out
    }

    /** UCI for each SAN move of [san] played from [start]; null if any move cannot be read or is illegal. */
    fun uciLine(start: Position, san: List<String>): List<String>? {
        var pos = start
        val out = ArrayList<String>(san.size)
        for (s in san) {
            val m = (Rules.parseSan(pos, s) as? SanResult.Ok)?.move ?: return null
            out += m.uci
            pos = Rules.play(pos, m)
        }
        return out
    }

    /** The positions reached along [uci] (excluding [start]); stops at the first illegal move. */
    fun walk(start: Position, uci: List<String>): List<Position> {
        val out = ArrayList<Position>(uci.size)
        var pos = start
        for (u in uci) {
            val m = Move.parse(u) ?: break
            if (!pos.isLegal(m)) break
            pos = Rules.play(pos, m)
            out += pos
        }
        return out
    }

    /** Numbered movetext for a line, e.g. "12... Nxe4 13. Qe2 d5". */
    fun numbered(start: Position, san: List<String>): String = buildString {
        var number = start.fullmoveNumber
        var side = start.sideToMove
        san.forEachIndexed { i, s ->
            if (i > 0) append(' ')
            if (side == Side.WHITE) append("$number. ") else if (i == 0) append("$number... ")
            append(s)
            if (side == Side.BLACK) number++
            side = side.opposite
        }
    }
}
