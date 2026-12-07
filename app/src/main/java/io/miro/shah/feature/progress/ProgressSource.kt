package io.miro.shah.feature.progress

import android.content.Context
import android.content.res.Configuration
import io.miro.shah.R
import io.miro.shah.core.coach.agent.CoachAction
import io.miro.shah.core.coach.ports.PlayerProgress
import io.miro.shah.core.data.ShahData
import io.miro.shah.core.data.profile.SkillEstimate
import io.miro.shah.core.data.profile.SkillKey
import io.miro.shah.core.data.profile.SkillKind
import io.miro.shah.core.data.profile.SkillLesson
import io.miro.shah.core.data.profile.SkillPractice
import io.miro.shah.core.data.profile.SkillProfile
import io.miro.shah.core.data.profile.SkillSource
import io.miro.shah.core.data.profile.SkillStatus
import io.miro.shah.core.data.profile.SkillTransfer
import io.miro.shah.feature.learn.CourseRepository
import io.miro.shah.feature.puzzles.PuzzleThemes
import java.util.Locale
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow

class ProgressSource(data: ShahData, courses: CourseRepository, private val context: Context) {
    val profile = flow {
        val catalog = courses.catalog()
        val metadata = catalog.map.stages.flatMap { it.courses }.flatMap { course ->
            course.lessons.mapNotNull { entry ->
                val lesson = catalog.lesson(entry.id) ?: return@mapNotNull null
                lesson.id to SkillLesson(course.track, lesson.patterns)
            }
        }.toMap()
        emitAll(data.profile.observeSkills(metadata))
    }

    suspend fun forCoach(language: String): PlayerProgress {
        val snapshot = profile.first()
        val english = strings("en")
        val localized = strings(language)
        val facts = (snapshot.skills.map(english::line) + snapshot.transfer.map(english::transfer) +
            english.next(snapshot.next)).joinToString("\n")
        val reply = (snapshot.highlights().map(localized::line).ifEmpty {
            listOf(localized.context.getString(R.string.progress_no_claim))
        } + snapshot.transfer.filter { it.theme == snapshot.focus?.key }.map(localized::transfer) +
            localized.next(snapshot.next)).joinToString("\n\n")
        val action = when (val next = snapshot.next) {
            is SkillPractice.Puzzles -> CoachAction.Puzzles(next.theme.orEmpty(), emptyList())
            is SkillPractice.Lesson -> CoachAction.OpenLesson(next.id)
            SkillPractice.Review -> CoachAction.ReviewCards
        }
        return PlayerProgress(facts, reply, action)
    }

    private fun strings(language: String): SkillStrings {
        val config = Configuration(context.resources.configuration).apply { setLocale(Locale.forLanguageTag(language)) }
        return SkillStrings(context.createConfigurationContext(config))
    }
}

internal fun SkillProfile.highlights() = listOfNotNull(strength, focus)

internal class SkillStrings(val context: Context) {
    fun name(key: SkillKey): String {
        if (key.kind == SkillKind.THEME) return PuzzleThemes.nameRes(key.id)?.let(context::getString)
            ?: PuzzleThemes.fallback(key.id)
        val res = when (key.id) {
            "tactics" -> R.string.progress_tactics
            "openings" -> R.string.progress_openings
            "endgames" -> R.string.progress_endgames
            "calculation & thinking" -> R.string.progress_calculation
            "strategy" -> R.string.progress_strategy
            "practical (clock, psychology, routine)" -> R.string.progress_practical
            "model games" -> R.string.progress_model
            else -> return key.id
        }
        return context.getString(res)
    }

    fun assessment(row: SkillEstimate): String {
        val res = when (row.status) {
            SkillStatus.INSUFFICIENT -> R.string.progress_insufficient
            SkillStatus.STRENGTH -> R.string.progress_strength
            SkillStatus.NEEDS_PRACTICE -> R.string.progress_practice
            SkillStatus.DEVELOPING -> R.string.progress_developing
        }
        return if (row.score == null) context.getString(res, name(row.key)) else context.getString(res, name(row.key), row.score)
    }

    fun evidence(row: SkillEstimate): List<String> = row.evidence.entries.sortedBy { it.key }.map { (source, sample) ->
        val res = when (source) {
            SkillSource.CHESSCOM -> R.string.progress_chesscom
            SkillSource.IN_APP -> R.string.progress_in_app
            SkillSource.IMPORT -> R.string.progress_import
            SkillSource.PUZZLE -> R.string.progress_puzzle
            SkillSource.DRILL -> R.string.progress_drill
            SkillSource.LESSON -> R.string.progress_lesson
        }
        context.getString(R.string.progress_sample, context.getString(res), sample.count, sample.fullCredit, sample.noCredit)
    }

    fun line(row: SkillEstimate) = (listOf(assessment(row)) + evidence(row)).joinToString("\n")

    fun transfer(row: SkillTransfer): String = context.getString(
        R.string.progress_transfer_sample, name(row.theme), row.handled, row.repeated,
    )

    fun next(practice: SkillPractice): String = when (practice) {
        is SkillPractice.Puzzles -> practice.theme?.let {
            context.getString(R.string.progress_next_theme, name(SkillKey(SkillKind.THEME, it)))
        } ?: context.getString(R.string.progress_next_puzzles)
        is SkillPractice.Lesson -> context.getString(R.string.progress_next_lesson)
        SkillPractice.Review -> context.getString(R.string.progress_next_review)
    }
}
