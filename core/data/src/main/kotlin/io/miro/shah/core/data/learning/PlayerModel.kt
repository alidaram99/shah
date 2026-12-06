package io.miro.shah.core.data.learning

import io.miro.shah.core.data.Outcomes
import io.miro.shah.core.data.db.AnalysisEntity
import io.miro.shah.core.data.db.FactProvenance
import io.miro.shah.core.data.db.GameEntity
import io.miro.shah.core.data.db.MoveEntity
import io.miro.shah.core.data.db.PatternTrend
import io.miro.shah.core.data.db.PlayerFactEntity
import io.miro.shah.core.data.db.PlayerPatternEntity
import io.miro.shah.core.data.db.RecurrenceEventEntity
import io.miro.shah.core.data.db.RecurrenceOutcome
import io.miro.shah.core.data.db.ReviewCardEntity
import io.miro.shah.core.data.profile.ErrorType
import io.miro.shah.core.data.profile.ProfileAggregates

/** Pattern keys of the player model. Theme names from `:core:analysis` `Theme` are used as-is. */
object PatternKeys {
    /** A MISTAKE/BLUNDER/MISS in the opening phase (whatever its tactical theme). */
    const val OPENING_PHASE = "OPENING_PHASE"
    /** Theme: an error while the clock was under 10 % of the base time. */
    const val TIME_PRESSURE = "TIME_PRESSURE"

    /** Offensive patterns: an opportunity the player did not take. */
    val OFFENSIVE = setOf("MISSED_FREE_PIECE", "MISSED_TACTIC", "MISSED_MATE")
    /** Defensive patterns: something the player let the opponent do. */
    val DEFENSIVE = setOf("HANGING_PIECE", "MISSED_THREAT", "ALLOWED_TACTIC", "ALLOWED_MATE")
    /** Motifs: can be either side of a tactic. */
    val MOTIFS = setOf("FORK", "PIN", "SKEWER", "DISCOVERED_ATTACK", "BACK_RANK", "TRAPPED_PIECE")

    /** The Lichess puzzle theme that trains [pattern] (null = no puzzle set). */
    fun puzzleTheme(pattern: String): String? = when (pattern) {
        OPENING_PHASE -> "opening"
        else -> ProfileAggregates.PUZZLE_THEME[pattern]
    }

    /**
     * Patterns shown by one owner move: its error themes (chesskey names mapped, positive themes dropped) plus
     * [OPENING_PHASE] for a MISTAKE/BLUNDER/MISS in the opening. Empty for non-errors and UNSETTLED moves.
     */
    fun of(m: MoveEntity): Set<String> {
        if (!m.owner || m.state == "UNSETTLED") return emptySet()
        val type = ErrorType.of(m.classification) ?: return emptySet()
        val out = LinkedHashSet<String>()
        m.themes?.split(' ')?.filter { it.isNotBlank() }?.map(ProfileAggregates::pattern)
            ?.filter { it !in ProfileAggregates.POSITIVE }?.forEach(out::add)
        if (m.phase == "OPENING" && type != ErrorType.INACCURACY) out += OPENING_PHASE
        return out
    }
}

/** One pattern as the UI and the coach see it (a [PlayerPatternEntity] plus derived values). */
data class PatternStatus(
    val key: String,
    val occurrences: Int,
    val games: Int,
    val trend: PatternTrend,
    val recentRate: Double,
    val previousRate: Double,
    val firstSeen: Long?,
    val lastSeen: Long?,
    val lastGame: String?,
    val trainedSince: Long?,
    val masteredAt: Long?,
    val cleanGames: Int,
    /** Lichess theme for its puzzle set, if any. */
    val puzzleTheme: String?,
    /** Due cards (any kind) training this pattern. */
    val dueCards: Int,
    /** The latest "did it repeat?" verdict, if the pattern was checked. */
    val lastOutcome: RecurrenceOutcome?,
) {
    val trained: Boolean get() = trainedSince != null
    val mastered: Boolean get() = masteredAt != null
}

/**
 * The player model snapshot ("what the coach remembers"): top weaknesses with counts and trend, what is mastered,
 * what is due, and facts with provenance. Built only from the v3 tables, so it is the same on every screen and in
 * the coach.
 */
