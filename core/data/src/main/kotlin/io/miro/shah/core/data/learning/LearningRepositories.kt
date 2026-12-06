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
                val due = SessionRules.nextDayStart(now, zone())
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
    suspend fun review(cardId: Long, rating: Rating, now: Long = clock()): ScheduleResult {
        val s = scheduler()
        return db.transaction {
            val card = dao.card(cardId) ?: throw IllegalArgumentException("no card $cardId")
            val r = s.schedule(card, rating, now)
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
                dao.putFacts(PlayerModelBuilder.facts(games, analyses, moves, rows, rapid, now).filter { it.key !in protectedKeys })
            }
        }
        return snapshot()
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

// =====================================================================================================================
// Daily session
// =====================================================================================================================

data class SessionStep(val kind: SessionStepKind, val status: StepStatus, val payload: StepPayload, val completedAt: Long?)

data class DailySession(
    val date: LocalDate,
    val goalMinutes: Int,
    val seed: Long,
    /** Always FIX, LEARN, REVIEW, PLAY. */
    val steps: List<SessionStep>,
    val completedAt: Long?,
    /** Consecutive completed days ending with this one (0 until completed). */
    val streak: Int,
) {
    val isComplete: Boolean get() = completedAt != null
    fun step(kind: SessionStepKind): SessionStep = steps.first { it.kind == kind }
}

/**
 * Today's 4-step session (scaffolding: plans and statuses; the screens come later). The plan of a day is made once
 * by [planner] and stored, so it stays the same all day; [replan] refreshes the steps not started yet.
 * A day is complete when every non-EMPTY step is DONE or SKIPPED and at least one is DONE; the streak counts
 * consecutive complete days. Finishing LEARN (or FIX) marks its pattern as trained.
 */
