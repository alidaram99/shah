package io.miro.shah.feature.majlis

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.miro.shah.core.data.GameListItem
import io.miro.shah.core.data.ShahData
import io.miro.shah.core.data.db.GameOrigin
import io.miro.shah.core.data.learning.NemesisState
import io.miro.shah.core.data.learning.PatternKeys
import io.miro.shah.core.data.profile.OpeningRecord
import io.miro.shah.feature.play.PlaySettings
import io.miro.shah.feature.today.AnalysisProgress
import io.miro.shah.feature.today.TrainingMoment
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn

/*
 * The hub roots of Navigation v2 (العب · تعلّم · افتتاحيات), wave 11. Each hub opens on Nadeem's line about what to do
 * there, then cards that go straight into features Shah already has (moment trainer, spaced review, the pattern memory,
 * themed puzzles, engine games by level, playing on from his own mistake, his opening record, the analysis board).
 * Nothing here counts down, caps or schedules: every card can be opened as often as he likes.
 */

/** What the three hubs read. One snapshot; each hub picks its part. */
data class HubFacts(
    val progress: AnalysisProgress,
    /** The latest analysed studied game and its deciding moment (null = none analysed / a clean game). */
    val latest: HomeGame?,
    val decisive: TrainingMoment?,
    /** The pattern that keeps coming back (key, games). */
    val pattern: Pair<String, Int>?,
    /** Next trainable moments (selector order). */
    val nextMoments: List<TrainingMoment>,
    val dueNow: Boolean,
    val hasCards: Boolean,
    /** Puzzle theme the profile recommends. */
    val puzzleTheme: String?,
    val openingsWhite: List<OpeningRecord>,
    val openingsBlack: List<OpeningRecord>,
    /** Latest Chess.com rapid rating, if linked. */
    val rating: Int?,
    /** His latest games against the engine in Shah, newest first. */
    val practiceGames: List<HomeGame>,
    /** Active Nemeses (not broken), ordered by priority from `data.nemeses`. */
    val activeNemeses: List<NemesisState> = emptyList(),
) {
    val hasGames: Boolean get() = progress.games > 0
    /** Puzzle theme that trains [pattern], if there is a puzzle set for it. */
    val patternTheme: String? get() = pattern?.first?.let(PatternKeys::puzzleTheme)
}

sealed interface HubsUi {
    data object Loading : HubsUi
    data object Failed : HubsUi
    data class Ready(val facts: HubFacts) : HubsUi
}

/** Nadeem's line on Learn. */
sealed interface LearnLine {
    data class Pattern(val key: String, val games: Int) : LearnLine
    data object Moments : LearnLine
    data object Ready : LearnLine
    data class Reading(val analysed: Int, val games: Int) : LearnLine
    data object NoGames : LearnLine
}

/** Nadeem's line on Play. */
sealed interface PlayLine {
    /** Play on from the move that decided his latest game. */
    data class Rematch(val opponent: String?, val moveNumber: Int) : PlayLine
    /** A fair engine level for his rating. */
    data class Level(val rating: Int, val engineRating: Int) : PlayLine
    data object Start : PlayLine
}

/** Nadeem's line on Openings. */
sealed interface OpeningsLine {
    /** The opening that has gone worst (enough games, scored under half). */
    data class Hardest(val record: OpeningRecord) : OpeningsLine
    /** The one he plays most. */
    data class Most(val record: OpeningRecord) : OpeningsLine
    data object Empty : OpeningsLine
}

object HubsLogic {
    /** Openings shown per colour on the hub (the rest are on Me). */
    const val OPENINGS_SHOWN = 4
    /** Fewest games before an opening can be called the "hardest". */
    const val HARDEST_MIN_GAMES = 3
    /** Practice games listed on Play. */
    const val PRACTICE_SHOWN = 2
    /** Engine levels offered as quick picks on Play. */
    const val LEVELS_SHOWN = 4

