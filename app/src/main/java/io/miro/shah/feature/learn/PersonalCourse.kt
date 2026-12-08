package io.miro.shah.feature.learn

import io.miro.shah.core.data.learning.PatternKeys
import io.miro.shah.core.data.learning.LessonProgress
import io.miro.shah.core.data.profile.PatternStat
import io.miro.shah.core.data.profile.SkillEstimate
import io.miro.shah.core.data.profile.SkillKind
import io.miro.shah.core.coach.course.DesignedCourse
import io.miro.shah.core.coach.course.CourseDesignJson
import io.miro.shah.feature.today.MomentKey
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
internal enum class CourseItemKind { LESSON, MOMENT, PUZZLE }

@Serializable
internal data class CourseItem(
    val kind: CourseItemKind,
    val ref: String,
    val title: LText? = null,
    val ply: Int? = null,
    val moveNumber: Int? = null,
    val opponent: String? = null,
    val theme: String? = null,
    val track: String? = null,
    val games: Int? = null,
    val rating: Int? = null,
    val skillSamples: Int? = null,
) {
    val key: String get() = "$kind:$ref:" + (ply ?: "")
    val candidateId: String get() = when (kind) {
        CourseItemKind.LESSON -> "lesson:$ref"
        CourseItemKind.MOMENT -> "moment:$ref:$ply"
        CourseItemKind.PUZZLE -> "puzzle:$ref"
    }
    fun momentKey() = MomentKey(ref, requireNotNull(ply))
}

@Serializable
internal data class PersonalPlan(
    val starter: Boolean,
    val items: List<CourseItem>,
    val target: Int,
    val theme: String,
)

internal data class PersonalCourse(
    val plan: PersonalPlan,
    val done: Set<String>,
    val started: Set<String>,
    val lastOpened: String? = null,
    val design: DesignedCourse? = null,
    val unavailable: Set<String> = emptySet(),
    val number: Int = 1,
    val level: Int = plan.target,
    val stages: Map<String, List<String>> = emptyMap(),
    val lessonProgress: Map<String, LessonProgress> = emptyMap(),
    val archived: Boolean = false,
) {
    private val remaining get() = plan.items.filter { it.key !in done && it.key !in unavailable }
    val total get() = plan.items.count { it.key !in unavailable || it.key in done }
    val completedCount get() = plan.items.count { it.key in done }
    val percent get() = if (total == 0) 0 else completedCount * 100 / total
    val complete get() = total > 0 && completedCount == total
    val next get() = if (archived) null else {
        remaining.firstOrNull { it.key == lastOpened } ?: remaining.firstOrNull()
    }

    fun state(item: CourseItem): CourseItemState = when {
        item.key in unavailable -> CourseItemState.UNAVAILABLE
        item.key in done -> CourseItemState.DONE
        item.key == next?.key -> CourseItemState.CURRENT
        else -> CourseItemState.UPCOMING
    }

    fun completedStages(item: CourseItem): Int {
        val count = stages[item.key].orEmpty().size
        if (item.key in done) return count
        return lessonResumeStep(lessonProgress[item.ref], count)
    }

    /** R19: no locks. Every lesson that still exists can be opened, in any order. */
    fun canOpen(item: CourseItem) = state(item) != CourseItemState.UNAVAILABLE
}

internal enum class CourseItemState { DONE, CURRENT, UPCOMING, UNAVAILABLE }

@Serializable
internal data class CourseEdition(
    val number: Int,
    val level: Int,
    val plan: PersonalPlan,
    val design: DesignedCourse? = null,
    val visits: CourseVisits = CourseVisits(),
    val completed: Set<String> = emptySet(),
) {
    fun samePlan(course: PersonalCourse) =
        number == course.number && level == course.level && design == course.design &&
            plan.items.map { it.key } == course.plan.items.map { it.key }
}

@Serializable
internal data class CourseSeries(val active: CourseEdition, val history: List<CourseEdition> = emptyList()) {
    val previousItems get() = history.flatMap { it.plan.items }.mapTo(mutableSetOf()) { it.key }

    fun advance(completed: PersonalCourse, next: CourseEdition): CourseSeries {
        require(active.samePlan(completed) && completed.complete)
        require(next.number == active.number + 1 && next.level > active.level && next.plan.items.isNotEmpty())
        val excluded = previousItems + completed.done + active.plan.items.map { it.key }
        require(next.plan.items.none { it.key in excluded })
        val challengeRatings = next.plan.items.filter { it.kind == CourseItemKind.PUZZLE }.map { it.rating ?: 0 }
        require(challengeRatings.maxOrNull() == next.level && challengeRatings.all { it > active.level })
        val finished = active.copy(plan = completed.plan, completed = active.plan.items.map { it.key }.intersect(completed.done))
        return CourseSeries(next, history + finished)
    }
}

internal data class PersonalLearning(val active: PersonalCourse, val history: List<PersonalCourse>)

internal fun importPersonalCourse(
    rules: PersonalPlan?, savedDesign: SavedPersonalDesign?, visits: CourseVisits, fallback: PersonalPlan,
): CourseSeries {
    val base = rules ?: fallback
    val plan = savedDesign?.let { base.copy(items = it.items) } ?: base
    return CourseSeries(CourseEdition(1, courseLevel(plan), plan, savedDesign?.design, visits))
}

