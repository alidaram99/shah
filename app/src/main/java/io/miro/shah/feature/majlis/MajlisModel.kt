package io.miro.shah.feature.majlis

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.miro.shah.core.analysis.EngineFact
import io.miro.shah.core.chess.Position
import io.miro.shah.core.coach.coachmode.MoveContext
import io.miro.shah.core.coach.coachmode.MoveExplainer
import io.miro.shah.core.coach.config.CoachSettings
import io.miro.shah.core.coach.template.TemplateCoach
import io.miro.shah.core.data.GameListItem
import io.miro.shah.core.data.ShahData
import io.miro.shah.core.data.db.AnalysisSource
import io.miro.shah.core.data.db.AnalysisStatus
import io.miro.shah.core.data.db.JobStatus
import io.miro.shah.core.data.learning.DailyMasterPlan
import io.miro.shah.core.data.learning.LearningDay
import io.miro.shah.core.data.learning.RecommendedMasterGame
import io.miro.shah.core.data.learning.NemesisMappings
import io.miro.shah.core.data.learning.NemesisSeal
import io.miro.shah.core.data.learning.NemesisState
import io.miro.shah.feature.learn.ContinueUi
import io.miro.shah.feature.learn.CourseRepository
import io.miro.shah.feature.learn.LearnModel
import io.miro.shah.feature.review.MoveLabel
import io.miro.shah.feature.review.ReviewBuilder
import io.miro.shah.feature.review.labelForLoss
import io.miro.shah.feature.review.toVerdict
import io.miro.shah.feature.today.AnalysisProgress
import io.miro.shah.feature.today.MomentKey
import io.miro.shah.feature.today.ShahTrainingRepository
import io.miro.shah.feature.today.TrainingMoment
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn

/*
 * «المجلس» — the home (BUILD-LIST P0 #6). Opens on the deciding moment of his latest analysed game, with Nadeem's
 * one-line reading of it, three replies (show me why / let me try / play from here), a "Nadeem suggests next" rail,
 * his recent games and the sync/update state. There are no counters, minutes, goals or streaks anywhere on it.
 */

enum class Outcome { WIN, LOSS, DRAW, UNKNOWN }

/** One of his games, as the home shows it (row or header). */
data class HomeGame(
    val key: String,
    val opponent: String?,
    val opponentRating: Int?,
    val outcome: Outcome,
    val timeControl: String?,
    val timeClass: String?,
    val endMs: Long?,
    val opening: String?,
    /** His accuracy (0–100) when an analysis is shown. */
    val accuracy: Double?,
    val analysed: Boolean,
)

/** The deciding moment of the latest game, ready to draw and to say. */
data class DecisiveMoment(
    val moment: TrainingMoment,
    /** Position after his move (what the board shows), or before it when the move is unknown. */
    val fenAfter: String,
    val label: MoveLabel?,
    /** Nadeem's short sentence from the verified facts (coach mode, depth 1). Null = only the template hook. */
    val nadeemShort: String?,
    /** The opponent's answer/threat (UCI) to draw as an arrow; the square it hits pulses. */
    val threatUci: String?,
    /** Squares the explanation is about (the piece in danger…). */
    val keySquares: List<String>,
) {
    val key: MomentKey get() = moment.key
    val moveNumber: Int get() = moment.moveNumber
}

/** A "Nadeem suggests next" tile. Each opens its place in one tap; none of them counts anything. */
sealed interface Suggestion {
    /** "Continue my course": the lesson resumes where he left it. */
    data class Course(val next: ContinueUi) : Suggestion
    /** The pattern that keeps coming back in his games (from the player model). */
    data class Pattern(val key: String, val games: Int) : Suggestion
    /** Another moment from his games for the trainer. */
    data class NextMoment(val moment: TrainingMoment) : Suggestion
    /** His spaced review positions; [due] = some are due now (no number shown). */
    data class Review(val due: Boolean) : Suggestion
    /** Puzzles on the idea he needs. */
    /** Top active Nemesis from the unified Nemesis model, with remaining power (3/3..1/3). */
    data class Nemesis(val state: NemesisState) : Suggestion
    /** Today's unstudied recommended historic/master game when coach guidance is enabled (R23). */
    data class MasterGamePick(val recommended: RecommendedMasterGame) : Suggestion
    data class Puzzles(val theme: String?) : Suggestion
    /** The analysis board. */
    data object Board : Suggestion
}

