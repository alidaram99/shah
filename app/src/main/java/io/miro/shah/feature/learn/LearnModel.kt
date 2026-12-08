package io.miro.shah.feature.learn

import io.miro.shah.core.data.db.RecurrenceEventEntity
import io.miro.shah.core.data.db.RecurrenceOutcome
import io.miro.shah.core.data.learning.LessonProgress

/*
 * The ladder, as a pure function of the course files, his progress and the "did it repeat?" verdicts.
 * Order: inside a course the written lessons open one after another, and a course with prerequisites follows them.
 * That order is advice, not a limit: every written lesson can be opened at any time ("open anyway"), nothing depends
 * on the clock and nothing is counted per day.
 */

enum class NodeState {
    DONE,
    /** The lesson to do now. */
    CURRENT,
    /** R8/R19: later in the suggested order (or after a prerequisite course); never locked and always opens on tap. */
    UPCOMING,
    /** On the map, not written yet. */
    UNWRITTEN,
}

data class NodeUi(
    val lessonId: String,
    val number: Int,
    val title: LText,
    val state: NodeState,
    val chapter: LText?,
    val isTest: Boolean = false,
    val inProgress: Boolean = false,
    /** Tests: best first-try score so far. */
    val bestScore: Double? = null,
) {
    /** R8/R19: no written lesson is ever locked; every written lesson opens in any order. */
    val canOpen: Boolean get() = state != NodeState.UNWRITTEN
}

enum class ProofState {
    /** The course is not finished. */
    LOCKED,
    /** Finished: waiting for a real game where the same kind of position comes up. */
    WATCHING,
    PROVEN,
    /** The mistake came back in a game after the course. */
    REPEATED,
}

data class ProofUi(val pattern: String, val state: ProofState, val gameKey: String? = null, val ply: Int? = null)

data class CourseUi(
    val id: String,
    val title: LText,
    val done: Int,
    val total: Int,
    val written: Int,
    val nodes: List<NodeUi>,
    val proof: ProofUi?,
    /** Unfinished prerequisite course, if any. */
    val after: LText? = null,
)

data class StageUi(val id: String, val band: String, val title: LText, val done: Int, val total: Int, val written: Int)

data class TrackUi(val title: LText, val done: Int, val total: Int)

/** "Nadeem: this keeps coming back in your games — this course trains it." */
data class SuggestionUi(val pattern: String, val games: Int, val stageId: String, val courseId: String, val title: LText)

data class LadderUi(
    val stages: List<StageUi>,
    val stageId: String,
    val courses: List<CourseUi>,
    val courseId: String,
    val tracks: List<TrackUi>,
    val suggestion: SuggestionUi? = null,
    val brokenFiles: Int = 0,
) {
    val course: CourseUi? get() = courses.firstOrNull { it.id == courseId }
}

/** The one lesson the home offers to continue ("continue my course", one tap). */
data class ContinueUi(
    val lessonId: String,
    val lesson: LText,
    val course: LText,
    val number: Int,
    val total: Int,
    /** He is part-way through it: it resumes at the step he left. */
    val started: Boolean,
)

object LearnModel {

    /**
     * The lesson he left half done (the latest one); otherwise the next one in the course he last worked in (also a
     * course he opened ahead of its prerequisite); otherwise the current lesson of the course the ladder would show.
     * Null when there is nothing written left to do. It only points; it never holds anything back.
     */
    fun continueLesson(catalog: Catalog, progress: Map<String, LessonProgress>, weaknesses: List<Pair<String, Int>> = emptyList()): ContinueUi? {
        val open = progress.values.filter { it.started && !it.done && catalog.lesson(it.lessonId) != null }.maxByOrNull { it.updatedAt }
        val id = open?.lessonId
            ?: nextInLastCourse(catalog, progress)
            ?: build(catalog, progress, weaknesses = weaknesses).course?.nodes?.firstOrNull { it.state == NodeState.CURRENT }?.lessonId
            ?: return null
        val lesson = catalog.lesson(id) ?: return null
        val course = catalog.mapCourse(lesson.courseId) ?: return null
        val ids = course.lessons.map { it.id }
        return ContinueUi(id, lesson.title, course.title, ids.indexOf(id) + 1, ids.size, started = open != null)
    }

    private fun nextInLastCourse(catalog: Catalog, progress: Map<String, LessonProgress>): String? {
        val last = progress.values.filter { catalog.lesson(it.lessonId) != null }.maxByOrNull { it.updatedAt }?.lessonId ?: return null
        val ids = catalog.mapCourse(last.substringBeforeLast('.'))?.lessons?.map { it.id } ?: return null
        val left = ids.filter { catalog.lesson(it) != null && progress[it]?.done != true }
        return left.firstOrNull { ids.indexOf(it) > ids.indexOf(last) } ?: left.firstOrNull()
    }

