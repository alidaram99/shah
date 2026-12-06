package io.miro.shah.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.LayoutDirection
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.miro.shah.AppContainer
import io.miro.shah.BuildConfig
import io.miro.shah.R
import io.miro.shah.core.coach.config.CoachSettings
import io.miro.shah.core.coach.config.Provider
import io.miro.shah.core.coach.grounding.EvidenceLedger
import io.miro.shah.core.coach.llm.ToolCall
import io.miro.shah.core.coach.prompt.CoachPrompts
import io.miro.shah.core.coach.tools.CoachToolbox
import io.miro.shah.core.coach.trust.CallTrace
import io.miro.shah.core.coach.trust.CoachPrices
import io.miro.shah.core.coach.trust.DataSharing
import io.miro.shah.core.coach.trust.EndpointValidator
import io.miro.shah.core.coach.trust.Minimizer
import io.miro.shah.core.coach.trust.NameBook
import io.miro.shah.core.coach.trust.SharingCategory
import io.miro.shah.core.coach.trust.SpendingLimits
import io.miro.shah.core.coach.trust.UsageTotals
import io.miro.shah.core.coach.trust.formatUsd
import io.miro.shah.core.designsystem.ShahSpace
import io.miro.shah.core.designsystem.ShahTheme
import io.miro.shah.core.designsystem.components.ButtonSize
import io.miro.shah.core.designsystem.components.ButtonVariant
import io.miro.shah.core.designsystem.components.ShahButton
import io.miro.shah.core.designsystem.components.ShahCard
import io.miro.shah.core.designsystem.components.ShahSwitchRow
import io.miro.shah.core.designsystem.components.ShahTextField
import io.miro.shah.core.designsystem.ltrIsolate
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

// ------------------------------------------------------------------------------------------------ shared bits

@Composable
internal fun SectionTitle(text: String) {
    Text(text, Modifier.semantics { heading() }, style = ShahTheme.type.titleSmall, color = ShahTheme.colors.textPrimary)
}

/** A card whose lines are separated by a small gap (paragraphs of notes must not touch). */
@Composable
internal fun SpacedCard(content: @Composable ColumnScope.() -> Unit) {
    ShahCard { Column(verticalArrangement = Arrangement.spacedBy(ShahSpace.sm), content = content) }
}

@Composable
internal fun Note(text: String) {
    Text(text, style = ShahTheme.type.bodySmall, color = ShahTheme.colors.textSecondary)
}

/** Latin text (model ids, numbers, URLs, JSON) that must keep its left-to-right order inside Arabic screens. */
@Composable
internal fun LtrBlock(text: String, scroll: Boolean = false) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Text(text, if (scroll) Modifier.horizontalScroll(rememberScrollState()) else Modifier,
            style = ShahTheme.type.notation, color = ShahTheme.colors.textPrimary, softWrap = !scroll)
    }
}

private fun providerName(p: Provider) = when (p) { Provider.ANTHROPIC -> "Anthropic"; Provider.OPENAI -> "OpenAI"; Provider.NONE -> "" }

/**
 * B7: the design-system switch row has no on/off state for TalkBack (its switch is display only), so the state is
 * added here as a state description; the row stays one 48dp+ target that toggles.
 */
@Composable
internal fun SwitchRow(title: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit, modifier: Modifier = Modifier,
                       summary: String? = null, enabled: Boolean = true) {
    val state = stringResource(if (checked) R.string.trust_state_on else R.string.trust_state_off)
    ShahSwitchRow(title, checked, onCheckedChange, modifier.semantics { stateDescription = state }, summary = summary, enabled = enabled)
}

// ------------------------------------------------------------------------------------------------ custom endpoint (R6)