/** Primary one-tap action for a Nemesis tile in the Majlis rail (no caps, no streaks — R8). */
enum class NemesisRailAction { FACE_BOT, SOLVE_PUZZLE, VIEW_PATTERN }

sealed interface MajlisUi {
    data object Loading : MajlisUi
    data object Failed : MajlisUi
    /** No games yet: link Chess.com or add games. [linked] = an account is set (the first sync is on its way). */
    data class Welcome(val linked: Boolean, val syncing: Boolean, val course: ContinueUi? = null) : MajlisUi
    /** Games are here but none is analysed yet: the first-sync / first-analysis progress, on the board. */
    data class Preparing(val latest: HomeGame?, val progress: AnalysisProgress, val suggestions: List<Suggestion>) : MajlisUi
    data class Ready(
        val latest: HomeGame,
        /** Null = the latest game has no trainable mistake (a clean game). */
        val moment: DecisiveMoment?,
        val recent: List<HomeGame>,
        val suggestions: List<Suggestion>,
        val progress: AnalysisProgress,
    ) : MajlisUi
}

/** The top bar: Chess.com rating, sync state, update. */
data class MajlisTop(
    val username: String?,
    val rating: Int?,
    val lastSyncMs: Long?,
    /** A game arrived since he last opened the home ("● new game"). */
    val newGame: Boolean,
    val analysing: Boolean,
    val updateAvailable: Boolean,
)

/** What the home reads (fakes in JVM tests). */
interface MajlisPort {
    fun observeGames(): Flow<List<GameListItem>>
    fun observeStudiedKeys(): Flow<Set<String>>
    /** His trainable moments in [gameKey] (his side, a stored answer), from the shown analysis. */
    suspend fun moments(gameKey: String): List<TrainingMoment>
    fun observeUsername(): Flow<String?>
    fun observeRating(): Flow<Int?>
    fun observeLastSync(): Flow<Long?>
    fun observeSyncing(): Flow<Boolean>
    fun observeTopPattern(): Flow<Pair<String, Int>?>
    fun observeNextMoments(): Flow<List<TrainingMoment>>
    fun observeDueNow(): Flow<Boolean>
    fun observeHasCards(): Flow<Boolean>
    fun observePuzzleTheme(): Flow<String?>
    fun observeUpdateAvailable(): Flow<Boolean>
    /** The lesson to continue, null when there is none. */
    fun observeCourse(): Flow<ContinueUi?> = flowOf(null)
    /** Active and broken Nemeses from the unified Nemesis model. */
    fun observeNemeses(): Flow<List<NemesisState>> = flowOf(emptyList())
    /** Today's master-game plan, null when unavailable. */
    fun observeMasterGamePlan(): Flow<DailyMasterPlan?> = flowOf(null)
}

object MajlisLogic {
    const val RECENT = 3

    fun outcome(s: String?): Outcome = when (s) { "WIN" -> Outcome.WIN; "LOSS" -> Outcome.LOSS; "DRAW" -> Outcome.DRAW; else -> Outcome.UNKNOWN }

    fun game(item: GameListItem): HomeGame {
        val g = item.game
        // Single rule with Review, Games and Report: when myColor is null (e.g. PGN without username), white is treated as ME and black as the opponent.
        val header = ReviewBuilder.header(g)
        return HomeGame(
            key = g.key, opponent = header.opponent, opponentRating = header.opponentRating,
            outcome = outcome(g.myOutcome), timeControl = g.timeControl, timeClass = g.timeClass, endMs = g.endTimeMs ?: g.createdAt,
            opening = g.openingName, accuracy = item.shownAnalysis?.accuracyOwner ?: g.myAccuracy, analysed = item.shownAnalysis != null,
        )
    }

    fun progress(items: List<GameListItem>) = AnalysisProgress(
        games = items.size,
        analysed = items.count { it.shownAnalysis != null },
        running = items.count { it.job?.status == JobStatus.QUEUED || it.job?.status == JobStatus.RUNNING },
        failed = items.count { it.job?.status == JobStatus.FAILED },
    )

    /** His games newest first (studied games only: the example, bot games and published imports are left out). */
    fun studiedNewestFirst(items: List<GameListItem>, studied: Set<String>): List<GameListItem> =
        items.filter { it.game.key in studied }.sortedWith(compareByDescending<GameListItem> { it.game.endTimeMs ?: it.game.createdAt }.thenBy { it.game.key })

