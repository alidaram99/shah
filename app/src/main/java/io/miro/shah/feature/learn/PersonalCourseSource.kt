package io.miro.shah.feature.learn

import io.miro.shah.core.chess.Notation
import io.miro.shah.core.chess.Position
import io.miro.shah.core.data.ShahData
import io.miro.shah.core.coach.course.CourseCandidate
import io.miro.shah.core.coach.course.CourseFact
import io.miro.shah.core.coach.course.CourseFactPack
import io.miro.shah.core.coach.course.CourseDesignJson
import io.miro.shah.core.coach.course.DesignedCourse
import io.miro.shah.core.data.db.AnalysisSource
import io.miro.shah.core.data.db.AnalysisStatus
import io.miro.shah.core.data.db.KvEntity
import io.miro.shah.core.data.db.PuzzleEntity
import io.miro.shah.core.data.db.SnapshotKind
import io.miro.shah.core.data.learning.PatternKeys
import io.miro.shah.core.data.profile.ProfileAggregates
import io.miro.shah.feature.majlis.MajlisLogic
import io.miro.shah.feature.progress.ProgressSource
import io.miro.shah.feature.review.MoveLabel
import io.miro.shah.feature.today.TrainingMoment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.Json

internal class PersonalCourseSource(
    private val data: ShahData,
    private val catalogSource: CourseRepository,
    private val progress: ProgressSource,
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val store get() = data.db.sync()

    suspend fun remember(item: CourseItem) = store.put(KvEntity(LAST_OPENED, item.key))

    fun observe() = flow {
        val catalog = catalogSource.catalog()
        var previous = store.get(KEY)?.let { runCatching { json.decodeFromString<PersonalPlan>(it) }.getOrNull() }
        val own = ownMoments()
        val evidence = combine(
            progress.profile, data.profile.observeSummary(), data.db.profile().observe(SnapshotKind.CHESSCOM_RATING),
        ) { skills, summary, ratings ->
            val rating = ratings.lastOrNull { it.timeClass == "rapid" }?.rating ?: ratings.lastOrNull()?.rating
            val pattern = summary.patterns.firstOrNull { it.games >= 2 && PatternKeys.puzzleTheme(it.pattern) != null }
            CourseFocus(skills.focus, pattern, "fork") to rating
        }
        val results = combine(data.lessons.observe(), data.profile.observeMomentAttempts(), data.puzzles.observeAttempts()) { lessons, moments, puzzles ->
            val done = buildSet {
                lessons.values.filter { it.done }.forEach { add(CourseItem(CourseItemKind.LESSON, it.lessonId).key) }
                moments.filter { it.found || it.revealed }.forEach { add(CourseItem(CourseItemKind.MOMENT, it.gameKey, ply = it.ply).key) }
                puzzles.filter { it.solved }.forEach { add(CourseItem(CourseItemKind.PUZZLE, it.puzzleId).key) }
            }
            val started = lessons.values.filter { it.step > 0 }.mapTo(mutableSetOf()) { CourseItem(CourseItemKind.LESSON, it.lessonId).key }
            Triple(done, started, puzzles)
        }
        combine(evidence, own, results, store.observe(LAST_OPENED)) { (focus, rating), moments, (done, lessonStarts, attempts), lastOpened ->
            val started = lessonStarts + listOfNotNull(lastOpened)
            val target = ProfileAggregates.puzzleRating(attempts, rating, data.puzzles.attemptedDeviations()::get).let { (it / 100) * 100 }
            val lessons = focus.written(catalog, rating, done)
            val ranked = moments.filter { it.key !in done }.sortedWith(compareBy<CourseItem>(
                { it.theme != focus.theme }, { -(it.games ?: 0) },
            ))
            val selected = ranked.distinctBy { it.ref }.take(2)
            val base = previous
            val puzzleItems = if (base?.theme == focus.theme && base.target == target) {
                base.items.filter { it.kind == CourseItemKind.PUZZLE && it.theme == focus.theme && it.rating == target && it.key !in done }
                    .take(2).takeIf { it.size == 2 && it.all { row -> data.puzzles.get(row.ref)?.let(::playablePuzzle) == true } }
            } else null
            val puzzles = puzzleItems ?: data.puzzles.training(focus.theme, (target - 200).coerceAtLeast(0), target + 200, target, 12)
                .filter { playablePuzzle(it) && CourseItem(CourseItemKind.PUZZLE, it.id).key !in done }.take(2).map {
                    CourseItem(CourseItemKind.PUZZLE, it.id, theme = focus.theme, rating = target)
                }
            val available = buildSet {
                base?.items.orEmpty().forEach { row ->
                    when (row.kind) {
                        CourseItemKind.LESSON -> if (catalog.lesson(row.ref) != null) add(row.key)
                        CourseItemKind.MOMENT -> if (moments.any { it.key == row.key }) add(row.key)
                        CourseItemKind.PUZZLE -> if (data.puzzles.get(row.ref)?.let(::playablePuzzle) == true) add(row.key)
                    }
                }
            }
            val fresh = PersonalPlan(focus.starter, lessons + selected + puzzles, target, focus.theme)
            val revised = refreshCourse(base, fresh, done, started, available)
            if (revised != base) {
                store.put(KvEntity(KEY, json.encodeToString(PersonalPlan.serializer(), revised)))
                previous = revised
            }
            val design = store.get(DESIGN_KEY)?.let { runCatching { CourseDesignJson.parse(it) }.getOrNull() }
            PersonalCourse(applyDesignedOrder(revised, design), done, started, lastOpened = lastOpened,
                design = design)
        }.distinctUntilChanged().collect { emit(it) }
    }.flowOn(Dispatchers.Default)

    /** Build the model input from stored, verified facts. No FEN, move or number is computed by the model. */
    suspend fun factPack(course: PersonalCourse): CourseFactPack {
        val catalog = catalogSource.catalog()
        val moments = ownTrainingMoments().first()
        val summary = data.profile.observeSummary().first()
        val ratings = data.db.profile().observe(SnapshotKind.CHESSCOM_RATING).first()
        val rating = ratings.lastOrNull { it.timeClass == "rapid" }?.rating ?: ratings.lastOrNull()?.rating ?: course.plan.target
        val skillProfile = progress.profile.first()
        val lessonProgress = data.lessons.observe().first()
        val puzzleAttempts = data.puzzles.observeAttempts().first()
        val facts = ArrayList<CourseFact>()
        fun add(id: String, kind: String, values: Map<String, String>) { facts += CourseFact(id, kind, values) }
        add("f1", "rating_context", mapOf("rating" to rating.toString(), "theme" to course.plan.theme))
        skillProfile.skills.take(12).forEachIndexed { index, skill ->
            add("f_skill_$index", "skill_profile", mapOf("kind" to skill.key.kind.name, "id" to skill.key.id,
                "status" to skill.status.name, "score" to (skill.score?.toString() ?: "unknown"),
                "samples" to skill.evidence.values.sumOf { it.count }.toString()))
        }
        summary.patterns.take(5).forEachIndexed { index, p ->
            add("f_pattern_$index", "pattern_rate", mapOf("pattern" to p.pattern, "occurrences" to p.count.toString(), "games" to p.games.toString()))
        }
        add("f_progress", "progress_metric", mapOf("analysed_games" to summary.analysedGames.toString(), "games" to summary.games.toString(),
            "completed_lessons" to lessonProgress.values.count { it.done }.toString(),
            "solved_puzzles" to puzzleAttempts.count { it.solved }.toString()))
        (summary.openingsWhite + summary.openingsBlack).distinctBy { it.color to it.name }.take(6).forEachIndexed { index, opening ->
            add("f_opening_$index", "opening_line", mapOf("color" to opening.color, "name" to opening.name, "games" to opening.games.toString(), "score" to opening.score.toString()))
        }
        moments.take(12).forEachIndexed { index, moment ->
            add("f_moment_$index", "moment_fact", mapOf("game" to moment.key.gameKey, "ply" to moment.key.ply.toString(),
                "class" to moment.moveClass.orEmpty(), "loss" to (moment.loss?.toString() ?: "unknown"),
                "opponent" to moment.opponent.orEmpty(), "themes" to moment.themes.joinToString(",")))
        }
        val candidates = ArrayList<CourseCandidate>()
        for (item in course.plan.items) when (item.kind) {
            CourseItemKind.LESSON -> catalog.lesson(item.ref)?.let { lesson ->
                candidates += CourseCandidate("lesson:${item.ref}", "curriculum_lesson", lesson.title.en,
                    mapOf("lesson_id" to lesson.id, "goal" to lesson.goal.en))
            }
            CourseItemKind.MOMENT -> moments.firstOrNull { it.key.gameKey == item.ref && it.key.ply == item.ply }?.let { m ->
                candidates += CourseCandidate("moment:${item.ref}:${item.ply}", "own_game_moment", "Your game · move ${m.moveNumber}",
                    mapOf("fen" to m.fen, "moves" to (listOfNotNull(m.playedUci, m.bestUci) + m.line).joinToString(" "),
                        "class" to m.moveClass.orEmpty(), "loss" to (m.loss?.toString() ?: "unknown"), "themes" to m.themes.joinToString(",")))
            }
            CourseItemKind.PUZZLE -> data.puzzles.get(item.ref)?.let { p ->
                candidates += CourseCandidate("puzzle:${p.id}", "puzzle", "Puzzle · ${p.themes}",
                    mapOf("fen" to p.fen, "moves" to p.moves, "rating" to p.rating.toString(), "themes" to p.themes))
            }
        }
        val profile = mapOf("rating" to rating.toString(), "analysedGames" to summary.analysedGames.toString(), "games" to summary.games.toString(),
            "completedLessons" to lessonProgress.values.count { it.done }.toString(), "solvedPuzzles" to puzzleAttempts.count { it.solved }.toString())
        return CourseFactPack(profile, facts, candidates)
    }

    suspend fun persistDesign(base: PersonalCourse, design: DesignedCourse): PersonalCourse {
        val ordered = applyDesignedOrder(base.plan, design)
        store.put(KvEntity(DESIGN_KEY, CourseDesignJson.encode(design)))
        store.put(KvEntity(KEY, json.encodeToString(PersonalPlan.serializer(), ordered)))
        return base.copy(plan = ordered, design = design)
    }

    private fun ownTrainingMoments() = combine(
        data.games.observeStudiedGames(), data.db.analyses().observeAll(), data.db.analyses().observeAllMoments(),
    ) { games, analyses, rows ->
        val owners = games.filter { it.myColor == "white" || it.myColor == "black" }.associateBy { it.key }
        val ready = analyses.filter { it.status == AnalysisStatus.READY }.associateBy { it.id }
        rows.asSequence().filter { it.analysisId in ready && it.gameKey in owners }
            .groupBy { it.gameKey to it.ply }.values.mapNotNull { choices ->
                // Match the existing moment trainer's source preference for this game and ply.
                val row = choices.firstOrNull { it.source == AnalysisSource.SHAH_ENGINE } ?: choices.first()
                val moment = TrainingMoment.from(row, owners[row.gameKey]) ?: return@mapNotNull null
                if (moment.playedSan == null || moment.position?.sideToMove != moment.mySide ||
                    moment.playedUci in moment.solutions || MajlisLogic.label(moment) !in mistakes
                ) return@mapNotNull null
                moment
            }.sortedWith(compareByDescending<TrainingMoment> { it.endTimeMs }.thenByDescending { it.loss }
                .thenBy { it.key.gameKey }.thenBy { it.key.ply })
    }.distinctUntilChanged()

    private fun ownMoments() = combine(ownTrainingMoments(), data.games.observeStudiedGames()) { moments, games ->
        val contexts = games.mapNotNull { game ->
            when (game.myColor) { "white" -> game.black; "black" -> game.white; else -> null }
        }.groupingBy { it.lowercase() }.eachCount()
        moments.map { moment ->
                CourseItem(CourseItemKind.MOMENT, moment.key.gameKey, ply = moment.key.ply, moveNumber = moment.moveNumber,
                    opponent = moment.opponent, theme = moment.pattern?.let(PatternKeys::puzzleTheme),
                    games = contexts[moment.opponent?.lowercase()])
            }
    }.distinctUntilChanged()

    private fun playablePuzzle(puzzle: PuzzleEntity): Boolean = runCatching {
        val moves = puzzle.moves.split(' ').filter(String::isNotBlank)
        moves.size >= 2 && Notation.walk(Position.fromFen(puzzle.fen), moves).size == moves.size
    }.getOrDefault(false)

    companion object {
        private const val KEY = "personal_course_v1"
        private const val DESIGN_KEY = "personal_course_ai_design_v1"
        private const val LAST_OPENED = "personal_course_last_opened_v1"
        private val mistakes = setOf(MoveLabel.BLUNDER, MoveLabel.MISTAKE, MoveLabel.MISS)
    }
}
