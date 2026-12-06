package io.miro.shah.feature.session

import io.miro.shah.core.chess.Side
import io.miro.shah.core.data.db.CardKind
import io.miro.shah.core.data.db.GameEntity
import io.miro.shah.core.data.db.PuzzleEntity
import io.miro.shah.core.data.db.Rating
import io.miro.shah.core.data.db.ReviewCardEntity
import io.miro.shah.core.data.db.ReviewLogEntity
import io.miro.shah.core.data.db.SessionStepKind
import io.miro.shah.core.data.db.StepStatus
import io.miro.shah.core.data.learning.DailySession
import io.miro.shah.core.data.learning.FsrsScheduler
import io.miro.shah.core.data.learning.MomentRef
import io.miro.shah.core.data.learning.PatternStatus
import io.miro.shah.core.data.learning.ScheduleResult
import io.miro.shah.core.data.learning.SessionRules
import io.miro.shah.core.data.learning.SessionStep
import io.miro.shah.core.data.learning.StepPayload
import io.miro.shah.core.data.sync.SyncReport
import io.miro.shah.feature.today.AnalysisProgress
import io.miro.shah.feature.today.MomentKey
import io.miro.shah.feature.today.TrainingMoment
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

/** In-memory session data for the session ViewModel tests: real FSRS scheduler, real 04:00 day rule. */
class FakeSessionPorts(
    var nowMs: Long = at(2027, 3, 10, 9),
    override val zone: ZoneId = ZONE,
) : HubPort, FixPort, LearnPort, ReviewPort, PlayPort, RecapPort {
    val sessions = MutableStateFlow<Map<LocalDate, DailySession>>(emptyMap())
    val cards = LinkedHashMap<Long, ReviewCardEntity>()
    val logs = ArrayList<ReviewLogEntity>()
    val moments = HashMap<MomentKey, TrainingMoment>()
    val puzzles = LinkedHashMap<String, PuzzleEntity>()
    val games = ArrayList<GameEntity>()
    val added = ArrayList<ReviewCardEntity>()
    var username: String? = "ali"
    var paused = false
    var offline = false
    var syncs = 0
    /** Games that the next sync "downloads". */
    val onSync = ArrayList<GameEntity>()
    var failReview = false
    private val scheduler = FsrsScheduler(zone = zone)
    private var nextId = 100L

    override fun now(): Long = nowMs

    fun plan(date: LocalDate = today(), fix: StepStatus = StepStatus.PENDING, learn: StepStatus = StepStatus.PENDING,
             review: List<Long> = emptyList(), play: StepStatus = StepStatus.PENDING, fixMoment: MomentKey? = MomentKey("g1", 18)): DailySession {
        val s = DailySession(date, 10, 1, listOf(
            SessionStep(SessionStepKind.FIX, if (fixMoment == null) StepStatus.EMPTY else fix,
                StepPayload.Fix("HANGING_PIECE", listOfNotNull(fixMoment?.let { MomentRef(it.gameKey, it.ply) })), null),
            SessionStep(SessionStepKind.LEARN, learn, StepPayload.Learn("FORK", "fork", "top-weakness"), null),
            SessionStep(SessionStepKind.REVIEW, if (review.isEmpty()) StepStatus.EMPTY else StepStatus.PENDING, StepPayload.Review(review), null),
            SessionStep(SessionStepKind.PLAY, play, StepPayload.Play("rapid", "10+0", "HANGING_PIECE"), null),
        ), null, 0)
        sessions.value = sessions.value + (date to s)
        return s
    }

    fun card(kind: CardKind, ref: String, pattern: String? = null, gameKey: String? = null, ply: Int? = null, due: Long = nowMs - 1000, created: Long = nowMs - 86_400_000L * 5): ReviewCardEntity {
        val c = ReviewCardEntity(id = nextId++, kind = kind.name, refKey = ref, patternKey = pattern, gameKey = gameKey, ply = ply,
            due = due, createdAt = created, updatedAt = created)
        cards[c.id] = c
        return c
    }

    // ---- core ----
    override suspend fun todaySession(): DailySession = sessions.value[today()] ?: plan()
    override fun observeSession(date: LocalDate): Flow<DailySession?> = sessions.map { it[date] }
    override suspend fun setStatus(date: LocalDate, step: StepKind, status: StepStatus): DailySession {
        val s = sessions.value.getValue(date)
        val updated = s.copy(steps = s.steps.map { if (it.kind == step.data) it.copy(status = status, completedAt = if (status == StepStatus.DONE) nowMs else null) else it })
        sessions.value = sessions.value + (date to updated)
        return updated
    }

    // ---- hub ----
    var studied = 12
    val analysis = MutableStateFlow(AnalysisProgress(12, 12, 0, 0))
    var activeDays: Set<LocalDate> = emptySet()
    var replans = 0
    override suspend fun replan(): DailySession { replans++; return todaySession() }
    override fun observeStudiedGames(): Flow<Int> = flowOf(studied)
    override fun observeAnalysis(): Flow<AnalysisProgress> = analysis
    override fun observeCardCount(): Flow<Int> = flowOf(cards.size)
    override suspend fun trainingDays(): TrainingDays = TrainingDays(activeDays, emptySet())
    override suspend fun pattern(key: String): PatternStatus? = null
    override suspend fun patternGames(): Int = 0
    override suspend fun nextDueAfterToday(): Long? = cards.values.filter { it.due >= SessionDay.start(today().plusDays(1), zone) }.minOfOrNull { it.due }
    override suspend fun fixFromEarlierGame(session: DailySession): Boolean = false
    override fun isOffline(): Boolean = offline

    // ---- fix / learn ----
    override suspend fun moment(key: MomentKey): TrainingMoment? = moments[key]
    override suspend fun addMomentToReviews(key: MomentKey, pattern: String?): ReviewCardEntity =
        card(CardKind.MOMENT, "${key.gameKey}@${key.ply}", pattern, key.gameKey, key.ply, due = SessionRules.nextDayStart(nowMs, zone), created = nowMs).also { added += it }
    override suspend fun pickPuzzles(themes: List<String>, count: Int, exclude: Set<String>): List<PuzzleEntity> =
        puzzles.values.filter { p -> themes.any { it in p.themes } && p.id !in exclude }.take(count)
    override suspend fun addPuzzleToReviews(puzzleId: String, pattern: String?): ReviewCardEntity =
        card(CardKind.PUZZLE, puzzleId, pattern, due = SessionRules.nextDayStart(nowMs, zone), created = nowMs).also { added += it }

    // ---- review ----
    override suspend fun card(id: Long): ReviewCardEntity? = cards[id]
    override suspend fun preview(cardId: Long): Map<Rating, Int> = scheduler.preview(cards.getValue(cardId), nowMs)
    override suspend fun review(cardId: Long, rating: Rating): ScheduleResult {
        if (failReview) throw IllegalStateException("db")
        val r = scheduler.schedule(cards.getValue(cardId), rating, nowMs)
        cards[cardId] = r.card
        logs += r.log.copy(id = logs.size + 1L)
        return r
    }
    override suspend fun undo(previous: ReviewCardEntity, result: ScheduleResult) {
        logs.removeAll { it.cardId == result.log.cardId && it.reviewedAt == result.log.reviewedAt }
        cards[previous.id] = previous
    }
    override suspend fun lastTime(card: ReviewCardEntity): LastTime? = null
    override suspend fun puzzle(id: String): PuzzleEntity? = puzzles[id]
    override suspend fun puzzleForPattern(pattern: String, exclude: Set<String>): PuzzleEntity? = puzzles.values.firstOrNull { it.id !in exclude }
    override suspend fun moreDue(exclude: Set<Long>, limit: Int): List<ReviewCardEntity> {
        val by = SessionDay.start(today().plusDays(1), zone) - 1
        return cards.values.filter { it.due <= by && it.id !in exclude && !it.suspended }.sortedBy { it.due }.take(limit)
    }
    override suspend fun gameOf(key: String): GameEntity? = games.firstOrNull { it.key == key }
    override suspend fun hadReviewsBefore(): Boolean = cards.values.any { it.createdAt < SessionDay.start(today(), zone) }

    // ---- play ----
    override suspend fun username(): String? = username
    override suspend fun syncPaused(): Boolean = paused
    override suspend fun sync(): SyncReport.Status {
        syncs++
        if (paused) return SyncReport.Status.PAUSED
        games += onSync; onSync.clear()
        return SyncReport.Status.OK
    }
    override suspend fun gamesEndedAfter(ms: Long): List<GameEntity> = games.filter { (it.endTimeMs ?: it.createdAt) > ms }
    override fun observeAnalysisFraction(gameKey: String): Flow<Float?> = flowOf(0.4f)
    override suspend fun focusPattern(): String? = "HANGING_PIECE"

    // ---- recap ----
    override suspend fun memoryToday(): MemoryToday = MemoryToday(added.size, emptyList(), "FORK", null)
    override suspend fun nextDueOf(cardIds: Collection<Long>): Pair<Long, Int>? {
        val list = cardIds.mapNotNull { cards[it] }
        val first = list.minOfOrNull { it.due } ?: return null
        return first to list.count { SessionDay.date(it.due, zone) == SessionDay.date(first, zone) }
    }

    companion object {
        val ZONE: ZoneId = ZoneId.of("Asia/Baghdad")
        fun at(y: Int, m: Int, d: Int, h: Int, min: Int = 0): Long = LocalDateTime.of(y, m, d, h, min).atZone(ZONE).toInstant().toEpochMilli()

        fun game(key: String, end: Long, opponent: String = "Karim", outcome: String = "WIN", timeClass: String = "rapid") =
            GameEntity(key = key, origin = "chesscom-sync", white = "ali", black = opponent, myColor = "white", timeClass = timeClass,
                myOutcome = outcome, endTimeMs = end, createdAt = end, updatedAt = end)

        /** A training moment: White to move, Rxd4 wins the undefended knight (the stored answer). */
        fun moment(key: MomentKey) = TrainingMoment(
            key = key, source = "shah-engine", fen = "6k1/5ppp/8/8/3n4/8/5PPP/3R2K1 w - - 0 1", playedUci = "g1f1", bestUci = "d1d4",
            solutions = listOf("d1d4"), line = listOf("d1d4"), kind = "MISTAKE", moveClass = "MISTAKE", loss = 30.0,
            themes = listOf("HANGING_PIECE"), facts = emptyList(), opponent = "Ahmed", opponentRating = 712, timeClass = "rapid",
            endTimeMs = null, mySide = Side.WHITE,
        )

        /** A one-move puzzle (setup move by Black, then White mates with Rd8#). */
        fun puzzle(id: String, theme: String = "fork") = PuzzleEntity(
            id = id, fen = "7k/5ppp/8/8/8/8/5PPP/3R2K1 b - - 0 1", moves = "h8g8 d1d8",
            rating = 800, ratingDeviation = 80, popularity = 90, nbPlays = 100, themes = "$theme mateIn1", gameUrl = null, openingTags = null,
        )
    }
}
