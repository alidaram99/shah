package io.miro.shah.core.coach.trust

import io.miro.shah.core.coach.config.CoachModels
import io.miro.shah.core.coach.config.Provider
import io.miro.shah.core.coach.llm.Usage
import kotlin.math.ceil

/** USD per 1 million tokens. [longInputPerM]/[longOutputPerM] apply when one call's input exceeds [longAbove] tokens. */
data class ModelPrice(
    val inputPerM: Double,
    val outputPerM: Double,
    val longAbove: Int? = null,
    val longInputPerM: Double? = null,
    val longOutputPerM: Double? = null,
)

/** A cost estimate in micro-dollars (1 USD = 1,000,000). [known] = the model is in [CoachPrices]; else the dearest price was assumed. */
data class CostEstimate(val micros: Long, val known: Boolean)

/**
 * THE local price table for the usage meter and spending limits. Easy to update: one line per model, the date and
 * source above it. Estimates only — the provider's bill is the truth (cache discounts and surcharges are ignored).
 *
 * Anthropic — Claude API reference bundled with Claude Code (model table cached 2026-11-03):
 *   Sonnet 5.5 $2 / $10, Opus 5.5 $4 / $20, Haiku 5.5 $0.10 / $0.50 (prompts up to 100K tokens; $0.50 / $2.50 beyond).
 * OpenAI — developers.openai.com/api/docs/pricing, Standard tier, short context (≤ 272K input), read 2026-12-06:
 *   gpt-6.2-sol $2 / $10, gpt-6.2-astra $8 / $40, gpt-6-luna $0.10 / $0.50.
 *
 * An unknown model id (live model list, custom endpoint) is priced at the dearest model of its provider, so the
 * spending limits still stop in time.
 */
object CoachPrices {
    const val AS_OF = "2026-12-06"

    private val table: Map<Pair<Provider, String>, ModelPrice> = mapOf(
        (Provider.ANTHROPIC to "claude-sonnet-5-5") to ModelPrice(2.00, 10.00),
        (Provider.ANTHROPIC to "claude-opus-5-5") to ModelPrice(4.00, 20.00),
        (Provider.ANTHROPIC to "claude-haiku-5-5") to ModelPrice(0.10, 0.50, longAbove = 100_000, longInputPerM = 0.50, longOutputPerM = 2.50),
        (Provider.OPENAI to "gpt-6.2-sol") to ModelPrice(2.00, 10.00),
        (Provider.OPENAI to "gpt-6.2-astra") to ModelPrice(8.00, 40.00),
        (Provider.OPENAI to "gpt-6-luna") to ModelPrice(0.10, 0.50),
    )

    init {
        // Every preset must have a price (a test checks this too).
        Provider.entries.forEach { p -> CoachModels.presets(p).forEach { check((p to it.id) in table) { "no price for ${it.id}" } } }
    }

    fun price(provider: Provider, model: String): ModelPrice? = table[provider to model]

    /** The price used for limits: the listed one, else the dearest of the provider. */
    fun priceForLimits(provider: Provider, model: String): ModelPrice =
        price(provider, model) ?: table.filterKeys { it.first == provider }.values.maxByOrNull { it.outputPerM }
            ?: ModelPrice(10.0, 50.0)

    fun estimate(provider: Provider, model: String, usage: Usage): CostEstimate =
        estimate(provider, model, usage.inputTokens.toLong(), usage.outputTokens.toLong())

    fun estimate(provider: Provider, model: String, inputTokens: Long, outputTokens: Long): CostEstimate {
        val known = price(provider, model) != null
        val p = priceForLimits(provider, model)
        val long = p.longAbove != null && inputTokens > p.longAbove
        val inPrice = if (long) p.longInputPerM ?: p.inputPerM else p.inputPerM
        val outPrice = if (long) p.longOutputPerM ?: p.outputPerM else p.outputPerM
        // tokens × ($ per 1M tokens) = micro-dollars. Rounded up: the meter never under-reports.
        return CostEstimate(ceil(inputTokens * inPrice + outputTokens * outPrice).toLong(), known)
    }
}

/** Micro-dollars → "$0.0123"-style text (always Latin digits; wrap in an LTR isolate inside Arabic text). */
fun formatUsd(micros: Long): String {
    val usd = micros / 1_000_000.0
    val pattern = when {
        micros == 0L -> "%.2f"
        usd < 0.01 -> "%.4f"
        usd < 1 -> "%.3f"
        else -> "%.2f"
    }
    return "$" + String.format(java.util.Locale.ROOT, pattern, usd)
}

fun usdToMicros(usd: Double): Long = Math.round(usd * 1_000_000)
