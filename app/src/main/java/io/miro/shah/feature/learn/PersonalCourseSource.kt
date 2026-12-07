package io.miro.shah.feature.learn

import io.miro.shah.core.chess.Notation
import io.miro.shah.core.chess.Position
import io.miro.shah.core.data.ShahData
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
            PersonalCourse(revised, done, started, lastOpened = lastOpened)
        }.distinctUntilChanged().collect { emit(it) }
    }.flowOn(Dispatchers.Default)

    private fun ownMoments() = combine(
        data.games.observeStudiedGames(), data.db.analyses().observeAll(), data.db.analyses().observeAllMoments(),
    ) { games, analyses, rows ->
        val owners = games.filter { it.myColor == "white" || it.myColor == "black" }.associateBy { it.key }
        val ready = analyses.filter { it.status == AnalysisStatus.READY }.associateBy { it.id }
        val contexts = games.mapNotNull { game ->
            when (game.myColor) { "white" -> game.black; "black" -> game.white; else -> null }
        }.groupingBy { it.lowercase() }.eachCount()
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
            .map { moment ->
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
        private const val LAST_OPENED = "personal_course_last_opened_v1"
        private val mistakes = setOf(MoveLabel.BLUNDER, MoveLabel.MISTAKE, MoveLabel.MISS)
    }
}
