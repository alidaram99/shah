package io.miro.shah.settings

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.work.WorkInfo
import androidx.work.WorkManager
import io.miro.shah.AppContainer
import io.miro.shah.BuildConfig
import io.miro.shah.R
import io.miro.shah.core.data.analysis.AnalysisScheduler
import io.miro.shah.core.designsystem.ShahSpace
import io.miro.shah.core.designsystem.ShahTheme
import io.miro.shah.core.designsystem.components.ButtonSize
import io.miro.shah.core.designsystem.components.ButtonVariant
import io.miro.shah.core.designsystem.components.ShahButton
import io.miro.shah.core.designsystem.components.ShahCard
import io.miro.shah.core.designsystem.components.ShahSwitchRow
import io.miro.shah.core.designsystem.ltrIsolate
import io.miro.shah.security.TokenStore
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.flow.map

const val SOURCE_URL = "https://github.com/alidaram99/shah"
private const val ENGINE_ID = "Stockfish 15.1 · nn-ad9b42354671"

private fun open(context: android.content.Context, url: String) {
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
}

/** A tappable link row that TalkBack reads as a link/button and that keeps a 48dp+ target. */
@Composable
private fun UrlRow(label: String, url: String) {
    val context = LocalContext.current
    ShellUrl(label, url) { open(context, url) }
}

@Composable
private fun ShellUrl(label: String, url: String, onClick: () -> Unit) {
    androidx.compose.material3.Surface(onClick = onClick, color = ShahTheme.colors.surface, shape = androidx.compose.material3.MaterialTheme.shapes.medium,
        modifier = Modifier.semantics { role = Role.Button }) {
        Column(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 8.dp)) {
            Text(label, style = ShahTheme.type.titleSmall)
            LtrBlock(url)
        }
    }
}


// ------------------------------------------------------------------------------------------------ privacy (B8, S3)

@Composable
internal fun PrivacyPage(open: (SettingsPage) -> Unit) {
    Note(stringResource(R.string.privacy_intro))
    SectionTitle(stringResource(R.string.privacy_stays_title))
    ShahCard { Text(stringResource(R.string.privacy_stays_body), style = ShahTheme.type.body) }
    SectionTitle(stringResource(R.string.privacy_sent_title))
    ShahCard {
        Column(verticalArrangement = Arrangement.spacedBy(ShahSpace.md)) {
            Text(stringResource(R.string.privacy_sent_chesscom), style = ShahTheme.type.body)
            Text(stringResource(R.string.privacy_sent_lichess), style = ShahTheme.type.body)
            Text(stringResource(R.string.privacy_sent_updates), style = ShahTheme.type.body)
            Text(stringResource(R.string.privacy_sent_ai), style = ShahTheme.type.body)
        }
    }
    SectionTitle(stringResource(R.string.privacy_never_title))
    ShahCard { Text(stringResource(R.string.privacy_never_body), style = ShahTheme.type.body) }
    ShellLink(R.string.trust_sharing_title) { open(SettingsPage.AI_SHARING) }
    ShellLink(R.string.sources_title) { open(SettingsPage.SOURCES) }
}

// ------------------------------------------------------------------------------------------------ about and licences (B9)

@Composable
internal fun AboutPage(c: AppContainer, open: (SettingsPage) -> Unit) {
    val context = LocalContext.current
    io.miro.shah.ui.common.BrandMark(60.dp)
    io.miro.shah.ui.common.Wordmark(stringResource(R.string.app_name))
    ShahCard {
        InfoLine(R.string.about_version_label, BuildConfig.VERSION_NAME)
        InfoLine(R.string.about_revision, BuildConfig.SOURCE_REVISION)
        InfoLine(R.string.about_engine, ENGINE_ID)
        InfoLine(R.string.about_package, BuildConfig.APPLICATION_ID)
    }
    SectionTitle(stringResource(R.string.about_gpl_title))
    ShahCard { Text(stringResource(R.string.about_gpl_body), style = ShahTheme.type.body) }
    UrlRow(stringResource(R.string.about_source), SOURCE_URL)
    ShellLink(R.string.licences_title) { open(SettingsPage.LICENCES) }
    ShellLink(R.string.privacy_title) { open(SettingsPage.PRIVACY) }
    ShellLink(R.string.update_check) {
        c.updater.checkNow()
        open(SettingsPage.UPDATES)
    }
    Note(stringResource(R.string.about_credit_sounds))
}