class SessionRepository internal constructor(
    private val db: ShahDatabase,
    private val clock: () -> Long,
    private val zone: () -> ZoneId,
    private val model: PlayerModelRepository,
    private val reviews: ReviewRepository,
    private val planner: SessionPlanner = DefaultSessionPlanner(),
) {
    private val dao get() = db.learning()

    /** The session day of [now]: it starts at 04:00 local ([SessionRules.DAY_START_HOUR], DECISIONS Q-D1). */
    fun today(now: Long = clock()): LocalDate = SessionRules.sessionDate(now, zone())

    suspend fun goalMinutes(): Int = parseGoal(db.sync().get(Keys.KV_GOAL_MINUTES))
    fun observeGoalMinutes(): Flow<Int> = db.sync().observe(Keys.KV_GOAL_MINUTES).map(::parseGoal)
    /** 5, 10 or 20 (rounded to the nearest). Applies from the next plan (or [replan]). */
    suspend fun setGoalMinutes(minutes: Int) = db.sync().put(KvEntity(Keys.KV_GOAL_MINUTES, SessionRules.goal(minutes).toString()))

    /** Planner input from the database (also useful for previews and tests). */
    suspend fun plannerInput(date: LocalDate, now: Long = clock()): PlannerInput {
        val hidden = MemoryControls.parseHidden(db.sync().get(Keys.KV_HIDDEN_PATTERNS))
        val full = model.snapshot()
        // A pattern the user hid is not used for Fix / Learn / the Play focus (M3); its cards are suspended, so Review skips it too.
        val snapshot = if (hidden.isEmpty()) full else full.copy(weaknesses = full.weaknesses.filter { it.key !in hidden })
        // A card due any time before the next session day starts is due today ("tomorrow" = tomorrow's session).
        val dueBy = SessionRules.dayStart(date.plusDays(1), zone()) - 1
        val due = reviews.dueCards(limit = 100, now = maxOf(now, dueBy))
        val filter = StudyFilter(TimeClasses.parse(db.sync().get(Keys.KV_TIME_CLASSES)))
        val games = db.games().all().filter(filter::studied)
        val keys = games.mapTo(HashSet()) { it.key }
        val carded = dao.cards().filter { it.kind == CardKind.MOMENT.name }.map { it.refKey }.toSet()
        val scored = ProfileAggregates.selectTodayMoments(
            db.analyses().allMoments().filter { it.gameKey in keys }, games, db.analyses().all().filter { it.gameKey in keys },
            db.training().all(), now, count = 20,
        )
        val ends = games.associate { it.key to it.endTimeMs }
        val moments = scored.map { s ->
            val m = s.moment
            MomentCandidate(MomentRef(m.gameKey, m.ply), momentPatterns(m.themes), ends[m.gameKey], s.score)
        }.filter { ReviewCardEntity.momentRef(it.ref.gameKey, it.ref.ply) !in carded }
        val recentLearn = dao.sessions().filter { it.date < date.toString() }.sortedByDescending { it.date }.take(3)
            .mapNotNull { s -> dao.steps(s.date).firstOrNull { it.kind == SessionStepKind.LEARN.name }?.let { (StepPayload.decode(it.payloadJson) as? StepPayload.Learn)?.pattern } }
        return PlannerInput(date, now, snapshot, due, moments, goalMinutes(), SessionRules.seedFor(date), recentLearn, dueBy = maxOf(now, dueBy))
    }

    /** Computes a plan without storing it. */
    suspend fun preview(date: LocalDate = today(), now: Long = clock()): SessionPlan = planner.plan(plannerInput(date, now))

    /** Today's session: the stored one, or a new plan stored now. */
    suspend fun todaySession(now: Long = clock()): DailySession {
        val date = today(now)
        load(date)?.let { return it }
        val plan = planner.plan(plannerInput(date, now))
        db.transaction {
            if (dao.session(date.toString()) == null) {
                dao.insertSession(DailySessionEntity(date.toString(), plan.goalMinutes, plan.seed, now, updatedAt = now))
                dao.putSteps(plan.steps.mapIndexed { i, s -> SessionStepEntity(date.toString(), s.kind.name, i, s.status.name, StepPayload.encode(s.payload)) })
            }
        }
        return load(date)!!
    }

    /** Re-plans the steps still PENDING or EMPTY (e.g. after new games were analysed); DONE/SKIPPED steps stay. */
    suspend fun replan(date: LocalDate = today(), now: Long = clock()): DailySession {
        val existing = load(date) ?: return todaySession(now)
        val plan = planner.plan(plannerInput(date, now))
        db.transaction {
            val keep = existing.steps.filter { it.status == StepStatus.DONE || it.status == StepStatus.SKIPPED }.map { it.kind }.toSet()
            dao.putSteps(plan.steps.mapIndexedNotNull { i, s ->
                if (s.kind in keep) null else SessionStepEntity(date.toString(), s.kind.name, i, s.status.name, StepPayload.encode(s.payload))
            })
            dao.session(date.toString())?.let { dao.updateSession(it.copy(goalMinutes = plan.goalMinutes, updatedAt = now)) }
        }
        return load(date)!!
    }

    suspend fun session(date: LocalDate): DailySession? = load(date)

    /** Session days with at least one DONE step (the v0.2 streak counts a day once one step is done). */
    suspend fun activeDays(): Set<LocalDate> =
        dao.allSteps().filter { it.status == StepStatus.DONE.name }.mapTo(HashSet()) { LocalDate.parse(it.date) }

    fun observeSession(date: LocalDate = today()): Flow<DailySession?> =
        combine(dao.observeSession(date.toString()), dao.observeSteps(date.toString())) { s, steps -> s?.let { toModel(it, steps) } }

    /** Sets a step's status; completes the day (and its streak) when every non-empty step is done or skipped. */
    suspend fun setStepStatus(date: LocalDate, kind: SessionStepKind, status: StepStatus, now: Long = clock()): DailySession {
        require(status != StepStatus.EMPTY) { "EMPTY is set by the planner only" }
        db.transaction {
            val key = date.toString()
            val session = dao.session(key) ?: throw IllegalStateException("no session for $date")
            val steps = dao.steps(key)
            val step = steps.firstOrNull { it.kind == kind.name } ?: throw IllegalStateException("no $kind step")
            val changed = step.copy(status = status.name, completedAt = if (status == StepStatus.DONE) now else null)
            dao.putSteps(listOf(changed))
            if (status == StepStatus.DONE) {
                when (val p = StepPayload.decode(step.payloadJson)) {
                    is StepPayload.Learn -> p.pattern?.let { markTrainedLocked(db, it, now) }
                    is StepPayload.Fix -> p.pattern?.let { markTrainedLocked(db, it, now) }
                    else -> Unit
                }
            }
            val all = steps.map { if (it.kind == kind.name) changed else it }.filter { it.status != StepStatus.EMPTY.name }
            val complete = all.isNotEmpty() && all.all { it.status == StepStatus.DONE.name || it.status == StepStatus.SKIPPED.name } &&
                all.any { it.status == StepStatus.DONE.name }
            val updated = if (complete && session.completedAt == null) {
                val prev = dao.session(date.minusDays(1).toString())
                session.copy(completedAt = now, streak = (prev?.takeIf { it.completedAt != null }?.streak ?: 0) + 1, updatedAt = now)
            } else if (!complete && session.completedAt != null) {
                session.copy(completedAt = null, streak = 0, updatedAt = now)
            } else {
                session.copy(updatedAt = now)
            }
            dao.updateSession(updated)
        }
        return load(date)!!
    }

    /** Current streak: today's if today is complete, else yesterday's (the streak is still alive today), else 0. */
    fun observeStreak(): Flow<Int> = dao.observeRecentSessions(3).map { list ->
        val today = today()
        val byDate = list.associateBy { it.date }
        byDate[today.toString()]?.takeIf { it.completedAt != null }?.streak
            ?: byDate[today.minusDays(1).toString()]?.takeIf { it.completedAt != null }?.streak
            ?: 0
    }.distinctUntilChanged()

    private suspend fun load(date: LocalDate): DailySession? {
        val s = dao.session(date.toString()) ?: return null
        return toModel(s, dao.steps(date.toString()))
    }

    private fun toModel(s: DailySessionEntity, steps: List<SessionStepEntity>) = DailySession(
        date = LocalDate.parse(s.date), goalMinutes = s.goalMinutes, seed = s.seed,
        steps = steps.sortedBy { it.position }.map { SessionStep(SessionStepKind.valueOf(it.kind), StepStatus.valueOf(it.status), StepPayload.decode(it.payloadJson), it.completedAt) },
        completedAt = s.completedAt, streak = s.streak,
    )

    companion object {
        internal fun parseGoal(s: String?): Int = s?.toIntOrNull()?.let(SessionRules::goal) ?: SessionRules.DEFAULT_GOAL_MINUTES

        internal fun momentPatterns(themes: String?): List<String> =
            themes?.split(' ')?.filter { it.isNotBlank() }?.map(ProfileAggregates::pattern)
                ?.filter { it !in ProfileAggregates.POSITIVE }?.distinct().orEmpty()
    }
}

/** Unused-state guard so callers can tell a NEW card apart without importing [CardState]. */
val ReviewCardEntity.isNew: Boolean get() = state == CardState.NEW.name
