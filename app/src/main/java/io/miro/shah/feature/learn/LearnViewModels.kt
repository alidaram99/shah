package io.miro.shah.feature.learn

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.miro.shah.core.data.ShahData
import io.miro.shah.core.data.db.CardKind
import io.miro.shah.core.data.db.Rating
import io.miro.shah.core.data.db.ReviewSource
import io.miro.shah.core.data.db.RecurrenceEventEntity
import io.miro.shah.core.data.learning.LessonProgress
import io.miro.shah.core.data.learning.PatternKeys
import io.miro.shah.core.data.profile.ProfileAggregates
import io.miro.shah.core.designsystem.ltrIsolate
import io.miro.shah.core.engine.Engine
import io.miro.shah.feature.majlis.MajlisLogic
import io.miro.shah.feature.review.MoveLabel
import io.miro.shah.feature.today.EngineMoveJudge
import io.miro.shah.feature.today.TrainingMoment
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** What the ladder reads. */
interface LadderPorts {
    suspend fun catalog(): Catalog
    fun progress(): Flow<Map<String, LessonProgress>>
    fun recurrences(): Flow<List<RecurrenceEventEntity>>
    /** Weaknesses worst first: pattern key to number of games. */
    fun weaknesses(): Flow<List<Pair<String, Int>>>
}

sealed interface LadderState {
    data object Loading : LadderState
    data object Failed : LadderState
    /** The build has no course map or no course at all. */
    data object Empty : LadderState
    data class Ready(val ladder: LadderUi) : LadderState
}

class LearnViewModel(private val ports: LadderPorts) : ViewModel() {
    private val _state = MutableStateFlow<LadderState>(LadderState.Loading)
    val state: StateFlow<LadderState> = _state.asStateFlow()
    private val choice = MutableStateFlow<Pair<String?, String?>>(null to null)
    private var job: Job? = null

    init { retry() }

    fun retry() {
        job?.cancel()
        _state.value = LadderState.Loading
        job = viewModelScope.launch {
            try {
                val catalog = ports.catalog()
                if (catalog.courses.isEmpty() && catalog.broken.isEmpty()) {
                    _state.value = LadderState.Empty
                    return@launch
                }
                combine(ports.progress(), ports.recurrences(), ports.weaknesses(), choice) { progress, recurrences, weaknesses, (stage, course) ->
                    LadderState.Ready(LearnModel.build(catalog, progress, recurrences, weaknesses, stage, course)) as LadderState
                }.catch { emit(LadderState.Failed) }.collect { _state.value = it }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _state.value = LadderState.Failed
            }
        }
    }

    fun selectStage(id: String) { choice.value = id to null }

    fun selectCourse(stageId: String, courseId: String) { choice.value = stageId to courseId }

    companion object {
        fun factory(data: ShahData, courses: CourseRepository): ViewModelProvider.Factory = viewModelFactory {
            initializer { LearnViewModel(ShahLadderPorts(data, courses)) }
        }
    }
}

class ShahLadderPorts(private val data: ShahData, private val courses: CourseRepository) : LadderPorts {
    override suspend fun catalog(): Catalog = courses.catalog()
    override fun progress(): Flow<Map<String, LessonProgress>> = data.lessons.observe()
    override fun recurrences(): Flow<List<RecurrenceEventEntity>> = data.playerModel.observeRecurrences()
    override fun weaknesses(): Flow<List<Pair<String, Int>>> =
        data.playerModel.observeModel(dueLimit = 0).map { m -> m.weaknesses.take(5).map { it.key to it.games } }
}

class ShahLessonPorts(private val data: ShahData, private val courses: CourseRepository) : LessonPorts {
    override suspend fun catalog(): Catalog = courses.catalog()
    override suspend fun progress(lessonId: String): LessonProgress? = data.lessons.get(lessonId)
    override suspend fun allProgress(): Map<String, LessonProgress> = data.lessons.all()
    override suspend fun save(lessonId: String, change: (LessonProgress) -> LessonProgress) {
        data.lessons.update(lessonId, change)
    }

    override suspend fun grade(ref: String, pattern: String?, rating: Rating) {
        val card = data.reviews.ensureCard(CardKind.LESSON, ref, pattern)
        // Replaying a lesson must not push a card further away than a real review would: only grade it when it is new or
        // due, or when he got it wrong.
        if (card.reps == 0 || rating == Rating.AGAIN || card.due <= System.currentTimeMillis()) data.reviews.review(card.id, rating, source = ReviewSource.LESSON)
    }

    override suspend fun markTrained(pattern: String) {
        data.playerModel.markTrained(pattern)
    }

    override suspend fun ownPositions(): List<OwnPosition> {
        val studied = data.games.observeStudiedGames().first().associateBy { it.key }
        if (studied.isEmpty()) return emptyList()
        val shown = data.games.observeGameList().first().mapNotNull { it.shownAnalysis?.id }.toSet()
        return data.db.analyses().allMoments()
            .filter { it.analysisId in shown }
            .mapNotNull { row ->
                val game = studied[row.gameKey] ?: return@mapNotNull null
                if (row.side != null && game.myColor != null && row.side != game.myColor) return@mapNotNull null
                val m = TrainingMoment.from(row, game) ?: return@mapNotNull null
                if (m.position?.sideToMove != m.mySide) return@mapNotNull null
                // Only clear mistakes, so "find a better move" is true.
                if (MajlisLogic.label(m) !in CLEAR_MISTAKES) return@mapNotNull null
                val played = m.playedSan ?: return@mapNotNull null
                if (m.playedUci in m.solutions) return@mapNotNull null
                val patterns = buildSet {
                    m.pattern?.let(::add)
                    m.themes.forEach { add(ProfileAggregates.pattern(it)) }
                    if (m.moveNumber <= OPENING_MOVES) add(PatternKeys.OPENING_PHASE)
                }
                OwnPosition(m.key.gameKey, m.key.ply, m.fen, m.mySide, played, m.solutions, m.opponent, m.moveNumber, patterns, m.endTimeMs ?: 0L,
                    m.playedUci, m.line, m.facts.filterIsInstance<io.miro.shah.core.analysis.EngineFact>().firstOrNull(),
                    m.facts.filterIsInstance<io.miro.shah.core.analysis.PvCauseFact>()
                        .firstOrNull { it.role == io.miro.shah.core.analysis.Role.MISSED && it.line.uci.first() == m.bestUci })
            }
            .distinctBy { it.gameKey to it.ply }
    }

    private companion object {
        val CLEAR_MISTAKES = setOf(MoveLabel.BLUNDER, MoveLabel.MISTAKE, MoveLabel.MISS)
        const val OPENING_MOVES = 10
    }
}

fun lessonViewModelFactory(
    lessonId: String, data: ShahData, courses: CourseRepository, engine: Engine, replayFromStart: Boolean = false,
): ViewModelProvider.Factory = viewModelFactory {
    initializer {
        LessonViewModel(lessonId, ShahLessonPorts(data, courses), EngineMoveJudge(engine), StockfishPlayoutEngine(engine),
            formatSan = ::ltrIsolate, lab = EngineLessonLab(engine), replayFromStart = replayFromStart)
    }
}
