package io.miro.shah.feature.session

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import io.miro.shah.core.data.ShahData
import io.miro.shah.core.data.db.CardKind
import io.miro.shah.core.data.db.GameEntity
import io.miro.shah.core.data.db.GameOrigin
import io.miro.shah.core.data.db.PatternTrend
import io.miro.shah.core.data.db.PuzzleEntity
import io.miro.shah.core.data.db.Rating
import io.miro.shah.core.data.db.ReviewCardEntity
import io.miro.shah.core.data.db.ReviewLogEntity
import io.miro.shah.core.data.db.SessionStepKind
import io.miro.shah.core.data.db.StepStatus
import io.miro.shah.core.data.learning.DailySession
import io.miro.shah.core.data.learning.PatternStatus
import io.miro.shah.core.data.learning.ScheduleResult
import io.miro.shah.core.data.learning.SessionRules
import io.miro.shah.core.data.learning.StepPayload
import io.miro.shah.core.data.sync.SyncReport
import io.miro.shah.feature.today.MomentKey
import io.miro.shah.feature.today.ShahTrainingRepository
import io.miro.shah.feature.today.TrainingMoment
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/*
 * Ports of the session screens. ViewModels only see these interfaces, so JVM tests use fakes;
 * [ShahSessionRepository] implements all of them over `ShahData` (`:core:data`).
 */

/** Today's session record + clock. */
interface SessionCore {
    val zone: ZoneId
    fun now(): Long
    fun today(): LocalDate = SessionDay.date(now(), zone)
    suspend fun todaySession(): DailySession
    fun observeSession(date: LocalDate): Flow<DailySession?>
    suspend fun setStatus(date: LocalDate, step: StepKind, status: StepStatus): DailySession
}

/** What the hub reads besides the session. */
interface HubPort : SessionCore {
    suspend fun replan(): DailySession
    fun observeStudiedGames(): Flow<Int>
    fun observeAnalysis(): Flow<io.miro.shah.feature.today.AnalysisProgress>
    fun observeCardCount(): Flow<Int>
    /** Session days with a DONE step / with the training complete, plus v0.1 training days (04:00 days). */
    suspend fun trainingDays(): TrainingDays
    suspend fun pattern(key: String): PatternStatus?
    suspend fun patternGames(): Int
    /** The earliest due date after today's session day (the "Next one: Tuesday" line). */
    suspend fun nextDueAfterToday(): Long?
    suspend fun fixFromEarlierGame(session: DailySession): Boolean
    fun isOffline(): Boolean
}

data class TrainingDays(val active: Set<LocalDate>, val full: Set<LocalDate>)

/** Fix step (S1). */
interface FixPort : SessionCore {
    suspend fun moment(key: MomentKey): TrainingMoment?
    /** Adds the position to the reviews, first due at the start of the next session day. */
    suspend fun addMomentToReviews(key: MomentKey, pattern: String?): ReviewCardEntity
}

/** Learn step (S2). */
interface LearnPort : SessionCore {
    /** Up to [count] never-solved puzzles of the first themes that have some, at his level, [exclude] left out. */
    suspend fun pickPuzzles(themes: List<String>, count: Int, exclude: Set<String>): List<PuzzleEntity>
    suspend fun addPuzzleToReviews(puzzleId: String, pattern: String?): ReviewCardEntity
}

/** What was there "last time" for a review position. */
enum class LastTime { FOUND, FOUND_HINT, MISSED }

/** Review step (S3). */
interface ReviewPort : SessionCore {
    suspend fun card(id: Long): ReviewCardEntity?
    suspend fun preview(cardId: Long): Map<Rating, Int>
    suspend fun review(cardId: Long, rating: Rating): ScheduleResult
    suspend fun undo(previous: ReviewCardEntity, result: ScheduleResult)
    suspend fun lastTime(card: ReviewCardEntity): LastTime?
    suspend fun moment(key: MomentKey): TrainingMoment?
    suspend fun puzzle(id: String): PuzzleEntity?
    /** A themed puzzle for a PATTERN card (its pattern's puzzle theme), never solved, at his level. */
    suspend fun puzzleForPattern(pattern: String, exclude: Set<String>): PuzzleEntity?
    /** Due cards (today's session day) not in [exclude], most overdue first. */
    suspend fun moreDue(exclude: Set<Long>, limit: Int): List<ReviewCardEntity>
    suspend fun nextDueAfterToday(): Long?
    suspend fun gameOf(key: String): GameEntity?
    /** Some review position existed before today's session day (false = first day: "Reviews start tomorrow"). */
    suspend fun hadReviewsBefore(): Boolean
    suspend fun nextDueOf(cardIds: Collection<Long>): Pair<Long, Int>?
}

/** Play step (S4). */
interface PlayPort : SessionCore {
    suspend fun username(): String?
    suspend fun syncPaused(): Boolean
    suspend fun sync(): SyncReport.Status
    /** His finished games (Chess.com sync or a Shah engine game) that ended after [ms], newest first. */
    suspend fun gamesEndedAfter(ms: Long): List<GameEntity>
    fun observeAnalysisFraction(gameKey: String): Flow<Float?>
    suspend fun focusPattern(): String?
    fun isOffline(): Boolean
}

