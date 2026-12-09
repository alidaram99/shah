package io.miro.shah.core.data.learning

import io.miro.shah.core.chess.Side
import io.miro.shah.core.data.Keys
import io.miro.shah.core.data.db.FactProvenance
import io.miro.shah.core.data.db.KvEntity
import io.miro.shah.core.data.db.PatternTrend
import io.miro.shah.core.data.db.PlayerFactEntity
import io.miro.shah.core.data.db.PlayerPatternEntity
import io.miro.shah.core.data.db.ProfileSnapshotEntity
import io.miro.shah.core.data.db.ShahDatabase
import io.miro.shah.core.data.db.SnapshotKind
import io.miro.shah.core.data.db.transaction
import io.miro.shah.core.data.profile.ProfileAggregates
import java.time.ZoneId
import kotlin.math.abs
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement

/**
 * Target difficulty preference for the Historic & Master Games learning track (R23).
 * [AUTO] matches the player's current rating band; explicit bands let the learner override freely.
 */
@Serializable
enum class DifficultyPreference {
    AUTO,
    FOUNDATIONS_600_900,
    CLUB_900_1200,
    INTERMEDIATE_1200_1600,
    ALL;

    /** Target rating band for [playerRating], or null when [ALL] (every difficulty matches). */
    fun targetRange(playerRating: Int): IntRange? = when (this) {
        FOUNDATIONS_600_900 -> 600..900
        CLUB_900_1200 -> 900..1200
        INTERMEDIATE_1200_1600 -> 1200..1600
        ALL -> null
        AUTO -> when {
            playerRating < 900 -> 600..900
            playerRating < 1200 -> 900..1200
            else -> 1200..1600
        }
    }
}

/**
 * One coach-guided decision moment inside a curated historic/master game.
 * [ply] is 1-indexed into [MasterGame.movesUci]. Every entry in [alternativesUci] is validated legal
 * at position `ply - 1` and distinct from the move actually played (`movesUci[ply - 1]`).
 */
data class MasterGameMoment(
    val ply: Int,
    val promptEn: String,
    val promptAr: String,
    val lessonEn: String,
    val lessonAr: String,
    val principleEn: String,
    val principleAr: String,
    val alternativesUci: List<String> = emptyList(),
)

/**
 * One curated historically real, instructive master/classic game (R23).
 * [focusSide] is the side whose thinking process, plans, and decisions the student studies.
 * [targetPatterns] uses canonical `ProfileAggregates`/Nemesis pattern keys so the coach can match
 * games directly to the player's recurring mistakes and active Nemeses.
 */
data class MasterGame(
    val id: String,
    val titleEn: String,
    val titleAr: String,
    val white: String,
    val black: String,
    val year: Int,
    val event: String,
    val eco: String,
    val difficultyMin: Int,
    val difficultyMax: Int,
    val focusSide: Side,
    val targetPatterns: Set<String>,
    val themes: List<String>,
    val movesUci: List<String>,
    val keyMoments: List<MasterGameMoment>,
    val summaryEn: String,
    val summaryAr: String,
    val lessonsEn: List<String>,
    val lessonsAr: List<String>,
) {
    val difficultyBand: IntRange get() = difficultyMin..difficultyMax
    val difficultyMidpoint: Int get() = (difficultyMin + difficultyMax) / 2
    val totalPlies: Int get() = movesUci.size

    fun momentAt(ply: Int): MasterGameMoment? = keyMoments.firstOrNull { it.ply == ply }
}

/**
 * Learner-controlled pacing and focus settings for the Historic & Master Games track (R23, R8).
 * [dailyCount] is clamped to 1..5 and is strictly an advisory recommendation size: it NEVER blocks
 * opening, studying, or completing additional games (R8).
 */
