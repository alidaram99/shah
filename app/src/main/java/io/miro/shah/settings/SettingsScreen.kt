package io.miro.shah.settings

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.miro.shah.AppContainer
import io.miro.shah.BuildConfig
import io.miro.shah.R
import io.miro.shah.core.designsystem.ShahTheme
import io.miro.shah.core.designsystem.ShahSpace
import io.miro.shah.core.designsystem.board.BoardInteraction
import io.miro.shah.core.designsystem.board.BoardPosition
import io.miro.shah.core.designsystem.board.ChessBoard
import io.miro.shah.core.designsystem.board.ChessBoardState
import io.miro.shah.core.designsystem.board.CoordinatesMode
import io.miro.shah.core.designsystem.board.PieceSet
import io.miro.shah.core.designsystem.components.ShahTopBar
import io.miro.shah.core.designsystem.components.ShahSwitchRow
import io.miro.shah.core.designsystem.icons.ShahIcons
import io.miro.shah.onboarding.OnboardingHost
import io.miro.shah.onboarding.OnboardingMode
import io.miro.shah.onboarding.OnboardingViewModel
import io.miro.shah.ui.common.BrandMark
import io.miro.shah.ui.common.Wordmark
import io.miro.shah.update.UpdateStatus

internal enum class SettingsPage(val route: String, val title: Int) {
    MAIN("settings", R.string.settings_title),
    LANGUAGE("settings/language", R.string.settings_language),
    APPEARANCE("settings/appearance", R.string.settings_appearance),
    BOARD("settings/board", R.string.settings_board),
    AI("settings/ai", R.string.settings_ai),
    DATA("settings/data", R.string.settings_data),
    LINK("settings/link", R.string.settings_link),
    IMPORT("settings/import", R.string.settings_reimport),
    ABOUT("settings/about", R.string.about_title),
    LICENCES("settings/licences", R.string.licences_title),
    UPDATES("settings/updates", R.string.update_title),
    AI_SHARING("settings/ai/sharing", R.string.trust_sharing_title),
    AI_USAGE("settings/ai/usage", R.string.trust_usage_title),
    AI_DIAGNOSTICS("settings/ai/diagnostics", R.string.trust_diag_title),
    PRIVACY("settings/privacy", R.string.privacy_title),
    SOURCES("settings/sources", R.string.sources_title),
    BACKGROUND("settings/background", R.string.bg_title),
    /** v0.2: daily study reminder (N2) and learning backup (B1). */
    REMINDER("settings/reminder", R.string.mem_rem_title),
    BACKUP("settings/backup", R.string.mem_bk_title),
}

@Composable
internal fun SettingsScreen(page: SettingsPage, c: AppContainer, back: () -> Unit, openMemory: () -> Unit = {}, open: (SettingsPage) -> Unit) {
    if (page == SettingsPage.IMPORT || page == SettingsPage.LINK) {
        val mode = if (page == SettingsPage.IMPORT) OnboardingMode.IMPORT else OnboardingMode.LINK_ACCOUNT
        OnboardingHost(viewModel { OnboardingViewModel(c, mode) }, back)
        return
    }
    val prefs by c.settings.prefs.collectAsStateWithLifecycle()
    val context = LocalContext.current
    ShellPage(page.title, back) {
        when (page) {
            SettingsPage.MAIN -> listOf(SettingsPage.LANGUAGE, SettingsPage.APPEARANCE, SettingsPage.REMINDER, SettingsPage.BOARD,
                SettingsPage.AI, SettingsPage.SOURCES, SettingsPage.DATA, SettingsPage.BACKGROUND, SettingsPage.PRIVACY,
                SettingsPage.ABOUT).forEach { ShellLink(it.title) { open(it) } }
            SettingsPage.LANGUAGE -> Choices(
                R.string.settings_language, prefs.language,
                listOf(AppLanguage.SYSTEM to stringResource(R.string.settings_system),
                    AppLanguage.ARABIC to stringResource(R.string.onb_name_ar),
                    AppLanguage.ENGLISH to stringResource(R.string.onb_name_en)),
            ) { language ->
                if (language != prefs.language) {
                    c.settings.update { it.copy(language = language) }
                    AppLocale.apply(context, language)
                    if (Build.VERSION.SDK_INT < 33) (context as? Activity)?.recreate()
                }
            }
            SettingsPage.APPEARANCE -> {
                Choices(R.string.settings_appearance, prefs.theme, labels(ThemeMode.entries,
                    R.string.settings_system, R.string.settings_light, R.string.settings_dark)) { theme ->
                    c.settings.update { it.copy(theme = theme) }
                }
                SwitchRow(stringResource(R.string.settings_motion), prefs.reduceMotion,
                    { value -> c.settings.update { it.copy(reduceMotion = value) } })
            }
            SettingsPage.BOARD -> BoardSettings(prefs, c.settings)
            SettingsPage.AI -> CoachSettingsScreen(c, open)
            SettingsPage.AI_SHARING -> SharingPage(c)
            SettingsPage.AI_USAGE -> UsagePage(c)
            SettingsPage.AI_DIAGNOSTICS -> DiagnosticsPage(c)
            SettingsPage.PRIVACY -> PrivacyPage(open)
            SettingsPage.SOURCES -> SourcesPage(c, open)
            SettingsPage.BACKGROUND -> BackgroundPage(c)
            SettingsPage.DATA -> DataSettings(c, prefs, open)
            SettingsPage.ABOUT -> AboutPage(c, open)
            SettingsPage.LICENCES -> LicencesPage()
            SettingsPage.UPDATES -> UpdateStatus(c.updater)
            SettingsPage.REMINDER -> StudyReminderPage(c)
            SettingsPage.BACKUP -> LearningBackupPage(c, openUpdates = { open(SettingsPage.UPDATES) }, openMemory = openMemory)
            SettingsPage.LINK, SettingsPage.IMPORT -> Unit
        }
    }
}

