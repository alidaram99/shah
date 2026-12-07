package io.miro.shah.feature.learn

import io.miro.shah.core.chess.Notation
import io.miro.shah.core.chess.Position
import io.miro.shah.core.coach.config.CoachLanguage
import io.miro.shah.core.coach.course.CourseCandidate
import io.miro.shah.core.coach.course.CourseFactPack
import io.miro.shah.core.data.db.PuzzleEntity
import io.miro.shah.core.data.learning.PatternKeys
import io.miro.shah.core.data.profile.PatternStat
import io.miro.shah.core.data.profile.SkillEstimate
import io.miro.shah.core.data.profile.SkillKind
import io.miro.shah.core.data.profile.SkillStatus
import io.miro.shah.feature.puzzles.PuzzleThemes
import io.miro.shah.feature.today.TrainingMoment

internal data class CourseOption(val item: CourseItem, val candidate: CourseCandidate)
internal data class PersonalCoursePool(val pack: CourseFactPack, val items: Map<String, CourseItem>)
internal const val COURSE_MOMENTS = 24
internal const val PUZZLES_PER_THEME = 4

internal fun verifiedCourseLessons(catalog: Catalog): List<Lesson> =
    (catalog.map.stages + listOfNotNull(catalog.map.openingLibrary)).flatMap { stage ->
        stage.courses.flatMap courseRows@ { map ->
            val course = catalog.courses[map.id] ?: return@courseRows emptyList()
            map.lessons.mapNotNull { row ->
                catalog.lesson(row.id)?.takeIf { CourseRules.problems(course, it).isEmpty() }
            }
        }
    }.distinctBy { it.id }

internal fun Lesson.courseOption(
    catalog: Catalog, language: CoachLanguage, done: Set<String>, started: Set<String>,
): CourseOption {
    val arabic = language == CoachLanguage.AR
    val item = CourseItem(CourseItemKind.LESSON, id, title)
    val course = catalog.courses.getValue(courseId)
    val moves = lessonMoves(this)
    return CourseOption(item, CourseCandidate(item.candidateId, "curriculum_lesson", title.get(arabic), buildMap {
        put("goal", goal.get(arabic))
        put("track", course.track)
        put("stage", course.stage)
        put("kind", kind ?: "lesson")
        put("progress", progressOf(item, done, started))
        if (patterns.isNotEmpty()) put("patterns", patterns.joinToString(" "))
        if (moves.isNotEmpty()) {
            put("moves", moves.joinToString(" ") { it.first })
            put("san", moves.joinToString(" ") { it.second })
        }
    }))
}

/** Keep a compact sample of the lesson's authored, legal moves. */
private fun lessonMoves(lesson: Lesson): List<Pair<String, String>> = lesson.steps.asSequence()
    .filter { it.fen != null }
    .flatMap { step ->
        val position = runCatching { CourseRules.start(step) }.getOrNull() ?: return@flatMap emptySequence()
        val lines = listOf(step.solution) + step.refutations.map { it.line } +
            step.items.map { it.refutation } + (step.accept?.moves.orEmpty() +
            step.answer?.moves.orEmpty() + step.options.flatMap { it.firstMoves }).map(::listOf)
        lines.asSequence().filter { it.isNotEmpty() }.flatMap { line ->
            Notation.sanLine(position, line)?.let { line.zip(it) }.orEmpty().asSequence()
        }
    }.distinct().take(12).toList()

internal fun coursePuzzleThemes(
    skills: List<SkillEstimate>, patterns: List<PatternStat>, focus: String,
): List<String> {
    val weaknesses = skills.filter { it.key.kind == SkillKind.THEME && it.status == SkillStatus.NEEDS_PRACTICE }
        .sortedBy { it.score }.map { it.key.id }
    return (weaknesses + patterns.mapNotNull { PatternKeys.puzzleTheme(it.pattern) } +
        listOf(focus, "fork", "pin", "defensiveMove", "hangingPiece", "backRankMate"))
        .distinct().filter { it in PuzzleThemes.known && it != "short" }.take(5)
}

internal fun selectCourseMoments(
    moments: List<TrainingMoment>, weakThemes: List<String>, done: Set<String>,
): List<TrainingMoment> {
    val ranked = moments.sortedWith(compareBy<TrainingMoment>(
        { it.courseItem().key in done },
        { it.pattern?.let(PatternKeys::puzzleTheme) !in weakThemes && it.themes.none { theme -> theme in weakThemes } },
    ))
    val byGame = ranked.groupBy { it.key.gameKey }.values
    return (byGame.map { it.first() } + byGame.mapNotNull { it.getOrNull(1) }).take(COURSE_MOMENTS)
}

internal fun TrainingMoment.courseItem() = CourseItem(
    CourseItemKind.MOMENT, key.gameKey, ply = key.ply, moveNumber = moveNumber,
    opponent = opponent, theme = pattern?.let(PatternKeys::puzzleTheme),
)

internal fun TrainingMoment.courseOption(title: String, done: Set<String>, started: Set<String>): CourseOption {
    val item = courseItem()
    val start = requireNotNull(position)
    val continuation = line.take(12)
    val firstMoves = (listOfNotNull(playedUci) + solutions).mapNotNull { move -> san(move)?.let { move to it } }
    val lineMoves = Notation.sanLine(start, continuation)?.let { continuation.zip(it) }.orEmpty()
    val legal = (firstMoves + lineMoves).distinct()
    return CourseOption(item, CourseCandidate(item.candidateId, "own_game_moment", title, buildMap {
        put("fen", fen)
        put("moves", legal.joinToString(" ") { it.first })
        put("san", legal.joinToString(" ") { it.second })
        put("move_number", moveNumber.toString())
        put("class", moveClass.orEmpty())
        put("progress", progressOf(item, done, started))
        put("themes", (themes + listOfNotNull(item.theme)).distinct().joinToString(" "))
        loss?.let { put("loss", it.toString()) }
    }))
}

internal fun PuzzleEntity.courseOption(
    theme: String, title: String, done: Set<String>, started: Set<String>,
): CourseOption? {
    val moves = moves.split(' ').filter(String::isNotBlank)
    val san = runCatching {
        if (moves.size >= 2) Notation.sanLine(Position.fromFen(fen), moves) else null
    }.getOrNull() ?: return null
    val item = CourseItem(CourseItemKind.PUZZLE, id, theme = theme, rating = rating)
    return CourseOption(item, CourseCandidate(item.candidateId, "puzzle", title, mapOf(
        "fen" to fen, "moves" to moves.joinToString(" "), "san" to san.joinToString(" "),
        "rating" to rating.toString(), "themes" to themes, "progress" to progressOf(item, done, started),
    )))
}

private fun progressOf(item: CourseItem, done: Set<String>, started: Set<String>): String = when (item.key) {
    in done -> "done"
    in started -> "started"
    else -> "new"
}