@Composable
private fun InfoLine(label: Int, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ShahSpace.md)) {
        // The label keeps its natural width (it must not wrap beside a long value such as the engine id).
        Text(stringResource(label), style = ShahTheme.type.bodySmall, color = ShahTheme.colors.textSecondary)
        Spacer(Modifier.weight(1f))
        LtrBlock(value)
    }
}

private data class Licence(val name: Int, val licence: String, val use: Int, val url: String?)

private val LICENCES = listOf(
    Licence(R.string.lic_shah, "GPL-3.0-or-later", R.string.lic_shah_use, SOURCE_URL),
    Licence(R.string.lic_stockfish, "GPL-3.0", R.string.lic_stockfish_use, "https://github.com/official-stockfish/Stockfish"),
    Licence(R.string.lic_lichess, "CC0 1.0", R.string.lic_lichess_use, "https://database.lichess.org/#puzzles"),
    Licence(R.string.lic_plex, "SIL OFL 1.1", R.string.lic_plex_use, "https://github.com/IBM/plex"),
    Licence(R.string.lic_inter, "SIL OFL 1.1", R.string.lic_inter_use, "https://github.com/rsms/inter"),
    Licence(R.string.lic_cburnett, "GPL-2.0-or-later", R.string.lic_cburnett_use, "https://github.com/lichess-org/lila/tree/master/public/piece/cburnett"),
    Licence(R.string.lic_merida, "GPL-2.0-or-later", R.string.lic_merida_use, "https://github.com/lichess-org/lila/tree/master/public/piece/merida"),
    Licence(R.string.lic_chesslib, "Apache-2.0", R.string.lic_chesslib_use, "https://github.com/bhlangonijr/chesslib"),
    Licence(R.string.lic_androidx, "Apache-2.0", R.string.lic_androidx_use, "https://developer.android.com/jetpack"),
    Licence(R.string.lic_kotlin, "Apache-2.0", R.string.lic_kotlin_use, "https://github.com/JetBrains/kotlin"),
    Licence(R.string.lic_okhttp, "Apache-2.0", R.string.lic_okhttp_use, "https://github.com/square/okhttp"),
    Licence(R.string.lic_sounds, "GPL-3.0-or-later", R.string.lic_sounds_use, null),
)

