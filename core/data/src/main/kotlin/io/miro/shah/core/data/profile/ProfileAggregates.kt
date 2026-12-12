package io.miro.shah.core.data.profile

import io.miro.shah.core.data.Outcomes
import io.miro.shah.core.data.Times
import io.miro.shah.core.data.db.AnalysisEntity
import io.miro.shah.core.data.db.AnalysisSource
import io.miro.shah.core.data.db.AnalysisStatus
import io.miro.shah.core.data.db.GameEntity
import io.miro.shah.core.data.db.MomentAttemptEntity
import io.miro.shah.core.data.db.MomentEntity
import io.miro.shah.core.data.db.MoveEntity
import io.miro.shah.core.data.db.PuzzleAttemptEntity
import kotlin.math.pow

/** The four error labels, unified over chesskey (MISSED_OPPORTUNITY) and Shah (MISS). */
enum class ErrorType { INACCURACY, MISTAKE, MISS, BLUNDER;
    companion object {
        fun of(label: String?): ErrorType? = when (label) {
            "INACCURACY" -> INACCURACY
            "MISTAKE" -> MISTAKE
            "MISS", "MISSED_OPPORTUNITY" -> MISS
            "BLUNDER" -> BLUNDER
            else -> null
        }
    }
}

data class AccuracyPoint(
    /** "YYYY-MM" (UTC). */
    val month: String,
    /** Chess.com time class, or null for all time classes together. */
    val timeClass: String?,
    val games: Int,
    val meanAccuracy: Double,
)

data class ErrorCounts(val byType: Map<ErrorType, Int>) {
    val total: Int get() = byType.values.sum()
    operator fun get(t: ErrorType): Int = byType[t] ?: 0
}

/** A recurring pattern (Shah `Theme` name; chesskey theme names are mapped onto them when they mean the same). */
data class PatternStat(
    val pattern: String,
    /** Owner error moves showing the pattern. */
    val count: Int,
    /** Distinct games with the pattern. */
    val games: Int,
    /** count / games that can show patterns (Shah analyses or full chesskey analyses). */
    val perGame: Double,
)

data class MistakeTypeStat(val type: ErrorType, val count: Int, val perGame: Double)

data class PuzzleRecommendation(
    /** Lichess puzzle theme to query (`hangingPiece`, `fork`, …). */
    val theme: String,
    /** The owner's pattern it trains, or null when there was not enough data. */
    val pattern: String?,
    val targetRating: Int,
    val minRating: Int,
    val maxRating: Int,
    /** Why: "weakest-pattern", "next-pattern" (the weakest one is already mastered in puzzles) or "default". */
    val reason: String,
)

/** Everything the Me screen needs, computed in one pass. */
data class ProfileSummary(
    val games: Int,
    val analysedGames: Int,
    /** Games whose analysis can show phases and patterns. */
    val patternGames: Int,
    val accuracyTrend: List<AccuracyPoint>,
    val meanAccuracy: Double?,
    val errorsByPhase: Map<String, ErrorCounts>,
    val patterns: List<PatternStat>,
    val mistakeTypes: List<MistakeTypeStat>,
    val openingsWhite: List<OpeningRecord>,
    val openingsBlack: List<OpeningRecord>,
    val resultsByColor: Map<String, Map<String, Int>>,
)

/**
 * Profile v1: pure functions over stored rows (no I/O), unit-tested. One analysis per game is used for statistics:
 * Shah's own when present (it has phases and patterns for every game it analysed), else the imported chesskey one;
 * both stay stored, and [ProfileAggregates.labelSources] tells which was used. Moves with state UNSETTLED are left
 * out of class totals; FORCED moves count (FORMAT §7.7). Only READY analyses count (never pending or rejected ones).
 */
object ProfileAggregates {
    const val UNKNOWN_PHASE = "UNKNOWN"

    /** chesskey theme names that mean a Shah pattern. Unlisted names pass through unchanged. */
    private val CHESSKEY_PATTERNS = mapOf(
        "LEFT_PIECE_EN_PRISE" to "HANGING_PIECE",
        "MISSED_MATERIAL" to "MISSED_FREE_PIECE",
        "ALLOWED_FORK" to "FORK",
        "ALLOWED_PIN" to "PIN",
        "MISSED_FORK" to "FORK",
    )