@Serializable
data class MasterGamePreferences(
    val dailyCount: Int = DEFAULT_DAILY_COUNT,
    val coachGuided: Boolean = true,
    val preferredDifficulty: DifficultyPreference = DifficultyPreference.AUTO,
    val focusThemes: Set<String> = emptySet(),
    val focusPatterns: Set<String> = emptySet(),
    val updatedAt: Long = 0L,
) {
    fun normalized(): MasterGamePreferences = copy(
        dailyCount = dailyCount.coerceIn(MIN_DAILY_COUNT, MAX_DAILY_COUNT),
        focusThemes = focusThemes.map { it.trim().lowercase() }.filter { it.isNotEmpty() }.sorted().toSet(),
        focusPatterns = focusPatterns.map { ProfileAggregates.pattern(it.trim().uppercase()) }
            .filter { it.isNotEmpty() }
            .sorted()
            .toSet(),
    )

    /** True when all user-visible settings match the factory defaults (ignoring [updatedAt]). */
    val isDefaultSettings: Boolean
        get() = dailyCount == DEFAULT_DAILY_COUNT &&
            coachGuided &&
            preferredDifficulty == DifficultyPreference.AUTO &&
            focusThemes.isEmpty() &&
            focusPatterns.isEmpty()

    companion object {
        const val MIN_DAILY_COUNT = 1
        const val MAX_DAILY_COUNT = 5
        const val DEFAULT_DAILY_COUNT = 2
    }
}

/**
 * Study progress for one master game. [completedAt] records the first completion and is never cleared
 * on replay (same R7/R8 durability rule as [LessonProgress]).
 */
@Serializable
data class MasterGameProgress(
    val gameId: String,
    val startedAt: Long? = null,
    val lastPly: Int = 0,
    val completedAt: Long? = null,
    val studiedMomentPlies: Set<Int> = emptySet(),
    val runs: Int = 0,
    val skippedDay: String? = null,
    val updatedAt: Long = 0L,
) {
    val completed: Boolean get() = completedAt != null
    val inProgress: Boolean get() = !completed && (startedAt != null || lastPly > 0 || studiedMomentPlies.isNotEmpty())
}

/**
 * Structured, transparent explanation of WHY the coach recommended (or ranked) a game, so the UI
 * can explain Nadeem's choice clearly in Arabic & English and let the learner swap/choose freely.
 */
@Serializable
data class SelectionReason(
    val matchedPatterns: List<String> = emptyList(),
    val matchedGoals: List<String> = emptyList(),
    val levelMatch: Boolean = false,
    val unstudied: Boolean = true,
    val pinnedByUser: Boolean = false,
    val matchedNemesis: Boolean = false,
)

/** One game chosen for today's coach-guided set. */
data class RecommendedMasterGame(
    val game: MasterGame,
    val progress: MasterGameProgress?,
    val reason: SelectionReason,
    val score: Double,
)

/** Full catalog entry with live status flags so the learner always has full visibility & choice (R23, R8). */
data class MasterGameSummary(
    val game: MasterGame,
    val progress: MasterGameProgress?,
    val isRecommendedToday: Boolean,
    val isPinnedToday: Boolean,
    val isSkippedToday: Boolean,
    val reason: SelectionReason,
)

/** Complete daily view combining coach recommendations, learner preferences, and full catalog access. */
data class DailyMasterPlan(
    val dayKey: String,
    val recommended: List<RecommendedMasterGame>,
    val preferences: MasterGamePreferences,
    val allGames: List<MasterGameSummary>,
    val effectiveRating: Int = MasterGameSelector.DEFAULT_RATING,
) {
    val coachGuided: Boolean get() = preferences.coachGuided
}

/** Persisted kv payload stored under [MasterGameRepository.KEY]. */
@Serializable
data class MasterGamesState(
    val preferences: MasterGamePreferences = MasterGamePreferences(),
    val progress: List<MasterGameProgress> = emptyList(),
    val pinnedByDay: Map<String, List<String>> = emptyMap(),
    val swappedOutByDay: Map<String, List<String>> = emptyMap(),
) {
    fun progressMap(): Map<String, MasterGameProgress> = progress.associateBy { it.gameId }
    fun pinnedFor(dayKey: String): List<String> = pinnedByDay[dayKey].orEmpty()
    fun swappedOutFor(dayKey: String): Set<String> = swappedOutByDay[dayKey].orEmpty().toSet()

    fun toBackupOrNull(): MasterGamesBackup? {
        val backup = MasterGamesBackup(
            preferences = preferences.normalized(),
            progress = progress.sortedBy { it.gameId },
        )
        return backup.takeUnless { it.isEmpty }
    }
}

/** Portable subset of master-game learning state carried in `shah.learning/v1` backups. */
@Serializable
data class MasterGamesBackup(
    val preferences: MasterGamePreferences = MasterGamePreferences(),
    val progress: List<MasterGameProgress> = emptyList(),
) {
    val isEmpty: Boolean get() = progress.isEmpty() && preferences.isDefaultSettings
}

internal data class DecodedMasterGamesState(
    val state: MasterGamesState = MasterGamesState(),
    val preservedProgress: List<JsonElement> = emptyList(),
    val corruptRoot: Boolean = false,
)

