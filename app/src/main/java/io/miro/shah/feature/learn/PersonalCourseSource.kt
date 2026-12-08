package io.miro.shah.feature.learn

import android.content.Context
import android.content.res.Configuration
import io.miro.shah.R
import io.miro.shah.core.chess.Notation
import io.miro.shah.core.chess.Position
import io.miro.shah.core.coach.config.CoachSettings
import io.miro.shah.core.coach.course.CourseFact
import io.miro.shah.core.coach.course.CourseFactPack
import io.miro.shah.core.coach.course.DesignedCourse
import io.miro.shah.core.data.ShahData
import io.miro.shah.core.data.db.AnalysisSource
import io.miro.shah.core.data.db.AnalysisStatus
import io.miro.shah.core.data.db.KvEntity
import io.miro.shah.core.data.db.MomentAttemptEntity
import io.miro.shah.core.data.db.PuzzleAttemptEntity
import io.miro.shah.core.data.db.PuzzleEntity
import io.miro.shah.core.data.db.SnapshotKind
import io.miro.shah.core.data.db.transaction
import io.miro.shah.core.data.learning.LessonProgress
import io.miro.shah.core.data.learning.PatternKeys
import io.miro.shah.core.data.profile.ProfileAggregates
import io.miro.shah.core.data.profile.ProfileSummary
import io.miro.shah.core.data.profile.SkillEstimate
import io.miro.shah.feature.majlis.MajlisLogic
import io.miro.shah.feature.progress.ProgressSource
import io.miro.shah.feature.puzzles.PuzzleThemes
import io.miro.shah.feature.review.MoveLabel
import io.miro.shah.feature.today.TrainingMoment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.util.Locale