internal fun courseLevel(plan: PersonalPlan): Int =
    maxOf(plan.target, plan.items.filter { it.kind == CourseItemKind.PUZZLE }.mapNotNull { it.rating }.maxOrNull() ?: 0)

internal fun nextCourseTarget(level: Int, estimate: Int): Int = maxOf(level + 100, estimate)

/** Persist the chosen local references with the design, independently of the evolving rules plan. */
@Serializable
internal data class SavedPersonalDesign(val design: DesignedCourse, val items: List<CourseItem>) {
    companion object {
        fun select(design: DesignedCourse, candidates: Map<String, CourseItem>): SavedPersonalDesign =
            SavedPersonalDesign(design, design.chapters.flatMap { chapter ->
                chapter.items.map { candidates.getValue(it.candidateId) }
            })
    }
}

internal fun decodePersonalDesign(text: String): SavedPersonalDesign? =
    runCatching { Json.decodeFromString<SavedPersonalDesign>(text) }.getOrNull() ?: runCatching {
        val design = CourseDesignJson.parse(text)
        val items = design.chapters.flatMap { chapter ->
            chapter.items.mapNotNull { selected ->
                val ref = selected.candidateId.substringAfter(':')
                when (selected.candidateId.substringBefore(':')) {
                    "lesson" -> CourseItem(CourseItemKind.LESSON, ref)
                    "puzzle" -> CourseItem(CourseItemKind.PUZZLE, ref)
                    "moment" -> ref.substringAfterLast(':').toIntOrNull()?.let { ply ->
                        CourseItem(CourseItemKind.MOMENT, ref.substringBeforeLast(':'), ply = ply)
                    }
                    else -> null
                }
            }
        }
        SavedPersonalDesign(design, items)
    }.getOrNull()

@Serializable
internal data class CourseVisits(val last: String? = null, val opened: Set<String> = emptySet()) {
    fun visit(item: CourseItem) = CourseVisits(item.key, opened + item.key)

    companion object {
        fun read(text: String?): CourseVisits = if (text == null) CourseVisits() else
            runCatching { Json.decodeFromString<CourseVisits>(text) }.getOrElse { CourseVisits(text, setOf(text)) }
    }
}

internal data class CourseFocus(val skill: SkillEstimate?, val pattern: PatternStat?, val defaultTheme: String) {
    val theme: String = skill?.takeIf { it.key.kind == SkillKind.THEME }?.key?.id
        ?: pattern?.let { PatternKeys.puzzleTheme(it.pattern) } ?: defaultTheme
    val track = skill?.takeIf { it.key.kind == SkillKind.TRACK }?.key?.id
    val samples = skill?.evidence?.values?.sumOf { it.count }
    val starter = skill == null && pattern == null

    /** Rank playable lessons around the learner's current evidence, excluding already mastered material. */
    fun written(catalog: Catalog, rating: Int?, done: Set<String> = emptySet(), levelTarget: Int? = null): List<CourseItem> {
        val candidates = catalog.map.stages.flatMapIndexed { stage, entry ->
            entry.courses.flatMap { course ->
                val content = catalog.courses[course.id] ?: return@flatMap emptyList()
                course.lessons.mapNotNull { row ->
                    val lesson = catalog.lesson(row.id) ?: return@mapNotNull null
                    if (CourseItem(CourseItemKind.LESSON, lesson.id).key in done) return@mapNotNull null
                    if (lesson.isTest || CourseRules.problems(content, lesson).isNotEmpty()) return@mapNotNull null
                    val matchesTheme = writtenTopics[lesson.id] == theme ||
                        lesson.patterns.any { PatternKeys.puzzleTheme(it) == theme }
                    val matchesTrack = course.track == track
                    val item = CourseItem(
                        CourseItemKind.LESSON, lesson.id, lesson.title,
                        theme = theme.takeIf { matchesTheme && !starter },
                        track = track.takeIf { matchesTrack },
                        games = pattern?.games?.takeIf { matchesTheme && skill == null },
                        skillSamples = samples.takeIf { matchesTrack || (matchesTheme && skill?.key?.id == theme) },
                        rating = rating,
                    )
                    Triple(item, stage, (!starter && matchesTheme) || matchesTrack)
                }
            }
        }
        val suitableStage = (((levelTarget ?: rating ?: 600) - 600) / 300).coerceIn(0, 4)
        val ranked = candidates.sortedWith(compareBy<Triple<CourseItem, Int, Boolean>>(
            { if (levelTarget != null) kotlin.math.abs(suitableStage - it.second) else 0 },
            { !it.third }, { kotlin.math.abs(suitableStage - it.second) },
        ))
        val first = ranked.firstOrNull() ?: return emptyList()
        val rest = ranked.drop(1)
        val second = rest.firstOrNull {
            it.second == first.second && it.third == first.third &&
                it.first.ref.substringBeforeLast('.') != first.first.ref.substringBeforeLast('.')
        }
            ?: rest.firstOrNull()
        return listOfNotNull(first.first, second?.first)
    }
}

// These lessons' catalog patterns say MISSED_TACTIC. Their authored titles identify the specific motif.
private val writtenTopics = mapOf(
    "S1.T2.L06" to "pin",
    "S1.T2.L07" to "pin",
    "S1.T2.L08" to "pin",
    "S1.T2.L09" to "pin",
    "S1.T2.L10" to "skewer",
    "S1.T2.L11" to "skewer",
)
