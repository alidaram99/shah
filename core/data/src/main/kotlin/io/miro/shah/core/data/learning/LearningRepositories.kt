package io.miro.shah.core.data.learning

import io.miro.shah.core.data.Keys
import io.miro.shah.core.data.db.CardKind
import io.miro.shah.core.data.db.CardState
import io.miro.shah.core.data.db.DailySessionEntity
import io.miro.shah.core.data.db.FactProvenance
import io.miro.shah.core.data.db.KvEntity
import io.miro.shah.core.data.db.PatternTrend
import io.miro.shah.core.data.db.PlayerFactEntity
import io.miro.shah.core.data.db.PlayerPatternEntity
import io.miro.shah.core.data.db.Rating
import io.miro.shah.core.data.db.RecurrenceEventEntity
import io.miro.shah.core.data.db.RecurrenceOutcome
import io.miro.shah.core.data.db.ReviewCardEntity
import io.miro.shah.core.data.db.ReviewLogEntity
import io.miro.shah.core.data.db.ReviewSource
import io.miro.shah.core.data.db.SessionStepEntity
import io.miro.shah.core.data.db.SessionStepKind
import io.miro.shah.core.data.db.ShahDatabase
import io.miro.shah.core.data.db.SnapshotKind
import io.miro.shah.core.data.db.StepStatus
import io.miro.shah.core.data.db.transaction
import io.miro.shah.core.data.library.StudyFilter
import io.miro.shah.core.data.library.TimeClasses
import io.miro.shah.core.data.profile.ProfileAggregates
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/** How an attempt maps to an FSRS answer (one rule for every screen). */
object Ratings {
    /**
     * Found without help → GOOD (EASY when [fast]); found after a hint or a retry → HARD; not found or the answer was
     * revealed → AGAIN.
     */
    fun fromAttempt(found: Boolean, hintUsed: Boolean = false, revealed: Boolean = false, retried: Boolean = false, fast: Boolean = false): Rating = when {
        !found || revealed -> Rating.AGAIN
        hintUsed || retried -> Rating.HARD
        fast -> Rating.EASY
        else -> Rating.GOOD
    }
}

// =====================================================================================================================
// Reviews (FSRS)
// =====================================================================================================================

/**
 * Spaced repetition over `review_cards` / `review_logs`. Cards are created on demand (`ensure…`), answered with
 * [review] and listed by [dueCards] / [observeDue]. "Due" is evaluated with the clock when the query runs (a Flow
 * re-emits on table changes, not when time passes — re-collect when a screen opens).
 */