data class PlayerModel(
    val studiedGames: Int,
    /** Studied games whose analysis can show patterns. */
    val patternGames: Int,
    /** Not mastered, seen recently (trend ≠ GONE); worst first. */
    val weaknesses: List<PatternStatus>,
    /** Trained and not repeated in [PlayerModelBuilder.MASTERY_GAMES] pattern games since. */
    val mastered: List<PatternStatus>,
    /** Every pattern row (for "show all"). */
    val all: List<PatternStatus>,
    val dueCount: Int,
    /** Due cards, most overdue first (at most the limit asked for). */
    val due: List<ReviewCardEntity>,
    val facts: List<PlayerFactEntity>,
    /** Newest "did it repeat?" verdicts first. */
    val recentRecurrences: List<RecurrenceEventEntity>,
) {
    val topWeakness: PatternStatus? get() = weaknesses.firstOrNull()
    fun fact(key: String): PlayerFactEntity? = facts.firstOrNull { it.key == key }

    companion object {
        val EMPTY = PlayerModel(0, 0, emptyList(), emptyList(), emptyList(), 0, emptyList(), emptyList(), emptyList())
    }
}

/** Fact keys written by [PlayerModelBuilder.facts] (all MEASURED). */
object FactKeys {
    const val STUDIED_GAMES = "games.studied"
    const val PATTERN_GAMES = "games.patternCapable"
    const val ACCURACY_RECENT = "accuracy.recent20"
    const val RESULTS_WHITE = "results.white"
    const val RESULTS_BLACK = "results.black"
    const val TOP_WEAKNESS = "weakness.top"
    const val OPENING_WHITE = "opening.white.top"
    const val OPENING_BLACK = "opening.black.top"
    const val ERROR_PHASE = "errors.phase.top"
    const val RAPID_RATING = "rating.rapid"
}

/**
 * Pure builder of the player model from stored rows (no I/O). Input games must already be the **studied** games
 * (`StudyFilter`, the same rule as Today/Me/coach). One analysis per game: the strongest READY one
 * (`ProfileAggregates.statsAnalyses`); patterns only from analyses that can show them (Shah's or a full import).
 */
object PlayerModelBuilder {
    /** Pattern games in the "recent" trend window (and in the window before it). */
    const val TREND_WINDOW = 10
    /** Pattern games after training without a repeat before a pattern counts as mastered. */
    const val MASTERY_GAMES = 5

    /** Pattern-capable studied games, newest first, with the chosen analysis. */
    fun patternGames(games: List<GameEntity>, analyses: List<AnalysisEntity>): List<Pair<GameEntity, AnalysisEntity>> {
        val keys = games.associateBy { it.key }
        return ProfileAggregates.statsAnalyses(analyses.filter { it.gameKey in keys })
            .filterValues(ProfileAggregates::canShowPatterns)
            .map { (k, a) -> keys.getValue(k) to a }
            .sortedWith(compareBy<Pair<GameEntity, AnalysisEntity>> { it.first.endTimeMs == null }
                .thenByDescending { it.first.endTimeMs ?: 0 }.thenBy { it.first.key })
    }

    /**
     * Pattern rows. Counts, first/last seen and trend are recomputed; the learning state (trainedSince, cleanGames,
     * lastRepeatedAt, masteredAt) is copied from [previous]. A previous row that no longer occurs is kept (with zero
     * counts and trend GONE) when it has learning state, else dropped.
     */
    fun patterns(
        games: List<GameEntity>,
        analyses: List<AnalysisEntity>,
        ownerMoves: List<MoveEntity>,
        previous: Map<String, PlayerPatternEntity>,
        now: Long,
    ): List<PlayerPatternEntity> {
        val pg = patternGames(games, analyses)
        val analysisIds = pg.associate { it.second.id to it.first }
        val order = pg.mapIndexed { i, p -> p.first.key to i }.toMap()
        // pattern → list of (gameKey) per error move
        val hits = HashMap<String, MutableList<String>>()
        for (m in ownerMoves) {
            val g = analysisIds[m.analysisId] ?: continue
            for (p in PatternKeys.of(m)) hits.getOrPut(p) { ArrayList() } += g.key
        }
        val recent = pg.take(TREND_WINDOW).map { it.first.key }.toSet()
        val before = pg.drop(TREND_WINDOW).take(TREND_WINDOW).map { it.first.key }.toSet()
        val byKey = pg.associate { it.first.key to it.first }
        val rows = hits.map { (p, gameKeys) ->
            val distinct = gameKeys.toSet()
            val ends = distinct.mapNotNull { byKey[it]?.endTimeMs }
            val latest = distinct.minByOrNull { order[it] ?: Int.MAX_VALUE }
            val rc = gameKeys.count { it in recent }
            val pc = gameKeys.count { it in before }
            val rr = if (recent.isEmpty()) 0.0 else rc.toDouble() / recent.size
            val pr = if (before.isEmpty()) 0.0 else pc.toDouble() / before.size
            val prev = previous[p]
            PlayerPatternEntity(
                patternKey = p, occurrences = gameKeys.size, games = distinct.size,
                firstSeen = ends.minOrNull(), lastSeen = ends.maxOrNull(), lastGame = latest,
                trend = trend(rc, recent.size, pc, before.size).name, recentRate = rr, previousRate = pr,
                trainedSince = prev?.trainedSince, lastRepeatedAt = prev?.lastRepeatedAt, cleanGames = prev?.cleanGames ?: 0,
                masteredAt = prev?.masteredAt, updatedAt = now,
            )
        }
        val kept = previous.values.filter { it.patternKey !in hits && it.trainedSince != null }.map {
            it.copy(occurrences = 0, games = 0, trend = PatternTrend.GONE.name, recentRate = 0.0, previousRate = 0.0, updatedAt = now)
        }
        return (rows + kept).sortedWith(compareByDescending<PlayerPatternEntity> { it.occurrences }.thenBy { it.patternKey })
    }