/**
 * Pure deterministic coach selector for the Historic & Master Games daily learning track (R23).
 *
 * Scoring prioritizes:
 * 1. User-pinned games for [dayKey] (explicit learner override always wins).
 * 2. Unstudied games (and games currently in progress) over already-completed ones.
 * 3. Explicit learner focus goals ([MasterGamePreferences.focusPatterns] and [MasterGamePreferences.focusThemes]).
 * 4. Active unbroken Nemeses and recurring player patterns (weighted by severity and rising trend).
 * 5. Difficulty band matching the player's rating (or explicit [DifficultyPreference]), gracefully
 *    defaulting to Foundations (600..900) when no rating/history exists yet.
 *
 * [MasterGamePreferences.dailyCount] controls only the size of [DailyMasterPlan.recommended];
 * [DailyMasterPlan.allGames] always exposes the entire catalog with zero daily lockouts (R8).
 */
object MasterGameSelector {
    const val DEFAULT_RATING = 750

    fun selectDaily(
        catalog: List<MasterGame>,
        dayKey: String,
        rating: Int? = null,
        activePatterns: List<PlayerPatternEntity> = emptyList(),
        activeNemeses: List<NemesisState> = emptyList(),
        progress: Map<String, MasterGameProgress> = emptyMap(),
        preferences: MasterGamePreferences = MasterGamePreferences(),
        pinnedGameIds: Collection<String> = emptyList(),
        excludedGameIds: Set<String> = emptySet(),
    ): DailyMasterPlan {
        val prefs = preferences.normalized()
        val effectiveRating = (rating ?: DEFAULT_RATING).coerceIn(400, 2600)
        val targetRange = prefs.preferredDifficulty.targetRange(effectiveRating)

        // Canonicalize active non-mastered, non-GONE patterns, ordered worst-first.
        val rankedPatterns = activePatterns
            .filter { p ->
                p.masteredAt == null &&
                    p.occurrences > 0 &&
                    runCatching { PatternTrend.valueOf(p.trend) }.getOrDefault(PatternTrend.NEW) != PatternTrend.GONE
            }
            .sortedWith(
                compareByDescending<PlayerPatternEntity> { it.recentRate }
                    .thenBy { if (it.trend == PatternTrend.RISING.name) 0 else 1 }
                    .thenByDescending { it.occurrences }
                    .thenBy { it.patternKey },
            )
            .map { it.copy(patternKey = ProfileAggregates.pattern(it.patternKey)) }
            .distinctBy { it.patternKey }

        val patternIndex = rankedPatterns.withIndex().associate { (idx, p) -> p.patternKey to (idx to p) }
        val activeNemesisKeys = activeNemeses
            .filter { !it.broken }
            .map { ProfileAggregates.pattern(it.patternKey) }
            .distinct()
        val nemesisSet = activeNemesisKeys.toSet()

        val pinnedOrdered = pinnedGameIds.distinct()
        val pinnedSet = pinnedOrdered.toSet()

        data class Evaluated(
            val game: MasterGame,
            val progress: MasterGameProgress?,
            val reason: SelectionReason,
            val score: Double,
            val isPinned: Boolean,
            val isSkipped: Boolean,
        )

        val evaluated = catalog.map { game ->
            val prog = progress[game.id]
            val isSkipped = prog?.skippedDay == dayKey || game.id in excludedGameIds
            val isPinned = game.id in pinnedSet && !isSkipped
            val unstudied = prog == null || !prog.completed
            val inProgress = prog?.inProgress == true
            val levelMatch = targetRange == null || game.difficultyMidpoint in targetRange

            val matchedNemeses = activeNemesisKeys.filter { it in game.targetPatterns }
            val matchedActivePatterns = rankedPatterns.map { it.patternKey }.filter { it in game.targetPatterns }
            val matchedPatterns = (matchedNemeses + matchedActivePatterns).distinct()

            val matchedGoalPatterns = prefs.focusPatterns.filter { it in game.targetPatterns }
            val matchedGoalThemes = prefs.focusThemes.filter { goal ->
                game.themes.any { it.equals(goal, ignoreCase = true) }
            }
            val matchedGoals = (matchedGoalPatterns + matchedGoalThemes).distinct()

            var score = 0.0
            if (isPinned) score += 10_000.0
            if (unstudied) {
                score += 120.0
                if (inProgress) score += 25.0
            } else {
                score -= 140.0
            }

            if (matchedGoals.isNotEmpty()) {
                score += 95.0 + (matchedGoals.size - 1) * 30.0
            }

            if (matchedNemeses.isNotEmpty()) {
                score += 70.0 + (matchedNemeses.size - 1) * 25.0
            }

            for (key in matchedActivePatterns) {
                val (idx, entity) = patternIndex[key] ?: continue
                val base = when {
                    idx == 0 -> 45.0
                    idx == 1 -> 34.0
                    else -> 24.0
                }
                val risingBonus = if (entity.trend == PatternTrend.RISING.name) 10.0 else 0.0
                // Avoid double-counting full weight if already scored as an unbroken Nemesis, but keep tie-break signal.
                score += if (key in nemesisSet) (base + risingBonus) * 0.4 else (base + risingBonus)
            }

            if (levelMatch) {
                score += 80.0
            } else {
                val range = targetRange!!
                val bandMid = (range.first + range.last) / 2
                score -= 0.08 * abs(bandMid - game.difficultyMidpoint)
            }

            // Deterministic daily variety jitter (0..6): never overrides coaching priorities, only breaks ties across days.
            score += dayJitter(dayKey, game.id)

            val reason = SelectionReason(
                matchedPatterns = matchedPatterns,
                matchedGoals = matchedGoals,
                levelMatch = levelMatch,
                unstudied = unstudied,
                pinnedByUser = isPinned,
                matchedNemesis = matchedNemeses.isNotEmpty(),
            )
            Evaluated(game, prog, reason, score, isPinned, isSkipped)
        }

        val byId = evaluated.associateBy { it.game.id }

        val recommended: List<RecommendedMasterGame> = if (!prefs.coachGuided) {
            // Manual browsing mode: coach steps back; only explicit user pins sit in today's picks.
            pinnedOrdered.mapNotNull { id ->
                val e = byId[id] ?: return@mapNotNull null
                if (e.isSkipped) null else RecommendedMasterGame(e.game, e.progress, e.reason, e.score)
            }
        } else {
            val pinnedPicks = pinnedOrdered.mapNotNull { id ->
                val e = byId[id] ?: return@mapNotNull null
                if (e.isSkipped) null else e
            }
            val pinnedPickIds = pinnedPicks.mapTo(HashSet()) { it.game.id }
            val remainingSlots = (prefs.dailyCount - pinnedPicks.size).coerceAtLeast(0)
            val coachPicks = evaluated
                .filter { !it.isSkipped && it.game.id !in pinnedPickIds }
                .sortedWith(
                    compareByDescending<Evaluated> { it.score }
                        .thenBy { it.game.difficultyMin }
                        .thenBy { it.game.id },
                )
                .take(remainingSlots)
            (pinnedPicks + coachPicks).map { RecommendedMasterGame(it.game, it.progress, it.reason, it.score) }
        }

        val recommendedIds = recommended.mapTo(HashSet()) { it.game.id }
        val allGames = evaluated.map { e ->
            MasterGameSummary(
                game = e.game,
                progress = e.progress,
                isRecommendedToday = e.game.id in recommendedIds,
                isPinnedToday = e.isPinned,
                isSkippedToday = e.isSkipped,
                reason = e.reason,
            )
        }

        return DailyMasterPlan(
            dayKey = dayKey,
            recommended = recommended,
            preferences = prefs,
            allGames = allGames,
            effectiveRating = effectiveRating,
        )
    }

