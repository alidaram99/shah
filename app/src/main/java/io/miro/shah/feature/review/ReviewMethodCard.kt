package io.miro.shah.feature.review

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import io.miro.shah.R
import io.miro.shah.core.data.db.AnalysisStatus
import io.miro.shah.core.data.library.DeclaredSource
import io.miro.shah.core.designsystem.ShahSpace
import io.miro.shah.core.designsystem.ShahTheme
import io.miro.shah.core.designsystem.components.ShahCard
import io.miro.shah.core.designsystem.ltrIsolate

/**
 * "How this review was made" (F16) with where the game came from (F18) and, behind "Details", the diagnostics of
 * every stored analysis (F17: engine, machine, search, coverage and missing moves). Technical terms stay behind the
 * fold (main-screen word rules).
 */
@Composable
internal fun ReviewMethodCard(method: ReviewMethod) {
    if (method.origin == null) return
    var open by rememberSaveable { mutableStateOf(false) }
    ShahCard(onClick = { open = !open }) {
        Column(verticalArrangement = Arrangement.spacedBy(ShahSpace.xs)) {
            Text(
                stringResource(R.string.review_method_title), style = ShahTheme.type.titleSmall, color = ShahTheme.colors.textPrimary,
                modifier = Modifier.semantics { heading() },
            )
            Body(sourceLine(method))
            declaredLine(method)?.let { Body(it) }
            if (method.vsComputer) Body(stringResource(R.string.review_method_vs_computer))
            Body(labelsLine(method.labels))
            method.evals?.let { Body(stringResource(R.string.review_method_evals_from, engineName(it))) }
            Body(stringResource(R.string.review_method_how))
            Text(
                stringResource(if (open) R.string.review_method_hide else R.string.review_method_details),
                style = ShahTheme.type.label, color = ShahTheme.colors.primary, modifier = Modifier.padding(top = ShahSpace.xs),
            )
            if (open) {
                listOfNotNull(method.labels, method.evals).forEach { Diagnostics(it) }
                method.unused.forEach { Diagnostics(it) }
                method.originalSha?.let { Caption(stringResource(R.string.review_diag_original, ltrIsolate(it))) }
                if (method.labels == null && method.evals == null && method.unused.isEmpty()) Caption(stringResource(R.string.review_diag_nothing))
            }
        }
    }
}

@Composable
private fun Body(text: String) = Text(text, style = ShahTheme.type.bodySmall, color = ShahTheme.colors.textPrimary)

@Composable
private fun Caption(text: String) = Text(text, style = ShahTheme.type.caption, color = ShahTheme.colors.textSecondary)

@Composable
private fun sourceLine(m: ReviewMethod): String = when (m.origin) {
    GameSourceKind.CHESSCOM -> stringResource(R.string.review_method_source_chesscom)
    GameSourceKind.CHESSKEY -> stringResource(R.string.review_method_source_chesskey)
    GameSourceKind.SHAH -> stringResource(R.string.review_method_source_shah)
    GameSourceKind.EXAMPLE -> stringResource(R.string.review_method_source_example)
    GameSourceKind.PGN -> m.sourceName?.let { stringResource(R.string.review_method_source_file, ltrIsolate(it)) }
        ?: stringResource(R.string.review_method_source_paste)
    null -> ""
}

@Composable
private fun declaredLine(m: ReviewMethod): String? = when (m.declared) {
    DeclaredSource.OWN -> stringResource(R.string.review_method_declared_own)
    DeclaredSource.PUBLISHED -> stringResource(R.string.review_method_declared_published)
    DeclaredSource.PERMITTED -> stringResource(R.string.review_method_declared_permitted)
    else -> null
}

@Composable
private fun engineName(a: ReviewMethod.AnalysisInfo): String = a.engine?.let(::ltrIsolate) ?: stringResource(R.string.review_method_engine_generic)

@Composable
private fun labelsLine(a: ReviewMethod.AnalysisInfo?): String = when {
    a == null -> stringResource(R.string.review_method_none)
    a.source == LabelSource.CHESSKEY && a.device == "desktop" -> stringResource(R.string.review_method_labels_desktop, engineName(a))
    a.source == LabelSource.CHESSKEY -> stringResource(R.string.review_method_labels_chesskey, engineName(a))
    else -> stringResource(R.string.review_method_labels_phone, engineName(a))
}

@Composable
private fun Diagnostics(a: ReviewMethod.AnalysisInfo) {
    Column(Modifier.padding(top = ShahSpace.sm), verticalArrangement = Arrangement.spacedBy(2.dpCompat)) {
        Text(
            stringResource(if (a.source == LabelSource.SHAH) R.string.review_diag_shah else R.string.review_diag_chesskey),
            style = ShahTheme.type.label, color = ShahTheme.colors.textPrimary,
        )
        when (a.status) {
            AnalysisStatus.PENDING_PGN -> Caption(stringResource(R.string.review_diag_pending))
            AnalysisStatus.REJECTED -> Caption(stringResource(R.string.review_diag_rejected, a.statusReason?.let(::ltrIsolate) ?: "—"))
        }
        a.engine?.let { Caption(stringResource(R.string.review_diag_engine, ltrIsolate(it))) }
        when (a.device) {
            "desktop" -> Caption(stringResource(R.string.review_diag_device_desktop))
            "phone" -> Caption(stringResource(R.string.review_diag_device_phone))
        }
        a.depth?.let { Caption(stringResource(R.string.review_diag_depth, it)) }
        a.pass?.let { Caption(stringResource(R.string.review_diag_pass, passName(it))) }
        a.linesPerPosition?.let { Caption(stringResource(R.string.review_diag_lines, it)) }
        a.classifier?.let { Caption(stringResource(R.string.review_diag_rules, ltrIsolate(it))) }
        Caption(stringResource(if (a.full) R.string.review_diag_level_full else R.string.review_diag_level_labels))
        if (a.status == AnalysisStatus.READY) {
            Caption(stringResource(R.string.review_diag_coverage, a.covered, a.expected))
            Caption(
                if (a.missing.isEmpty()) stringResource(R.string.review_diag_complete)
                else stringResource(R.string.review_diag_missing, ltrIsolate(a.missing.joinToString(", ") { r -> if (r.first == r.last) "${r.first}" else "${r.first}–${r.last}" })),
            )
        }
    }
}

@Composable
private fun passName(pass: String): String = when (pass.uppercase()) {
    "QUICK" -> stringResource(R.string.review_diag_pass_quick)
    "STANDARD" -> stringResource(R.string.review_diag_pass_standard)
    "DEEP" -> stringResource(R.string.review_diag_pass_deep)
    else -> ltrIsolate(pass)
}

private val Int.dpCompat get() = androidx.compose.ui.unit.Dp(this.toFloat())
