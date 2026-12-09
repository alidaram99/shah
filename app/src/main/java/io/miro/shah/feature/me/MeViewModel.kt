package io.miro.shah.feature.me

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.miro.shah.core.data.ShahData
import io.miro.shah.core.data.Outcomes
import io.miro.shah.core.data.db.*
import io.miro.shah.core.data.learning.NemesisState
import io.miro.shah.core.data.profile.ProfileAggregates
import io.miro.shah.core.data.profile.ProfileSummary
import io.miro.shah.core.data.profile.ErrorType
import io.miro.shah.feature.today.MomentKey
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.*

data class MeGameFilter(val phase: String? = null, val pattern: String? = null, val opening: String? = null,
    val color: String? = null, val timeClass: String? = null, val errorType: ErrorType? = null)

sealed interface MeInsight {
    data class Pattern(val name: String, val count: Int, val games: Int, val moment: MomentKey?) : MeInsight
    data class Phase(val phase: String, val errors: Int) : MeInsight
    data class Strength(val color: String, val wins: Int, val games: Int) : MeInsight
    data class Classification(val type: ErrorType, val errors: Int) : MeInsight
    data class Accuracy(val accuracy: Double) : MeInsight
    data object AwaitingAnalysis : MeInsight
}

data class MeProfile(
    val summary: ProfileSummary,
    val insights: List<MeInsight>,
    val strength: MeInsight.Strength?,
    val importedGames: Int,
    val importedLabels: Int,
    val shahGames: Int,
    val username: String?,
    val ratings: List<ProfileSnapshotEntity>,
    val nemeses: List<NemesisState> = emptyList(),
)

data class MeRows(
    val games: List<GameEntity>,
    val analyses: List<AnalysisEntity> = emptyList(),
    val moves: List<MoveEntity> = emptyList(),
    val moments: List<MomentEntity> = emptyList(),
    val username: String? = null,
    val ratings: List<ProfileSnapshotEntity> = emptyList(),
    val nemeses: List<NemesisState> = emptyList(),
)

sealed interface MeUi {
    data object Loading : MeUi
    data object Empty : MeUi
    data object Error : MeUi
    data class Ready(val profile: MeProfile) : MeUi
}

@OptIn(ExperimentalCoroutinesApi::class)
class MeViewModel(observe: () -> Flow<MeRows>) : ViewModel() {
    private val refresh = MutableStateFlow(0)
    private val selected = MutableStateFlow<String?>(null)
    val timeClass = selected.asStateFlow()
    val state = refresh.flatMapLatest {
        flow<MeUi> {
            emit(MeUi.Loading)
            emitAll(observe().map { if (it.games.isEmpty() && it.ratings.none { row -> row.rating != null } && it.nemeses.isEmpty()) MeUi.Empty else MeUi.Ready(profile(it)) })
        }.catch { emit(MeUi.Error) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), MeUi.Loading)

    fun retry() { refresh.update { it + 1 } }
    fun selectTimeClass(timeClass: String?) { selected.value = timeClass }

    companion object {
        internal fun profile(rows: MeRows): MeProfile {
            val summary = ProfileAggregates.summary(rows.games, rows.analyses, rows.moves)
            val analyses = ProfileAggregates.statsAnalyses(rows.analyses)
            val importedIds = analyses.values.filter { it.source == AnalysisSource.CHESSKEY_IMPORT }.map { it.id }.toSet()
            val importedLabels = ProfileAggregates.statsMoves(analyses, rows.moves)
                .count { it.analysisId in importedIds && !it.classification.isNullOrBlank() }
            val strength = summary.resultsByColor.mapNotNull { (color, counts) ->
                val wins = counts[Outcomes.WIN] ?: 0
                val games = counts.values.sum()
                MeInsight.Strength(color, wins, games).takeIf { games >= 3 && wins * 2 > games }
            }.maxByOrNull { it.wins.toDouble() / it.games }
            val insights = buildList {
                summary.patterns.firstOrNull()?.let { pattern ->
                    val moment = rows.moments.firstOrNull { m ->
                        analyses[m.gameKey]?.id == m.analysisId && m.fen != null &&
                            (m.bestUci != null || m.solutions != null) &&
                            m.themes.orEmpty().split(' ').any { ProfileAggregates.pattern(it) == pattern.pattern }
                    }
                    add(MeInsight.Pattern(pattern.pattern, pattern.count, pattern.games, moment?.let { MomentKey(it.gameKey, it.ply) }))
                }
                summary.errorsByPhase.filterKeys { it in setOf("OPENING", "MIDDLEGAME", "ENDGAME") }
                    .maxByOrNull { it.value.total }?.let { add(MeInsight.Phase(it.key, it.value.total)) }
                if (strength != null) add(strength)
                if (size < 2) summary.mistakeTypes.firstOrNull()?.let { add(MeInsight.Classification(it.type, it.count)) }
                if (size < 2) summary.meanAccuracy?.let { add(MeInsight.Accuracy(it)) }
                if (isEmpty() && summary.games > 0) add(MeInsight.AwaitingAnalysis)
            }
            return MeProfile(summary, insights, strength, importedIds.size, importedLabels,
                analyses.values.count { it.source == AnalysisSource.SHAH_ENGINE }, rows.username, rows.ratings, rows.nemeses)
        }

        fun factory(data: ShahData): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                MeViewModel {
                    val analysis = data.db.analyses()
                    // Only studied games feed Me (no bot games, no example, no published imports, chosen time classes).
                    val rows = combine(data.games.observeStudiedGames(), analysis.observeAll(), analysis.observeOwnerMoves(),
                        analysis.observeAllMoments()) { games, analyses, moves, moments ->
                        val keys = games.mapTo(HashSet()) { it.key }
                        MeRows(games, analyses.filter { it.gameKey in keys }, moves.filter { it.gameKey in keys }, moments.filter { it.gameKey in keys })
                    }
                    combine(rows, data.account.observeUsername(), data.db.profile().observe(SnapshotKind.CHESSCOM_RATING), data.nemeses.observeNemeses()) { profile, username, ratings, nemeses ->
                        profile.copy(username = username, ratings = ratings, nemeses = nemeses)
                    }
                }
            }
        }
    }
}