    fun build(
        catalog: Catalog,
        progress: Map<String, LessonProgress>,
        recurrences: List<RecurrenceEventEntity> = emptyList(),
        /** His weaknesses, worst first: pattern key to number of games. */
        weaknesses: List<Pair<String, Int>> = emptyList(),
        chosenStage: String? = null,
        chosenCourse: String? = null,
    ): LadderUi {
        val stages = catalog.map.stages.map { stage ->
            val lessons = stage.courses.flatMap { it.lessons }
            StageUi(stage.id, stage.band, stage.title, lessons.count { progress[it.id]?.done == true }, lessons.size,
                lessons.count { catalog.lesson(it.id) != null })
        }
        // The stage he is working in: the last one he touched, else the first.
        val latest = progress.values.filter {
            catalog.lesson(it.lessonId) != null &&
                catalog.stageOf(it.lessonId.substringBeforeLast('.'))?.id in stages.map { stage -> stage.id }
        }.maxByOrNull { it.updatedAt }
        val stageId = chosenStage?.takeIf { id -> stages.any { it.id == id } }
            ?: latest?.let { catalog.stageOf(it.lessonId.substringBeforeLast('.'))?.id }
            ?: stages.firstOrNull()?.id.orEmpty()
        val stage = catalog.map.stages.firstOrNull { it.id == stageId }
        val courses = stage?.courses.orEmpty().map { course(catalog, it, progress, recurrences) }
        val suggestion = suggestion(catalog, progress, weaknesses)
        // The course he is in, else the one his games point to, else the first that can be started from its first lesson.
        val courseId = chosenCourse?.takeIf { id -> courses.any { it.id == id } }
            ?: latest?.lessonId?.substringBeforeLast('.')?.takeIf { id -> courses.any { c -> c.id == id && c.nodes.any { it.state == NodeState.CURRENT } } }
            ?: suggestion?.courseId?.takeIf { id -> courses.any { it.id == id } }
            ?: courses.firstOrNull { it.nodes.firstOrNull()?.state == NodeState.CURRENT }?.id
            ?: courses.firstOrNull { c -> c.nodes.any { it.state == NodeState.CURRENT } }?.id
            ?: courses.firstOrNull { it.written > 0 }?.id
            ?: courses.firstOrNull()?.id.orEmpty()
        val titles = catalog.map.tracks.associate { it.id to it.title }
        val tracks = stage?.courses.orEmpty().groupBy { it.track }.map { (track, list) ->
            val lessons = list.flatMap { it.lessons }
            TrackUi(titles[track] ?: LText(en = track), lessons.count { progress[it.id]?.done == true }, lessons.size)
        }
        return LadderUi(stages, stageId, courses, courseId, tracks, suggestion, catalog.broken.size)
    }

    private fun courseDone(catalog: Catalog, id: String, progress: Map<String, LessonProgress>): Boolean =
        // A prerequisite with nothing written cannot hold anyone back.
        catalog.mapCourse(id)?.lessons?.filter { catalog.lesson(it.id) != null }?.all { progress[it.id]?.done == true } ?: true

    private fun course(catalog: Catalog, course: MapCourse, progress: Map<String, LessonProgress>, recurrences: List<RecurrenceEventEntity>): CourseUi {
        val unmet = course.prerequisites.firstOrNull { !courseDone(catalog, it, progress) }
        var current = false
        var number = 0
        val nodes = course.chapters.flatMap { chapter ->
            chapter.lessons.mapIndexed { i, entry ->
                number++
                val lesson = catalog.lesson(entry.id)
                val saved = progress[entry.id]
                val state = when {
                    lesson == null -> NodeState.UNWRITTEN
                    saved?.done == true -> NodeState.DONE
                    !current && unmet == null -> NodeState.CURRENT.also { current = true }
                    else -> NodeState.UPCOMING
                }
                NodeUi(entry.id, number, lesson?.title ?: entry.title, state, chapter.title.takeIf { i == 0 },
                    isTest = lesson?.isTest == true, inProgress = saved?.started == true, bestScore = saved?.bestScore)
            }
        }
        return CourseUi(course.id, course.title, nodes.count { it.state == NodeState.DONE }, nodes.size,
            nodes.count { it.state != NodeState.UNWRITTEN }, nodes, proof(course, progress, recurrences),
            after = unmet?.let { catalog.mapCourse(it)?.title })
    }

    /**
     * "Prove it in a real game": once every lesson of the course is done, the verdicts of games played afterwards
     * decide. The latest game that had such a position wins; games without one say nothing.
     */
    fun proof(course: MapCourse, progress: Map<String, LessonProgress>, recurrences: List<RecurrenceEventEntity>): ProofUi? {
        val pattern = course.proofPattern ?: return null
        val completed = course.lessons.map { progress[it.id]?.completedAt ?: return ProofUi(pattern, ProofState.LOCKED) }
        val since = completed.maxOrNull() ?: return ProofUi(pattern, ProofState.LOCKED)
        val verdict = recurrences.filter {
            it.patternKey == pattern && it.outcome != RecurrenceOutcome.NOT_SEEN.name && (it.gameEndMs ?: it.detectedAt) > since
        }.maxByOrNull { it.gameEndMs ?: it.detectedAt }
        val state = when (verdict?.outcome) {
            RecurrenceOutcome.AVOIDED.name -> ProofState.PROVEN
            RecurrenceOutcome.REPEATED.name -> ProofState.REPEATED
            else -> ProofState.WATCHING
        }
        return ProofUi(pattern, state, verdict?.gameKey, verdict?.ply)
    }

    /** The first written, unfinished course that trains his most frequent weakness. */
    private fun suggestion(catalog: Catalog, progress: Map<String, LessonProgress>, weaknesses: List<Pair<String, Int>>): SuggestionUi? {
        for ((pattern, games) in weaknesses) {
            for (stage in catalog.map.stages) for (course in stage.courses) {
                val trains = course.lessons.any { entry ->
                    progress[entry.id]?.done != true && catalog.lesson(entry.id)?.patterns?.firstOrNull() == pattern
                }
                if (trains) return SuggestionUi(pattern, games, stage.id, course.id, course.title)
            }
        }
        return null
    }
}