    /**
     * Trend from occurrences in the latest [TREND_WINDOW] pattern games ([recentCount] in [recentGames]) vs the window
     * before it: GONE = none in a full-enough recent window (≥ 5 games); NEW = too little older history (< 3 games)
     * to compare; RISING / FALLING = rate changed by ≥ 25 % and ≥ 0.1 per game; else STEADY.
     */
    fun trend(recentCount: Int, recentGames: Int, previousCount: Int, previousGames: Int): PatternTrend {
        if (recentCount == 0) return if (recentGames >= 5) PatternTrend.GONE else if (previousCount > 0) PatternTrend.FALLING else PatternTrend.GONE
        if (previousGames < 3) return PatternTrend.NEW
        val r = recentCount.toDouble() / recentGames
        val p = previousCount.toDouble() / previousGames
        return when {
            r >= p * 1.25 && r - p >= 0.1 -> PatternTrend.RISING
            r <= p * 0.75 && p - r >= 0.1 -> PatternTrend.FALLING
            else -> PatternTrend.STEADY
        }
    }

    /**
     * MEASURED facts (see [FactKeys]). Confidence grows with the number of games behind a fact (n/20, capped at 1).
     * [rapidRating] is the latest Chess.com rapid rating, if known.
     */
    fun facts(
        games: List<GameEntity>,
        analyses: List<AnalysisEntity>,
        ownerMoves: List<MoveEntity>,
        patterns: List<PlayerPatternEntity>,
        rapidRating: Int?,
        now: Long,
    ): List<PlayerFactEntity> {
        val out = ArrayList<PlayerFactEntity>()
        fun fact(key: String, value: String, n: Int, sources: List<String>) {
            out += PlayerFactEntity(key, value, FactProvenance.MEASURED.name, (n / 20.0).coerceIn(0.0, 1.0),
                sources.take(20).joinToString(" ").ifEmpty { null }, now)
        }
        val newest = games.sortedWith(compareBy<GameEntity> { it.endTimeMs == null }.thenByDescending { it.endTimeMs ?: 0 }.thenBy { it.key })
        out += PlayerFactEntity(FactKeys.STUDIED_GAMES, games.size.toString(), FactProvenance.MEASURED.name, 1.0, null, now)
        val pg = patternGames(games, analyses)
        out += PlayerFactEntity(FactKeys.PATTERN_GAMES, pg.size.toString(), FactProvenance.MEASURED.name, 1.0, null, now)
        val withAcc = newest.filter { it.myAccuracy != null }.take(20)
        if (withAcc.isNotEmpty()) {
            fact(FactKeys.ACCURACY_RECENT, "%.1f".format(java.util.Locale.ROOT, withAcc.map { it.myAccuracy!! }.average()), withAcc.size, withAcc.map { it.key })
        }
        for ((color, key) in listOf("white" to FactKeys.RESULTS_WHITE, "black" to FactKeys.RESULTS_BLACK)) {
            val g = newest.filter { it.myColor == color && it.myOutcome != null }
            if (g.isEmpty()) continue
            val w = g.count { it.myOutcome == Outcomes.WIN }; val d = g.count { it.myOutcome == Outcomes.DRAW }; val l = g.count { it.myOutcome == Outcomes.LOSS }
            fact(key, "$w-$d-$l", g.size, g.map { it.key })
        }
        patterns.filter { it.occurrences > 0 }.maxWithOrNull(compareBy<PlayerPatternEntity> { it.recentRate }.thenBy { it.occurrences }.thenByDescending { it.patternKey })?.let { top ->
            fact(FactKeys.TOP_WEAKNESS, top.patternKey, top.games, listOfNotNull(top.lastGame))
        }
        for ((color, key) in listOf("white" to FactKeys.OPENING_WHITE, "black" to FactKeys.OPENING_BLACK)) {
            val rec = ProfileAggregates.openings(games).firstOrNull { it.color == color } ?: continue
            val src = newest.filter { it.myColor == color && (it.openingName == rec.name) }.map { it.key }
            fact(key, rec.name, rec.games, src)
        }
        val chosen = pg.associate { it.second.id to it.first.key }
        val phaseErrors = ownerMoves.filter { it.analysisId in chosen && it.state != "UNSETTLED" && ErrorType.of(it.classification) != null && it.phase != null }
            .groupingBy { it.phase!! }.eachCount()
        phaseErrors.maxWithOrNull(compareBy<Map.Entry<String, Int>> { it.value }.thenByDescending { it.key })?.let { (phase, n) ->
            fact(FactKeys.ERROR_PHASE, phase, n, emptyList())
        }
        rapidRating?.let { out += PlayerFactEntity(FactKeys.RAPID_RATING, it.toString(), FactProvenance.MEASURED.name, 1.0, null, now) }
        return out
    }