    /** The deciding moment: his costliest trainable mistake in the game (ties: the earlier one). */
    fun decisive(moments: List<TrainingMoment>): TrainingMoment? =
        moments.sortedWith(compareByDescending<TrainingMoment> { it.loss ?: 0.0 }.thenBy { it.key.ply }).firstOrNull()

    fun label(m: TrainingMoment): MoveLabel? =
        MoveLabel.entries.firstOrNull { it.name == m.moveClass?.uppercase() } ?: labelForLoss(m.loss)

    /** Coach-mode reading of the moment (the same explainer as Review), or null if it cannot be built. */
    fun decisiveMoment(m: TrainingMoment, coach: TemplateCoach): DecisiveMoment {
        val label = label(m)
        val played = m.playedUci
        val after = played?.let { runCatching { Position.fromFen(m.fen).play(it).fen }.getOrNull() } ?: m.fen
        val engine = m.facts.filterIsInstance<EngineFact>().firstOrNull()
        val explanation = if (played == null) null else runCatching {
            MoveExplainer(coach).explain(MoveContext(
                fenBefore = m.fen, uci = played, verdict = label?.toVerdict(), facts = m.facts,
                bestLine = m.line.ifEmpty { listOfNotNull(m.bestUci) }, winBest = engine?.winBest, winPlayed = engine?.winPlayed, you = m.mySide,
            ))
        }.getOrNull()
        val threat = explanation?.threatUci ?: engine?.reply?.uci?.firstOrNull()
        return DecisiveMoment(m, after, label, explanation?.short?.text?.let(::withoutVerdictPrefix)?.takeIf { line -> line.any(Char::isLetterOrDigit) }, threat,
            explanation?.keySquares.orEmpty())
    }

    /** "Blunder: This allows …" → "This allows …": the home already colours the move by its class. Moves (digits) stay. */
    fun withoutVerdictPrefix(text: String): String {
        val head = text.substringBefore(": ", "")
        // wave22: the verdict line goes on in lower case after the colon ("Blunder: you lose …"); it starts the card here.
        return if (head.isNotEmpty() && head.length <= 24 && head.none { it.isDigit() }) text.substringAfter(": ").trim().replaceFirstChar { it.uppercase() } else text.trim()
    }

    fun nemesisNextAction(state: NemesisState): NemesisRailAction = when {
        NemesisSeal.BOT_GAME !in state.earnedSeals -> NemesisRailAction.FACE_BOT
        NemesisSeal.PUZZLE !in state.earnedSeals &&
            (state.puzzleThemes.any { it.isNotBlank() } || NemesisMappings.puzzleThemesFor(state.patternKey).isNotEmpty()) ->
            NemesisRailAction.SOLVE_PUZZLE
        else -> NemesisRailAction.VIEW_PATTERN
    }