@Composable
internal fun EndpointField(c: AppContainer, settings: CoachSettings) {
    var draft by remember(settings.provider, settings.baseUrl) { mutableStateOf(settings.baseUrl.orEmpty()) }
    val result = remember(draft) { if (draft.isBlank()) null else EndpointValidator.validate(draft) }
    val problem = (result as? EndpointValidator.Result.Invalid)?.problem
    val error = problem?.let {
        stringResource(when (it) {
            EndpointValidator.Problem.NOT_HTTPS -> R.string.trust_endpoint_https
            EndpointValidator.Problem.HAS_CREDENTIALS -> R.string.trust_endpoint_credentials
            EndpointValidator.Problem.HAS_QUERY -> R.string.trust_endpoint_query
            else -> R.string.trust_endpoint_invalid
        })
    }
    SectionTitle(stringResource(R.string.trust_endpoint_title))
    Note(stringResource(R.string.trust_endpoint_sub))
    ShahTextField(draft, { draft = it }, stringResource(R.string.trust_endpoint_label), Modifier.fillMaxWidth(),
        placeholder = "https://", error = error, ltr = true)
    if (settings.baseUrl != null) Note(stringResource(R.string.trust_endpoint_warning, ltrIsolate(EndpointValidator.label(settings.baseUrl))))
    Row(horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm)) {
        val valid = result as? EndpointValidator.Result.Valid
        ShahButton(stringResource(R.string.settings_save), { valid?.let { v -> c.coachSettings.update { it.copy(baseUrl = v.url) } } },
            size = ButtonSize.Small, enabled = valid != null && valid.url != settings.baseUrl)
        ShahButton(stringResource(R.string.settings_clear), { draft = ""; c.coachSettings.update { it.copy(baseUrl = null) } },
            variant = ButtonVariant.Ghost, size = ButtonSize.Small, enabled = settings.baseUrl != null || draft.isNotBlank())
    }
}

// ------------------------------------------------------------------------------------------------ privacy & sharing (M20, M21)

@Composable
internal fun SharingPage(c: AppContainer) {
    val settings by c.coachSettings.settings.collectAsStateWithLifecycle()
    val sharing = settings.sharing
    var confirm by remember { mutableStateOf<Provider?>(null) }
    fun update(change: (DataSharing) -> DataSharing) = c.coachSettings.update { it.copy(sharing = change(it.sharing)) }

    Note(stringResource(R.string.trust_sharing_intro))
    SectionTitle(stringResource(R.string.trust_providers))
    listOf(Provider.ANTHROPIC, Provider.OPENAI).forEach { p ->
        SwitchRow(stringResource(R.string.trust_allow_provider, ltrIsolate(providerName(p))), sharing.allows(p),
            { on -> if (on) confirm = p else update { it.allow(p, false) } },
            summary = stringResource(R.string.trust_allow_provider_sub))
    }
    SectionTitle(stringResource(R.string.trust_what_title))
    SwitchRow(stringResource(R.string.trust_cat_games), sharing.gameHistory, { on -> update { it.with(SharingCategory.GAME_HISTORY, on) } },
        summary = stringResource(R.string.trust_cat_games_sub))
    SwitchRow(stringResource(R.string.trust_cat_profile), sharing.profile, { on -> update { it.with(SharingCategory.PROFILE, on) } },
        summary = stringResource(R.string.trust_cat_profile_sub))
    SwitchRow(stringResource(R.string.trust_cat_names), sharing.playerNames, { on -> update { it.with(SharingCategory.PLAYER_NAMES, on) } },
        summary = stringResource(R.string.trust_cat_names_sub))

    SectionTitle(stringResource(R.string.trust_sent_title))
    ShahCard {
        Note(stringResource(R.string.trust_sent_always))
        Note(stringResource(R.string.trust_sent_never))
    }
    SectionTitle(stringResource(R.string.trust_preview_title))
    Note(stringResource(R.string.trust_preview_sub))
    val preview by produceState<SharingPreview?>(null, sharing.gameHistory, sharing.profile, sharing.playerNames) {
        value = withContext(Dispatchers.IO) { runCatching { buildPreview(c, sharing) }.getOrNull() ?: SharingPreview(null, null) }
    }
    val shown = preview
    if (shown != null) {
        ShahCard {
            Note(stringResource(R.string.trust_preview_games))
            if (!sharing.gameHistory) Text(stringResource(R.string.trust_preview_none), style = ShahTheme.type.bodySmall)
            else LtrBlock(shown.games ?: stringResource(R.string.trust_preview_nogames), scroll = true)
            Note(stringResource(R.string.trust_preview_profile))
            if (!sharing.profile) Text(stringResource(R.string.trust_preview_none), style = ShahTheme.type.bodySmall)
            else LtrBlock(shown.profile ?: stringResource(R.string.trust_preview_noprofile), scroll = true)
        }
    }

    confirm?.let { p ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text(stringResource(R.string.trust_confirm_title, ltrIsolate(providerName(p)))) },
            text = { Text(stringResource(R.string.trust_confirm_body, ltrIsolate(providerName(p)))) },
            confirmButton = { TextButton({ update { it.allow(p, true) }; confirm = null }) { Text(stringResource(R.string.trust_confirm_allow)) } },
            dismissButton = { TextButton({ confirm = null }) { Text(stringResource(R.string.trust_confirm_cancel)) } },
        )
    }
}

