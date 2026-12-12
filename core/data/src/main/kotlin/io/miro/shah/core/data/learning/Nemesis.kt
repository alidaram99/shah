package io.miro.shah.core.data.learning

import io.miro.shah.core.analysis.Motif
import io.miro.shah.core.data.Keys
import io.miro.shah.core.data.db.KvEntity
import io.miro.shah.core.data.db.PatternTrend
import io.miro.shah.core.data.db.PlayerPatternEntity
import io.miro.shah.core.data.db.RecurrenceOutcome
import io.miro.shah.core.data.db.ShahDatabase
import io.miro.shah.core.data.db.transaction
import io.miro.shah.core.data.profile.ProfileAggregates
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement

/**
 * The three proofs that break a Nemesis (P1 #12):
 * - [PUZZLE]: solve a targeted puzzle matching the pattern.
 * - [BOT_GAME]: finish a bot/practice game targeting the pattern without repeating the error.
 * - [REAL_GAME]: handle the pattern cleanly (`RecurrenceOutcome.AVOIDED`) in a real analysed game.
 */
@Serializable
enum class NemesisSeal {
    PUZZLE,
    BOT_GAME,
    REAL_GAME,
}

/**
 * Shared thresholds for the Nemesis system (`:core:data` owns these so UI layers never duplicate literals).
 * No daily caps, timers, or chore streaks (R8).
 */
object NemesisRules {
    /** Full power of an unbroken Nemesis; equals the number of seals in [NemesisSeal]. */
    const val MAX_POWER = 3
    /** Minimum owner error occurrences required for a pattern to qualify as a recurring Nemesis. */
    const val MIN_OCCURRENCES = 2
    /** Minimum distinct studied games with the pattern required to qualify as a recurring Nemesis. */
    const val MIN_GAMES = 2
    /** Shared game-count threshold from [MemoryRules] for UI context. */
    const val MIN_PATTERN_GAMES = MemoryRules.MIN_PATTERN_GAMES
}

/**
 * Derived domain state of one Nemesis, combining live `player_patterns` metrics with persisted seal records.
 * [power] starts at 3 and drops by 1 for each earned seal (`3 - earnedSeals.size`); `0` means [broken].
 */
data class NemesisState(
    val patternKey: String,
    val power: Int,
    val earnedSeals: Set<NemesisSeal>,
    val broken: Boolean,
    val brokenAt: Long?,
    val cycle: Int,
    val occurrences: Int,
    val gamesCount: Int,
    val trend: PatternTrend,
    val puzzleThemes: List<String>,
    val steeringMotifs: Set<String>,
)

/**
 * Persisted per-pattern seal record stored as JSON in the existing `kv` table under [NemesisRepository.KEY]
 * (zero Room schema bump, R10) and carried in `shah.learning/v1` learning backups.
 */
@Serializable
data class NemesisSealRecord(
    val patternKey: String,
    val cycle: Int = 1,
    val seals: Set<NemesisSeal> = emptySet(),
    val evidence: Map<NemesisSeal, String> = emptyMap(),
    val brokenAt: Long? = null,
    val timesBroken: Int = 0,
    val updatedAt: Long = 0L,
    val firstBrokenAt: Long? = null,
) {
    val broken: Boolean get() = brokenAt != null || seals.size >= NemesisRules.MAX_POWER
    internal val knownFirstBreak: Long? get() = firstBrokenAt ?: brokenAt?.takeIf { cycle == 1 }
}

/**
 * Single source of truth mapping pattern keys to Lichess puzzle themes and bot-steering motifs so
 * `:core:data` and upcoming `:app` UI / bot steering code never duplicate lookup tables.
 */
