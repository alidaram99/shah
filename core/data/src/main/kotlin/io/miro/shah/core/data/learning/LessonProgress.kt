package io.miro.shah.core.data.learning

import io.miro.shah.core.data.db.FactProvenance
import io.miro.shah.core.data.db.KvEntity
import io.miro.shah.core.data.db.PlayerFactEntity
import io.miro.shah.core.data.db.ShahDatabase
import io.miro.shah.core.data.db.transaction
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * Where the learner is in one lesson. [step] is the index to resume at while a run is unfinished (0 after a finished
 * run), [credits] the credit (0..1, from the hint ladder) of each graded step of the current or last run.
 * [completedAt] is the first completion and is never cleared: a lesson he finished stays finished when he replays it.
 * There is no daily field of any kind: nothing here can limit when or how often a lesson is opened.
 */
@Serializable
data class LessonProgress(
    val lessonId: String,
    val step: Int = 0,
    val credits: Map<String, Double> = emptyMap(),
    val completedAt: Long? = null,
    /** Test lessons: the best first-try score (0..1) of any run, and whether any run passed. */
    val bestScore: Double? = null,
    val passed: Boolean = false,
    /** Finished runs. */
    val runs: Int = 0,
    val updatedAt: Long = 0,
) {
    val done: Boolean get() = completedAt != null
    val started: Boolean get() = !done && (step > 0 || credits.isNotEmpty())
}

/**
 * Lesson progress, stored as one JSON value in the existing `kv` table (no schema change, so an upgrade or a
 * downgrade cannot touch the user's other data). It travels in the learning backup ([LearningBackup]).
 */
class LessonProgressRepository internal constructor(private val db: ShahDatabase, private val clock: () -> Long) {

    fun observe(): Flow<Map<String, LessonProgress>> = db.sync().observe(KEY).map(::decode).distinctUntilChanged()

    suspend fun all(): Map<String, LessonProgress> = decode(db.sync().get(KEY))

    suspend fun get(lessonId: String): LessonProgress? = all()[lessonId]

    /** Changes one lesson's record in one transaction and returns the stored value. */
    suspend fun update(lessonId: String, change: (LessonProgress) -> LessonProgress): LessonProgress = db.transaction {
        val rows = all().toMutableMap()
        val now = clock()
        val next = change(rows[lessonId] ?: LessonProgress(lessonId)).copy(lessonId = lessonId, updatedAt = now)
        rows[lessonId] = next
        db.sync().put(KvEntity(KEY, encode(rows.values)))
        // The coach reads facts: keep this course's line current without waiting for the next model rebuild.
        val course = LessonFacts.courseOf(lessonId)
        LessonFacts.from(rows.values, now).firstOrNull { it.key == LessonFacts.key(course) }
            ?.let { db.learning().putFacts(listOf(it)) }
        next
    }

    companion object {
        internal const val KEY = "learn.lessons"
        private val JSON = Json { ignoreUnknownKeys = true }
        private val SERIALIZER = ListSerializer(LessonProgress.serializer())

        /** A value that cannot be read (written by a broken build) counts as no progress rather than a crash. */
        internal fun decode(text: String?): Map<String, LessonProgress> =
            if (text.isNullOrBlank()) emptyMap()
            else runCatching { JSON.decodeFromString(SERIALIZER, text).associateBy { it.lessonId } }.getOrDefault(emptyMap())

        internal fun encode(rows: Collection<LessonProgress>): String =
            JSON.encodeToString(SERIALIZER, rows.sortedBy { it.lessonId })
    }
}

/** MEASURED facts about the courses, so the coach (player_model tool) knows what he has studied. */
object LessonFacts {
    const val PREFIX = "learn.course."
    fun courseOf(lessonId: String): String = lessonId.substringBeforeLast('.')
    fun key(courseId: String): String = PREFIX + courseId

    fun from(rows: Collection<LessonProgress>, now: Long): List<PlayerFactEntity> =
        rows.filter { it.done || it.started }.groupBy { courseOf(it.lessonId) }.toSortedMap().map { (course, lessons) ->
            val done = lessons.filter { it.done }.map { it.lessonId.substringAfterLast('.') }.sorted()
            val open = lessons.filter { !it.done }.map { it.lessonId.substringAfterLast('.') }.sorted()
            val tests = lessons.filter { it.bestScore != null }.sortedBy { it.lessonId }.map {
                "test ${it.lessonId.substringAfterLast('.')}: best first-try ${(it.bestScore!! * 100).roundToInt()}% " +
                    if (it.passed) "(passed)" else "(not passed yet)"
            }
            val value = buildList {
                if (done.isNotEmpty()) add("lessons finished: ${done.joinToString(" ")}")
                if (open.isNotEmpty()) add("in progress: ${open.joinToString(" ")}")
                addAll(tests)
            }.joinToString("; ")
            PlayerFactEntity(key(course), value, FactProvenance.MEASURED.name, 1.0, null, now)
        }
}
