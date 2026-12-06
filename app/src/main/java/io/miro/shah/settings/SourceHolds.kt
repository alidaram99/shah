package io.miro.shah.settings

import kotlinx.coroutines.flow.distinctUntilChanged

import io.miro.shah.core.coach.config.CoachSettings
import io.miro.shah.core.coach.config.Provider

/**
 * S2 "hold reasons": the plain reasons why something Shah could do is not happening right now. Pure function of the
 * user's choices, so the Sources page and the tests agree.
 */
enum class SourceHold {
    CHESSCOM_PAUSED, NO_CHESSCOM_ACCOUNT, BACKGROUND_ANALYSIS_OFF, LICHESS_PAUSED, AI_NOT_ALLOWED, AI_GAMES_NOT_SHARED;

    companion object {
        fun compute(prefs: AppPrefs, coach: CoachSettings, chessComUsername: String?): List<SourceHold> = buildList {
            if (prefs.chessComPaused) add(CHESSCOM_PAUSED)
            else if (chessComUsername.isNullOrBlank()) add(NO_CHESSCOM_ACCOUNT)
            if (!prefs.backgroundAnalysis) add(BACKGROUND_ANALYSIS_OFF)
            if (prefs.lichessPaused) add(LICHESS_PAUSED)
            if (coach.provider != Provider.NONE) {
                if (!coach.sharing.allows(coach.provider)) add(AI_NOT_ALLOWED)
                else if (!coach.sharing.gameHistory) add(AI_GAMES_NOT_SHARED)
            }
        }
    }
}

/**
 * S1: copies the "Chess.com paused" setting to the database (via [write]) whenever it changes, then re-applies the
 * sync schedule ([applied]). `ChessComSync` reads the copy before doing anything, so the Games refresh, onboarding,
 * "Sync now", Settings, the hourly worker and sync on open all honour the pause through one check.
 */
class PauseMirror(private val write: suspend (Boolean) -> Unit, private val applied: suspend () -> Unit) {
    suspend fun collect(paused: kotlinx.coroutines.flow.Flow<Boolean>) {
        paused.distinctUntilChanged().collect { value ->
            write(value)
            applied()
        }
    }
}
