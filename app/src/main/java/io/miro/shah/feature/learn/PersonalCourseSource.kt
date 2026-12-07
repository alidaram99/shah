package io.miro.shah.feature.learn

import io.miro.shah.core.chess.Notation
import io.miro.shah.core.chess.Position
import io.miro.shah.core.data.ShahData
import android.content.Context
import android.content.res.Configuration
import io.miro.shah.R
import io.miro.shah.core.coach.config.CoachSettings
import io.miro.shah.core.coach.course.CourseFact
import io.miro.shah.core.coach.course.CourseFactPack
import io.miro.shah.core.coach.course.DesignedCourse
import io.miro.shah.core.data.db.AnalysisSource
import io.miro.shah.core.data.db.AnalysisStatus
import io.miro.shah.core.data.db.KvEntity
import io.miro.shah.core.data.db.PuzzleEntity
import io.miro.shah.core.data.db.SnapshotKind
import io.miro.shah.core.data.db.transaction
import io.miro.shah.core.data.learning.PatternKeys
import io.miro.shah.core.data.profile.ProfileAggregates
import io.miro.shah.feature.majlis.MajlisLogic
import io.miro.shah.feature.puzzles.PuzzleThemes
import io.miro.shah.feature.progress.ProgressSource
import io.miro.shah.feature.review.MoveLabel
import io.miro.shah.feature.today.TrainingMoment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlinx.serialization.json.Json