class ReviewRepository internal constructor(
    private val db: ShahDatabase,
    private val clock: () -> Long,
    private val zone: () -> ZoneId,
) {
    private val dao get() = db.learning()

    // ---- retention target ----
    suspend fun retention(): Double = parseRetention(db.sync().get(Keys.KV_RETENTION))
    fun observeRetention(): Flow<Double> = db.sync().observe(Keys.KV_RETENTION).map(::parseRetention)
    /** Clamped to [FsrsParameters.MIN_RETENTION]..[FsrsParameters.MAX_RETENTION]. Affects future reviews only. */
    suspend fun setRetention(value: Double) = db.sync().put(KvEntity(Keys.KV_RETENTION, clampRetention(value).toString()))

    suspend fun scheduler(): FsrsScheduler = FsrsScheduler(FsrsParameters(requestRetention = retention()), zone())

    // ---- cards ----
    suspend fun card(id: Long): ReviewCardEntity? = dao.card(id)
    suspend fun card(kind: CardKind, refKey: String): ReviewCardEntity? = dao.card(kind.name, refKey)
    suspend fun cardsForPattern(pattern: String): List<ReviewCardEntity> = dao.cardsForPattern(pattern)
    fun observeCards(): Flow<List<ReviewCardEntity>> = dao.observeCards()

    /** The card for ([kind], [refKey]), created NEW and due at [now] when missing. An existing card is returned as is. */
    suspend fun ensureCard(kind: CardKind, refKey: String, patternKey: String? = null, gameKey: String? = null, ply: Int? = null, now: Long = clock()): ReviewCardEntity =
        db.transaction {
            dao.card(kind.name, refKey) ?: ReviewCardEntity(
                kind = kind.name, refKey = refKey, patternKey = patternKey, gameKey = gameKey, ply = ply,
                due = now, createdAt = now, updatedAt = now,
            ).let { it.copy(id = dao.insertCard(it)) }
        }

    suspend fun ensureMomentCard(gameKey: String, ply: Int, patternKey: String? = null, now: Long = clock()) =
        ensureCard(CardKind.MOMENT, ReviewCardEntity.momentRef(gameKey, ply), patternKey, gameKey, ply, now)

    suspend fun ensurePuzzleCard(puzzleId: String, patternKey: String? = null, now: Long = clock()) =
        ensureCard(CardKind.PUZZLE, puzzleId, patternKey, now = now)

    suspend fun ensurePatternCard(patternKey: String, now: Long = clock()) =
        ensureCard(CardKind.PATTERN, patternKey, patternKey, now = now)

    /**
     * Adds a position to the reviews with its **first due date** at the start of the next session day (04:00
     * tomorrow): "Added to your reviews · back tomorrow". The card stays NEW (no answer is logged), so the first
     * real answer tomorrow sets its memory. An existing card is returned unchanged (never pulled earlier or later).
     */
    suspend fun addToReviews(kind: CardKind, refKey: String, patternKey: String? = null, gameKey: String? = null, ply: Int? = null, now: Long = clock()): ReviewCardEntity =
        db.transaction {
            dao.card(kind.name, refKey) ?: run {
                val due = LearningDay.nextDayStart(now, zone())
                ReviewCardEntity(kind = kind.name, refKey = refKey, patternKey = patternKey, gameKey = gameKey, ply = ply,
                    due = due, createdAt = now, updatedAt = now).let { it.copy(id = dao.insertCard(it)) }
            }
        }

    /**
     * Undoes one answer made by [review]: the card goes back to [previous] and the log is removed, in one
     * transaction. Used by the Review step's "Undo" snackbar and "That was a mis-tap". The "trained" mark of the
     * pattern is kept (it only records that training started).
     */
    suspend fun undoReview(previous: ReviewCardEntity, result: ScheduleResult) {
        db.transaction {
            dao.deleteLog(result.log.cardId, result.log.reviewedAt, result.log.source)
            dao.updateCard(previous)
        }
    }

    /** Due cards at [now], most overdue first. */
    suspend fun dueCards(limit: Int = 50, now: Long = clock()): List<ReviewCardEntity> = dao.due(now, limit)

    fun observeDue(limit: Int = 50): Flow<List<ReviewCardEntity>> = dao.observeCards().map { cards ->
        val now = clock()
        cards.filter { !it.suspended && it.due <= now }.sortedWith(compareBy<ReviewCardEntity> { it.due }.thenBy { it.id }).take(limit)
    }.distinctUntilChanged()

    fun observeDueCount(): Flow<Int> = observeDue(Int.MAX_VALUE).map { it.size }.distinctUntilChanged()

    /**
     * Answers a card: FSRS v5 with the current retention target; stores the new state and a log. A USER review of a
     * card with a pattern marks that pattern as trained (see [PlayerModelRepository.markTrained]).
     */
    suspend fun review(cardId: Long, rating: Rating, now: Long = clock(), source: ReviewSource = ReviewSource.USER): ScheduleResult {
        val s = scheduler()
        return db.transaction {
            val card = dao.card(cardId) ?: throw IllegalArgumentException("no card $cardId")
            val r = s.schedule(card, rating, now, source)
            dao.updateCard(r.card)
            dao.insertLog(r.log)
            card.patternKey?.let { markTrainedLocked(db, it, now) }
            r
        }
    }

    /** Ensures the MOMENT card and answers it (Fix step / Moment trainer). */
    suspend fun reviewMoment(gameKey: String, ply: Int, rating: Rating, patternKey: String? = null, now: Long = clock()): ScheduleResult =
        review(ensureMomentCard(gameKey, ply, patternKey, now).id, rating, now)

    /** Ensures the PUZZLE card and answers it (Learn step / puzzles). */
    suspend fun reviewPuzzle(puzzleId: String, rating: Rating, patternKey: String? = null, now: Long = clock()): ScheduleResult =
        review(ensurePuzzleCard(puzzleId, patternKey, now).id, rating, now)

    /** Days each answer would schedule (for button captions). */
    suspend fun preview(cardId: Long, now: Long = clock()): Map<Rating, Int> =
        scheduler().preview(dao.card(cardId) ?: throw IllegalArgumentException("no card $cardId"), now)

    /** Probability (0..1) of remembering the card now. */
    suspend fun retrievability(cardId: Long, now: Long = clock()): Double =
        dao.card(cardId)?.let { scheduler().retrievability(it, now) } ?: 0.0

    suspend fun setSuspended(cardId: Long, suspended: Boolean) {
        val c = dao.card(cardId) ?: return
        dao.updateCard(c.copy(suspended = suspended, updatedAt = clock()))
    }

    suspend fun logs(cardId: Long): List<ReviewLogEntity> = dao.logs(cardId)
    fun observeLogs(): Flow<List<ReviewLogEntity>> = dao.observeLogs()

    companion object {
        fun clampRetention(v: Double): Double = v.coerceIn(FsrsParameters.MIN_RETENTION, FsrsParameters.MAX_RETENTION)
        internal fun parseRetention(s: String?): Double = s?.toDoubleOrNull()?.let(::clampRetention) ?: FsrsParameters.DEFAULT_RETENTION
    }
}