    /** Themes that describe something good: never counted as a weakness. */
    internal val POSITIVE = setOf(
        "WON_MATERIAL", "KEPT_ADVANTAGE", "DELIVERED_MATE", "PLAYED_TACTIC", "SACRIFICE", "GOOD_DEFENCE", "CONVERTED",
    )

    /** Shah pattern → Lichess puzzle theme that trains it. */
    val PUZZLE_THEME = mapOf(
        "HANGING_PIECE" to "hangingPiece",
        "MISSED_FREE_PIECE" to "hangingPiece",
        "MISSED_THREAT" to "defensiveMove",
        "ALLOWED_TACTIC" to "defensiveMove",
        "ALLOWED_MATE" to "defensiveMove",
        "MISSED_TACTIC" to "short",
        "MISSED_MATE" to "mate",
        "FORK" to "fork",
        "PIN" to "pin",
        "SKEWER" to "skewer",
        "DISCOVERED_ATTACK" to "discoveredAttack",
        "BACK_RANK" to "backRankMate",
        "TRAPPED_PIECE" to "trappedPiece",
    )

    const val DEFAULT_PUZZLE_THEME = "hangingPiece"
    const val PUZZLE_MIN_RATING = 400
    const val PUZZLE_MAX_RATING = 1600

    fun pattern(theme: String): String = CHESSKEY_PATTERNS[theme] ?: theme

    // ---- choosing one analysis per game ----

    /**
     * gameKey → the analysis used for statistics: READY only, the strongest evidence per game (E8,
     * [io.miro.shah.core.data.analysis.EvidenceRank]); equal evidence keeps the earlier row.
     */
    fun statsAnalyses(analyses: List<AnalysisEntity>): Map<String, AnalysisEntity> =
        analyses.filter { it.status == AnalysisStatus.READY }.groupBy { it.gameKey }.mapValues { (_, list) ->
            io.miro.shah.core.data.analysis.EvidenceRank.strongest(list)!!
        }

    /** gameKey → source of the labels used ("shah-engine" / "chesskey-import"). */
    fun labelSources(analyses: List<AnalysisEntity>): Map<String, String> = statsAnalyses(analyses).mapValues { it.value.source }

    internal fun canShowPatterns(a: AnalysisEntity) = a.source == AnalysisSource.SHAH_ENGINE || a.level == "full"

    /** Owner moves of the chosen analyses, minus UNSETTLED ones. */
    fun statsMoves(analyses: Map<String, AnalysisEntity>, ownerMoves: List<MoveEntity>): List<MoveEntity> {
        val ids = analyses.values.map { it.id }.toHashSet()
        return ownerMoves.filter { it.owner && it.analysisId in ids && it.state != "UNSETTLED" }
    }

    // ---- aggregates ----

    /** Mean owner accuracy per month and time class (plus a `timeClass = null` row per month for all games). */
    fun accuracyTrend(games: List<GameEntity>): List<AccuracyPoint> {
        val withAcc = games.filter { it.myAccuracy != null && it.endTimeMs != null }
        val byClass = withAcc.groupBy { Times.month(it.endTimeMs!!) to it.timeClass }.map { (k, g) ->
            AccuracyPoint(k.first, k.second, g.size, g.map { it.myAccuracy!! }.average())
        }
        val all = withAcc.groupBy { Times.month(it.endTimeMs!!) }.map { (m, g) ->
            AccuracyPoint(m, null, g.size, g.map { it.myAccuracy!! }.average())
        }
        return (byClass + all).sortedWith(compareBy<AccuracyPoint> { it.month }.thenBy { it.timeClass ?: "" })
    }

    /** Owner errors per phase (OPENING / MIDDLEGAME / ENDGAME, or UNKNOWN for classification-only imports). */
    fun errorsByPhase(moves: List<MoveEntity>): Map<String, ErrorCounts> =
        moves.mapNotNull { m -> ErrorType.of(m.classification)?.let { (m.phase ?: UNKNOWN_PHASE) to it } }
            .groupBy({ it.first }, { it.second })
            .mapValues { (_, types) -> ErrorCounts(types.groupingBy { it }.eachCount()) }

