package io.miro.shah.core.data.learning

import io.miro.shah.core.analysis.Board
import io.miro.shah.core.analysis.Detectors
import io.miro.shah.core.analysis.Motif
import io.miro.shah.core.analysis.Role
import io.miro.shah.core.analysis.TacticFact
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Rules
import io.miro.shah.core.data.db.MoveEntity
import io.miro.shah.core.data.db.RecurrenceOutcome
import io.miro.shah.core.data.profile.ErrorType

/**
 * Which pattern "kinds" a position belongs to, for "did it repeat?". Given the position before an owner move and the
 * move played, returns the pattern keys for which this was *the same kind of position*, counting offensive kinds
 * only when the played move took the opportunity. Implementations must be pure and deterministic.
 */
fun interface PositionProbe {
    fun kinds(fenBefore: String, playedUci: String?): Set<String>
}

/**
 * The production probe: board-only (rules + short forced searches from `:core:analysis`, no engine), so it runs
 * offline in the analysis worker.
 * - **Offensive** (the player could win something): `Detectors.tacticFor(position)` finds a mate in ≤ 2 or a
 *   proven gain ≥ 2. If the played move is that tactic's first move → `MISSED_MATE` (mate) / `MISSED_FREE_PIECE`
 *   (hanging-piece or plain material win) / `MISSED_TACTIC` + the motif (FORK, PIN, …).
 * - **Defensive** (the opponent threatened something): with the turn passed (`Rules.nullMove`) the opponent has a
 *   tactic → `MISSED_THREAT`, `ALLOWED_TACTIC`, `ALLOWED_MATE` (mate threat) + the motif; one of the player's
 *   pieces (knight or more) is loose and attacked → `HANGING_PIECE`. Here the move only has to be a non-error
 *   (the caller checks it).
 * Positions in check are not probed for threats (null move impossible).
 */
object BoardProbe : PositionProbe {
    override fun kinds(fenBefore: String, playedUci: String?): Set<String> {
        val pos = runCatching { Position.fromFen(fenBefore) }.getOrNull() ?: return emptySet()
        if (pos.legalMoves().isEmpty()) return emptySet()
        val out = LinkedHashSet<String>()
        val chance = runCatching { Detectors.tacticFor(pos, Role.MISSED) }.getOrNull()
        if (chance != null && playedUci != null && chance.line.uci.firstOrNull() == playedUci) out += offensive(chance)
        val passed = Rules.nullMove(pos)
        if (passed != null && passed.legalMoves().isNotEmpty()) {
            val threat = runCatching { Detectors.tacticFor(passed, Role.ALLOWED) }.getOrNull()
            if (threat != null) {
                out += "MISSED_THREAT"; out += "ALLOWED_TACTIC"
                if (threat.mateIn != null) out += "ALLOWED_MATE"
                motifKey(threat.motif)?.let(out::add)
            }
        }
        if (Board.hangingPieces(pos, pos.sideToMove).any { (pos[it]?.kind?.value ?: 0) >= 3 }) out += "HANGING_PIECE"
        return out
    }

    private fun offensive(t: TacticFact): Set<String> = buildSet {
        when {
            t.mateIn != null -> { add("MISSED_MATE"); if (t.motif == Motif.BACK_RANK_MATE) add("BACK_RANK") }
            t.motif == Motif.HANGING_PIECE || t.motif == Motif.WINS_MATERIAL -> { add("MISSED_FREE_PIECE"); add("MISSED_TACTIC") }
            else -> { add("MISSED_TACTIC"); motifKey(t.motif)?.let(::add) }
        }
    }

    internal fun motifKey(m: Motif): String? = when (m) {
        Motif.FORK -> "FORK"
        Motif.PIN -> "PIN"
        Motif.SKEWER -> "SKEWER"
        Motif.DISCOVERED_ATTACK -> "DISCOVERED_ATTACK"
        Motif.BACK_RANK_MATE -> "BACK_RANK"
        Motif.TRAPPED_PIECE -> "TRAPPED_PIECE"
        else -> null
    }
}

/** The verdict for one trained pattern in one game. */
data class RecurrenceFinding(
    val patternKey: String,
    val outcome: RecurrenceOutcome,
    /** First repeat ply (REPEATED), first handled ply (AVOIDED), null (NOT_SEEN). */
    val ply: Int?,
    val repeated: Int,
    val avoided: Int,
    /** Every repeat ply (for new MOMENT cards). */
    val repeatPlies: List<Int> = emptyList(),
)

