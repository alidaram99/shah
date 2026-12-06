package io.miro.shah.feature.session

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/*
 * Inner progress of today's session (which puzzle, which position, what happened), so ✕ / back / a killed process
 * resume exactly where he left (00 §3.2). It is UI state, not learning history: the history is in `:core:data`
 * (review cards + logs, session steps). Kept in private SharedPreferences, one day at a time — no Room change.
 */

/** How the Fix position ended. */
enum class FixOutcome { FOUND, ALSO_GOOD, REVEALED }

@Serializable
data class FixRecord(
    val gameKey: String,
    val ply: Int,
    val outcome: FixOutcome,
    /** SAN of the move that solved it (his, or the answer when revealed). */
    val san: String? = null,
    val opponent: String? = null,
    /** Days until the position comes back (always ≥ 1: the start of the next session day). */
    val backInDays: Int = 1,
)

/** One Learn puzzle result. */
enum class PuzzleOutcome { SOLVED, SOLVED_HINT, MISSED }

@Serializable
data class LearnRecord(
    val pattern: String? = null,
    val theme: String? = null,
    /** The 3 puzzles picked for today (stable all day). */
    val puzzleIds: List<String> = emptyList(),
    /** puzzle id → outcome, in solve order. */
    val results: Map<String, PuzzleOutcome> = emptyMap(),
    val ideaSeen: Boolean = false,
)

@Serializable
data class ReviewRecord(
    /** card id → rating name (AGAIN/HARD/GOOD/EASY) for positions answered in this session. */
    val results: Map<Long, String> = emptyMap(),
    /** Cards answered in the optional "Review more" (they don't change the session). */
    val extra: Map<Long, String> = emptyMap(),
)

@Serializable
data class PlayRecord(
    /** When the Play step was first opened today (a game that ends after this counts). */
    val openedAt: Long? = null,
    /** When "Play on Chess.com" was last tapped (waiting state). */
    val chessComAt: Long? = null,
    val foundGameKey: String? = null,
    val foundOpponent: String? = null,
    val foundOutcome: String? = null,
    val foundTimeClass: String? = null,
)

@Serializable
data class DayProgress(
    val date: String,
    /** Steps opened today (route names): the hub shows them "in progress". */
    val started: Set<String> = emptySet(),
    val fix: FixRecord? = null,
    val learn: LearnRecord = LearnRecord(),
    val review: ReviewRecord = ReviewRecord(),
    val play: PlayRecord = PlayRecord(),
    /** The recap was shown once today (it opens by itself only once; later from Today's card). */
    val recapShown: Boolean = false,
) {
    fun start(step: StepKind) = if (step.route in started) this else copy(started = started + step.route)
}

interface SessionProgressStore {
    /** Today's progress (a fresh one when the stored day is another day). */
    val progress: StateFlow<DayProgress?>
    suspend fun load(date: String): DayProgress
    suspend fun update(date: String, change: (DayProgress) -> DayProgress): DayProgress
}

/** In-memory store (tests, previews). */
class MemoryProgressStore(initial: DayProgress? = null) : SessionProgressStore {
    private val state = MutableStateFlow(initial)
    override val progress: StateFlow<DayProgress?> = state.asStateFlow()
    override suspend fun load(date: String): DayProgress = state.value?.takeIf { it.date == date } ?: DayProgress(date).also { state.value = it }
    override suspend fun update(date: String, change: (DayProgress) -> DayProgress): DayProgress =
        change(load(date)).also { state.value = it }
}

/** Private SharedPreferences (`shah_session`), one day kept. A process-wide instance so every screen sees one flow. */
class PrefsProgressStore private constructor(context: Context) : SessionProgressStore {
    private val prefs = context.applicationContext.getSharedPreferences("shah_session", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }
    private val state = MutableStateFlow<DayProgress?>(null)
    override val progress: StateFlow<DayProgress?> = state.asStateFlow()

    override suspend fun load(date: String): DayProgress = withContext(Dispatchers.IO) {
        state.value?.takeIf { it.date == date } ?: run {
            val stored = prefs.getString(KEY, null)?.let { runCatching { json.decodeFromString(DayProgress.serializer(), it) }.getOrNull() }
            (stored?.takeIf { it.date == date } ?: DayProgress(date)).also { state.value = it }
        }
    }

    override suspend fun update(date: String, change: (DayProgress) -> DayProgress): DayProgress = withContext(Dispatchers.IO) {
        synchronized(this@PrefsProgressStore) {
            val current = state.value?.takeIf { it.date == date }
                ?: prefs.getString(KEY, null)?.let { runCatching { json.decodeFromString(DayProgress.serializer(), it) }.getOrNull() }?.takeIf { it.date == date }
                ?: DayProgress(date)
            val next = change(current)
            prefs.edit().putString(KEY, json.encodeToString(DayProgress.serializer(), next)).apply()
            state.value = next
            next
        }
    }

    companion object {
        private const val KEY = "day"
        @Volatile private var instance: PrefsProgressStore? = null
        fun get(context: Context): PrefsProgressStore = instance ?: synchronized(this) {
            instance ?: PrefsProgressStore(context).also { instance = it }
        }
    }
}