    /** Patterns on owner error moves, most frequent first. */
    fun patterns(moves: List<MoveEntity>, patternGames: Int): List<PatternStat> {
        val hits = moves.filter { ErrorType.of(it.classification) != null && !it.themes.isNullOrBlank() }
            .flatMap { m -> m.themes!!.split(' ').filter { it.isNotBlank() }.map(::pattern).filter { it !in POSITIVE }.distinct().map { it to m.gameKey } }
        return hits.groupBy({ it.first }, { it.second }).map { (p, keys) ->
            PatternStat(p, keys.size, keys.toSet().size, if (patternGames == 0) 0.0 else keys.size.toDouble() / patternGames)
        }.sortedWith(compareByDescending<PatternStat> { it.count }.thenByDescending { it.games }.thenBy { it.pattern })
    }

    /** Error labels, most frequent first. */
    fun mistakeTypes(moves: List<MoveEntity>, analysedGames: Int): List<MistakeTypeStat> =
        moves.mapNotNull { ErrorType.of(it.classification) }.groupingBy { it }.eachCount()
            .map { (t, n) -> MistakeTypeStat(t, n, if (analysedGames == 0) 0.0 else n.toDouble() / analysedGames) }
            .sortedWith(compareByDescending<MistakeTypeStat> { it.count }.thenByDescending { it.type.ordinal })

    /** Openings per colour with the owner's results, most played first. Games without a known opening are left out. */
    fun openings(games: List<GameEntity>): List<OpeningRecord> =
        games.filter { it.myColor != null && it.knownOpening() != null && it.myOutcome != null }
            .groupBy { it.myColor!! to it.knownOpening()!! }
            .map { (k, g) ->
                OpeningRecord(
                    color = k.first, name = k.second, family = OpeningNames.family(k.second), games = g.size,
                    wins = g.count { it.myOutcome == Outcomes.WIN }, draws = g.count { it.myOutcome == Outcomes.DRAW },
                    losses = g.count { it.myOutcome == Outcomes.LOSS }, lastPlayedMs = g.mapNotNull { it.endTimeMs }.maxOrNull(),
                )
            }
            .sortedWith(compareByDescending<OpeningRecord> { it.games }.thenByDescending { it.lastPlayedMs ?: 0 }.thenBy { it.name })

    /** colour → outcome → games. */
    fun resultsByColor(games: List<GameEntity>): Map<String, Map<String, Int>> =
        games.filter { it.myColor != null && it.myOutcome != null }.groupBy { it.myColor!! }
            .mapValues { (_, g) -> g.groupingBy { it.myOutcome!! }.eachCount() }

    fun summary(games: List<GameEntity>, analyses: List<AnalysisEntity>, ownerMoves: List<MoveEntity>): ProfileSummary {
        val chosen = statsAnalyses(analyses)
        val moves = statsMoves(chosen, ownerMoves)
        val patternGames = chosen.values.count(::canShowPatterns)
        val patternMoves = moves.filter { m -> chosen[m.gameKey]?.let(::canShowPatterns) == true }
        val openings = openings(games)
        val acc = games.mapNotNull { it.myAccuracy }
        return ProfileSummary(
            games = games.size,
            analysedGames = chosen.size,
            patternGames = patternGames,
            accuracyTrend = accuracyTrend(games),
            meanAccuracy = acc.takeIf { it.isNotEmpty() }?.average(),
            errorsByPhase = errorsByPhase(moves),
            patterns = patterns(patternMoves, patternGames),
            mistakeTypes = mistakeTypes(moves, chosen.size),
            openingsWhite = openings.filter { it.color == "white" },
            openingsBlack = openings.filter { it.color == "black" },
            resultsByColor = resultsByColor(games),
        )
    }

    // ---- "3 key moments to train today" ----