/**
 * "Did it repeat?" — pure. For each trained pattern, looks at the owner's moves of one analysed game:
 * - **REPEATED**: an owner error (INACCURACY…BLUNDER, not UNSETTLED) shows the pattern ([PatternKeys.of]).
 * - **AVOIDED**: no repeat, and at least one owner move that is *not* an error was played in the same kind of
 *   position: the move's own positive themes (a PLAYED_TACTIC with that motif / a won hanging piece), the
 *   [probe] (see [BoardProbe]), an opening move for `OPENING_PHASE`, a move under 10 % of the base time
 *   ([lowClock]) for `TIME_PRESSURE`.
 * - **NOT_SEEN**: neither.
 * The probe is only asked for patterns that need it and at most once per move.
 */
object RecurrenceDetector {
    /** Probe only this many owner positions per game (cost guard; the earliest first). */
    const val MAX_PROBED = 80

    fun detect(
        trained: Collection<String>,
        ownerMoves: List<MoveEntity>,
        probe: PositionProbe?,
        lowClock: (MoveEntity) -> Boolean = { false },
    ): List<RecurrenceFinding> {
        if (trained.isEmpty()) return emptyList()
        val moves = ownerMoves.filter { it.owner }.sortedBy { it.ply }
        val needsProbe = trained.any { it in PatternKeys.OFFENSIVE || it in PatternKeys.DEFENSIVE || it in PatternKeys.MOTIFS }
        val probed = HashMap<Int, Set<String>>()
        var probes = 0
        fun probeKinds(m: MoveEntity): Set<String> {
            if (probe == null || !needsProbe || m.fenBefore == null) return emptySet()
            probed[m.ply]?.let { return it }
            if (probes >= MAX_PROBED) return emptySet()
            probes++
            return probe.kinds(m.fenBefore, m.uci).also { probed[m.ply] = it }
        }
        return trained.sorted().map { p ->
            val repeats = moves.filter { p in PatternKeys.of(it) }.map { it.ply }
            if (repeats.isNotEmpty()) {
                return@map RecurrenceFinding(p, RecurrenceOutcome.REPEATED, repeats.first(), repeats.size, 0, repeats)
            }
            val handled = moves.filter { m -> isCleanMove(m) && handles(p, m, ::probeKinds, lowClock) }.map { it.ply }
            if (handled.isNotEmpty()) RecurrenceFinding(p, RecurrenceOutcome.AVOIDED, handled.first(), 0, handled.size)
            else RecurrenceFinding(p, RecurrenceOutcome.NOT_SEEN, null, 0, 0)
        }
    }

    /** A judged owner move that is not an error (forced moves count: nothing went wrong). */
    private fun isCleanMove(m: MoveEntity): Boolean =
        m.state != "UNSETTLED" && m.classification != null && ErrorType.of(m.classification) == null

    private fun handles(p: String, m: MoveEntity, probe: (MoveEntity) -> Set<String>, lowClock: (MoveEntity) -> Boolean): Boolean {
        when (p) {
            PatternKeys.OPENING_PHASE -> return m.phase == "OPENING"
            PatternKeys.TIME_PRESSURE -> return lowClock(m)
        }
        if (p in positiveKinds(m)) return true
        if (p !in PatternKeys.OFFENSIVE && p !in PatternKeys.DEFENSIVE && p !in PatternKeys.MOTIFS) return false
        return p in probe(m)
    }

    /** What a good move's own themes prove it handled: a played tactic with a motif, a won hanging piece. */
    internal fun positiveKinds(m: MoveEntity): Set<String> {
        val themes = m.themes?.split(' ')?.filter { it.isNotBlank() }?.toSet().orEmpty()
        if ("PLAYED_TACTIC" !in themes) return emptySet()
        return buildSet {
            add("MISSED_TACTIC")
            if ("HANGING_PIECE" in themes) add("MISSED_FREE_PIECE")
            themes.filter { it in PatternKeys.MOTIFS }.forEach(::add)
        }
    }

    /** Low clock rule of `GameAnalyzer` (clock after the move < 10 % of the base time), from a PGN TimeControl. */
    fun lowClockRule(timeControl: String?): (MoveEntity) -> Boolean {
        val base = timeControl?.substringBefore('+')?.toLongOrNull()?.takeIf { it > 0 }?.times(1000) ?: return { false }
        return { m -> m.clockMsAfter != null && m.clockMsAfter < base / 10 }
    }
}