object NemesisMappings {
    private val EXTRA_PUZZLE_THEMES: Map<String, List<String>> = mapOf(
        "MISSED_TACTIC" to listOf("short", "crushing", "advantage"),
        "MISSED_MATE" to listOf("mate", "mateIn1", "mateIn2", "mateIn3", "backRankMate", "smotheredMate"),
        "DISCOVERED_ATTACK" to listOf("discoveredAttack", "doubleCheck"),
        "OPENING_PHASE" to listOf("opening"),
        "TIME_PRESSURE" to listOf("oneMove"),
    )

    private val STEERING_MOTIFS: Map<String, Set<String>> = mapOf(
        "HANGING_PIECE" to setOf(Motif.HANGING_PIECE.name),
        "MISSED_FREE_PIECE" to setOf(Motif.HANGING_PIECE.name, Motif.WINS_MATERIAL.name),
        "FORK" to setOf(Motif.FORK.name),
        "PIN" to setOf(Motif.PIN.name),
        "SKEWER" to setOf(Motif.SKEWER.name),
        "DISCOVERED_ATTACK" to setOf(Motif.DISCOVERED_ATTACK.name),
        "BACK_RANK" to setOf(Motif.BACK_RANK_MATE.name),
        "TRAPPED_PIECE" to setOf(Motif.TRAPPED_PIECE.name),
        "MISSED_MATE" to setOf(Motif.MATE_IN_1.name, Motif.MATE_IN_2.name, Motif.BACK_RANK_MATE.name),
        "ALLOWED_MATE" to setOf(Motif.MATE_IN_1.name, Motif.MATE_IN_2.name, Motif.BACK_RANK_MATE.name),
        "MISSED_THREAT" to setOf(
            Motif.HANGING_PIECE.name,
            Motif.FORK.name,
            Motif.PIN.name,
            Motif.SKEWER.name,
            Motif.DISCOVERED_ATTACK.name,
            Motif.MATE_IN_1.name,
        ),
        "ALLOWED_TACTIC" to setOf(
            Motif.FORK.name,
            Motif.PIN.name,
            Motif.SKEWER.name,
            Motif.DISCOVERED_ATTACK.name,
            Motif.TRAPPED_PIECE.name,
        ),
        "MISSED_TACTIC" to setOf(
            Motif.FORK.name,
            Motif.PIN.name,
            Motif.SKEWER.name,
            Motif.DISCOVERED_ATTACK.name,
            Motif.WINS_MATERIAL.name,
        ),
        PatternKeys.OPENING_PHASE to setOf(PatternKeys.OPENING_PHASE),
        PatternKeys.TIME_PRESSURE to setOf(PatternKeys.TIME_PRESSURE),
    )

    /** Known pattern keys covered by the mapping tables. */
    val KNOWN_PATTERNS: Set<String> = linkedSetOf<String>().apply {
        addAll(ProfileAggregates.PUZZLE_THEME.keys)
        addAll(EXTRA_PUZZLE_THEMES.keys)
        addAll(STEERING_MOTIFS.keys)
    }

    /**
     * Ordered Lichess puzzle themes that train [patternKey]. The primary theme (matching
     * [PatternKeys.puzzleTheme] / [ProfileAggregates.PUZZLE_THEME]) always appears first.
     */
    fun puzzleThemesFor(patternKey: String): List<String> {
        val key = ProfileAggregates.pattern(patternKey)
        val primary = PatternKeys.puzzleTheme(key) ?: ProfileAggregates.PUZZLE_THEME[key]
        val extras = EXTRA_PUZZLE_THEMES[key].orEmpty()
        return buildList {
            if (primary != null) add(primary)
            for (t in extras) if (t !in this) add(t)
        }
    }

    /**
     * Canonical `:core:analysis` [Motif] / steering tags that a bot should steer positions toward when
     * targeting [patternKey].
     */
    fun steeringMotifsFor(patternKey: String): Set<String> {
        val key = ProfileAggregates.pattern(patternKey)
        STEERING_MOTIFS[key]?.let { return it }
        return if (key.isBlank()) emptySet() else setOf(key)
    }