    fun suggestions(
        pattern: Pair<String, Int>?,
        next: List<TrainingMoment>,
        exclude: MomentKey?,
        dueNow: Boolean,
        hasCards: Boolean,
        theme: String?,
        course: ContinueUi? = null,
        nemesis: NemesisState? = null,
        masterGame: RecommendedMasterGame? = null,
    ): List<Suggestion> = buildList {
        // First in the rail, so it is one tap without scrolling.
        course?.let { add(Suggestion.Course(it)) }
        val activeNemesis = nemesis?.takeIf { !it.broken }
        activeNemesis?.let { add(Suggestion.Nemesis(it)) }
        pattern?.takeIf { it.first != activeNemesis?.patternKey }?.let { add(Suggestion.Pattern(it.first, it.second)) }
        masterGame?.takeIf { it.progress?.completed != true }?.let { add(Suggestion.MasterGamePick(it)) }
        next.firstOrNull { it.key != exclude }?.let { add(Suggestion.NextMoment(it)) }
        if (hasCards) add(Suggestion.Review(dueNow))
        add(Suggestion.Puzzles(theme))
        add(Suggestion.Board)
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class MajlisViewModel(
    private val port: MajlisPort,
    private val coach: () -> TemplateCoach,
) : ViewModel() {
    private val retry = MutableStateFlow(0)
    /** Game key the home last showed as latest ("● new game" when a newer one arrives). */
    private val seenLatest = MutableStateFlow<String?>(null)

    private val games = combine(port.observeGames(), port.observeStudiedKeys()) { items, studied -> items to studied }

    private val suggestionsInputs = combine(
        port.observeTopPattern(), port.observeNextMoments(), port.observeDueNow(), port.observeHasCards(), port.observePuzzleTheme(),
    ) { p, n, d, h, t -> SuggestionInputs(p, n, d, h, t) }
        // The home must not wait for the course files, and must not fail with them.
        .combine(port.observeCourse().onStart { emit(null) }.catch { e -> if (e is CancellationException) throw e; emit(null) }) { s, c ->
            s.copy(course = c)
        }
        .combine(port.observeNemeses().onStart { emit(emptyList()) }.catch { e -> if (e is CancellationException) throw e; emit(emptyList()) }) { s, list ->
            s.copy(nemesis = list.firstOrNull { !it.broken })
        }
        .combine(port.observeMasterGamePlan().onStart { emit(null) }.catch { e -> if (e is CancellationException) throw e; emit(null) }) { s, plan ->
            val pick = plan?.takeIf { it.coachGuided }?.recommended?.firstOrNull { it.progress?.completed != true }
            s.copy(masterGame = pick)
        }

    private data class SuggestionInputs(
        val pattern: Pair<String, Int>?, val next: List<TrainingMoment>, val due: Boolean, val hasCards: Boolean, val theme: String?,
        val course: ContinueUi? = null,
        val nemesis: NemesisState? = null,
        val masterGame: RecommendedMasterGame? = null,
    )

    val state: StateFlow<MajlisUi> = retry.flatMapLatest {
        combine(games, port.observeUsername(), port.observeSyncing(), suggestionsInputs) { g, user, syncing, sug -> Inputs(g.first, g.second, user, syncing, sug) }
            .distinctUntilChanged()
            .mapLatest { build(it) }
            .catch { e -> if (e is CancellationException) throw e; emit(MajlisUi.Failed) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), MajlisUi.Loading)

    val top: StateFlow<MajlisTop> = combine(
        combine(port.observeUsername(), port.observeRating(), port.observeLastSync(), port.observeSyncing()) { u, r, l, s -> listOf(u, r, l, s) },
        games, seenLatest, port.observeUpdateAvailable(),
    ) { a, g, seen, update ->
        val items = g.first
        val latest = MajlisLogic.studiedNewestFirst(items, g.second).firstOrNull()?.game?.key
        MajlisTop(
            username = a[0] as String?, rating = a[1] as Int?, lastSyncMs = a[2] as Long?,
            newGame = seen != null && latest != null && latest != seen,
            analysing = MajlisLogic.progress(items).running > 0 || a[3] == true,
            updateAvailable = update,
        )
    }.catch { e -> if (e is CancellationException) throw e }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), MajlisTop(null, null, null, false, false, false))

    private data class Inputs(
        val items: List<GameListItem>, val studied: Set<String>, val username: String?, val syncing: Boolean, val sug: SuggestionInputs,
    )

    private suspend fun build(i: Inputs): MajlisUi {
        val mine = MajlisLogic.studiedNewestFirst(i.items, i.studied)
        val progress = MajlisLogic.progress(i.items.filter { it.game.key in i.studied })
        if (mine.isEmpty()) return MajlisUi.Welcome(linked = !i.username.isNullOrBlank(), syncing = i.syncing, course = i.sug.course)
        val analysed = mine.firstOrNull { it.shownAnalysis != null }
        val sug = i.sug
        if (analysed == null) {
            return MajlisUi.Preparing(MajlisLogic.game(mine.first()), progress,
                MajlisLogic.suggestions(sug.pattern, sug.next, null, sug.due, sug.hasCards, sug.theme, sug.course, sug.nemesis, sug.masterGame))
        }
        val latest = MajlisLogic.game(analysed)
        if (seenLatest.value == null) seenLatest.value = latest.key
        val moment = MajlisLogic.decisive(runCatching { port.moments(latest.key) }.getOrDefault(emptyList()))
            ?.let { MajlisLogic.decisiveMoment(it, coach()) }
        return MajlisUi.Ready(
            latest = latest, moment = moment,
            recent = mine.take(MajlisLogic.RECENT).map(MajlisLogic::game),
            suggestions = MajlisLogic.suggestions(sug.pattern, sug.next, moment?.key, sug.due, sug.hasCards, sug.theme, sug.course, sug.nemesis, sug.masterGame),
            progress = progress,
        )
    }