    /** The snapshot from persisted rows. [due] is the due list already limited by the caller; [dueCount] the total. */
    fun snapshot(
        patterns: List<PlayerPatternEntity>,
        facts: List<PlayerFactEntity>,
        cards: List<ReviewCardEntity>,
        due: List<ReviewCardEntity>,
        dueCount: Int,
        recurrences: List<RecurrenceEventEntity>,
        now: Long,
    ): PlayerModel {
        val dueByPattern = cards.filter { !it.suspended && it.due <= now && it.patternKey != null }.groupingBy { it.patternKey!! }.eachCount()
        val lastOutcome = recurrences.sortedWith(compareByDescending<RecurrenceEventEntity> { it.gameEndMs ?: it.detectedAt }.thenByDescending { it.detectedAt })
            .groupBy { it.patternKey }.mapValues { (_, l) -> RecurrenceOutcome.valueOf(l.first().outcome) }
        val all = patterns.map { p ->
            PatternStatus(
                key = p.patternKey, occurrences = p.occurrences, games = p.games, trend = PatternTrend.valueOf(p.trend),
                recentRate = p.recentRate, previousRate = p.previousRate, firstSeen = p.firstSeen, lastSeen = p.lastSeen,
                lastGame = p.lastGame, trainedSince = p.trainedSince, masteredAt = p.masteredAt, cleanGames = p.cleanGames,
                puzzleTheme = PatternKeys.puzzleTheme(p.patternKey), dueCards = dueByPattern[p.patternKey] ?: 0,
                lastOutcome = lastOutcome[p.patternKey],
            )
        }
        val weaknesses = all.filter { !it.mastered && it.occurrences > 0 && it.trend != PatternTrend.GONE }
            .sortedWith(weaknessOrder)
        val mastered = all.filter { it.mastered }.sortedWith(compareByDescending<PatternStatus> { it.masteredAt }.thenBy { it.key })
        fun intFact(k: String) = facts.firstOrNull { it.key == k }?.value?.toIntOrNull() ?: 0
        return PlayerModel(
            studiedGames = intFact(FactKeys.STUDIED_GAMES), patternGames = intFact(FactKeys.PATTERN_GAMES),
            weaknesses = weaknesses, mastered = mastered, all = all, dueCount = dueCount, due = due, facts = facts,
            recentRecurrences = recurrences.sortedWith(compareByDescending<RecurrenceEventEntity> { it.detectedAt }.thenByDescending { it.id }).take(20),
        )
    }

    /** Worst first: recent rate, then rising before steady, then total occurrences, then key (stable). */
    val weaknessOrder: Comparator<PatternStatus> = compareByDescending<PatternStatus> { it.recentRate }
        .thenBy { if (it.trend == PatternTrend.RISING) 0 else 1 }
        .thenByDescending { it.occurrences }
        .thenBy { it.key }
}