    /** Puzzle themes offered as one-tap chips on Learn (all exist in the bundled CC0 set). */
    val THEMES = listOf("fork", "pin", "hangingPiece", "skewer", "discoveredAttack", "mateIn1", "mateIn2", "backRankMate", "endgame")

    fun learnLine(f: HubFacts): LearnLine = when {
        !f.hasGames -> LearnLine.NoGames
        f.progress.games > 0 && f.progress.analysed >= f.progress.games -> LearnLine.Ready
        f.pattern != null -> LearnLine.Pattern(f.pattern.first, f.pattern.second)
        f.nextMoments.isNotEmpty() || f.decisive != null -> LearnLine.Moments
        else -> LearnLine.Reading(f.progress.analysed, f.progress.games)
    }

    fun playLine(f: HubFacts): PlayLine {
        val d = f.decisive
        if (d != null) return PlayLine.Rematch(f.latest?.opponent ?: d.opponent, d.moveNumber)
        val r = f.rating ?: return PlayLine.Start
        return PlayLine.Level(r, PlaySettings(level = levelFor(r)).approximateRating)
    }

    fun openingsLine(white: List<OpeningRecord>, black: List<OpeningRecord>): OpeningsLine {
        val all = white + black
        if (all.isEmpty()) return OpeningsLine.Empty
        val hardest = all.filter { it.games >= HARDEST_MIN_GAMES && it.score < 0.5 }
            .minWithOrNull(compareBy<OpeningRecord> { it.score }.thenByDescending { it.games }.thenBy { it.name })
        if (hardest != null) return OpeningsLine.Hardest(hardest)
        return OpeningsLine.Most(all.sortedWith(compareByDescending<OpeningRecord> { it.games }.thenByDescending { it.lastPlayedMs ?: 0 }.thenBy { it.name }).first())
    }

    /** Engine level (1–10) whose approximate rating is nearest to [rating]; ties go to the lower level. */
    fun levelFor(rating: Int?): Int {
        if (rating == null) return PlaySettings().level
        return (1..10).minWith(compareBy<Int> { kotlin.math.abs(PlaySettings(level = it).approximateRating - rating) }.thenBy { it })
    }

    /** [LEVELS_SHOWN] consecutive levels around [selected] (one below it, two above), kept inside 1–10. */
    fun levelsAround(selected: Int): List<Int> {
        val first = (selected - 1).coerceIn(1, 10 - LEVELS_SHOWN + 1)
        return (first until first + LEVELS_SHOWN).toList()
    }

    /** The theme chips: the recommended / pattern theme first (if any), then the fixed list, no repeats. */
    fun themes(f: HubFacts): List<String> = (listOfNotNull(f.patternTheme, f.puzzleTheme) + THEMES).distinct()

    /** Moments for "play on from here" on Play: the deciding one first, then one other, never the same twice. */
    fun rematches(f: HubFacts): List<TrainingMoment> =
        (listOfNotNull(f.decisive) + f.nextMoments).distinctBy { it.key }.take(2)

    fun practiceGames(items: List<GameListItem>): List<HomeGame> = items
        .filter { it.game.origin == GameOrigin.SHAH_PLAY }
        .sortedWith(compareByDescending<GameListItem> { it.game.endTimeMs ?: it.game.createdAt }.thenBy { it.game.key })
        .take(PRACTICE_SHOWN).map(MajlisLogic::game)
}

/** What the hubs read (fakes in JVM tests). */
interface HubsPort {
    fun observeGames(): Flow<List<GameListItem>>
    fun observeStudiedKeys(): Flow<Set<String>>
    suspend fun moments(gameKey: String): List<TrainingMoment>
    fun observeTopPattern(): Flow<Pair<String, Int>?>
    fun observeNextMoments(): Flow<List<TrainingMoment>>
    fun observeDueNow(): Flow<Boolean>
    fun observeHasCards(): Flow<Boolean>
    fun observePuzzleTheme(): Flow<String?>
    /** (as White, as Black), most played first. */
    fun observeOpenings(): Flow<Pair<List<OpeningRecord>, List<OpeningRecord>>>
    fun observeRating(): Flow<Int?>
    fun observeNemeses(): Flow<List<NemesisState>> = flowOf(emptyList())
}