internal class PersonalCourseSource(
    private val data: ShahData,
    private val catalogSource: CourseRepository,
    private val progress: ProgressSource,
    private val context: Context,
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val store get() = data.db.sync()

    private suspend fun write(series: CourseSeries) =
        store.put(KvEntity(SERIES, json.encodeToString(CourseSeries.serializer(), series)))

    private suspend fun read() = store.get(SERIES)?.let { json.decodeFromString<CourseSeries>(it) }

    suspend fun remember(course: PersonalCourse, item: CourseItem) = data.db.transaction {
        val series = read() ?: return@transaction
        val active = series.active
        if (active.samePlan(course) && course.state(item) == CourseItemState.CURRENT) {
            write(series.copy(active = active.copy(visits = active.visits.visit(item))))
        }
    }

    suspend fun refreshed(course: PersonalCourse) = course.copy(done = currentResults().done)

    suspend fun canDesign(course: PersonalCourse): Boolean =
        read()?.active?.samePlan(course) == true && refreshed(course).complete == course.complete

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    fun observe() = flow {
        val catalog = catalogSource.catalog()
        val lessons = verifiedCourseLessons(catalog).associateBy { it.id }
        val existing = read() ?: initialize(catalog)
        val moments = ownMoments()
        val chosen = store.observe(SERIES).distinctUntilChanged().flatMapLatest { record ->
            val editions = record?.let { json.decodeFromString<CourseSeries>(it) } ?: existing
            val ids = (listOf(editions.active) + editions.history).flatMap { it.plan.items }
                .filter { it.kind == CourseItemKind.PUZZLE }.map { it.ref }.distinct()
            // Keep queries below SQLite's parameter limit even for a long course history.
            val chunks = ids.chunked(500).map(data.db.puzzles()::observeByIds)
            val rows = if (chunks.isEmpty()) flowOf(emptyList()) else combine(chunks) { it.flatMap { batch -> batch } }
            combine(moments, rows) { (playable, _), puzzles ->
                ResolvedSeries(editions, playable.associateBy { it.key }, puzzles.filter(::playablePuzzle).associateBy { it.id })
            }
        }
        combine(chosen, results()) { resolved, results ->
            val editions = resolved.series
            val own = ShahLessonPorts(data, catalogSource).ownPositions()
            val active = resolved.resolve(editions.active, lessons, catalog, own, results)
            val history = editions.history.asReversed().map { resolved.resolve(it, lessons, catalog, own, results, archived = true) }
            PersonalLearning(active, history)
        }.distinctUntilChanged().collect { emit(it) }
    }.flowOn(Dispatchers.Default)

    private suspend fun initialize(catalog: Catalog): CourseSeries {
        val rules = store.get(LEGACY_PLAN)?.let { runCatching { json.decodeFromString<PersonalPlan>(it) }.getOrNull() }
        val saved = store.get(LEGACY_DESIGN)?.let(::decodePersonalDesign)
        val visits = CourseVisits.read(store.get(LEGACY_VISITS))
        val (_, rating, focus, target, _) = evidence()
        val fallback = if (rules == null && saved == null) {
            val mastered = currentResults().done
            val moments = ownMoments().first().second.filter { it.key !in mastered }
                .sortedWith(compareBy({ it.theme != focus.theme }, { -(it.games ?: 0) }))
                .distinctBy { it.ref }.take(2)
            val puzzles = data.puzzles.training(focus.theme, (target - 200).coerceAtLeast(0), target + 200, target, 12)
                .mapNotNull { puzzleChoice(it, focus.theme, mastered) }.take(2)
                .map { (puzzle, theme) -> CourseItem(CourseItemKind.PUZZLE, puzzle.id, theme = theme, rating = puzzle.rating) }
            PersonalPlan(focus.starter, focus.written(catalog, rating, mastered) + moments + puzzles, target, focus.theme)
        } else PersonalPlan(focus.starter, emptyList(), target, focus.theme)
        val imported = importPersonalCourse(rules, saved, visits, fallback)
        val plan = imported.active.plan.let { plan ->
            plan.copy(items = plan.items.map { item ->
                if (item.kind == CourseItemKind.PUZZLE) data.puzzles.get(item.ref)?.let { item.copy(rating = it.rating) } ?: item else item
            })
        }
        return data.db.transaction {
            read() ?: imported.copy(active = imported.active.copy(plan = plan, level = courseLevel(plan))).also { write(it) }
        }
    }

    /** Both the offline path and the AI select from the same verified, unmastered successor material. */
    suspend fun successor(base: PersonalCourse, settings: CoachSettings?): SuccessorOptions? = withContext(Dispatchers.Default) {
        val series = requireNotNull(read())
        if (!series.active.samePlan(base) || !base.complete) return@withContext null
        val evidence = evidence()
        val completed = currentResults()
        val excluded = completed.done + series.previousItems + base.plan.items.map { it.key }
        val target = nextCourseTarget(base.level, evidence.target)
        val minimum = base.level + 1
        val catalog = catalogSource.catalog()
        val themes = (completed.practiceThemes(base) + evidence.themes).distinct().take(5)
        val offered = mutableSetOf<String>()
        val puzzles = buildList {
            for (theme in themes) {
                val rows = data.puzzles.training(theme, minimum, target + 250, target, 32)
                addAll(rows.asSequence().filter { it.id !in offered }.mapNotNull { puzzle ->
                    puzzleChoice(puzzle, theme, excluded)
                }.take(PUZZLES_PER_THEME).toList().onEach { offered += it.first.id })
            }
            if (isEmpty()) {
                data.puzzles.training(null, minimum, Int.MAX_VALUE, target, 64).mapNotNull { puzzle ->
                    val theme = puzzle.themes.split(' ').firstOrNull { it in PuzzleThemes.known } ?: "fork"
                    puzzleChoice(puzzle, theme, excluded)
                }.take(PUZZLES_PER_THEME).let { addAll(it) }
            }
        }
        if (puzzles.isEmpty()) return@withContext null
        val written = evidence.focus.written(catalog, maxOf(evidence.rating ?: 0, target), excluded, preferLevel = true)
        val moments = ownTrainingMoments().first().filter { isTrainingMistake(it) && it.courseItem().key !in excluded }
        val selected = selectCourseMoments(moments, themes, excluded)
        val compact = written + selected.take(1).map { it.courseItem() } + puzzles.take(2).map { (puzzle, theme) ->
            CourseItem(CourseItemKind.PUZZLE, puzzle.id, theme = theme, rating = puzzle.rating)
        }
        val rules = PersonalPlan(false, compact, target, evidence.focus.theme)
        val pool = settings?.let { config ->
            val offeredLessons = verifiedCourseLessons(catalog).filter { lesson ->
                val item = CourseItem(CourseItemKind.LESSON, lesson.id)
                item.key !in excluded && (lesson.id.startsWith("OL.") ||
                    catalog.map.stages.indexOf(catalog.stageOf(lesson.courseId)) >= ((target - 600) / 300).coerceIn(0, 4))
            }
            // Fall back to the closest verified written material when a curriculum band is still being authored.
            val writtenOptions = (offeredLessons + written.mapNotNull { catalog.lesson(it.ref) }).distinctBy { it.id }
            buildPool(base, config, evidence, target, writtenOptions, selected, puzzles, completed, advancing = true)
        }
        SuccessorOptions(rules, pool)
    }

    private fun puzzleChoice(puzzle: PuzzleEntity, theme: String, excluded: Set<String>): Pair<PuzzleEntity, String>? =
        (puzzle to theme).takeIf { CourseItem(CourseItemKind.PUZZLE, puzzle.id).key !in excluded && playablePuzzle(puzzle) }

    suspend fun factPack(course: PersonalCourse, settings: CoachSettings): PersonalCoursePool = withContext(Dispatchers.Default) {
        val facts = evidence()
        val target = course.plan.target
        val series = requireNotNull(read())
        val results = currentResults()
        val excluded = if (series.history.isEmpty()) emptySet() else series.previousItems + results.done
        val eligibleLessons = verifiedCourseLessons(catalogSource.catalog())
            .filter { CourseItem(CourseItemKind.LESSON, it.id).key !in excluded }
        val moments = ownTrainingMoments().first().filter { isTrainingMistake(it) && it.courseItem().key !in excluded }
        val offered = mutableSetOf<String>()
        val minimum = maxOf((target - 250).coerceAtLeast(0), (series.history.lastOrNull()?.level ?: -1) + 1)
        val puzzles = buildList {
            for (theme in facts.themes) {
                val rows = data.puzzles.training(theme, minimum, maxOf(target + 250, minimum), target, 24)
                addAll(rows.asSequence().filter { it.id !in offered }.mapNotNull { puzzle ->
                    puzzleChoice(puzzle, theme, excluded)
                }.take(PUZZLES_PER_THEME).toList().onEach { offered += it.first.id })
            }
        }
        buildPool(course, settings, facts, target, eligibleLessons, selectCourseMoments(moments, facts.themes, results.done),
            puzzles, results, advancing = false, harder = series.history.isNotEmpty())
    }

    private suspend fun buildPool(
        course: PersonalCourse, settings: CoachSettings, evidence: Evidence, target: Int,
        lessons: List<Lesson>, moments: List<TrainingMoment>, puzzles: List<Pair<PuzzleEntity, String>>,
        results: Results, advancing: Boolean, harder: Boolean = advancing,
    ): PersonalCoursePool {
        val catalog = catalogSource.catalog()
        val summary = evidence.summary
        val profile = buildMap {
            evidence.rating?.let { put("player_rating", it.toString()) }
            put("puzzle_target", target.toString())
            put("analysed_games", summary.analysedGames.toString())
            put("games", summary.games.toString())
            put("completed_lessons", results.lessons.values.count { it.done }.toString())
            put("solved_puzzles", results.puzzles.count { it.solved }.toString())
        }
        val facts = buildList {
            add(CourseFact("f1", "profile", profile))
            if (advancing) {
                val keys = course.plan.items.map { it.key }.toSet()
                val puzzleRuns = results.puzzles.filter { CourseItem(CourseItemKind.PUZZLE, it.puzzleId).key in keys }
                val gameRuns = results.moments.filter { CourseItem(CourseItemKind.MOMENT, it.gameKey, ply = it.ply).key in keys }
                val lessonsDone = course.plan.items.filter { it.kind == CourseItemKind.LESSON }.mapNotNull { results.lessons[it.ref] }
                add(CourseFact("previous_course", "completed_course", mapOf(
                    "number" to course.number.toString(), "level" to course.level.toString(), "theme" to course.plan.theme,
                    "completed_items" to course.completedCount.toString(), "available_items" to course.total.toString(),
                    "written_lessons" to lessonsDone.count { it.done }.toString(),
                    "graded_steps" to lessonsDone.sumOf { it.credits.size }.toString(),
                    "full_credit_steps" to lessonsDone.sumOf { row -> row.credits.values.count { it >= 1.0 } }.toString(),
                    "puzzle_misses" to puzzleRuns.count { !it.solved }.toString(),
                    "puzzles_solved_with_hints" to puzzleRuns.count { it.solved && it.hintUsed }.toString(),
                    "game_positions_found" to gameRuns.count { it.found }.toString(),
                    "game_positions_revealed" to gameRuns.count { it.revealed }.toString(),
                )))
            }
            evidence.skills.sortedWith(compareBy({ it.score == null }, { it.score })).take(16).forEachIndexed { index, skill ->
                add(CourseFact("skill_$index", "skill", buildMap {
                    put("kind", skill.key.kind.name)
                    put("id", skill.key.id)
                    put("status", skill.status.name)
                    skill.score?.let { put("score", it.toString()) }
                    put("samples", skill.evidence.values.sumOf { it.count }.toString())
                }))
            }
            summary.patterns.take(6).forEachIndexed { index, pattern ->
                add(CourseFact("pattern_$index", "recurring_pattern", mapOf(
                    "pattern" to pattern.pattern, "occurrences" to pattern.count.toString(), "games" to pattern.games.toString(),
                )))
            }
            (summary.openingsWhite + summary.openingsBlack).distinctBy { it.color to it.name }.take(6)
                .forEachIndexed { index, opening ->
                    add(CourseFact("opening_$index", "opening", mapOf(
                        "color" to opening.color, "name" to opening.name, "games" to opening.games.toString(), "score" to opening.score.toString(),
                    )))
                }
        }
        val resources = context.createConfigurationContext(Configuration(context.resources.configuration).apply {
            setLocale(Locale.forLanguageTag(settings.language.tag))
        }).resources
        val options = buildList {
            lessons.mapTo(this) { it.courseOption(catalog, settings.language, results.done, course.started) }
            // Board positions from your games require the separate game-history opt-in.
            if (settings.sharing.gameHistory) {
                moments.mapTo(this) {
                    it.courseOption(resources.getString(R.string.personal_course_moment, it.moveNumber), results.done, course.started)
                }
            }
            puzzles.mapNotNullTo(this) { (puzzle, theme) ->
                val label = resources.getString(requireNotNull(PuzzleThemes.nameRes(theme)))
                puzzle.courseOption(theme, resources.getString(R.string.personal_course_candidate_puzzle, label), results.done, course.started)
            }
        }
        return PersonalCoursePool(CourseFactPack(profile, facts, options.map { it.candidate }, requireRatedPuzzle = harder),
            options.associate { it.candidate.id to it.item })
    }

    suspend fun persistDesign(base: PersonalCourse, design: DesignedCourse, pool: PersonalCoursePool) = data.db.transaction {
        val series = requireNotNull(read())
        val active = series.active
        check(active.samePlan(base) && !base.complete)
        val done = currentResults().done
        val available = active.plan.items.filterNot { it.key in base.unavailable }
        check(available.isEmpty() || available.any { it.key !in done })
        val selected = SavedPersonalDesign.select(design, pool.items)
        check(series.history.isEmpty() || selected.items.none { it.key in done })
        val plan = active.plan.copy(items = selected.items)
        write(series.copy(active = active.copy(plan = plan, level = maxOf(active.level, courseLevel(plan)), design = design)))
    }

    suspend fun persistSuccessor(base: PersonalCourse, options: SuccessorOptions, design: DesignedCourse?) = data.db.transaction {
        val series = requireNotNull(read())
        val done = currentResults().done
        val selection = design?.let { SavedPersonalDesign.select(it, requireNotNull(options.pool).items) }
            ?.takeIf { it.items.none { item -> item.key in done } }
        val plan = options.rules.copy(items = selection?.items ?: options.rules.items.filterNot { it.key in done })
        val level = plan.items.filter { it.kind == CourseItemKind.PUZZLE }.mapNotNull { it.rating }.maxOrNull() ?: 0
        val edition = CourseEdition(base.number + 1, level, plan, selection?.design)
        write(series.advance(base.copy(done = done), edition))
    }

    private suspend fun evidence(): Evidence {
        val skills = progress.profile.first()
        val summary = data.profile.observeSummary().first()
        val ratings = data.db.profile().observe(SnapshotKind.CHESSCOM_RATING).first()
        val rating = ratings.lastOrNull { it.timeClass == "rapid" }?.rating ?: ratings.lastOrNull()?.rating
        val pattern = summary.patterns.firstOrNull { it.games >= 2 && PatternKeys.puzzleTheme(it.pattern) != null }
        val focus = CourseFocus(skills.focus, pattern, "fork")
        val target = ProfileAggregates.puzzleRating(data.db.puzzles().attempts(), rating, data.puzzles.attemptedDeviations()::get)
            .let { (it / 100) * 100 }
        return Evidence(skills.skills, rating, focus, target, summary)
    }

    private fun results() = combine(data.lessons.observe(), data.profile.observeMomentAttempts(), data.puzzles.observeAttempts(), ::Results)

    private suspend fun currentResults() = Results(data.lessons.all(), data.db.training().all(), data.db.puzzles().attempts())

    private data class Evidence(
        val skills: List<SkillEstimate>,
        val rating: Int?,
        val focus: CourseFocus,
        val target: Int,
        val summary: ProfileSummary,
    ) {
        val themes get() = coursePuzzleThemes(skills, summary.patterns, focus.theme)
    }

    private data class Results(
        val lessons: Map<String, LessonProgress>, val moments: List<MomentAttemptEntity>, val puzzles: List<PuzzleAttemptEntity>,
    ) {
        val done = buildSet {
            lessons.values.filter { it.done }.forEach { add(CourseItem(CourseItemKind.LESSON, it.lessonId).key) }
            moments.filter { it.found || it.revealed }.forEach { add(CourseItem(CourseItemKind.MOMENT, it.gameKey, ply = it.ply).key) }
            puzzles.filter { it.solved }.forEach { add(CourseItem(CourseItemKind.PUZZLE, it.puzzleId).key) }
        }

        fun practiceThemes(course: PersonalCourse): List<String> {
            val coursePuzzles = course.plan.items.filter { it.kind == CourseItemKind.PUZZLE }.associateBy { it.ref }
            return puzzles.asReversed().asSequence().filter { !it.solved || it.hintUsed }
                .mapNotNull { attempt -> coursePuzzles[attempt.puzzleId]?.theme }
                .filter { it in PuzzleThemes.known && it != "short" }.distinct().take(5).toList()
        }
    }

    private class ResolvedSeries(
        val series: CourseSeries, val moments: Map<String, CourseItem>, val puzzles: Map<String, PuzzleEntity>,
    ) {
        fun resolve(
            edition: CourseEdition, lessons: Map<String, Lesson>, catalog: Catalog,
            own: List<OwnPosition>, results: Results, archived: Boolean = false,
        ): PersonalCourse {
            val unavailable = mutableSetOf<String>()
            val stages = mutableMapOf<String, List<String>>()
            val items = edition.plan.items.map { item ->
                val resolved = when (item.kind) {
                    CourseItemKind.LESSON -> lessons[item.ref]?.let { lesson ->
                        val number = catalog.mapCourse(lesson.courseId)?.lessons?.indexOfFirst { it.id == lesson.id }?.plus(1) ?: 1
                        val ownStage = OwnSteps.pick(lesson, own, number)?.let { CourseStage.OWN_POSITION }
                        stages[item.key] = catalog.playSteps(lesson).map { it.step.type } + listOfNotNull(ownStage)
                        item.copy(title = lesson.title)
                    }
                    CourseItemKind.MOMENT -> moments[item.key]?.let {
                        stages[item.key] = listOf(CourseStage.OWN_POSITION)
                        it
                    }
                    CourseItemKind.PUZZLE -> puzzles[item.ref]?.let {
                        stages[item.key] = listOf(CourseStage.PUZZLE)
                        item.copy(theme = item.theme ?: it.themes.substringBefore(' '), rating = it.rating)
                    }
                }
                resolved ?: item.also { unavailable += it.key }
            }
            // Only your current course has a resume pointer. A replay in history leaves it alone.
            val done = if (archived) edition.completed else results.done
            val started = edition.visits.opened + items.filter {
                it.kind == CourseItemKind.LESSON && results.lessons[it.ref]?.started == true
            }.map { it.key }
            return PersonalCourse(
                plan = edition.plan.copy(items = items), done = done, started = started,
                lastOpened = edition.visits.last, design = edition.design, unavailable = unavailable,
                number = edition.number, level = edition.level, stages = stages,
                lessonProgress = results.lessons, archived = archived,
            )
        }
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
                moment.takeIf { it.position?.sideToMove == it.mySide }
            }.sortedWith(compareByDescending<TrainingMoment> { it.endTimeMs }.thenByDescending { it.loss }
                .thenBy { it.key.gameKey }.thenBy { it.key.ply })
    }.distinctUntilChanged()

    private fun ownMoments() = combine(ownTrainingMoments(), data.games.observeStudiedGames()) { moments, games ->
        val contexts = games.mapNotNull { game ->
            when (game.myColor) { "white" -> game.black; "black" -> game.white; else -> null }
        }.groupingBy { it.lowercase() }.eachCount()
        moments.map { it.courseItem() } to moments.filter(::isTrainingMistake).map { moment ->
            moment.courseItem().copy(games = contexts[moment.opponent?.lowercase()])
        }
    }.distinctUntilChanged()

    private fun isTrainingMistake(moment: TrainingMoment): Boolean =
        moment.playedUci != null && moment.playedUci !in moment.solutions && MajlisLogic.label(moment) in mistakes

    private fun playablePuzzle(puzzle: PuzzleEntity): Boolean = runCatching {
        val moves = puzzle.moves.split(' ').filter(String::isNotBlank)
        moves.size >= 2 && Notation.walk(Position.fromFen(puzzle.fen), moves).size == moves.size
    }.getOrDefault(false)


    companion object {
        internal const val SERIES = "personal_course_series_v2"
        private const val LEGACY_PLAN = "personal_course_v1"
        private const val LEGACY_DESIGN = "personal_course_ai_design_v1"
        private const val LEGACY_VISITS = "personal_course_last_opened_v1"
        private val mistakes = setOf(MoveLabel.BLUNDER, MoveLabel.MISTAKE, MoveLabel.MISS)
    }
}

internal object CourseStage {
    const val OWN_POSITION = "own_position"
    const val PUZZLE = "puzzle"
}

internal data class SuccessorOptions(val rules: PersonalPlan, val pool: PersonalCoursePool?)