internal class PersonalCourseSource(
    private val data: ShahData,
    private val catalogSource: CourseRepository,
    private val progress: ProgressSource,
    private val context: Context,
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val store get() = data.db.sync()

    suspend fun remember(item: CourseItem) = data.db.transaction {
        val visits = CourseVisits.read(store.get(LAST_OPENED)).visit(item)
        store.put(KvEntity(LAST_OPENED, json.encodeToString(CourseVisits.serializer(), visits)))
    }

    fun observe() = flow {
        val catalog = catalogSource.catalog()
        var previous = store.get(KEY)?.let { runCatching { json.decodeFromString<PersonalPlan>(it) }.getOrNull() }
        val own = ownMoments()
        val lessonsById = verifiedCourseLessons(catalog).associateBy { it.id }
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
        combine(evidence, own, results, store.observe(LAST_OPENED), observeDesign()) {
                (focus, rating), (playableMoments, rulesMoments), (done, lessonStarts, attempts), visitRecord, saved ->
            val visits = CourseVisits.read(visitRecord)
            val started = lessonStarts + visits.opened
            val target = ProfileAggregates.puzzleRating(attempts, rating, data.puzzles.attemptedDeviations()::get).let { (it / 100) * 100 }
            val (design, puzzleRows) = saved
            if (design != null) {
                val momentsByKey = playableMoments.associateBy { it.key }
                val puzzlesById = puzzleRows.associateBy { it.id }
                val unavailable = mutableSetOf<String>()
                val items = design.items.map { item ->
                    val resolved = when (item.kind) {
                        CourseItemKind.LESSON -> lessonsById[item.ref]?.let { item.copy(title = it.title) }
                        CourseItemKind.MOMENT -> momentsByKey[item.key]
                        CourseItemKind.PUZZLE -> puzzlesById[item.ref]?.takeIf(::playablePuzzle)?.let { puzzle ->
                            item.copy(theme = item.theme ?: puzzle.themes.substringBefore(' '), rating = puzzle.rating)
                        }
                    }
                    resolved ?: item.also { unavailable += it.key }
                }
                return@combine PersonalCourse(PersonalPlan(focus.starter, items, target, focus.theme), done, started,
                    lastOpened = visits.last, design = design.design, unavailable = unavailable)
            }
            val lessons = focus.written(catalog, rating, done)
            val ranked = rulesMoments.filter { it.key !in done }.sortedWith(compareBy<CourseItem>(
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
                        CourseItemKind.MOMENT -> if (rulesMoments.any { it.key == row.key }) add(row.key)
                        CourseItemKind.PUZZLE -> if (data.puzzles.get(row.ref)?.let(::playablePuzzle) == true) add(row.key)
                    }
                }
            }
            val fresh = PersonalPlan(focus.starter, lessons + selected + puzzles, target, focus.theme)
            val rulesStarted = lessonStarts + listOfNotNull(visits.last)
            val revised = refreshCourse(base, fresh, done, rulesStarted, available)
            if (revised != base) {
                store.put(KvEntity(KEY, json.encodeToString(PersonalPlan.serializer(), revised)))
                previous = revised
            }
            PersonalCourse(revised, done, rulesStarted, lastOpened = visits.last)
        }.distinctUntilChanged().collect { emit(it) }
    }.flowOn(Dispatchers.Default)

    /** The proposal pool comes from the catalog and training data, regardless of the current course. */
    suspend fun factPack(course: PersonalCourse, settings: CoachSettings): PersonalCoursePool = withContext(Dispatchers.Default) {
        val catalog = catalogSource.catalog()
        val summary = data.profile.observeSummary().first()
        val ratings = data.db.profile().observe(SnapshotKind.CHESSCOM_RATING).first()
        val rating = ratings.lastOrNull { it.timeClass == "rapid" }?.rating ?: ratings.lastOrNull()?.rating
        val skillProfile = progress.profile.first()
        val lessonProgress = data.lessons.observe().first()
        val puzzleAttempts = data.puzzles.observeAttempts().first()
        val target = course.plan.target
        val themes = coursePuzzleThemes(skillProfile.skills, summary.patterns, course.plan.theme)
        val profile = buildMap {
            rating?.let { put("player_rating", it.toString()) }
            put("puzzle_target", target.toString())
            put("analysed_games", summary.analysedGames.toString())
            put("games", summary.games.toString())
            put("completed_lessons", lessonProgress.values.count { it.done }.toString())
            put("solved_puzzles", puzzleAttempts.count { it.solved }.toString())
        }
        val facts = buildList {
            add(CourseFact("f1", "profile", profile))
            skillProfile.skills.sortedWith(compareBy({ it.score == null }, { it.score })).take(16).forEachIndexed { index, skill ->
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
            verifiedCourseLessons(catalog).mapTo(this) { it.courseOption(catalog, settings.language, course.done, course.started) }
            // A game position needs the separate game-history opt-in. Usernames are unnecessary for course design.
            if (settings.sharing.gameHistory) {
                val moments = ownTrainingMoments().first().filter(::isTrainingMistake)
                selectCourseMoments(moments, themes, course.done).mapTo(this) {
                    it.courseOption(resources.getString(R.string.personal_course_moment, it.moveNumber), course.done, course.started)
                }
            }
            val offered = mutableSetOf<String>()
            for (theme in themes) {
                val label = resources.getString(requireNotNull(PuzzleThemes.nameRes(theme)))
                val title = resources.getString(R.string.personal_course_candidate_puzzle, label)
                val batch = data.puzzles.training(theme, (target - 250).coerceAtLeast(0), target + 250, target, 20)
                addAll(batch.asSequence().filter { it.id !in offered }.mapNotNull {
                    it.courseOption(theme, title, course.done, course.started)
                }.take(PUZZLES_PER_THEME).toList().onEach { offered += it.item.ref })
            }
        }
        PersonalCoursePool(CourseFactPack(profile, facts, options.map { it.candidate }),
            options.associate { it.candidate.id to it.item })
    }

    suspend fun persistDesign(design: DesignedCourse, pool: PersonalCoursePool) {
        val saved = SavedPersonalDesign.select(design, pool.items)
        store.put(KvEntity(DESIGN_KEY, json.encodeToString(SavedPersonalDesign.serializer(), saved)))
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun observeDesign() = store.observe(DESIGN_KEY).distinctUntilChanged().flatMapLatest { text ->
        val saved = text?.let(::decodePersonalDesign)
        val puzzleIds = saved?.items.orEmpty().filter { it.kind == CourseItemKind.PUZZLE }.map { it.ref }
        if (puzzleIds.isEmpty()) flowOf(saved to emptyList())
        else data.db.puzzles().observeByIds(puzzleIds).map { saved to it }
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
        private const val KEY = "personal_course_v1"
        private const val DESIGN_KEY = "personal_course_ai_design_v1"
        private const val LAST_OPENED = "personal_course_last_opened_v1"
        private val mistakes = setOf(MoveLabel.BLUNDER, MoveLabel.MISTAKE, MoveLabel.MISS)
    }
}
