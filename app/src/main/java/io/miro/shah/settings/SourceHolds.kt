package io.miro.shah.settings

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
