package io.miro.shah.core.data.learning

import io.miro.shah.core.data.Keys
import io.miro.shah.core.data.db.KvEntity
import io.miro.shah.core.data.db.ShahDatabase
import io.miro.shah.core.data.db.SnapshotKind
import io.miro.shah.core.data.db.transaction
import io.miro.shah.core.data.library.StudyFilter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/** A local ledger over the existing profile evidence. Source reads and award writes share one Room transaction. */
class MilestoneRepository internal constructor(private val db: ShahDatabase, private val clock: () -> Long) {
    fun observe(curriculum: List<MilestoneCurriculum>): Flow<MilestoneSnapshot> = db.invalidationTracker.createFlow(
        "games", "analyses", "moves", "profile_snapshots", "puzzle_attempts", "puzzles", "player_patterns", "kv",
    ).conflate().map {
        db.transaction {
            val previous = read()
            val hidden = MemoryControls.parseHidden(db.sync().get(Keys.KV_HIDDEN_PATTERNS))
            val records = NemesisRepository.decode(db.sync().get(NemesisRepository.KEY))
            val evidence = MilestoneRules.evaluate(
                db.games().all().filter(StudyFilter()::studied), db.analyses().all(), db.analyses().ownerMoves(),
                db.profile().history(SnapshotKind.CHESSCOM_RATING), db.puzzles().attempts(),
                db.puzzles().attemptedPuzzles().associate { it.id to it.ratingDeviation },
                records.values, NemesisRepository.deriveStates(db.learning().patterns(), hidden, records),
                LessonProgressRepository.decode(db.sync().get(LessonProgressRepository.KEY)), curriculum, clock(),
            )
            val awards = mergeAwards(previous, evidence.earned)
            if (awards.size != previous.size) save(awards)
            val next = evidence.next.filter { it.key !in awards }
                .groupBy { target ->
                    target.key.kind to target.key.subject.takeIf { target.key.kind == MilestoneKind.CHESSCOM_RATING }
                }
                .values.mapNotNull { group ->
                    group.maxByOrNull { target -> target.total?.let { (target.current ?: 0.0) / it } ?: 0.0 }
                }
            MilestoneSnapshot(
                awards.values.filter { it.key.kind != MilestoneKind.NEMESIS || it.key.subject !in hidden }
                    .sortedByDescending { it.earnedAt },
                next,
            )
        }
    }.distinctUntilChanged().flowOn(Dispatchers.Default)

    /** Claims the currently presented awards once, even if two profile surfaces are open. */
    suspend fun claimCelebration(keys: Set<MilestoneKey>): List<EarnedMilestone> = db.transaction {
        val awards = read()
        val hidden = MemoryControls.parseHidden(db.sync().get(Keys.KV_HIDDEN_PATTERNS))
        val claimed = awards.values.filter {
            it.key in keys && !it.celebrated && (it.key.kind != MilestoneKind.NEMESIS || it.key.subject !in hidden)
        }
        if (claimed.isNotEmpty()) {
            save(awards + claimed.associate { it.key to it.copy(celebrated = true) })
        }
        claimed.sortedByDescending { it.earnedAt }
    }

    private suspend fun read(): Map<MilestoneKey, EarnedMilestone> =
        db.sync().get(KEY)?.let { json.decodeFromString(serializer, it).associateBy { row -> row.key } }.orEmpty()

    private suspend fun save(awards: Map<MilestoneKey, EarnedMilestone>) =
        db.sync().put(KvEntity(KEY, json.encodeToString(serializer, awards.values.toList())))

    companion object {
        private const val KEY = "learn.milestones.v1"
        private val json = Json { ignoreUnknownKeys = true }
        private val serializer = ListSerializer(EarnedMilestone.serializer())

        internal fun mergeAwards(previous: Map<MilestoneKey, EarnedMilestone>, earned: Map<MilestoneKey, Long>) =
            previous + earned.filterKeys { it !in previous }.mapValues { (key, at) -> EarnedMilestone(key, at) }
    }
}