/** Sets trainedSince (if unset) and creates the PATTERN card. Must run inside a transaction. */
internal suspend fun markTrainedLocked(db: ShahDatabase, pattern: String, now: Long): PlayerPatternEntity {
    val dao = db.learning()
    val row = dao.pattern(pattern)
    val updated = when {
        row == null -> PlayerPatternEntity(pattern, 0, 0, trend = PatternTrend.NEW.name, recentRate = 0.0, previousRate = 0.0, trainedSince = now, updatedAt = now)
        row.trainedSince == null -> row.copy(trainedSince = now, updatedAt = now)
        else -> row
    }
    if (updated !== row) dao.putPatterns(listOf(updated))
    if (dao.card(CardKind.PATTERN.name, pattern) == null) {
        dao.insertCard(ReviewCardEntity(kind = CardKind.PATTERN.name, refKey = pattern, patternKey = pattern, due = now, createdAt = now, updatedAt = now))
    }
    return updated
}

// =====================================================================================================================
// Player model
// =====================================================================================================================

/**
 * The persisted player model. [rebuild] derives patterns and MEASURED facts from the studied games (call after
 * imports/sync; [LearningLoop.onGameAnalysed] calls it for every newly analysed game). [observeModel] /
 * [snapshot] read only the v3 tables.
 */
