package io.miro.shah.core.coach.trust

import io.miro.shah.core.coach.config.Provider
import kotlinx.serialization.Serializable

/**
 * What may leave the phone to an AI provider (FEATURE-PARITY M20). Nothing is sent to a provider until the user
 * allowed that provider ([allowedProviders]); game history, the profile and player names each need their own opt-in.
 * The question itself, attached positions and the public data tools (engine, opening explorer, puzzles) are what
 * every AI answer needs, so they are covered by the provider opt-in.
 */
@Serializable
data class DataSharing(
    val allowedProviders: List<Provider> = emptyList(),
    /** Recent games, a game's moves and results, key moments (tools get_game, list_recent_games, get_key_moments). */
    val gameHistory: Boolean = false,
    /** Rating, accuracy, frequent problems, openings, learning memory (profile block, get_profile, player_model, due_reviews). */
    val profile: Boolean = false,
    /** Real usernames of the player and opponents. Off = pseudonyms (M21 minimiser). */
    val playerNames: Boolean = false,
) {
    fun allows(provider: Provider): Boolean = provider != Provider.NONE && provider in allowedProviders
    fun allows(category: SharingCategory): Boolean = when (category) {
        SharingCategory.QUESTIONS_AND_POSITIONS -> true
        SharingCategory.GAME_HISTORY -> gameHistory
        SharingCategory.PROFILE -> profile
        SharingCategory.PLAYER_NAMES -> playerNames
    }

    fun allow(provider: Provider, allowed: Boolean): DataSharing = copy(
        allowedProviders = if (allowed) (allowedProviders + provider).distinct() else allowedProviders - provider,
    )

    fun with(category: SharingCategory, allowed: Boolean): DataSharing = when (category) {
        SharingCategory.QUESTIONS_AND_POSITIONS -> this
        SharingCategory.GAME_HISTORY -> copy(gameHistory = allowed)
        SharingCategory.PROFILE -> copy(profile = allowed)
        SharingCategory.PLAYER_NAMES -> copy(playerNames = allowed)
    }

    companion object {
        /** Everything allowed for [provider] (tests, previews). */
        fun all(provider: Provider) = DataSharing(listOf(provider), gameHistory = true, profile = true, playerNames = true)
    }
}

enum class SharingCategory {
    QUESTIONS_AND_POSITIONS, GAME_HISTORY, PROFILE, PLAYER_NAMES;

    companion object {
        /** Which category a tool's result belongs to (null = public data, covered by the provider opt-in). */
        fun forTool(name: String): SharingCategory? = when (name) {
            "get_game", "list_recent_games", "get_key_moments" -> GAME_HISTORY
            // v0.2 learning memory: what the coach remembers about the player is profile data.
            "get_profile", "player_model", "due_reviews" -> PROFILE
            else -> null
        }
    }
}

/**
 * Spending caps enforced on the phone (FEATURE-PARITY M12, M19, R3). Defaults are conservative: 30 AI questions a
 * day (chesskey's default), about $1 a day and $10 a month by the local price table.
 */
@Serializable
data class SpendingLimits(
    val dailyQuestions: Int = 30,
    val dailyUsd: Double = 1.0,
    val monthlyUsd: Double = 10.0,
    /** "Pause AI spending": no AI request at all until switched back. */
    val paused: Boolean = false,
) {
    val dailyMicros: Long get() = usdToMicros(dailyUsd)
    val monthlyMicros: Long get() = usdToMicros(monthlyUsd)

    companion object {
        val QUESTION_CHOICES = listOf(10, 20, 30, 50, 100)
        val DAILY_USD_CHOICES = listOf(0.25, 0.5, 1.0, 2.0, 5.0)
        val MONTHLY_USD_CHOICES = listOf(2.0, 5.0, 10.0, 20.0, 50.0)
    }
}
