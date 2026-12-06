package io.miro.shah.debug

import android.content.res.Configuration
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.miro.shah.AppContainer
import io.miro.shah.R
import io.miro.shah.core.data.learning.BackupSummary
import io.miro.shah.core.data.learning.RestoreMode
import io.miro.shah.core.data.learning.RestorePreview
import io.miro.shah.core.data.learning.RestoreReport
import io.miro.shah.core.designsystem.ShahLayout
import io.miro.shah.core.designsystem.ShahSpace
import io.miro.shah.core.designsystem.ShahTheme
import io.miro.shah.core.designsystem.components.SectionHeader
import io.miro.shah.core.designsystem.components.session.RepeatOutcome
import io.miro.shah.feature.memory.*
import io.miro.shah.feature.review.*
import io.miro.shah.settings.*
import java.util.Locale
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow

/**
 * Debug-only gallery of the v0.2 memory screens on fake data, for the render checks in
 * `docs/design/renders/v0.2-memory/`:
 * `adb shell am start -n io.miro.shah.debug/io.miro.shah.debug.MemoryGalleryActivity --es screen m1_ready --es lang ar --ez dark true`
 * Screens: m1_ready m1_few m1_empty m1_error m1_loading m1_first_day m1_nothing_due m1_all_mastered me_card
 * m2 (--es pattern KEY) d1 primer reminder backup bk_merge bk_replace bk_replace_dialog bk_done bk_undone bk_err_not bk_err_newer bk_err_damaged bk_err_same bk_included.
 * `--ef font 2.0` sets the font scale.
 */
class MemoryGalleryActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val screen = intent.getStringExtra("screen") ?: "m1_ready"
        val dark = intent.getBooleanExtra("dark", false)
        val locale = Locale.forLanguageTag(intent.getStringExtra("lang") ?: "en")
        val font = intent.getFloatExtra("font", 1f)
        val config = Configuration(resources.configuration).apply { setLocale(locale); setLayoutDirection(locale); fontScale = font }
        // Update this Activity's own resources: dialogs and sheets (their own windows) read the Activity context.
        @Suppress("DEPRECATION") resources.updateConfiguration(config, resources.displayMetrics)
        val ctx = this
        val rtl = locale.language == "ar"
        window.decorView.layoutDirection = if (rtl) android.view.View.LAYOUT_DIRECTION_RTL else android.view.View.LAYOUT_DIRECTION_LTR
        setContent {
            CompositionLocalProvider(
                LocalConfiguration provides config,
                LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr,
                LocalDensity provides Density(resources.displayMetrics.density, font),
            ) {
                ShahTheme(darkTheme = dark) {
                    Box(Modifier.fillMaxSize().background(ShahTheme.colors.bg).systemBarsPadding()) { Screen(screen, intent.getStringExtra("pattern") ?: "HANGING_PIECE") }
                }
            }
        }
    }
}

private class FakeSource(
    rows: MemoryRows, private val fail: Boolean = false, private val hang: Boolean = false, private val extras: PatternExtras = GalleryData.extras,
) : MemorySource {
    val state = MutableStateFlow(rows)
    override fun observe(): Flow<MemoryRows> = flow {
        if (fail) error("debug")
        if (hang) awaitCancellation()
        state.collect { emit(it) }
    }
    override suspend fun extras(pattern: String) = extras
    override suspend fun hide(pattern: String) { state.value = state.value.copy(hidden = state.value.hidden + pattern) }
    override suspend fun show(pattern: String) { state.value = state.value.copy(hidden = state.value.hidden - pattern) }
}

private val NOOP = MemoryActions({}, {}, { _, _ -> }, {}, {}, {}, {})

@Composable
private fun Screen(screen: String, pattern: String) {
    val context = LocalContext.current
    when (screen) {
        "m1_ready" -> MemoryScreen(remember { MemoryViewModel(FakeSource(GalleryData.normal())) }, NOOP)
        "m1_few" -> MemoryScreen(remember { MemoryViewModel(FakeSource(GalleryData.few())) }, NOOP)
        "m1_empty" -> MemoryScreen(remember { MemoryViewModel(FakeSource(GalleryData.empty())) }, NOOP)
        "m1_error" -> MemoryScreen(remember { MemoryViewModel(FakeSource(GalleryData.normal(), fail = true)) }, NOOP)
        "m1_loading" -> MemoryScreen(remember { MemoryViewModel(FakeSource(GalleryData.normal(), hang = true)) }, NOOP)
        "m1_first_day" -> MemoryScreen(remember { MemoryViewModel(FakeSource(GalleryData.firstDay())) }, NOOP)
        "m1_nothing_due" -> MemoryScreen(remember { MemoryViewModel(FakeSource(GalleryData.nothingDue())) }, NOOP)
        "m1_all_mastered" -> MemoryScreen(remember { MemoryViewModel(FakeSource(GalleryData.allMastered())) }, NOOP)
        "me_card" -> Column(Modifier.padding(ShahLayout.screenPadding), verticalArrangement = Arrangement.spacedBy(ShahSpace.md)) {
            MemoryEntryCard(remember { MemoryViewModel(FakeSource(GalleryData.normal())) }, {})
            MemoryEntryCard(remember { MemoryViewModel(FakeSource(GalleryData.few())) }, {})
        }
        "m2" -> PatternDetailScreen(remember(pattern) { PatternDetailViewModel(pattern, FakeSource(GalleryData.normal())) }, pattern, NOOP)
        "d1" -> D1Gallery()
        "primer" -> {
            LaunchedEffect(Unit) { ReminderStore(context).also { it.primerAsks = 0; it.primerLastAskMs = null; it.reminder = ReminderPrefs() } }
            var ready by remember { mutableStateOf(false) }
            LaunchedEffect(Unit) { delay(300); ready = true }
            if (ready) Column(Modifier.padding(ShahLayout.screenPadding)) { StudyReminderPrimer() }
        }
        "reminder" -> ShellPage(R.string.mem_rem_title, {}) { StudyReminderPage(AppContainer.from(context)) }
        "backup" -> ShellPage(R.string.mem_bk_title, {}) { LearningBackupPage(AppContainer.from(context), {}, {}) }
        "bk_included" -> ShellPage(R.string.mem_bk_title, {}) { LearningBackupPage(AppContainer.from(context), {}, {}); /* sheet opened by tap */ }
        else -> if (screen.startsWith("bk_")) BackupSheetGallery(screen) else Text("unknown screen $screen")
    }
}