class PlayerModelRepository internal constructor(
    private val db: ShahDatabase,
    private val clock: () -> Long,
) {
    private val dao get() = db.learning()

    fun observeModel(dueLimit: Int = 20): Flow<PlayerModel> = combine(
        dao.observePatterns(), dao.observeFacts(), dao.observeCards(), dao.observeRecurrences(),
    ) { patterns, facts, cards, rec ->
        val now = clock()
        val due = cards.filter { !it.suspended && it.due <= now }.sortedWith(compareBy<ReviewCardEntity> { it.due }.thenBy { it.id })
        PlayerModelBuilder.snapshot(patterns, facts, cards, due.take(dueLimit), due.size, rec, now)
    }.conflate()

    suspend fun snapshot(dueLimit: Int = 20): PlayerModel {
        val now = clock()
        val cards = dao.cards()
        val due = cards.filter { !it.suspended && it.due <= now }.sortedWith(compareBy<ReviewCardEntity> { it.due }.thenBy { it.id })
        return PlayerModelBuilder.snapshot(dao.patterns(), dao.facts(), cards, due.take(dueLimit), due.size, dao.recurrences(), now)
    }

    /** Recomputes pattern counts/trends and MEASURED facts from the studied games. Learning state is kept. */
    suspend fun rebuild(): PlayerModel {
        val now = clock()
        withContext(Dispatchers.Default) {
            val filter = StudyFilter(TimeClasses.parse(db.sync().get(Keys.KV_TIME_CLASSES)))
            val games = db.games().all().filter(filter::studied)
            val keys = games.mapTo(HashSet()) { it.key }
            val analyses = db.analyses().all().filter { it.gameKey in keys }
            val moves = db.analyses().ownerMoves().filter { it.gameKey in keys }
            val rapid = db.profile().latestRating(SnapshotKind.CHESSCOM_RATING, "rapid")?.rating
            db.transaction {
                val previous = dao.patterns().associateBy { it.patternKey }
                val rows = PlayerModelBuilder.patterns(games, analyses, moves, previous, now)
                dao.deleteUntrainedPatterns()
                dao.putPatterns(rows)
                val protectedKeys = dao.facts().filter { it.provenance != FactProvenance.MEASURED.name }.map { it.key }.toSet()
                dao.deleteMeasuredFacts()
                val lessons = LessonProgressRepository.decode(db.sync().get(LessonProgressRepository.KEY)).values
                val masterGames = MasterGameRepository.decode(db.sync().get(MasterGameRepository.KEY)).progress
                val masterGameFacts = listOfNotNull(MasterGameFacts.from(masterGames, now))
                dao.putFacts((PlayerModelBuilder.facts(games, analyses, moves, rows, rapid, now) + LessonFacts.from(lessons, now) + masterGameFacts)
                    .filter { it.key !in protectedKeys })
            }
        }
        return snapshot()
    }

    /**
     * Rebuilds the model when its stored game counts no longer match the studied games (wave 11, D9). The model is
     * otherwise rebuilt only after a newly analysed game, so games analysed before the v3 tables existed, a changed
     * time-class choice or a restore could leave Me / memory saying "seen 0 of 5 games" next to real patterns.
     * Returns true when it rebuilt. Cheap when nothing changed (two counts).
     */
    suspend fun rebuildIfStale(): Boolean {
        val (studied, patternGames) = withContext(Dispatchers.Default) {
            val filter = StudyFilter(TimeClasses.parse(db.sync().get(Keys.KV_TIME_CLASSES)))
            val games = db.games().all().filter(filter::studied)
            val keys = games.mapTo(HashSet()) { it.key }
            games.size to PlayerModelBuilder.patternGames(games, db.analyses().all().filter { it.gameKey in keys }).size
        }
        val facts = dao.facts().associateBy { it.key }
        val stale = facts[FactKeys.STUDIED_GAMES]?.value?.toIntOrNull() != studied ||
            facts[FactKeys.PATTERN_GAMES]?.value?.toIntOrNull() != patternGames
        if (stale) rebuild()
        return stale
    }

    /** The user trained [pattern] (Learn/Fix done, or a card of it answered): starts "did it repeat?" for it. */
    suspend fun markTrained(pattern: String, now: Long = clock()): PlayerPatternEntity =
        db.transaction { markTrainedLocked(db, pattern, now) }

    /** A fact the user told Shah (goal, self-rated level, preferred time control…). Never overwritten by [rebuild]. */
    suspend fun putFact(key: String, value: String, provenance: FactProvenance = FactProvenance.SELF_REPORTED, confidence: Double = 1.0, sourceGames: List<String> = emptyList()) =
        dao.putFacts(listOf(PlayerFactEntity(key, value, provenance.name, confidence.coerceIn(0.0, 1.0), sourceGames.joinToString(" ").ifEmpty { null }, clock())))

    suspend fun removeFact(key: String) = dao.deleteFact(key)

    fun observeFacts(): Flow<List<PlayerFactEntity>> = dao.observeFacts()
    fun observeRecurrences(): Flow<List<RecurrenceEventEntity>> = dao.observeRecurrences()
    suspend fun recurrencesForGame(gameKey: String): List<RecurrenceEventEntity> = dao.recurrenceForGame(gameKey)
}

