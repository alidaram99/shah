package io.miro.shah.feature.memory

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import io.miro.shah.R
import io.miro.shah.core.designsystem.components.session.RepeatOutcome
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Plain names and one-sentence explanations of the pattern keys (M5). Unknown keys fall back to a generic label. */
@Composable
fun patternName(key: String): String = stringResource(
    when (key) {
        "HANGING_PIECE" -> R.string.mem_pat_hanging
        "MISSED_FREE_PIECE" -> R.string.mem_pat_free_piece
        "MISSED_THREAT" -> R.string.mem_pat_threat
        "MISSED_TACTIC" -> R.string.mem_pat_tactic
        "ALLOWED_TACTIC" -> R.string.mem_pat_allowed_tactic
        "MISSED_MATE" -> R.string.mem_pat_mate
        "ALLOWED_MATE" -> R.string.mem_pat_allowed_mate
        "FORK" -> R.string.mem_pat_fork
        "PIN" -> R.string.mem_pat_pin
        "SKEWER" -> R.string.mem_pat_skewer
        "DISCOVERED_ATTACK" -> R.string.mem_pat_discovered
        "BACK_RANK" -> R.string.mem_pat_back_rank
        "TRAPPED_PIECE" -> R.string.mem_pat_trapped
        "TIME_PRESSURE" -> R.string.mem_pat_time
        "OPENING_PHASE" -> R.string.mem_pat_opening
        else -> R.string.mem_pat_other
    },
)

@Composable
fun patternExplanation(key: String): String = stringResource(
    when (key) {
        "HANGING_PIECE" -> R.string.mem_explain_hanging
        "MISSED_FREE_PIECE" -> R.string.mem_explain_free_piece
        "MISSED_THREAT" -> R.string.mem_explain_threat
        "MISSED_TACTIC" -> R.string.mem_explain_tactic
        "ALLOWED_TACTIC" -> R.string.mem_explain_allowed_tactic
        "MISSED_MATE" -> R.string.mem_explain_mate
        "ALLOWED_MATE" -> R.string.mem_explain_allowed_mate
        "FORK" -> R.string.mem_explain_fork
        "PIN" -> R.string.mem_explain_pin
        "SKEWER" -> R.string.mem_explain_skewer
        "DISCOVERED_ATTACK" -> R.string.mem_explain_discovered
        "BACK_RANK" -> R.string.mem_explain_back_rank
        "TRAPPED_PIECE" -> R.string.mem_explain_trapped
        "TIME_PRESSURE" -> R.string.mem_explain_time
        "OPENING_PHASE" -> R.string.mem_explain_opening
        else -> R.string.mem_explain_other
    },
)

/** Dates for memory screens: Iraqi month names with Western digits in Arabic (05 "D2"), the device locale otherwise. */
@Composable
fun memoryDate(ms: Long?, pattern: String = "d MMM"): String {
    ms ?: return ""
    val config = LocalConfiguration.current.locales[0]
    val locale = remember(config) { if (config.language == "ar") Locale.forLanguageTag("ar-IQ-u-nu-latn") else config }
    return remember(ms, locale, pattern) {
        DateTimeFormatter.ofPattern(pattern, locale).format(Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()))
    }
}

/** The status word of a repeat marker (two-state fallback says "Didn't repeat" for everything that was not a repeat). */
@Composable
fun outcomeWord(outcome: RepeatOutcome, twoState: Boolean): String = stringResource(
    when {
        outcome == RepeatOutcome.Repeated || outcome == RepeatOutcome.Mixed -> R.string.mem_status_repeated
        twoState -> R.string.mem_status_didnt_repeat
        outcome == RepeatOutcome.Avoided -> R.string.mem_status_avoided
        else -> R.string.mem_status_not_seen
    },
)
