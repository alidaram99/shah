package io.miro.shah.feature.session

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.miro.shah.core.chess.TimeControl
import io.miro.shah.core.coach.config.CoachSettings
import io.miro.shah.core.data.ShahData
import io.miro.shah.core.engine.Engine
import io.miro.shah.feature.play.PlaySettings
import io.miro.shah.feature.today.EngineMoveJudge
import io.miro.shah.feature.today.MomentKey
import io.miro.shah.feature.today.MomentTrainerViewModel
import io.miro.shah.feature.today.ShahTrainingRepository
import io.miro.shah.feature.today.TodayPlan
import io.miro.shah.feature.today.TodayPlanStore

/** ViewModel factories of the session screens over `:core:data` (the shell passes its container's objects). */
object SessionWiring {
    private fun repo(context: Context, data: ShahData) = ShahSessionRepository.create(context, data)
    private fun store(context: Context) = PrefsProgressStore.get(context)

    fun hub(context: Context, data: ShahData): ViewModelProvider.Factory = viewModelFactory {
        initializer { SessionHubViewModel(repo(context, data), store(context)) }
    }

    fun fix(context: Context, data: ShahData): ViewModelProvider.Factory = viewModelFactory {
        initializer { FixStepViewModel(repo(context, data), store(context)) }
    }

    /** The v0.1 Moment trainer for one position, outside Today's v0.1 plan (no plan store: one moment, no "next"). */
    fun trainer(data: ShahData, engine: Engine, settings: () -> CoachSettings, key: MomentKey): ViewModelProvider.Factory = viewModelFactory {
        initializer { MomentTrainerViewModel(ShahTrainingRepository(data), NoPlanStore, EngineMoveJudge(engine), settings, key) }
    }

    fun learn(context: Context, data: ShahData): ViewModelProvider.Factory = viewModelFactory {
        initializer { LearnStepViewModel(repo(context, data), store(context), LearnStepViewModel.themes(IdeaLibrary.load(context))) }
    }

    fun review(context: Context, data: ShahData, engine: Engine): ViewModelProvider.Factory = viewModelFactory {
        initializer { ReviewStepViewModel(repo(context, data), store(context), EngineMoveJudge(engine)) }
    }

    fun play(context: Context, data: ShahData): ViewModelProvider.Factory = viewModelFactory {
        initializer { PlayStepViewModel(repo(context, data), store(context)) }
    }

    fun recap(context: Context, data: ShahData): ViewModelProvider.Factory = viewModelFactory {
        initializer { RecapViewModel(repo(context, data), store(context)) }
    }

    /** S4 engine game preset: 10+5, random colour, takebacks off (hints don't exist in Play): "game conditions". */
    val ENGINE_PRESET = PlaySettings(time = TimeControl(600, 5), takebacks = false)

    const val CHESS_COM_PLAY = "https://www.chess.com/play/online/new"

    /** «العب على Chess.com»: a VIEW link; Android hands it to the Chess.com app when it handles the link, else the browser. */
    fun openChessCom(context: Context): Boolean = try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(CHESS_COM_PLAY)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (_: ActivityNotFoundException) {
        false
    }

    private object NoPlanStore : TodayPlanStore {
        override suspend fun load(): TodayPlan? = null
        override suspend fun save(plan: TodayPlan) = Unit
    }
}
