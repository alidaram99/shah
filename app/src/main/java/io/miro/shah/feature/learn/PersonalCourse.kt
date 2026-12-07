package io.miro.shah.feature.learn

import io.miro.shah.core.data.learning.PatternKeys
import io.miro.shah.core.data.profile.PatternStat
import io.miro.shah.core.data.profile.SkillEstimate
import io.miro.shah.core.data.profile.SkillKind
import io.miro.shah.core.coach.course.DesignedCourse
import io.miro.shah.feature.today.MomentKey
import kotlinx.serialization.Serializable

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
    val alternate: Set<String> = emptySet(),
    val lastOpened: String? = null,
    val design: DesignedCourse? = null,
) {
    val next get() = plan.items.firstOrNull { it.key == lastOpened && it.key !in done }
        ?: plan.items.firstOrNull { it.key in started && it.key !in done }
        ?: plan.items.firstOrNull { it.key !in done }
}

/** Keep the model's chosen order, but never allow it to create or resurrect an unavailable item. */
internal fun applyDesignedOrder(base: PersonalPlan, design: DesignedCourse?): PersonalPlan {
    if (design == null) return base
    val byCandidate = base.items.associateBy { item ->
        when (item.kind) {
            CourseItemKind.LESSON -> "lesson:${item.ref}"
            CourseItemKind.MOMENT -> "moment:${item.ref}:${item.ply}"
            CourseItemKind.PUZZLE -> "puzzle:${item.ref}"
        }
    }
    val ordered = design.chapters.flatMap { it.items }.mapNotNull { byCandidate[it.candidateId] }.distinctBy { it.key }
    return base.copy(items = (ordered + base.items).distinctBy { it.key })
}

internal data class CourseFocus(val skill: SkillEstimate?, val pattern: PatternStat?, val defaultTheme: String) {
    val theme: String = skill?.takeIf { it.key.kind == SkillKind.THEME }?.key?.id
        ?: pattern?.let { PatternKeys.puzzleTheme(it.pattern) } ?: defaultTheme
    val track = skill?.takeIf { it.key.kind == SkillKind.TRACK }?.key?.id
    val samples = skill?.evidence?.values?.sumOf { it.count }
    val starter = skill == null && pattern == null

    /** [done] lessons are left out, so a finished course moves on (finished items stay listed by [refreshCourse]). */
    fun written(catalog: Catalog, rating: Int?, done: Set<String> = emptySet()): List<CourseItem> {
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
        val suitableStage = (((rating ?: 600) - 600) / 300).coerceIn(0, 4)
        val ranked = candidates.sortedWith(compareBy<Triple<CourseItem, Int, Boolean>>(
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

/** Keep recorded progress when evidence changes and the recommended path is reordered. */
internal fun refreshCourse(
    previous: PersonalPlan?,
    fresh: PersonalPlan,
    done: Set<String>,
    started: Set<String>,
    available: Set<String>,
): PersonalPlan {
    val retained = previous?.items.orEmpty().filter { it.key in available && (it.key in done || it.key in started) }
    return fresh.copy(items = (fresh.items + retained).distinctBy { it.key })
}