    fun retry() { retry.value++ }

    /** The home was looked at: the current latest game is "seen" (clears the new-game chip). */
    fun markSeen() {
        val ready = state.value as? MajlisUi.Ready ?: return
        seenLatest.value = ready.latest.key
    }

    companion object {
        fun factory(
            data: ShahData, settings: () -> CoachSettings, updateAvailable: Flow<Boolean>, syncing: Flow<Boolean>, courses: CourseRepository,
        ): ViewModelProvider.Factory =
            viewModelFactory {
                initializer {
                    MajlisViewModel(ShahMajlisPort(data, updateAvailable, syncing, courses)) { settings().let { TemplateCoach(it.language, it.dialect) } }
                }
            }
    }
}

/** [MajlisPort] over `ShahData`. */
class ShahMajlisPort(
    private val data: ShahData,
    private val update: Flow<Boolean>,
    private val syncing: Flow<Boolean>,
    private val courses: CourseRepository? = null,
    private val clock: () -> Long = System::currentTimeMillis,
    private val zone: ZoneId = ZoneId.systemDefault(),
) : MajlisPort {
    private val training by lazy { ShahTrainingRepository(data) }

    override fun observeGames(): Flow<List<GameListItem>> = data.games.observeGameList()
    override fun observeStudiedKeys(): Flow<Set<String>> = data.games.observeStudiedGames().map { list -> list.mapTo(HashSet()) { it.key } }

    override suspend fun moments(gameKey: String): List<TrainingMoment> {
        val d = data.games.observeDetail(gameKey).first() ?: return emptyList()
        val ready = d.analyses.filter { it.status == AnalysisStatus.READY }.map { it.id }.toSet()
        val rows = d.momentsBySource[AnalysisSource.SHAH_ENGINE].orEmpty().filter { it.analysisId in ready }
            .ifEmpty { d.momentsBySource.values.flatten().filter { it.analysisId in ready } }
        return rows.groupBy { it.ply }.values.map { it.first() }
            .filter { it.side == null || it.side == d.game.myColor }
            .mapNotNull { TrainingMoment.from(it, d.game) }
    }

    override fun observeUsername(): Flow<String?> = data.account.observeUsername()
    override fun observeRating(): Flow<Int?> = data.profile.observeRatings("rapid").map { it.lastOrNull()?.rating }
    override fun observeLastSync(): Flow<Long?> = data.account.observeLastSync()
    override fun observeSyncing(): Flow<Boolean> = syncing

    override fun observeTopPattern(): Flow<Pair<String, Int>?> = data.playerModel.observeModel().map { m ->
        m.topWeakness?.let { it.key to it.games }
    }.distinctUntilChanged()

    override fun observeNextMoments(): Flow<List<TrainingMoment>> = training.observeCandidates(2)

    override fun observeDueNow(): Flow<Boolean> = data.reviews.observeCards().map { cards ->
        val by = maxOf(clock(), LearningDay.dayStart(LearningDay.date(clock(), zone).plusDays(1), zone) - 1)
        cards.any { !it.suspended && it.due <= by }
    }.distinctUntilChanged()

    override fun observeHasCards(): Flow<Boolean> = data.reviews.observeCards().map { c -> c.any { !it.suspended } }.distinctUntilChanged()
    override fun observePuzzleTheme(): Flow<String?> = data.profile.observePuzzleRecommendation().map { it.theme }.distinctUntilChanged()
    override fun observeUpdateAvailable(): Flow<Boolean> = update
    override fun observeNemeses(): Flow<List<NemesisState>> = data.nemeses.observeNemeses()
    override fun observeMasterGamePlan(): Flow<DailyMasterPlan?> = data.masterGames.observeDailyPlan()

    override fun observeCourse(): Flow<ContinueUi?> = flow {
        val catalog = courses?.catalog() ?: return@flow
        emitAll(
            combine(
                data.lessons.observe(),
                data.playerModel.observeModel(dueLimit = 0).map { m -> m.weaknesses.take(5).map { it.key to it.games } },
            ) { progress, weaknesses -> LearnModel.continueLesson(catalog, progress, weaknesses) }.distinctUntilChanged(),
        )
    }
}