    /** True when any theme in [themes] (case-insensitive) trains [patternKey]. */
    fun matchesPuzzleThemes(patternKey: String, themes: Collection<String>): Boolean {
        if (themes.isEmpty()) return false
        val target = puzzleThemesFor(patternKey).mapTo(HashSet()) { it.lowercase() }
        if (target.isEmpty()) return false
        return themes.any { it.trim().lowercase() in target }
    }

    /** Returns all known pattern keys trained by any theme in [themes]. */
    fun patternsForPuzzleThemes(themes: Collection<String>): Set<String> {
        if (themes.isEmpty()) return emptySet()
        return KNOWN_PATTERNS.filterTo(linkedSetOf()) { matchesPuzzleThemes(it, themes) }
    }
}

internal data class DecodedNemesisSeals(
    val records: List<NemesisSealRecord>,
    val preserved: List<JsonElement> = emptyList(),
    val corruptRoot: Boolean = false,
)

/**
 * Nemesis progression repository: combines recurring non-hidden patterns from `player_patterns` with
 * persisted 3-seal records stored in `kv` ([KEY]).
 *
 * - Zero Room schema bump (persisted as JSON in `kv`).
 * - Hidden patterns (`MemoryControls`) are never surfaced and never receive seals.
 * - No daily limits, streaks, or cooldowns (R8).
 */
