package io.miro.shah.core.coach.config

import io.miro.shah.core.coach.trust.DataSharing
import io.miro.shah.core.coach.trust.SpendingLimits
import io.miro.shah.core.coach.voice.VoicePlaybackSettings
import kotlinx.serialization.Serializable

/** Which brain answers. [NONE] = the template coach (no key, works offline). */
@Serializable
enum class Provider { NONE, ANTHROPIC, OPENAI }

/** "Thinking effort" in S2 (Low / Medium / High). Mapped per provider in the clients. */
@Serializable
enum class Effort(val wire: String) { LOW("low"), MEDIUM("medium"), HIGH("high") }

/** "Answer length" in S2; the word "token" is never shown to the user. */
@Serializable
enum class AnswerLength(val maxOutputTokens: Int) { SHORT(4_096), NORMAL(8_192), LONG(16_000) }

/** Coach voice for Arabic (DECISIONS Q2): plain Modern Standard Arabic by default, Iraqi on request. */
@Serializable
enum class Dialect { STANDARD, IRAQI }

@Serializable
enum class CoachLanguage(val tag: String) { AR("ar"), EN("en") }

/**
 * Everything the user can set in S2 "AI coach". Persisted by `:app` (it is @Serializable); the API key is NOT
 * part of it — keys live only in [io.miro.shah.core.coach.security.SecretStore].
 */
@Serializable
data class CoachSettings(
    val provider: Provider = Provider.NONE,
    /** Null = the provider default from [CoachModels]. */
    val modelId: String? = null,
    val effort: Effort = Effort.MEDIUM,
    /** Output cap per model call (includes thinking/reasoning). See [AnswerLength] for the presets. */
    val maxOutputTokens: Int = AnswerLength.NORMAL.maxOutputTokens,
    /** "Creativity" 0..1. Only sent when the model accepts it (see [ModelPreset.acceptsTemperature]). */
    val temperature: Double? = 0.3,
    val dialect: Dialect = Dialect.STANDARD,
    val language: CoachLanguage = CoachLanguage.AR,
    /** Optional custom endpoint (own proxy). Null = the provider's official base URL. See EndpointValidator. */
    val baseUrl: String? = null,
    /** M20: what may be sent to which provider. Default: nothing until the user opts in. */
    val sharing: DataSharing = DataSharing(),
    /** M12/M19: daily question limit and spending caps. */
    val limits: SpendingLimits = SpendingLimits(),
    /** M12: write a short AI report automatically after a game's analysis finishes (off by default). */
    val autoReport: Boolean = false,
    /** P3 #22: Nadeem voice & Review story playback settings (off by default). */
    val voice: VoicePlaybackSettings = VoicePlaybackSettings(),
) {
    val model: String get() = modelId?.takeIf { it.isNotBlank() } ?: CoachModels.defaultFor(provider)?.id.orEmpty()
    val preset: ModelPreset? get() = if (provider == Provider.NONE) null else CoachModels.describe(provider, model)

    /** The temperature actually sent, or null when the model would reject it. */
    val effectiveTemperature: Double? get() = temperature?.takeIf { preset?.acceptsTemperature == true }?.coerceIn(0.0, 1.0)

    /** The effort actually sent, or null when the model has no effort setting. */
    val effectiveEffort: Effort? get() = effort.takeIf { preset?.acceptsEffort == true }

    fun withAnswerLength(length: AnswerLength) = copy(maxOutputTokens = length.maxOutputTokens)
}
