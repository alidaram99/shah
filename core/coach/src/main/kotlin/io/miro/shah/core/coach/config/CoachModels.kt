package io.miro.shah.core.coach.config

/**
 * THE single place for model ids and their request capabilities (DECISIONS Q7). Checked 2026-12-06:
 *
 * Anthropic — Claude API reference bundled with Claude Code (claude-api skill, model table cached 2026-11-03):
 *  - `claude-sonnet-5-5` is the current (latest) Sonnet → default. `claude-opus-5-5` (Opus) and
 *    `claude-haiku-5-5` (Haiku) are selectable.
 *  - API version `2026-10-21`: `temperature`/`top_p`/`top_k` are rejected (400) on every model, so Anthropic
 *    models never get a temperature. Thinking is adaptive by default on all three (we omit `thinking`; Opus 5.5
 *    and Sonnet 5.5 reject `disabled`), depth is `output_config.effort` (low/medium/high; Opus 5.5 and Haiku 5.5
 *    default to medium, Sonnet 5.5 to high — we always send it). Forced `tool_choice` any/tool is rejected on
 *    Opus 5.5 / Sonnet 5.5, so only `auto`/`none` are used. Sonnet/Opus 5.5 support server-side refusal
 *    fallbacks (`fallbacks: "default"`, beta `server-side-fallback-2026-07-01`); Haiku 5.5 has none.
 *
 * OpenAI — developers.openai.com/api/docs/models (+ guides/latest-model, changelog), read 2026-12-06:
 *  - "Choose GPT-6.2 Sol to balance intelligence and cost" → `gpt-6.2-sol` default (balanced);
 *    `gpt-6.2-astra` (top), `gpt-6-luna` (cost-sensitive). Tool calling uses the Responses API.
 *  - "For Responses requests, omit temperature, top_p" (GPT-6.2); Luna undocumented → omitted for all three.
 *  - `reasoning.effort` low/medium/high accepted by all three (Astra/Sol reject `none`).
 */
object CoachModels {
    const val ANTHROPIC_BASE_URL = "https://api.anthropic.com/"
    const val ANTHROPIC_API_VERSION = "2026-10-21"
    const val ANTHROPIC_FALLBACK_BETA = "server-side-fallback-2026-07-01"
    const val OPENAI_BASE_URL = "https://api.openai.com/"

    /** Where "Where do I get a key?" points (S2). */
    const val ANTHROPIC_CONSOLE_URL = "https://console.anthropic.com/settings/keys"
    const val OPENAI_CONSOLE_URL = "https://platform.openai.com/api-keys"

    val anthropic: List<ModelPreset> = listOf(
        ModelPreset(Provider.ANTHROPIC, "claude-sonnet-5-5", "Claude Sonnet 5.5", ModelTier.BALANCED,
            acceptsEffort = true, acceptsTemperature = false, serverFallback = true),
        ModelPreset(Provider.ANTHROPIC, "claude-opus-5-5", "Claude Opus 5.5", ModelTier.TOP,
            acceptsEffort = true, acceptsTemperature = false, serverFallback = true),
        ModelPreset(Provider.ANTHROPIC, "claude-haiku-5-5", "Claude Haiku 5.5", ModelTier.FAST,
            acceptsEffort = true, acceptsTemperature = false, serverFallback = false),
    )

    val openai: List<ModelPreset> = listOf(
        ModelPreset(Provider.OPENAI, "gpt-6.2-sol", "GPT-6.2 Sol", ModelTier.BALANCED,
            acceptsEffort = true, acceptsTemperature = false),
        ModelPreset(Provider.OPENAI, "gpt-6.2-astra", "GPT-6.2 Astra", ModelTier.TOP,
            acceptsEffort = true, acceptsTemperature = false),
        ModelPreset(Provider.OPENAI, "gpt-6-luna", "GPT-6 Luna", ModelTier.FAST,
            acceptsEffort = true, acceptsTemperature = false),
    )

    fun presets(provider: Provider): List<ModelPreset> = when (provider) {
        Provider.ANTHROPIC -> anthropic
        Provider.OPENAI -> openai
        Provider.NONE -> emptyList()
    }

    fun defaultFor(provider: Provider): ModelPreset? = presets(provider).firstOrNull { it.tier == ModelTier.BALANCED }

    /**
     * Capabilities for any id (also ids picked from the provider's live model list). Unknown ids get conservative
     * guesses: Anthropic never takes temperature (API version 2026-10-21); OpenAI reasoning families (gpt-5+, o*)
     * take effort but not temperature, older chat families (gpt-4*) take temperature but no effort.
     */
    fun describe(provider: Provider, id: String): ModelPreset {
        presets(provider).firstOrNull { it.id == id }?.let { return it }
        return when (provider) {
            Provider.ANTHROPIC -> ModelPreset(provider, id, id, ModelTier.CUSTOM, acceptsEffort = true, acceptsTemperature = false)
            Provider.OPENAI -> {
                val old = id.startsWith("gpt-4") || id.startsWith("gpt-3")
                ModelPreset(provider, id, id, ModelTier.CUSTOM, acceptsEffort = !old, acceptsTemperature = old)
            }
            Provider.NONE -> ModelPreset(provider, id, id, ModelTier.CUSTOM, acceptsEffort = false, acceptsTemperature = false)
        }
    }
}

enum class ModelTier { BALANCED, TOP, FAST, CUSTOM }

data class ModelPreset(
    val provider: Provider,
    val id: String,
    val displayName: String,
    val tier: ModelTier,
    val acceptsEffort: Boolean,
    val acceptsTemperature: Boolean,
    /** Anthropic server-side refusal fallback (only sent to the official endpoint). */
    val serverFallback: Boolean = false,
)