@Composable
private fun BoardSettings(prefs: AppPrefs, store: SettingsStore) {
    PositionPreview(BoardPosition.Start, prefs)
    Choices(R.string.settings_palette, prefs.boardTheme, labels(listOf("lapis", "walnut", "slate", "contrast"),
        R.string.settings_lapis, R.string.settings_walnut, R.string.settings_slate, R.string.settings_contrast)) { id ->
        store.update { it.copy(boardTheme = id) }
    }
    Choices(R.string.settings_pieces, prefs.pieceSet, listOf("cburnett" to "Cburnett", "merida" to "Merida")) { id ->
        store.update { it.copy(pieceSet = id) }
    }
    SwitchRow(stringResource(R.string.settings_coordinates), prefs.coordinates == Coordinates.INSIDE,
        { value -> store.update { it.copy(coordinates = if (value) Coordinates.INSIDE else Coordinates.OFF) } })
    SwitchRow(stringResource(R.string.settings_figurines), prefs.notation == Notation.FIGURINES,
        { value -> store.update { it.copy(notation = if (value) Notation.FIGURINES else Notation.LETTERS) } })
    SwitchRow(stringResource(R.string.settings_legal), prefs.showLegalMoves,
        { value -> store.update { it.copy(showLegalMoves = value) } })
    SwitchRow(stringResource(R.string.settings_eval), prefs.showEvalNumber,
        { value -> store.update { it.copy(showEvalNumber = value) } })
    SwitchRow(stringResource(R.string.settings_premoves), prefs.premoves,
        { value -> store.update { it.copy(premoves = value) } })
    SwitchRow(stringResource(R.string.settings_sounds), prefs.sounds, { value -> store.update { it.copy(sounds = value) } },
        summary = stringResource(R.string.settings_sounds_sub))
}

@Composable
internal fun ShellPage(title: Int, back: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    Surface(modifier = Modifier.fillMaxSize(), color = ShahTheme.colors.bg) {
        Column {
            ShahTopBar(stringResource(title), onBack = back)
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = ShahSpace.xl, vertical = ShahSpace.md),
                verticalArrangement = Arrangement.spacedBy(ShahSpace.md),
                content = content,
            )
        }
    }
}

@Composable
internal fun ShellLink(label: Int, onClick: () -> Unit) {
    Surface(onClick = onClick, color = ShahTheme.colors.surface, shape = MaterialTheme.shapes.medium) {
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text(stringResource(label), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            Icon(ShahIcons.ChevronEnd, null)
        }
    }
}

@Composable
internal fun <T> labels(values: List<T>, vararg titles: Int): List<Pair<T, String>> =
    values.zip(titles.map { stringResource(it) })

@Composable
internal fun <T> Choices(title: Int, selected: T, options: List<Pair<T, String>>, onChange: (T) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(title), style = MaterialTheme.typography.labelMedium)
                Text(options.firstOrNull { it.first == selected }?.second.orEmpty())
            }
            Icon(ShahIcons.ChevronEnd, null)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { (value, label) ->
                DropdownMenuItem(text = { Text(label) }, onClick = {
                    expanded = false
                    onChange(value)
                })
            }
        }
    }
}

@Composable
internal fun PositionPreview(position: BoardPosition, prefs: AppPrefs) {
    val state = remember(position) { ChessBoardState(position) }
    val coordinates = if (prefs.coordinates == Coordinates.INSIDE) CoordinatesMode.Inside else CoordinatesMode.Off
    Box(Modifier.fillMaxWidth(), contentAlignment = androidx.compose.ui.Alignment.Center) {
        ChessBoard(
            state,
            Modifier.widthIn(max = 240.dp).fillMaxWidth(),
            interaction = BoardInteraction.ReadOnly.copy(coordinates = coordinates),
            pieceSet = PieceSet.entries.firstOrNull { it.id == prefs.pieceSet } ?: PieceSet.Default,
            inset = true,
        )
    }
}