/** What the coach remembered today (Recap memory card). */
data class MemoryToday(val newPositions: Int, val mastered: List<String>, val focusPattern: String?, val focusTrend: PatternTrend?)

interface RecapPort : SessionCore {
    suspend fun memoryToday(): MemoryToday
    suspend fun trainingDays(): TrainingDays
    /** The next due date among [cardIds] and how many of those are due that session day. */
    suspend fun nextDueOf(cardIds: Collection<Long>): Pair<Long, Int>?
}

/** All the ports over `:core:data`. */
class ShahSessionRepository(
    private val data: ShahData,
    private val context: Context?,
    private val clock: () -> Long = System::currentTimeMillis,
    override val zone: ZoneId = ZoneId.systemDefault(),
) : HubPort, FixPort, LearnPort, ReviewPort, PlayPort, RecapPort {
    private val training by lazy { ShahTrainingRepository(data) }

    override fun now(): Long = clock()
    override suspend fun todaySession(): DailySession = data.sessions.todaySession(now())
    override fun observeSession(date: LocalDate): Flow<DailySession?> = data.sessions.observeSession(date)
    override suspend fun setStatus(date: LocalDate, step: StepKind, status: StepStatus): DailySession =
        data.sessions.setStepStatus(date, step.data, status, now())

    // ---- hub ----
    override suspend fun replan(): DailySession = data.sessions.replan(today(), now())
    override fun observeStudiedGames(): Flow<Int> = training.observeGameCount()
    override fun observeAnalysis(): Flow<io.miro.shah.feature.today.AnalysisProgress> = training.observeAnalysisProgress()
    /** Review positions that existed before today's session day (0 = first day). */
    override fun observeCardCount(): Flow<Int> = data.reviews.observeCards().map { c ->
        val start = SessionDay.start(today(), zone)
        c.count { !it.suspended && it.createdAt < start }
    }.distinctUntilChanged()

    override suspend fun hadReviewsBefore(): Boolean {
        val start = SessionDay.start(today(), zone)
        return data.reviews.observeCards().first().any { it.createdAt < start }
    }

    override suspend fun trainingDays(): TrainingDays {
        val steps = data.db.learning().allSteps()
        val byDate = steps.groupBy { it.date }
        val active = steps.filter { it.status == StepStatus.DONE.name }.mapTo(HashSet()) { LocalDate.parse(it.date) }
        val full = byDate.filter { (_, list) ->
            val training = list.filter { it.kind != SessionStepKind.PLAY.name }
            training.isNotEmpty() && training.all { it.status != StepStatus.PENDING.name } && training.any { it.status == StepStatus.DONE.name }
        }.keys.mapTo(HashSet()) { LocalDate.parse(it) }
        // v0.1 training (moments / puzzles outside the session) still counts for the streak (v0.1.1 meaning).
        val moments = data.profile.observeMomentAttempts().first().map { SessionDay.date(it.attemptedAt, zone) }
        val puzzles = data.puzzles.observeAttempts().first().map { SessionDay.date(it.attemptedAt, zone) }
        return TrainingDays(active + moments + puzzles, full)
    }

    override suspend fun pattern(key: String): PatternStatus? = data.playerModel.snapshot().all.firstOrNull { it.key == key }
    override suspend fun patternGames(): Int = data.playerModel.snapshot().patternGames

    override suspend fun nextDueAfterToday(): Long? {
        val end = SessionDay.start(today().plusDays(1), zone)
        return data.reviews.observeCards().first().filter { !it.suspended && it.due >= end }.minOfOrNull { it.due }
    }

    override suspend fun fixFromEarlierGame(session: DailySession): Boolean {
        val fix = session.step(SessionStepKind.FIX).payload as? StepPayload.Fix ?: return false
        val first = fix.moments.firstOrNull() ?: return false
        val end = data.db.games().get(first.gameKey)?.endTimeMs ?: return false
        return end < now() - SessionRules.RECENT_DAYS * 86_400_000L
    }

    override fun isOffline(): Boolean {
        val cm = context?.getSystemService(ConnectivityManager::class.java) ?: return false
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return true
        return !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    // ---- fix ----
    override suspend fun moment(key: MomentKey): TrainingMoment? = training.observeMoments(listOf(key)).first().firstOrNull()

    override suspend fun addMomentToReviews(key: MomentKey, pattern: String?): ReviewCardEntity =
        data.reviews.addToReviews(CardKind.MOMENT, ReviewCardEntity.momentRef(key.gameKey, key.ply), pattern, key.gameKey, key.ply, now())

    // ---- learn ----
    private suspend fun band(): Pair<Int, Int> = runCatching {
        data.profile.observePuzzleRecommendation().first().let { it.minRating to it.maxRating }
    }.getOrDefault(400 to 1600)

    override suspend fun pickPuzzles(themes: List<String>, count: Int, exclude: Set<String>): List<PuzzleEntity> {
        val (min, max) = band()
        val out = ArrayList<PuzzleEntity>()
        for (t in themes) {
            if (out.size >= count) break
            val got = data.puzzles.byTheme(t, min, max, count * 3).ifEmpty { data.puzzles.byTheme(t, 400, 2200, count * 3) }
            got.filter { p -> p.id !in exclude && out.none { it.id == p.id } }.take(count - out.size).forEach(out::add)
        }
        return out
    }

    override suspend fun addPuzzleToReviews(puzzleId: String, pattern: String?): ReviewCardEntity =
        data.reviews.addToReviews(CardKind.PUZZLE, puzzleId, pattern, now = now())

    // ---- review ----
    override suspend fun card(id: Long): ReviewCardEntity? = data.reviews.card(id)
    override suspend fun preview(cardId: Long): Map<Rating, Int> = data.reviews.preview(cardId, now())
    override suspend fun review(cardId: Long, rating: Rating): ScheduleResult = data.reviews.review(cardId, rating, now())
    override suspend fun undo(previous: ReviewCardEntity, result: ScheduleResult) = data.reviews.undoReview(previous, result)

    override suspend fun lastTime(card: ReviewCardEntity): LastTime? {
        val log: ReviewLogEntity? = data.reviews.logs(card.id).lastOrNull { it.source == "USER" }
        if (log != null) return when (log.rating) {
            Rating.AGAIN.name -> LastTime.MISSED
            Rating.HARD.name -> LastTime.FOUND_HINT
            else -> LastTime.FOUND
        }
        return when (card.kind) {
            CardKind.MOMENT.name -> data.profile.observeMomentAttempts().first()
                .lastOrNull { it.gameKey == card.gameKey && it.ply == card.ply }
                ?.let { if (it.found && !it.revealed) LastTime.FOUND else LastTime.MISSED }
            CardKind.PUZZLE.name -> data.puzzles.observeAttempts().first().lastOrNull { it.puzzleId == card.refKey }
                ?.let { if (!it.solved) LastTime.MISSED else if (it.hintUsed) LastTime.FOUND_HINT else LastTime.FOUND }
            else -> null
        }
    }

    override suspend fun puzzle(id: String): PuzzleEntity? = data.puzzles.get(id)

    override suspend fun puzzleForPattern(pattern: String, exclude: Set<String>): PuzzleEntity? {
        val theme = io.miro.shah.core.data.learning.PatternKeys.puzzleTheme(pattern) ?: return null
        return pickPuzzles(listOf(theme), 1, exclude).firstOrNull()
    }

    override suspend fun moreDue(exclude: Set<Long>, limit: Int): List<ReviewCardEntity> {
        val by = SessionDay.start(today().plusDays(1), zone) - 1
        return data.reviews.dueCards(limit = limit + exclude.size + 10, now = maxOf(now(), by)).filter { it.id !in exclude }.take(limit)
    }

    override suspend fun gameOf(key: String): GameEntity? = data.db.games().get(key)

    // ---- play ----
    override suspend fun username(): String? = data.account.username()?.takeIf { it.isNotBlank() }
    override suspend fun syncPaused(): Boolean = data.account.syncPaused()
    override suspend fun sync(): SyncReport.Status = data.sync.sync().status

    override suspend fun gamesEndedAfter(ms: Long): List<GameEntity> = data.db.games().all()
        .filter { it.origin == GameOrigin.CHESSCOM_SYNC || it.origin == GameOrigin.SHAH_PLAY }
        .filter { (it.endTimeMs ?: it.createdAt) > ms }
        .sortedByDescending { it.endTimeMs ?: it.createdAt }

    override fun observeAnalysisFraction(gameKey: String): Flow<Float?> = data.games.observeGameList().map { list ->
        val item = list.firstOrNull { it.game.key == gameKey } ?: return@map null
        when {
            item.shownAnalysis != null -> 1f
            item.job != null -> item.job!!.fraction
            else -> null
        }
    }.distinctUntilChanged()

    override suspend fun focusPattern(): String? = data.playerModel.snapshot().topWeakness?.key

    // ---- recap ----
    override suspend fun memoryToday(): MemoryToday {
        val start = SessionDay.start(today(), zone)
        val cards = data.db.learning().cards()
        val added = cards.count { it.createdAt >= start && it.kind != CardKind.PATTERN.name }
        val model = data.playerModel.snapshot()
        val mastered = model.all.filter { (it.masteredAt ?: 0) >= start }.map { it.key }
        val focus = (data.sessions.session(today())?.step(SessionStepKind.LEARN)?.payload as? StepPayload.Learn)?.pattern
        return MemoryToday(added, mastered, focus, focus?.let { k -> model.all.firstOrNull { it.key == k }?.trend })
    }

    override suspend fun nextDueOf(cardIds: Collection<Long>): Pair<Long, Int>? {
        val cards = cardIds.mapNotNull { data.reviews.card(it) }.filter { !it.suspended }
        val first = cards.minOfOrNull { it.due } ?: return null
        val day = SessionDay.date(first, zone)
        return first to cards.count { SessionDay.date(it.due, zone) == day }
    }

    companion object {
        fun create(context: Context, data: ShahData) = ShahSessionRepository(data, context.applicationContext)
    }
}