@OptIn(ExperimentalCoroutinesApi::class)
class HubsViewModel(private val port: HubsPort) : ViewModel() {
    private val retry = MutableStateFlow(0)

    private data class Training(
        val pattern: Pair<String, Int>?, val next: List<TrainingMoment>, val due: Boolean, val hasCards: Boolean, val theme: String?,
    )

    private data class Inputs(
        val items: List<GameListItem>, val studied: Set<String>, val training: Training,
        val openings: Pair<List<OpeningRecord>, List<OpeningRecord>>, val rating: Int?,
        val nemeses: List<NemesisState> = emptyList(),
    )

    val state: StateFlow<HubsUi> = retry.flatMapLatest {
        val training = combine(
            port.observeTopPattern(), port.observeNextMoments(), port.observeDueNow(), port.observeHasCards(), port.observePuzzleTheme(),
        ) { p, n, d, h, t -> Training(p, n, d, h, t) }
        val games = combine(port.observeGames(), port.observeStudiedKeys()) { a, b -> a to b }
        val nemeses = port.observeNemeses().onStart { emit(emptyList()) }
            .catch { e -> if (e is CancellationException) throw e; emit(emptyList()) }
        combine(games, training, port.observeOpenings(), port.observeRating(), nemeses) { g, t, o, r, n ->
            Inputs(g.first, g.second, t, o, r, n)
        }
            .distinctUntilChanged()
            .mapLatest<Inputs, HubsUi> { HubsUi.Ready(build(it)) }
            .catch { e -> if (e is CancellationException) throw e; emit(HubsUi.Failed) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HubsUi.Loading)

    private suspend fun build(i: Inputs): HubFacts {
        val mine = MajlisLogic.studiedNewestFirst(i.items, i.studied)
        val analysed = mine.firstOrNull { it.shownAnalysis != null }
        val decisive = analysed?.let { a -> MajlisLogic.decisive(runCatching { port.moments(a.game.key) }.getOrDefault(emptyList())) }
        return HubFacts(
            progress = MajlisLogic.progress(mine),
            latest = analysed?.let(MajlisLogic::game),
            decisive = decisive,
            pattern = i.training.pattern,
            nextMoments = i.training.next.filter { it.key != decisive?.key },
            dueNow = i.training.due,
            hasCards = i.training.hasCards,
            puzzleTheme = i.training.theme,
            openingsWhite = i.openings.first,
            openingsBlack = i.openings.second,
            rating = i.rating,
            practiceGames = HubsLogic.practiceGames(i.items),
            activeNemeses = i.nemeses.filter { !it.broken },
        )
    }

    fun retry() { retry.value++ }

    companion object {
        fun factory(data: ShahData): ViewModelProvider.Factory = viewModelFactory {
            initializer { HubsViewModel(ShahHubsPort(data)) }
        }
    }
}

/** [HubsPort] over `ShahData`, sharing the home's reads. */
class ShahHubsPort(private val data: ShahData) : HubsPort {
    private val majlis = ShahMajlisPort(data, flowOf(false), flowOf(false))

    override fun observeGames() = majlis.observeGames()
    override fun observeStudiedKeys() = majlis.observeStudiedKeys()
    override suspend fun moments(gameKey: String) = majlis.moments(gameKey)
    override fun observeTopPattern() = majlis.observeTopPattern()
    override fun observeNextMoments() = majlis.observeNextMoments()
    override fun observeDueNow() = majlis.observeDueNow()
    override fun observeHasCards() = majlis.observeHasCards()
    override fun observePuzzleTheme() = majlis.observePuzzleTheme()
    override fun observeRating() = majlis.observeRating()
    override fun observeNemeses() = majlis.observeNemeses()
    override fun observeOpenings(): Flow<Pair<List<OpeningRecord>, List<OpeningRecord>>> =
        data.profile.observeSummary().map { it.openingsWhite to it.openingsBlack }.distinctUntilChanged()
}