internal data class SharingPreview(val games: String?, val profile: String?)

/** Runs the real code path (tool + minimiser, profile prompt block) on the user's own data: exactly what would be sent. */
private suspend fun buildPreview(c: AppContainer, sharing: DataSharing): SharingPreview {
    val ports = c.coachPorts
    val games = if (!sharing.gameHistory) null else {
        val minimizer = Minimizer(sharing.playerNames, NameBook(), runCatching { ports.ownNames() }.getOrDefault(emptyList()))
        val result = CoachToolbox(ports, sharing = sharing).execute(
            ToolCall("preview", "list_recent_games", buildJsonObject { put("limit", 1) }), EvidenceLedger(), minimizer)
        val json = Json { prettyPrint = true }
        val parsed = runCatching { json.parseToJsonElement(result.content) }.getOrNull()
        val text = parsed?.let { json.encodeToString(kotlinx.serialization.json.JsonElement.serializer(), it) } ?: result.content
        text.takeIf { it.contains("\"id\"") }
    }
    val profile = if (!sharing.profile) null else ports.profile?.profile()?.let { CoachPrompts.profileBlock(it) }
    return SharingPreview(games, profile)
}

// ------------------------------------------------------------------------------------------------ usage meter and limits (M12, M19)

@Composable
internal fun UsagePage(c: AppContainer) {
    val settings by c.coachSettings.settings.collectAsStateWithLifecycle()
    val limits = settings.limits
    val tick by produceState(0) { while (true) { delay(1_000); value += 1 } }
    val today = remember(tick) { c.usageLedger.todayTotals() }
    val month = remember(tick) { c.usageLedger.monthTotals() }

    Note(stringResource(R.string.trust_usage_intro))
    UsageCard(stringResource(R.string.trust_today), today, limits.dailyQuestions.takeIf { limits.questionsCapped }, limits.dailyMicros)
    UsageCard(stringResource(R.string.trust_month), month, null, limits.monthlyMicros)
    if (month.byModel.isNotEmpty()) {
        SectionTitle(stringResource(R.string.trust_by_model))
        ShahCard {
            month.byModel.entries.sortedByDescending { it.value.costMicros }.forEach { (key, u) ->
                val provider = key.substringBefore('/'); val model = key.substringAfter('/')
                val known = runCatching { CoachPrices.price(Provider.valueOf(provider), model) != null }.getOrDefault(false)
                LtrBlock("$model")
                Note(stringResource(R.string.trust_model_line, u.requests, formatUsd(u.costMicros).let(::ltrIsolate)) +
                    if (known) "" else " · " + stringResource(R.string.trust_price_assumed))
            }
        }
    }

    SectionTitle(stringResource(R.string.trust_limits_title))
    Note(stringResource(R.string.trust_limits_sub))
    val noLimit = stringResource(R.string.trust_no_limit)
    SwitchRow(stringResource(R.string.trust_pause), limits.paused, { on -> c.coachSettings.update { it.copy(limits = it.limits.copy(paused = on)) } },
        summary = stringResource(R.string.trust_pause_sub))
    Choices(R.string.trust_limit_questions, limits.dailyQuestions,
        optionsWith(SpendingLimits.QUESTION_CHOICES, limits.dailyQuestions) { if (it == SpendingLimits.NO_LIMIT) noLimit else it.toString() }) { v ->
        c.coachSettings.update { it.copy(limits = it.limits.copy(dailyQuestions = v)) }
    }
    Choices(R.string.trust_limit_daily, limits.dailyUsd,
        optionsWith(SpendingLimits.DAILY_USD_CHOICES, limits.dailyUsd) { if (it <= 0.0) noLimit else ltrIsolate("$" + String.format(java.util.Locale.ROOT, "%.2f", it)) }) { v ->
        c.coachSettings.update { it.copy(limits = it.limits.copy(dailyUsd = v)) }
    }
    Choices(R.string.trust_limit_monthly, limits.monthlyUsd,
        optionsWith(SpendingLimits.MONTHLY_USD_CHOICES, limits.monthlyUsd) { if (it <= 0.0) noLimit else ltrIsolate("$" + String.format(java.util.Locale.ROOT, "%.2f", it)) }) { v ->
        c.coachSettings.update { it.copy(limits = it.limits.copy(monthlyUsd = v)) }
    }

    SectionTitle(stringResource(R.string.trust_auto_title))
    val gated = settings.provider == Provider.NONE || !settings.sharing.allows(settings.provider) || !settings.sharing.gameHistory
    SwitchRow(stringResource(R.string.trust_auto), settings.autoReport && !gated, { on ->
        c.coachSettings.update { it.copy(autoReport = on) }
        if (on) c.autoReports.start()
    }, summary = stringResource(R.string.trust_auto_sub), enabled = !gated)
    if (gated) Note(stringResource(R.string.trust_auto_needs))
    Note(stringResource(R.string.trust_prices_note, ltrIsolate(CoachPrices.AS_OF)))
}