@Composable
internal fun LicencesPage() {
    val context = LocalContext.current
    Note(stringResource(R.string.licences_intro))
    LICENCES.forEach { l ->
        SpacedCard {
            Text(stringResource(l.name), style = ShahTheme.type.titleSmall)
            LtrBlock(l.licence)
            Note(stringResource(l.use))
            l.url?.let { url ->
                LtrBlock(url)
                ShahButton(stringResource(R.string.licences_open), { open(context, url) }, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
            }
        }
    }
    Note(stringResource(R.string.licences_texts))
}

// ------------------------------------------------------------------------------------------------ sources (S1–S3)

@Composable
internal fun SourcesPage(c: AppContainer, open: (SettingsPage) -> Unit) {
    val prefs by c.settings.prefs.collectAsStateWithLifecycle()
    val coach by c.coachSettings.settings.collectAsStateWithLifecycle()
    val username by remember { c.data.account.observeUsername() }.collectAsStateWithLifecycle(initialValue = null)
    var hasToken by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { hasToken = runCatching { c.tokens.get(TokenStore.LICHESS) != null }.getOrDefault(false) }

    Note(stringResource(R.string.sources_intro))
    SectionTitle(stringResource(R.string.sources_chesscom))
    SwitchRow(stringResource(R.string.sources_chesscom_sync), !prefs.chessComPaused,
        { on -> c.settings.update { it.copy(chessComPaused = !on) } },
        summary = if (username.isNullOrBlank()) stringResource(R.string.sources_chesscom_none)
        else stringResource(R.string.sources_chesscom_sub, ltrIsolate(username.orEmpty())))
    SectionTitle(stringResource(R.string.sources_lichess))
    SwitchRow(stringResource(R.string.sources_lichess_explorer), !prefs.lichessPaused,
        { on -> c.settings.update { it.copy(lichessPaused = !on) } },
        summary = stringResource(if (hasToken) R.string.sources_lichess_sub_token else R.string.sources_lichess_sub))
    SectionTitle(stringResource(R.string.sources_purposes))
    SwitchRow(stringResource(R.string.sources_analyse_phone), prefs.backgroundAnalysis, { on ->
        c.settings.update { it.copy(backgroundAnalysis = on) }
        c.applyBackgroundAnalysis(on)
    }, summary = stringResource(R.string.sources_analyse_phone_sub))
    SwitchRow(stringResource(R.string.settings_upgrade), prefs.reanalyseImported, { on ->
        c.settings.update { it.copy(reanalyseImported = on) }
        c.applyReanalyseImported(on)
    })
    ShellLink(R.string.sources_ai_link) { open(SettingsPage.AI_SHARING) }

    SectionTitle(stringResource(R.string.sources_holds))
    val holds = remember(prefs, coach, username) { SourceHold.compute(prefs, coach, username) }
    if (holds.isEmpty()) Note(stringResource(R.string.sources_holds_none))
    holds.forEach { hold ->
        ShahCard { Text(stringResource(holdText(hold)), style = ShahTheme.type.body) }
    }
    SectionTitle(stringResource(R.string.sources_never_title))
    ShahCard { Text(stringResource(R.string.sources_never_body), style = ShahTheme.type.body) }
}

private fun holdText(h: SourceHold) = when (h) {
    SourceHold.CHESSCOM_PAUSED -> R.string.hold_chesscom_paused
    SourceHold.NO_CHESSCOM_ACCOUNT -> R.string.hold_no_account
    SourceHold.BACKGROUND_ANALYSIS_OFF -> R.string.hold_background_off
    SourceHold.LICHESS_PAUSED -> R.string.hold_lichess_paused
    SourceHold.AI_NOT_ALLOWED -> R.string.hold_ai_not_allowed
    SourceHold.AI_GAMES_NOT_SHARED -> R.string.hold_ai_games
}

// ------------------------------------------------------------------------------------------------ background workers (N2)

@Composable
internal fun BackgroundPage(c: AppContainer) {
    val prefs by c.settings.prefs.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val wm = remember { WorkManager.getInstance(context) }
    val periodic by remember { wm.getWorkInfosForUniqueWorkFlow(AnalysisScheduler.PERIODIC).map { it.firstOrNull() } }
        .collectAsStateWithLifecycle(initialValue = null)
    val queue by remember { wm.getWorkInfosForUniqueWorkFlow(AnalysisScheduler.QUEUE).map { it.firstOrNull() } }
        .collectAsStateWithLifecycle(initialValue = null)

    Note(stringResource(R.string.bg_intro))
    SectionTitle(stringResource(R.string.bg_analysis_title))
    SpacedCard {
        Text(stringResource(R.string.bg_analysis_what), style = ShahTheme.type.body)
        Note(stringResource(R.string.bg_analysis_when))
        Note(stringResource(R.string.bg_analysis_constraints))
        Note(stringResource(R.string.bg_analysis_limit))
        val running = periodic?.state == WorkInfo.State.RUNNING || queue?.state == WorkInfo.State.RUNNING
        val status = when {
            !prefs.backgroundAnalysis -> R.string.bg_status_off
            running -> R.string.bg_status_running
            periodic?.state == WorkInfo.State.ENQUEUED || queue?.state == WorkInfo.State.ENQUEUED -> R.string.bg_status_waiting
            else -> R.string.bg_status_idle
        }
        Text(stringResource(status), style = ShahTheme.type.titleSmall)
        val next = periodic?.takeIf { prefs.backgroundAnalysis && it.state == WorkInfo.State.ENQUEUED }
            ?.nextScheduleTimeMillis?.takeIf { it > 0 && it != Long.MAX_VALUE }
        if (next != null) {
            val text = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT).withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(next))
            Note(stringResource(R.string.bg_next, ltrIsolate(text)))
        }
    }
    SwitchRow(stringResource(R.string.onb_background_title), prefs.backgroundAnalysis, { on ->
        c.settings.update { it.copy(backgroundAnalysis = on) }
        c.applyBackgroundAnalysis(on)
    }, summary = stringResource(R.string.onb_background_sub))
    ShahButton(stringResource(R.string.bg_analyse_now), { AnalysisScheduler.runSoon(context) }, variant = ButtonVariant.Secondary,
        enabled = prefs.backgroundAnalysis)

    SectionTitle(stringResource(R.string.bg_sync_title))
    ShahCard { Text(stringResource(R.string.bg_sync_body), style = ShahTheme.type.body) }
    SectionTitle(stringResource(R.string.bg_update_title))
    ShahCard { Text(stringResource(R.string.bg_update_body), style = ShahTheme.type.body) }
    SectionTitle(stringResource(R.string.bg_ai_title))
    ShahCard { Text(stringResource(R.string.bg_ai_body), style = ShahTheme.type.body) }
}