    /** Moment kinds that are something to fix (Shah) or chesskey's mistake moments / personal exercises. */
    private val TRAINABLE_KINDS = setOf("BLUNDER", "MISSED_WIN", "MISTAKE", "TURNING_POINT", "exercise", "critical", "turning", "missed")

    data class ScoredMoment(val moment: MomentEntity, val score: Double)

    /**
     * Picks [count] moments to train today. Eligible: the owner's own decision, a position and an answer are
     * known, the analysis is READY, the moment is a mistake kind, and it was never attempted. Score = recency
     * (half-life ≈ 3 weeks) + how often its pattern repeats in the owner's moments of the last 90 days + cost
     * + a bonus when a verified fact explains it. Variety: one moment per game and at most two per pattern
     * before the rule is relaxed. One position (game, ply) is offered once even if two sources describe it;
     * Shah's moment (with facts) is preferred.
     */
    fun selectTodayMoments(
        moments: List<MomentEntity>,
        games: List<GameEntity>,
        analyses: List<AnalysisEntity>,
        attempts: List<MomentAttemptEntity>,
        now: Long,
        count: Int = 3,
    ): List<ScoredMoment> {
        val gameByKey = games.associateBy { it.key }
        val ready = analyses.filter { it.status == AnalysisStatus.READY }.map { it.id }.toHashSet()
        val tried = attempts.map { it.gameKey to it.ply }.toHashSet()
        val own = moments.filter { m ->
            val g = gameByKey[m.gameKey]
            g != null && m.analysisId in ready && m.side != null && m.side == g.myColor && m.kind in TRAINABLE_KINDS
        }
        val recentWindow = now - 90 * Times.DAY_MS
        val patternFreq = own.filter { (gameByKey[it.gameKey]?.endTimeMs ?: 0) >= recentWindow }
            .flatMap { patternsOf(it) }.groupingBy { it }.eachCount()
        val candidates = own
            .filter { it.fen != null && (it.bestUci != null || it.solutions != null) && (it.gameKey to it.ply) !in tried }
            .groupBy { it.gameKey to it.ply }
            .map { (_, same) -> same.firstOrNull { it.source == AnalysisSource.SHAH_ENGINE } ?: same.first() }
            .map { m ->
                val end = gameByKey[m.gameKey]?.endTimeMs
                val ageDays = if (end == null) 365.0 else ((now - end).coerceAtLeast(0) / Times.DAY_MS.toDouble())
                val recency = 40.0 * 0.5.pow(ageDays / 21.0)
                val repetition = (patternsOf(m).maxOfOrNull { patternFreq[it] ?: 0 } ?: 0).coerceAtMost(6) * 5.0
                val cost = ((m.loss ?: kindCost(m.kind)).coerceIn(0.0, 40.0)) / 2
                val explained = if (m.explained) 10.0 else 0.0
                ScoredMoment(m, recency + repetition + cost + explained)
            }
            .sortedWith(
                compareByDescending<ScoredMoment> { it.score }
                    .thenByDescending { gameByKey[it.moment.gameKey]?.endTimeMs ?: 0 }
                    .thenBy { it.moment.gameKey }.thenBy { it.moment.ply },
            )
        val picked = ArrayList<ScoredMoment>()
        val perPattern = HashMap<String, Int>()
        fun fits(c: ScoredMoment, strict: Boolean): Boolean {
            if (c in picked) return false
            if (!strict) return true
            if (picked.any { it.moment.gameKey == c.moment.gameKey }) return false
            return patternsOf(c.moment).none { (perPattern[it] ?: 0) >= 2 }
        }
        for (strict in listOf(true, false)) {
            for (c in candidates) {
                if (picked.size >= count) break
                if (!fits(c, strict)) continue
                picked += c
                patternsOf(c.moment).forEach { perPattern[it] = (perPattern[it] ?: 0) + 1 }
            }
        }
        return picked
    }

    private fun kindCost(kind: String): Double = when (kind) {
        "BLUNDER", "MISSED_WIN", "critical", "missed" -> 25.0
        "MISTAKE", "exercise", "turning" -> 15.0
        else -> 8.0
    }