private fun <T> optionsWith(choices: List<T>, current: T, label: (T) -> String): List<Pair<T, String>> =
    (if (current in choices) choices else (choices + current).sortedBy { it.toString().toDouble() }).map { it to label(it) }

@Composable
private fun UsageCard(title: String, totals: UsageTotals, questionLimit: Int?, costCapMicros: Long) {
    ShahCard {
        Text(title, style = ShahTheme.type.titleSmall)
        Stat(R.string.trust_stat_questions, ltrIsolate(if (questionLimit != null) "${totals.questions} / $questionLimit" else "${totals.questions}"))
        Stat(R.string.trust_stat_requests, ltrIsolate(totals.requests.toString()))
        Stat(R.string.trust_stat_input, ltrIsolate(compact(totals.inputTokens)))
        Stat(R.string.trust_stat_output, ltrIsolate(compact(totals.outputTokens)))
        Stat(R.string.trust_stat_cost, ltrIsolate(if (costCapMicros == Long.MAX_VALUE) formatUsd(totals.costMicros) else "${formatUsd(totals.costMicros)} / ${formatUsd(costCapMicros)}"))
    }
}

@Composable
private fun Stat(label: Int, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(stringResource(label), Modifier.weight(1f), style = ShahTheme.type.bodySmall, color = ShahTheme.colors.textSecondary)
        Text(value, style = ShahTheme.type.bodySmall)
    }
}

internal fun compact(n: Long): String = when {
    n >= 1_000_000 -> String.format(java.util.Locale.ROOT, "%.1fM", n / 1_000_000.0)
    n >= 10_000 -> String.format(java.util.Locale.ROOT, "%.0fk", n / 1_000.0)
    n >= 1_000 -> String.format(java.util.Locale.ROOT, "%.1fk", n / 1_000.0)
    else -> n.toString()
}

// ------------------------------------------------------------------------------------------------ diagnostics (M24)

@Composable
internal fun DiagnosticsPage(c: AppContainer) {
    val context = LocalContext.current
    var version by remember { mutableIntStateOf(0) }
    val calls = remember(version) { c.diagnostics.calls }
    var copied by remember { mutableStateOf(false) }
    Note(stringResource(R.string.trust_diag_intro))
    Row(horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm)) {
        ShahButton(stringResource(R.string.trust_diag_copy), {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("Shah coach diagnostics", c.diagnostics.report(BuildConfig.VERSION_NAME)))
            copied = true
        }, size = ButtonSize.Small, enabled = calls.isNotEmpty())
        ShahButton(stringResource(R.string.settings_clear), { c.diagnostics.clear(); version++; copied = false },
            variant = ButtonVariant.Ghost, size = ButtonSize.Small, enabled = calls.isNotEmpty())
    }
    if (copied) Note(stringResource(R.string.trust_diag_copied))
    if (calls.isEmpty()) Note(stringResource(R.string.trust_diag_empty))
    calls.forEach { CallRow(it) }
}

@Composable
private fun CallRow(t: CallTrace) {
    val time = remember(t.atMillis) {
        DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT).withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(t.atMillis))
    }
    ShahCard {
        Text(ltrIsolate(time), style = ShahTheme.type.labelSmall, color = ShahTheme.colors.textSecondary)
        LtrBlock("${providerName(t.provider)} · ${t.model} · ${t.endpoint}")
        Note(stringResource(R.string.trust_diag_line, t.latencyMs, ltrIsolate(compact(t.inputTokens.toLong())),
            ltrIsolate(compact(t.outputTokens.toLong())), ltrIsolate(formatUsd(t.costMicros))))
        if (t.toolCalls.isNotEmpty()) Note(stringResource(R.string.trust_diag_tools, ltrIsolate(t.toolCalls.joinToString(", "))))
        t.error?.let { Text(stringResource(R.string.trust_diag_error, ltrIsolate(it)), style = ShahTheme.type.bodySmall, color = ShahTheme.colors.danger) }
    }
}