// =====================================================================================================================
// "Did it repeat?" use-case
// =====================================================================================================================

data class LearningUpdate(val gameKey: String, val status: Status, val findings: List<RecurrenceFinding> = emptyList()) {
    enum class Status {
        /** Model rebuilt; [findings] are the new verdicts (already-checked patterns are not repeated). */
        UPDATED,
        NOT_FOUND,
        /** Not a studied game (bot, example, other time class, someone else's import): nothing learned from it. */
        NOT_STUDIED,
        /** No READY analysis that can show patterns. */
        NO_ANALYSIS,
    }
}

/**
 * Runs after every newly analysed game ([onGameAnalysed], wired from `AnalysisPipeline`): rebuilds the player
 * model, then for every pattern trained *before* the game ended decides REPEATED / AVOIDED / NOT_SEEN
 * ([RecurrenceDetector]) and applies it once per (pattern, game):
 * - stores a `recurrence_events` row;
 * - REPEATED → the PATTERN card is answered AGAIN (source GAME), a MOMENT card is created for each repeat ply,
 *   mastery is reset (cleanGames = 0, masteredAt = null);
 * - AVOIDED → the PATTERN card is answered GOOD (source GAME); cleanGames + 1;
 * - NOT_SEEN → cleanGames + 1 (no card change);
 * - cleanGames ≥ [PlayerModelBuilder.MASTERY_GAMES] → masteredAt is set.
 */