class NemesisRepository(
    private val db: ShahDatabase,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val dao get() = db.learning()

    /** Observes all qualifying non-hidden Nemeses, sorted active highest-impact first, then broken. */
    fun observeNemeses(): Flow<List<NemesisState>> = combine(
        dao.observePatterns(),
        db.sync().observe(Keys.KV_HIDDEN_PATTERNS),
        db.sync().observe(KEY),
    ) { patterns, hiddenRaw, sealsRaw ->
        deriveStates(
            patterns = patterns,
            hidden = MemoryControls.parseHidden(hiddenRaw),
            records = decode(sealsRaw),
        )
    }.distinctUntilChanged()

    /** Returns the current snapshot of qualifying non-hidden Nemeses. */
    suspend fun list(): List<NemesisState> = deriveStates(
        patterns = dao.patterns(),
        hidden = MemoryControls.parseHidden(db.sync().get(Keys.KV_HIDDEN_PATTERNS)),
        records = decode(db.sync().get(KEY)),
    )

    /** Returns the current [NemesisState] for [patternKey], or null if hidden or not a Nemesis. */
    suspend fun get(patternKey: String): NemesisState? {
        val key = ProfileAggregates.pattern(patternKey)
        return list().firstOrNull { it.patternKey == key }
    }

    /**
     * Awards [seal] to [patternKey] within its current cycle. Idempotent when [seal] is already earned
     * (or the Nemesis is already broken in this cycle). When all 3 seals are earned, sets `brokenAt = clock()`
     * and drops `power` to `0`. Returns null when [patternKey] is hidden or does not qualify as a Nemesis.
     */
    suspend fun recordSeal(patternKey: String, seal: NemesisSeal, evidenceRef: String? = null): NemesisState? {
        val key = ProfileAggregates.pattern(patternKey)
        if (key.isBlank()) return null
        return db.transaction {
            val hidden = MemoryControls.parseHidden(db.sync().get(Keys.KV_HIDDEN_PATTERNS))
            if (key in hidden) return@transaction null
            val decoded = decodePreserving(db.sync().get(KEY))
            if (decoded.corruptRoot) return@transaction null
            val records = decoded.records.associateBy { it.patternKey }.toMutableMap()
            val pattern = dao.pattern(key)
            val existing = records[key]
            if (existing == null && (pattern == null || !qualifies(pattern))) return@transaction null
            val current = existing ?: NemesisSealRecord(patternKey = key, cycle = 1)
            if (seal in current.seals || current.broken) {
                return@transaction toState(key, pattern, current)
            }
            val now = clock()
            val updated = applySeal(current, seal, evidenceRef, now)
            records[key] = updated
            db.sync().put(KvEntity(KEY, encode(records.values, decoded.preserved)))
            // Keep R7 unified progress consistent: earning a seal marks the pattern trained so future real games check it.
            if (pattern != null && pattern.trainedSince == null) {
                markTrainedLocked(db, key, now)
            }
            toState(key, pattern, updated)
        }
    }

    /**
     * Maps puzzle [themes] back to matching active (non-hidden, unbroken) Nemeses and awards [NemesisSeal.PUZZLE].
     * Returns the updated [NemesisState]s for every matched active Nemesis.
     */
    suspend fun recordPuzzleSolved(themes: Collection<String>, puzzleId: String? = null): List<NemesisState> {
        if (themes.isEmpty()) return emptyList()
        return db.transaction {
            val hidden = MemoryControls.parseHidden(db.sync().get(Keys.KV_HIDDEN_PATTERNS))
            val decoded = decodePreserving(db.sync().get(KEY))
            if (decoded.corruptRoot) return@transaction emptyList()
            val patterns = dao.patterns()
            val patternsByKey = patterns.associateBy { it.patternKey }
            val records = decoded.records.associateBy { it.patternKey }.toMutableMap()
            val active = deriveStates(patterns, hidden, records).filter { !it.broken }
            val matched = active.filter { NemesisMappings.matchesPuzzleThemes(it.patternKey, themes) }
            if (matched.isEmpty()) return@transaction emptyList()
            val now = clock()
            var changed = false
            val out = ArrayList<NemesisState>(matched.size)
            for (state in matched) {
                val key = state.patternKey
                val current = records[key] ?: NemesisSealRecord(patternKey = key, cycle = 1)
                var itemChanged = false
                val next = if (NemesisSeal.PUZZLE in current.seals || current.broken) {
                    current
                } else {
                    changed = true
                    itemChanged = true
                    applySeal(current, NemesisSeal.PUZZLE, puzzleId, now).also { records[key] = it }
                }
                val pattern = patternsByKey[key]
                if (itemChanged && pattern != null && pattern.trainedSince == null) {
                    markTrainedLocked(db, key, now)
                }
                out += toState(key, pattern, next)
            }
            if (changed) {
                db.sync().put(KvEntity(KEY, encode(records.values, decoded.preserved)))
            }
            out
        }
    }

    /** Awards [NemesisSeal.BOT_GAME] for completing a clean bot/practice game targeting [patternKey]. */
    suspend fun recordBotGameClean(patternKey: String, gameKey: String? = null): NemesisState? =
        recordSeal(patternKey, NemesisSeal.BOT_GAME, evidenceRef = gameKey)

    /**
     * Hook called from [LearningLoop] after recording a real-game recurrence outcome:
     * - [RecurrenceOutcome.AVOIDED]: awards [NemesisSeal.REAL_GAME] for that active Nemesis.
     * - [RecurrenceOutcome.REPEATED]: if the Nemesis was previously broken, increments `cycle`, clears
     *   seals for the new cycle, clears `brokenAt`, and re-awakens it at power 3 (preserving `timesBroken`).
     * - [RecurrenceOutcome.NOT_SEEN]: no change.
     */
    suspend fun onRecurrence(patternKey: String, outcome: RecurrenceOutcome, gameKey: String?): NemesisState? {
        val key = ProfileAggregates.pattern(patternKey)
        if (key.isBlank()) return null
        return when (outcome) {
            RecurrenceOutcome.AVOIDED -> recordSeal(key, NemesisSeal.REAL_GAME, evidenceRef = gameKey)
            RecurrenceOutcome.REPEATED -> db.transaction {
                val hidden = MemoryControls.parseHidden(db.sync().get(Keys.KV_HIDDEN_PATTERNS))
                if (key in hidden) return@transaction null
                val decoded = decodePreserving(db.sync().get(KEY))
                if (decoded.corruptRoot) return@transaction null
                val records = decoded.records.associateBy { it.patternKey }.toMutableMap()
                val pattern = dao.pattern(key)
                val existing = records[key]
                if (existing != null && existing.broken) {
                    val now = clock()
                    val reawakened = existing.copy(
                        cycle = existing.cycle + 1,
                        seals = emptySet(),
                        evidence = emptyMap(),
                        brokenAt = null,
                        firstBrokenAt = existing.knownFirstBreak,
                        updatedAt = now,
                    )
                    records[key] = reawakened
                    db.sync().put(KvEntity(KEY, encode(records.values, decoded.preserved)))
                    toState(key, pattern, reawakened)
                } else if (existing != null || (pattern != null && qualifies(pattern))) {
                    toState(key, pattern, existing ?: NemesisSealRecord(patternKey = key, cycle = 1))
                } else {
                    null
                }
            }
            RecurrenceOutcome.NOT_SEEN -> get(key)
        }
    }

    private fun applySeal(current: NemesisSealRecord, seal: NemesisSeal, evidenceRef: String?, now: Long): NemesisSealRecord {
        val nextSeals = current.seals + seal
        val nextEvidence = if (!evidenceRef.isNullOrBlank()) current.evidence + (seal to evidenceRef) else current.evidence
        val nowBroken = nextSeals.size >= NemesisRules.MAX_POWER
        return current.copy(
            seals = nextSeals,
            evidence = nextEvidence,
            brokenAt = if (nowBroken) now else current.brokenAt,
            firstBrokenAt = current.knownFirstBreak ?: now.takeIf { nowBroken && current.timesBroken == 0 },
            timesBroken = if (nowBroken && !current.broken) current.timesBroken + 1 else current.timesBroken,
            updatedAt = now,
        )
    }

    companion object {
        const val KEY = "nemesis.seals.v1"
        private val JSON = Json { encodeDefaults = true; ignoreUnknownKeys = true; isLenient = true }

        /** Whether a `player_patterns` row qualifies on its own as a recurring Nemesis. */
        internal fun qualifies(pattern: PlayerPatternEntity): Boolean {
            if (pattern.masteredAt != null) return false
            if (pattern.occurrences < NemesisRules.MIN_OCCURRENCES) return false
            if (pattern.games < NemesisRules.MIN_GAMES) return false
            val trend = runCatching { PatternTrend.valueOf(pattern.trend) }.getOrDefault(PatternTrend.NEW)
            return trend != PatternTrend.GONE
        }

        internal fun deriveStates(
            patterns: List<PlayerPatternEntity>,
            hidden: Set<String>,
            records: Map<String, NemesisSealRecord>,
        ): List<NemesisState> {
            val byKey = patterns.associateBy { it.patternKey }
            val candidateKeys = linkedSetOf<String>()
            for (p in patterns) {
                if (p.patternKey in hidden) continue
                if (qualifies(p) || p.patternKey in records) candidateKeys += p.patternKey
            }
            for ((k, rec) in records) {
                if (k in hidden) continue
                if (rec.seals.isNotEmpty() || rec.broken || rec.cycle > 1) candidateKeys += k
            }
            return candidateKeys.map { key ->
                val pattern = byKey[key]
                val record = records[key] ?: NemesisSealRecord(patternKey = key, cycle = 1)
                toState(key, pattern, record)
            }.sortedWith(nemesisComparator(byKey))
        }

        private fun toState(key: String, pattern: PlayerPatternEntity?, record: NemesisSealRecord): NemesisState {
            val seals = record.seals
            val power = (NemesisRules.MAX_POWER - seals.size).coerceIn(0, NemesisRules.MAX_POWER)
            val broken = power == 0
            val trend = pattern?.trend?.let { runCatching { PatternTrend.valueOf(it) }.getOrNull() } ?: PatternTrend.NEW
            return NemesisState(
                patternKey = key,
                power = power,
                earnedSeals = seals,
                broken = broken,
                brokenAt = if (broken) record.brokenAt else null,
                cycle = record.cycle.coerceAtLeast(1),
                occurrences = pattern?.occurrences ?: 0,
                gamesCount = pattern?.games ?: 0,
                trend = trend,
                puzzleThemes = NemesisMappings.puzzleThemesFor(key),
                steeringMotifs = NemesisMappings.steeringMotifsFor(key),
            )
        }

        /** Active highest-impact first, then broken (most recently broken first). */
        private fun nemesisComparator(byKey: Map<String, PlayerPatternEntity>): Comparator<NemesisState> =
            Comparator { a, b ->
                if (a.broken != b.broken) return@Comparator if (a.broken) 1 else -1
                if (a.broken) {
                    val brokenCmp = (b.brokenAt ?: Long.MIN_VALUE).compareTo(a.brokenAt ?: Long.MIN_VALUE)
                    if (brokenCmp != 0) return@Comparator brokenCmp
                    val occCmp = b.occurrences.compareTo(a.occurrences)
                    if (occCmp != 0) return@Comparator occCmp
                    return@Comparator a.patternKey.compareTo(b.patternKey)
                }
                val rateA = byKey[a.patternKey]?.recentRate ?: 0.0
                val rateB = byKey[b.patternKey]?.recentRate ?: 0.0
                val rateCmp = rateB.compareTo(rateA)
                if (rateCmp != 0) return@Comparator rateCmp
                val risingA = if (a.trend == PatternTrend.RISING) 0 else 1
                val risingB = if (b.trend == PatternTrend.RISING) 0 else 1
                val risingCmp = risingA.compareTo(risingB)
                if (risingCmp != 0) return@Comparator risingCmp
                val occCmp = b.occurrences.compareTo(a.occurrences)
                if (occCmp != 0) return@Comparator occCmp
                val gamesCmp = b.gamesCount.compareTo(a.gamesCount)
                if (gamesCmp != 0) return@Comparator gamesCmp
                val powerCmp = b.power.compareTo(a.power)
                if (powerCmp != 0) return@Comparator powerCmp
                a.patternKey.compareTo(b.patternKey)
            }

        /**
         * Lenient row-by-row JSON decoder: unreadable elements are preserved verbatim rather than
         * crashing callers or losing valid records.
         */
        internal fun decodePreserving(raw: String?): DecodedNemesisSeals {
            if (raw.isNullOrBlank()) return DecodedNemesisSeals(emptyList())
            val array = runCatching { JSON.parseToJsonElement(raw) }.getOrNull() as? JsonArray
                ?: return DecodedNemesisSeals(emptyList(), corruptRoot = true)
            val valid = ArrayList<NemesisSealRecord>(array.size)
            val preserved = ArrayList<JsonElement>()
            for (element in array) {
                val decoded = runCatching { JSON.decodeFromJsonElement<NemesisSealRecord>(element) }
                    .getOrNull()
                    ?.takeIf { it.patternKey.isNotBlank() && it.cycle >= 1 && it.timesBroken >= 0 }
                if (decoded != null) {
                    valid += decoded.copy(patternKey = ProfileAggregates.pattern(decoded.patternKey))
                } else {
                    preserved += element
                }
            }
            return DecodedNemesisSeals(valid, preserved, corruptRoot = false)
        }

        internal fun decode(raw: String?): Map<String, NemesisSealRecord> =
            decodePreserving(raw).records.associateBy { it.patternKey }

        internal fun encode(records: Collection<NemesisSealRecord>, preserved: List<JsonElement> = emptyList()): String =
            JSON.encodeToString(
                JsonArray.serializer(),
                JsonArray(records.sortedBy { it.patternKey }.map { JSON.encodeToJsonElement(it) } + preserved),
            )
    }
}
