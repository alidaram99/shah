package io.miro.shah.feature.report

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.miro.shah.core.analysis.EngineFact
import io.miro.shah.core.coach.template.TemplateCoach
import io.miro.shah.core.data.ShahData
import io.miro.shah.feature.review.ReviewBuild
import io.miro.shah.feature.review.ReviewBuilder
import io.miro.shah.feature.review.ReviewExplainer
import io.miro.shah.feature.review.ReviewGame
import io.miro.shah.feature.review.ReviewHeader
import io.miro.shah.feature.review.ReviewSource
import io.miro.shah.feature.review.ShahDataReviewSource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface ReportUi {
    data object Loading : ReportUi
    data object NotFound : ReportUi
    /** The game exists but cannot be shown (no moves yet, or its PGN cannot be read). */
    data class Unreadable(val header: ReviewHeader, val corrupt: Boolean) : ReportUi
    data class Ready(
        val game: ReviewGame,
        val report: ReportModel,
        /** Nadeem's one sentence about his decisive moment, from a verified fact (null = none to say). */
        val decisiveText: String?,
    ) : ReportUi
}

/** The Report reads the stored review of a game: no engine run here (the Review starts one when it is missing). */
class ReportViewModel(gameId: String, source: ReviewSource, coach: TemplateCoach) : ViewModel() {
    private val explainer = ReviewExplainer(coach)
    private val _state = MutableStateFlow<ReportUi>(ReportUi.Loading)
    val state: StateFlow<ReportUi> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            source.observe(gameId).collect { detail ->
                _state.value = when {
                    detail == null -> ReportUi.NotFound
                    else -> when (val b = ReviewBuilder.build(detail)) {
                        is ReviewBuild.Ok -> ready(b.game)
                        is ReviewBuild.NoMoves -> ReportUi.Unreadable(b.header, corrupt = false)
                        is ReviewBuild.Corrupt -> ReportUi.Unreadable(b.header, corrupt = true)
                    }
                }
            }
        }
    }

    private fun ready(game: ReviewGame): ReportUi.Ready {
        val report = ReportModel.of(game)
        val you = game.header.mySide
        // The same sentence the review's summary uses: the first non-engine fact of his first own error.
        val ply = game.moments.filter { it.mine && it.label?.isError == true }.minByOrNull { it.ply }?.let { game.plies[it.ply - 1] }
        val text = ply?.facts?.firstOrNull { it !is EngineFact }?.let { explainer.fact(it, you, ply.side) }
        return ReportUi.Ready(game, report, text)
    }

    companion object {
        fun factory(gameId: String, data: ShahData, coach: TemplateCoach): ViewModelProvider.Factory = viewModelFactory {
            initializer { ReportViewModel(gameId, ShahDataReviewSource(data), coach) }
        }
    }
}