    private fun dayJitter(dayKey: String, gameId: String): Double {
        var h = 1125899906842597L
        for (c in dayKey) h = h * 31L + c.code
        h = h * 31L + 7919L
        for (c in gameId) h = h * 31L + c.code
        val positive = (h xor (h ushr 32)) and 0x7FFF_FFFFL
        return (positive % 600L) / 100.0
    }
}

/**
 * Persisted repository for Historic & Master Games study preferences, progress, daily pins/skips/swaps,
 * and live coach-guided daily plan derivation (R23, R7, R8, R10).
 *
 * - Stored as one JSON document in Room's existing `kv` table under [KEY] (zero Room schema bump, R10).
 * - Lenient row-by-row JSON decoding preserves unreadable progress entries rather than crashing or wiping state.
 * - No daily caps or lockouts: any game in [catalog] can be started, studied, or completed at any time (R8).
 */
class MasterGameRepository(
    private val db: ShahDatabase,
    private val clock: () -> Long = System::currentTimeMillis,
    private val catalog: List<MasterGame> = MasterGameCatalog.ALL,
    private val zone: () -> ZoneId = { ZoneId.systemDefault() },
) {
    private val dao get() = db.learning()

    fun todayKey(now: Long = clock()): String = LearningDay.date(now, zone()).toString()

    fun catalog(): List<MasterGame> = catalog

    fun gameById(gameId: String): MasterGame? = catalog.firstOrNull { it.id == gameId }

    fun observeState(): Flow<MasterGamesState> =
        db.sync().observe(KEY).map { decodePreserving(it).state }.distinctUntilChanged()

    suspend fun state(): MasterGamesState = decodePreserving(db.sync().get(KEY)).state

    /**
     * Live coach-guided daily plan for [dayKey], combining persisted master-game state with
     * non-hidden player patterns, active Nemesis states, and current rating facts/snapshots.
     */
    fun observeDailyPlan(dayKey: String = todayKey()): Flow<DailyMasterPlan> {
        val learningInputs = combine(
            db.sync().observe(KEY),
            dao.observePatterns(),
            db.sync().observe(Keys.KV_HIDDEN_PATTERNS),
        ) { rawState, patterns, rawHidden -> Triple(rawState, patterns, rawHidden) }

        val contextInputs = combine(
            db.sync().observe(NemesisRepository.KEY),
            dao.observeFacts(),
            db.profile().observe(SnapshotKind.CHESSCOM_RATING),
        ) { rawNemeses, facts, snapshots -> Triple(rawNemeses, facts, snapshots) }

        return combine(learningInputs, contextInputs) { (rawState, patterns, rawHidden), (rawNemeses, facts, snapshots) ->
            buildPlan(dayKey, rawState, patterns, rawHidden, rawNemeses, facts, snapshots)
        }.distinctUntilChanged()
    }

    /** One-shot snapshot of the daily plan for [dayKey]. */
    suspend fun dailyPlan(dayKey: String = todayKey()): DailyMasterPlan = buildPlan(
        dayKey = dayKey,
        rawState = db.sync().get(KEY),
        patterns = dao.patterns(),
        rawHidden = db.sync().get(Keys.KV_HIDDEN_PATTERNS),
        rawNemeses = db.sync().get(NemesisRepository.KEY),
        facts = dao.facts(),
        snapshots = listOfNotNull(
            db.profile().latestRating(SnapshotKind.CHESSCOM_RATING, "rapid")
                ?: db.profile().latest(SnapshotKind.CHESSCOM_RATING),
        ),
    )

    /** Updates learner pacing/difficulty/goal preferences in one transaction. */
    suspend fun updatePreferences(change: (MasterGamePreferences) -> MasterGamePreferences): MasterGamePreferences =
        db.transaction {
            val decoded = decodePreserving(db.sync().get(KEY))
            val now = clock()
            val nextPrefs = change(decoded.state.preferences).normalized().copy(updatedAt = now)
            if (decoded.corruptRoot) return@transaction nextPrefs
            val nextState = decoded.state.copy(preferences = nextPrefs)
            db.sync().put(KvEntity(KEY, encode(nextState, decoded.preservedProgress)))
            nextPrefs
        }

    /**
     * Records progress inside [gameId] at [lastPly] and optionally marks [studiedMomentPly] as studied.
     * Always succeeds regardless of [MasterGamePreferences.dailyCount], skipped status, or mode (R8).
     */
    suspend fun recordProgress(
        gameId: String,
        lastPly: Int,
        studiedMomentPly: Int? = null,
    ): MasterGameProgress = db.transaction {
        require(gameId.isNotBlank()) { "gameId must not be blank" }
        val decoded = decodePreserving(db.sync().get(KEY))
        val now = clock()
        val game = gameById(gameId)
        val maxPly = game?.totalPlies
        val clampedPly = lastPly.coerceAtLeast(0).let { if (maxPly != null) it.coerceAtMost(maxPly) else it }
        val byId = decoded.state.progressMap().toMutableMap()
        val existing = byId[gameId]
        val validMoment = studiedMomentPly?.takeIf { it >= 1 && (maxPly == null || it <= maxPly) }
        val nextMoments = existing?.studiedMomentPlies.orEmpty() + listOfNotNull(validMoment)
        val next = (existing ?: MasterGameProgress(gameId = gameId)).copy(
            gameId = gameId,
            startedAt = existing?.startedAt ?: now,
            lastPly = clampedPly,
            studiedMomentPlies = nextMoments,
            updatedAt = now,
        )
        if (decoded.corruptRoot) return@transaction next
        byId[gameId] = next
        val nextState = decoded.state.copy(progress = byId.values.sortedBy { it.gameId })
        db.sync().put(KvEntity(KEY, encode(nextState, decoded.preservedProgress)))
        MasterGameFacts.from(nextState.progress, now)?.let { dao.putFacts(listOf(it)) }
        next
    }

    /**
     * Marks [gameId] completed, preserving the earliest [MasterGameProgress.completedAt] and incrementing [MasterGameProgress.runs].
     * Always allowed regardless of [MasterGamePreferences.dailyCount] (R8).
     */
    suspend fun markCompleted(gameId: String): MasterGameProgress = db.transaction {
        require(gameId.isNotBlank()) { "gameId must not be blank" }
        val decoded = decodePreserving(db.sync().get(KEY))
        val now = clock()
        val game = gameById(gameId)
        val byId = decoded.state.progressMap().toMutableMap()
        val existing = byId[gameId]
        val next = (existing ?: MasterGameProgress(gameId = gameId)).copy(
            gameId = gameId,
            startedAt = existing?.startedAt ?: now,
            lastPly = game?.totalPlies ?: existing?.lastPly ?: 0,
            completedAt = existing?.completedAt ?: now,
            runs = (existing?.runs ?: 0) + 1,
            updatedAt = now,
        )
        if (decoded.corruptRoot) return@transaction next
        byId[gameId] = next
        val nextState = decoded.state.copy(progress = byId.values.sortedBy { it.gameId })
        db.sync().put(KvEntity(KEY, encode(nextState, decoded.preservedProgress)))
        MasterGameFacts.from(nextState.progress, now)?.let { dao.putFacts(listOf(it)) }
        next
    }

    /** Pins [gameId] into today's recommended picks (clearing any skip/swap exclusion for [dayKey]). */
    suspend fun pinForToday(dayKey: String, gameId: String): MasterGamesState = db.transaction {
        require(gameId.isNotBlank()) { "gameId must not be blank" }
        val decoded = decodePreserving(db.sync().get(KEY))
        if (decoded.corruptRoot) return@transaction decoded.state
        val now = clock()
        val pinnedMap = decoded.state.pinnedByDay.toMutableMap()
        val currentPins = pinnedMap[dayKey].orEmpty()
        if (gameId !in currentPins) pinnedMap[dayKey] = currentPins + gameId

        val swappedMap = decoded.state.swappedOutByDay.toMutableMap()
        val currentSwapped = swappedMap[dayKey].orEmpty().filterNot { it == gameId }
        if (currentSwapped.isEmpty()) swappedMap.remove(dayKey) else swappedMap[dayKey] = currentSwapped

        val byId = decoded.state.progressMap().toMutableMap()
        val existing = byId[gameId]
        if (existing != null && existing.skippedDay == dayKey) {
            byId[gameId] = existing.copy(skippedDay = null, updatedAt = now)
        }

        val nextState = decoded.state.copy(
            progress = byId.values.sortedBy { it.gameId },
            pinnedByDay = pinnedMap,
            swappedOutByDay = swappedMap,
        )
        db.sync().put(KvEntity(KEY, encode(nextState, decoded.preservedProgress)))
        nextState
    }

    /** Removes [gameId] from today's explicit pins without skipping it. */
    suspend fun unpinForToday(dayKey: String, gameId: String): MasterGamesState = db.transaction {
        require(gameId.isNotBlank()) { "gameId must not be blank" }
        val decoded = decodePreserving(db.sync().get(KEY))
        if (decoded.corruptRoot) return@transaction decoded.state
        val pinnedMap = decoded.state.pinnedByDay.toMutableMap()
        val updatedPins = pinnedMap[dayKey].orEmpty().filterNot { it == gameId }
        if (updatedPins.isEmpty()) pinnedMap.remove(dayKey) else pinnedMap[dayKey] = updatedPins
        val nextState = decoded.state.copy(pinnedByDay = pinnedMap)
        db.sync().put(KvEntity(KEY, encode(nextState, decoded.preservedProgress)))
        nextState
    }

    /** Skips [gameId] from today's recommendations while keeping it accessible in [DailyMasterPlan.allGames]. */
    suspend fun skipForToday(dayKey: String, gameId: String): MasterGamesState = db.transaction {
        require(gameId.isNotBlank()) { "gameId must not be blank" }
        val decoded = decodePreserving(db.sync().get(KEY))
        if (decoded.corruptRoot) return@transaction decoded.state
        val now = clock()
        val byId = decoded.state.progressMap().toMutableMap()
        val existing = byId[gameId] ?: MasterGameProgress(gameId = gameId)
        byId[gameId] = existing.copy(skippedDay = dayKey, updatedAt = now)

        val pinnedMap = decoded.state.pinnedByDay.toMutableMap()
        val updatedPins = pinnedMap[dayKey].orEmpty().filterNot { it == gameId }
        if (updatedPins.isEmpty()) pinnedMap.remove(dayKey) else pinnedMap[dayKey] = updatedPins

        val nextState = decoded.state.copy(
            progress = byId.values.sortedBy { it.gameId },
            pinnedByDay = pinnedMap,
        )
        db.sync().put(KvEntity(KEY, encode(nextState, decoded.preservedProgress)))
        nextState
    }

    /**
     * Swaps [oldGameId] out of today's recommendations for [dayKey] and returns the refreshed [DailyMasterPlan]
     * with the next best eligible game promoted in its place.
     */
    suspend fun swapRecommendation(dayKey: String, oldGameId: String): DailyMasterPlan {
        require(oldGameId.isNotBlank()) { "oldGameId must not be blank" }
        db.transaction {
            val decoded = decodePreserving(db.sync().get(KEY))
            if (decoded.corruptRoot) return@transaction
            val swappedMap = decoded.state.swappedOutByDay.toMutableMap()
            val currentSwapped = swappedMap[dayKey].orEmpty()
            if (oldGameId !in currentSwapped) swappedMap[dayKey] = currentSwapped + oldGameId

            val pinnedMap = decoded.state.pinnedByDay.toMutableMap()
            val updatedPins = pinnedMap[dayKey].orEmpty().filterNot { it == oldGameId }
            if (updatedPins.isEmpty()) pinnedMap.remove(dayKey) else pinnedMap[dayKey] = updatedPins

            val nextState = decoded.state.copy(
                pinnedByDay = pinnedMap,
                swappedOutByDay = swappedMap,
            )
            db.sync().put(KvEntity(KEY, encode(nextState, decoded.preservedProgress)))
        }
        return dailyPlan(dayKey)
    }

    private fun buildPlan(
        dayKey: String,
        rawState: String?,
        patterns: List<PlayerPatternEntity>,
        rawHidden: String?,
        rawNemeses: String?,
        facts: List<PlayerFactEntity>,
        snapshots: List<ProfileSnapshotEntity>,
    ): DailyMasterPlan {
        val state = decodePreserving(rawState).state
        val hidden = MemoryControls.parseHidden(rawHidden)
        val visiblePatterns = patterns.filter { it.patternKey !in hidden }
        val nemesisRecords = NemesisRepository.decodePreserving(rawNemeses).records.associateBy { it.patternKey }
        val nemeses = NemesisRepository.deriveStates(patterns, hidden, nemesisRecords)
        val rating = extractPlayerRating(facts, snapshots)
        return MasterGameSelector.selectDaily(
            catalog = catalog,
            dayKey = dayKey,
            rating = rating,
            activePatterns = visiblePatterns,
            activeNemeses = nemeses,
            progress = state.progressMap(),
            preferences = state.preferences,
            pinnedGameIds = state.pinnedFor(dayKey),
            excludedGameIds = state.swappedOutFor(dayKey),
        )
    }

    companion object {
        const val KEY = "master_games.v1"
        private val JSON = Json { encodeDefaults = true; ignoreUnknownKeys = true; isLenient = true }
        private val DAY_MAP_SERIALIZER = MapSerializer(String.serializer(), ListSerializer(String.serializer()))

        internal fun extractPlayerRating(
            facts: List<PlayerFactEntity>,
            snapshots: List<ProfileSnapshotEntity>,
        ): Int? {
            facts.firstOrNull { it.key == FactKeys.RAPID_RATING }?.value?.toIntOrNull()?.let { return it }
            facts.firstOrNull { it.key.startsWith("rating.") }?.value?.toIntOrNull()?.let { return it }
            snapshots.lastOrNull { it.timeClass == "rapid" }?.rating?.let { return it }
            return snapshots.lastOrNull()?.rating
        }

        /**
         * Lenient row-by-row JSON decoder: unreadable progress elements are preserved verbatim rather
         * than crashing callers or dropping valid study records.
         */
        internal fun decodePreserving(raw: String?): DecodedMasterGamesState {
            if (raw.isNullOrBlank()) return DecodedMasterGamesState()
            val root = runCatching { JSON.parseToJsonElement(raw) }.getOrNull() as? JsonObject
                ?: return DecodedMasterGamesState(corruptRoot = true)

            val preferences = root["preferences"]
                ?.let { runCatching { JSON.decodeFromJsonElement<MasterGamePreferences>(it) }.getOrNull() }
                ?.normalized()
                ?: MasterGamePreferences()

            val validProgress = ArrayList<MasterGameProgress>()
            val preservedProgress = ArrayList<JsonElement>()
            val rawProgress = root["progress"]
            if (rawProgress is JsonArray) {
                for (element in rawProgress) {
                    val decoded = runCatching { JSON.decodeFromJsonElement<MasterGameProgress>(element) }
                        .getOrNull()
                        ?.takeIf { it.gameId.isNotBlank() && it.lastPly >= 0 && it.runs >= 0 }
                    if (decoded != null) {
                        validProgress += decoded.copy(
                            studiedMomentPlies = decoded.studiedMomentPlies.filter { it >= 1 }.sorted().toSet(),
                        )
                    } else {
                        preservedProgress += element
                    }
                }
            }

            val pinnedByDay = decodeDayLists(root["pinnedByDay"])
            val swappedOutByDay = decodeDayLists(root["swappedOutByDay"])

            return DecodedMasterGamesState(
                state = MasterGamesState(
                    preferences = preferences,
                    progress = validProgress.associateBy { it.gameId }.values.sortedBy { it.gameId },
                    pinnedByDay = pinnedByDay,
                    swappedOutByDay = swappedOutByDay,
                ),
                preservedProgress = preservedProgress,
                corruptRoot = false,
            )
        }

        internal fun decode(raw: String?): MasterGamesState = decodePreserving(raw).state

        internal fun encode(state: MasterGamesState, preservedProgress: List<JsonElement> = emptyList()): String {
            val prefs = state.preferences.normalized()
            val progressArray = JsonArray(
                state.progress.sortedBy { it.gameId }.map {
                    JSON.encodeToJsonElement(MasterGameProgress.serializer(), it)
                } + preservedProgress,
            )
            val sortedPins = state.pinnedByDay.entries.sortedBy { it.key }.associate { it.key to it.value }
            val sortedSwapped = state.swappedOutByDay.entries.sortedBy { it.key }.associate { it.key to it.value }
            val obj = buildJsonObject {
                put("preferences", JSON.encodeToJsonElement(MasterGamePreferences.serializer(), prefs))
                put("progress", progressArray)
                put("pinnedByDay", JSON.encodeToJsonElement(DAY_MAP_SERIALIZER, sortedPins))
                put("swappedOutByDay", JSON.encodeToJsonElement(DAY_MAP_SERIALIZER, sortedSwapped))
            }
            return JSON.encodeToString(JsonObject.serializer(), obj)
        }

        private fun decodeDayLists(element: JsonElement?): Map<String, List<String>> {
            val obj = element as? JsonObject ?: return emptyMap()
            val out = LinkedHashMap<String, List<String>>()
            for ((day, value) in obj) {
                if (day.isBlank()) continue
                val list = runCatching { JSON.decodeFromJsonElement<List<String>>(value) }
                    .getOrNull()
                    ?.filter { it.isNotBlank() }
                    ?.distinct()
                if (!list.isNullOrEmpty()) out[day] = list
            }
            return out
        }
    }
}

/** MEASURED coach fact summarizing master-game study progress (R7: one progress model). */
object MasterGameFacts {
    const val KEY = "learn.master_games"

    fun from(rows: Collection<MasterGameProgress>, now: Long): PlayerFactEntity? {
        val done = rows.filter { it.completed }.map { it.gameId }.sorted()
        val open = rows.filter { it.inProgress }.map { it.gameId }.sorted()
        if (done.isEmpty() && open.isEmpty()) return null
        val value = buildList {
            if (done.isNotEmpty()) add("completed: ${done.joinToString(" ")}")
            if (open.isNotEmpty()) add("in progress: ${open.joinToString(" ")}")
        }.joinToString("; ")
        return PlayerFactEntity(KEY, value, FactProvenance.MEASURED.name, 1.0, null, now)
    }
}