class LearningLoop internal constructor(
    private val db: ShahDatabase,
    private val clock: () -> Long,
    private val reviews: ReviewRepository,
    private val model: PlayerModelRepository,
    private val probe: PositionProbe = BoardProbe,
    private val nemeses: NemesisRepository? = null,
) {
    /** [rebuild] = false skips the model rebuild (the caller already did it, see [catchUp]). */
    suspend fun onGameAnalysed(gameKey: String, rebuild: Boolean = true): LearningUpdate {
        val game = db.games().get(gameKey) ?: return LearningUpdate(gameKey, LearningUpdate.Status.NOT_FOUND)
        val filter = StudyFilter(TimeClasses.parse(db.sync().get(Keys.KV_TIME_CLASSES)))
        if (!filter.studied(game)) return LearningUpdate(gameKey, LearningUpdate.Status.NOT_STUDIED)
        if (rebuild) model.rebuild()
        val chosen = ProfileAggregates.statsAnalyses(db.analyses().forGame(gameKey))[gameKey]
            ?.takeIf(ProfileAggregates::canShowPatterns)
            ?: return LearningUpdate(gameKey, LearningUpdate.Status.NO_ANALYSIS)
        val ended = game.endTimeMs ?: game.createdAt
        val dao = db.learning()
        val done = dao.recurrenceForGame(gameKey).map { it.patternKey }.toSet()
        val trained = dao.patterns().filter { it.trainedSince != null && it.trainedSince < ended && it.patternKey !in done }.map { it.patternKey }
        if (trained.isEmpty()) return LearningUpdate(gameKey, LearningUpdate.Status.UPDATED)
        val owner = db.analyses().moves(chosen.id).filter { it.owner }
        val findings = withContext(Dispatchers.Default) {
            RecurrenceDetector.detect(trained, owner, probe, RecurrenceDetector.lowClockRule(game.timeControl))
        }
        val now = clock()
        val scheduler = reviews.scheduler()
        db.transaction {
            dao.putRecurrence(findings.map {
                RecurrenceEventEntity(patternKey = it.patternKey, gameKey = gameKey, ply = it.ply, outcome = it.outcome.name,
                    repeatedCount = it.repeated, avoidedCount = it.avoided, gameEndMs = game.endTimeMs, detectedAt = now)
            })
            for (f in findings) {
                val row = dao.pattern(f.patternKey) ?: continue
                val updated = if (f.outcome == RecurrenceOutcome.REPEATED) {
                    row.copy(cleanGames = 0, masteredAt = null, lastRepeatedAt = ended, updatedAt = now)
                } else {
                    val clean = row.cleanGames + 1
                    row.copy(cleanGames = clean, masteredAt = row.masteredAt ?: now.takeIf { clean >= PlayerModelBuilder.MASTERY_GAMES }, updatedAt = now)
                }
                dao.putPatterns(listOf(updated))
                val rating = when (f.outcome) { RecurrenceOutcome.REPEATED -> Rating.AGAIN; RecurrenceOutcome.AVOIDED -> Rating.GOOD; else -> null }
                if (rating != null) {
                    val card = dao.card(CardKind.PATTERN.name, f.patternKey)
                        ?: ReviewCardEntity(kind = CardKind.PATTERN.name, refKey = f.patternKey, patternKey = f.patternKey, due = now, createdAt = now, updatedAt = now)
                            .let { it.copy(id = dao.insertCard(it)) }
                    val r = scheduler.schedule(card, rating, now, ReviewSource.GAME, gameKey)
                    dao.updateCard(r.card)
                    dao.insertLog(r.log)
                }
                for (ply in f.repeatPlies) {
                    val ref = ReviewCardEntity.momentRef(gameKey, ply)
                    if (dao.card(CardKind.MOMENT.name, ref) == null) {
                        dao.insertCard(ReviewCardEntity(kind = CardKind.MOMENT.name, refKey = ref, patternKey = f.patternKey,
                            gameKey = gameKey, ply = ply, due = now, createdAt = now, updatedAt = now))
                    }
                }
            }
        }
        if (nemeses != null) {
            for (f in findings) {
                nemeses.onRecurrence(f.patternKey, f.outcome, gameKey)
            }
        }
        return LearningUpdate(gameKey, LearningUpdate.Status.UPDATED, findings)
    }

    /**
     * Checks up to [limit] studied, analysed games that ended after a pattern was trained but have no verdict for it
     * yet (a hook that was cancelled, a pattern trained after the game was analysed, a restored backup), oldest
     * first. Idempotent; the pipeline hook runs it after every analysed game.
     */
    suspend fun catchUp(limit: Int = 10): List<LearningUpdate> {
        val dao = db.learning()
        val trained = dao.patterns().filter { it.trainedSince != null }
        if (trained.isEmpty()) return emptyList()
        val first = trained.minOf { it.trainedSince!! }
        val done = dao.recurrences().groupBy({ it.gameKey }, { it.patternKey }).mapValues { it.value.toSet() }
        val filter = StudyFilter(TimeClasses.parse(db.sync().get(Keys.KV_TIME_CLASSES)))
        val games = db.games().all().filter { filter.studied(it) && (it.endTimeMs ?: it.createdAt) > first }
        if (games.isEmpty()) return emptyList()
        val keys = games.mapTo(HashSet()) { it.key }
        val analysed = ProfileAggregates.statsAnalyses(db.analyses().all().filter { it.gameKey in keys })
            .filterValues(ProfileAggregates::canShowPatterns).keys
        val todo = games.filter { g ->
            val end = g.endTimeMs ?: g.createdAt
            g.key in analysed && trained.any { it.trainedSince!! < end && it.patternKey !in done[g.key].orEmpty() }
        }.sortedWith(compareBy({ it.endTimeMs ?: it.createdAt }, { it.key })).take(limit)
        return todo.map { onGameAnalysed(it.key, rebuild = false) }
    }
}

/** Unused-state guard so callers can tell a NEW card apart without importing [CardState]. */
val ReviewCardEntity.isNew: Boolean get() = state == CardState.NEW.name