@Composable
private fun D1Gallery() {
    val rows = listOf(
        RepeatRowUi("MISSED_THREAT", RepeatOutcome.Repeated, 6, 1, 0), RepeatRowUi("HANGING_PIECE", RepeatOutcome.Avoided, 4, 0, 2), RepeatRowUi("FORK", RepeatOutcome.Untested, null, 0, 0),
    )
    Column(Modifier.verticalScroll(rememberScrollState()).padding(ShahLayout.screenPadding), verticalArrangement = Arrangement.spacedBy(ShahSpace.md)) {
        RepeatCardContent(RepeatCardUi.Ready(rows, twoStateFallback = false, streak = RepeatStreak("HANGING_PIECE", 3), anyRepeated = true, clean = false, tooShort = false), null, {}, {})
        RepeatCardContent(RepeatCardUi.Ready(rows.drop(1), twoStateFallback = false, streak = null, anyRepeated = false, clean = true, tooShort = false), null, {}, {})
        RepeatCardContent(RepeatCardUi.Ready(listOf(RepeatRowUi("MISSED_THREAT", RepeatOutcome.Repeated, 6, 1, 0), RepeatRowUi("FORK", RepeatOutcome.Untested, null, 0, 0)), twoStateFallback = true, streak = null, anyRepeated = true, clean = false, tooShort = false), null, {}, {})
        RepeatCardContent(RepeatCardUi.Checking, null, {}, {})
        RepeatCardContent(RepeatCardUi.NeedMoreGames(3, 5), null, {}, {})
        RepeatCardContent(RepeatCardUi.Error, null, {}, {})
    }
}

private class GalleryPort(private val preview: RestorePreview) : BackupPort {
    override suspend fun exportText() = "{}"
    override suspend fun hasAnythingToSave() = true
    override suspend fun preview(text: String) = preview
    override suspend fun restore(text: String, mode: RestoreMode) = RestoreReport(RestoreReport.Status.OK)
    override suspend fun afterRestore() = Unit
}

private class GalleryFiles : BackupFiles {
    var snap: Pair<java.time.LocalDate, String>? = null
    override fun saveSnapshot(text: String, day: java.time.LocalDate) { snap = day to text }
    override fun loadSnapshot() = snap
    override fun clearSnapshot() { snap = null }
    override var lastBackupMs: Long? = System.currentTimeMillis() - 3 * 86_400_000L
}

@Composable
private fun BackupSheetGallery(screen: String) {
    val file = BackupSummary(1_796_000_000_000L, "0.2.0", 128, 6, 1, 12, 40)
    val phone = BackupSummary(null, null, 96, 4, 0, 5, 12)
    val ok = RestorePreview(RestoreReport.Status.OK, null, file, phone, 34, 12, 82, 2)
    val preview = when (screen) {
        "bk_err_not" -> RestorePreview(RestoreReport.Status.NOT_A_BACKUP)
        "bk_err_newer" -> RestorePreview(RestoreReport.Status.UNSUPPORTED_VERSION)
        "bk_err_damaged" -> RestorePreview(RestoreReport.Status.INVALID, "Unexpected JSON token at offset 412: Expected quotation mark")
        "bk_err_same" -> RestorePreview(RestoreReport.Status.OK, null, file, file, nothingToMerge = true)
        else -> ok
    }
    val files = remember { GalleryFiles() }
    val vm = remember { LearningBackupViewModel(GalleryPort(preview), files) }
    val ui by vm.state.collectAsState()
    LaunchedEffect(screen) {
        vm.onRestoreFilePicked { "file" }
        delay(400)
        when (screen) {
            "bk_replace", "bk_replace_dialog" -> { vm.chooseMode(RestoreMode.REPLACE); if (screen == "bk_replace_dialog") { delay(100); vm.confirm() } }
            "bk_done" -> { vm.confirm() }
            "bk_undone" -> { vm.confirm(); delay(300); vm.undo() }
        }
    }
    RestoreSheet(ui.restore, vm, onPickAgain = {}, openUpdates = {}, openMemory = {})
}