    private fun patternsOf(m: MomentEntity): List<String> =
        m.themes?.split(' ')?.filter { it.isNotBlank() }?.map(::pattern)?.filter { it !in POSITIVE }.orEmpty()

    // ---- puzzles ----

    /** Glicko-1, one rating period per recorded attempt, with Lichess puzzle deviations when available. */
    fun puzzleRating(
        attempts: List<PuzzleAttemptEntity>,
        baseRating: Int?,
        deviationOf: (String) -> Int? = { null },
    ): Int = puzzleRatingHistory(attempts, baseRating, deviationOf).lastOrNull()?.second
        ?: (baseRating ?: 800).coerceIn(PUZZLE_MIN_RATING, PUZZLE_MAX_RATING)

    internal fun puzzleRatingHistory(
        attempts: List<PuzzleAttemptEntity>,
        baseRating: Int?,
        deviationOf: (String) -> Int?,
    ): Sequence<Pair<Long, Int>> = sequence {
        val q = kotlin.math.ln(10.0) / 400.0
        var rating = (baseRating ?: 800).toDouble()
        var rd = 350.0
        var last: Long? = null
        for (a in ratedPuzzleAttempts(attempts)) {
            val days = last?.let { ((a.attemptedAt - it) / 86_400_000.0).coerceAtLeast(0.0) } ?: 0.0
            rd = kotlin.math.sqrt(rd * rd + 34.6 * 34.6 * days).coerceAtMost(350.0)
            val opponentRd = (deviationOf(a.puzzleId) ?: 75).toDouble()
            val g = 1.0 / kotlin.math.sqrt(1.0 + 3.0 * q * q * opponentRd * opponentRd / (Math.PI * Math.PI))
            val expected = 1.0 / (1.0 + 10.0.pow(g * (a.puzzleRating - rating) / 400.0))
            val precision = 1.0 / (rd * rd) + q * q * g * g * expected * (1.0 - expected)
            rating += q / precision * g * ((if (a.solved) 1.0 else 0.0) - expected)
            rd = kotlin.math.sqrt(1.0 / precision)
            last = a.attemptedAt
            yield(a.attemptedAt to rating.toInt().coerceIn(PUZZLE_MIN_RATING, PUZZLE_MAX_RATING))
        }
    }

    internal fun ratedPuzzleAttempts(attempts: List<PuzzleAttemptEntity>) = attempts
        .filter { (it.mode == null || it.mode == "RATED") && !(it.solved && it.hintUsed) }
        .sortedWith(compareBy({ it.attemptedAt }, { it.id }))

    /**
     * Theme + rating band for the next puzzles: the most frequent pattern that has a Lichess theme; if the owner
     * already solves ≥ 80 % of the last 10+ puzzles of that theme, the next pattern. Band = estimate ± [halfBand].
     */
    fun recommendPuzzles(
        patterns: List<PatternStat>,
        attempts: List<PuzzleAttemptEntity>,
        baseRating: Int?,
        halfBand: Int = 100,
    ): PuzzleRecommendation {
        val target = puzzleRating(attempts, baseRating)
        val lo = (target - halfBand).coerceAtLeast(PUZZLE_MIN_RATING)
        val hi = (target + halfBand).coerceAtMost(PUZZLE_MAX_RATING)
        val mapped = patterns.mapNotNull { p -> PUZZLE_THEME[p.pattern]?.let { p.pattern to it } }.distinctBy { it.second }
        fun mastered(theme: String): Boolean {
            val recent = attempts.filter { it.theme == theme }.sortedBy { it.attemptedAt }.takeLast(20)
            return recent.size >= 10 && recent.count { it.solved } >= 0.8 * recent.size
        }
        val first = mapped.firstOrNull() ?: return PuzzleRecommendation(DEFAULT_PUZZLE_THEME, null, target, lo, hi, "default")
        if (!mastered(first.second)) return PuzzleRecommendation(first.second, first.first, target, lo, hi, "weakest-pattern")
        val next = mapped.drop(1).firstOrNull { !mastered(it.second) } ?: first
        return PuzzleRecommendation(next.second, next.first, target, lo, hi, if (next == first) "weakest-pattern" else "next-pattern")
    }
}
