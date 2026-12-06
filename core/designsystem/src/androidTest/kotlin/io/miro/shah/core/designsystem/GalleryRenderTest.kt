package io.miro.shah.core.designsystem

import android.content.res.Configuration
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.miro.shah.core.designsystem.components.SectionHeader
import io.miro.shah.core.designsystem.gallery.BadgesSection
import io.miro.shah.core.designsystem.gallery.BannersSection
import io.miro.shah.core.designsystem.gallery.BoardReviewSection
import io.miro.shah.core.designsystem.gallery.BoardStatesSection
import io.miro.shah.core.designsystem.gallery.BoardThemesSection
import io.miro.shah.core.designsystem.gallery.ButtonsSection
import io.miro.shah.core.designsystem.gallery.CardsSection
import io.miro.shah.core.designsystem.gallery.ChipsSection
import io.miro.shah.core.designsystem.gallery.CoachSection
import io.miro.shah.core.designsystem.gallery.EvalSection
import io.miro.shah.core.designsystem.gallery.GalleryTheme
import io.miro.shah.core.designsystem.gallery.InputsSection
import io.miro.shah.core.designsystem.gallery.MajlisSection
import io.miro.shah.core.designsystem.gallery.MoveListSection
import io.miro.shah.core.designsystem.gallery.ProgressSection
import io.miro.shah.core.designsystem.gallery.RowsSection
import io.miro.shah.core.designsystem.gallery.SegmentedSection
import io.miro.shah.core.designsystem.gallery.SheetSection
import io.miro.shah.core.designsystem.gallery.StatesSection
import io.miro.shah.core.designsystem.gallery.TabBarSection
import io.miro.shah.core.designsystem.gallery.TopBarsSection
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.Locale

/**
 * Renders gallery sections to PNG on a device/emulator (no screenshot library is available offline).
 * Output: <external files>/renders/<name>.png — pulled into docs/design/renders/ by hand.
 * Run: ./gradlew :core:designsystem:connectedDebugAndroidTest
 *      -Pandroid.testInstrumentationRunnerArguments.class=io.miro.shah.core.designsystem.GalleryRenderTest
 */
@RunWith(AndroidJUnit4::class)
class GalleryRenderTest {
    @get:Rule val rule = createComposeRule()

    private val outDir: File by lazy {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        File(ctx.getExternalFilesDir(null), "renders").apply { mkdirs() }
    }

    @Composable
    private fun Localized(arabic: Boolean, dark: Boolean, content: @Composable () -> Unit) {
        val base = LocalContext.current
        val config = Configuration(base.resources.configuration).apply {
            setLocale(if (arabic) Locale.forLanguageTag("ar") else Locale.ENGLISH)
            setLayoutDirection(if (arabic) Locale.forLanguageTag("ar") else Locale.ENGLISH)
            uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or (if (dark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO)
        }
        val ctx = base.createConfigurationContext(config)
        CompositionLocalProvider(
            LocalContext provides ctx,
            LocalConfiguration provides config,
            LocalLayoutDirection provides if (arabic) LayoutDirection.Rtl else LayoutDirection.Ltr,
        ) {
            GalleryTheme(darkTheme = dark) { content() }
        }
    }

    private data class Shot(val arabic: Boolean, val dark: Boolean, val content: @Composable () -> Unit)

    private val shot = mutableStateOf<Shot?>(null)
    private var contentSet = false

    private fun render(name: String, arabic: Boolean, dark: Boolean, content: @Composable () -> Unit) {
        shot.value = Shot(arabic, dark, content)
        if (!contentSet) {
            contentSet = true
            rule.setContent {
                val s = shot.value ?: return@setContent
                key(s) {
                    Localized(s.arabic, s.dark) {
                        Column(Modifier.fillMaxWidth().wrapContentHeight().background(ShahTheme.colors.bg).testTag("shot")) { s.content() }
                    }
                }
            }
        }
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(1_000) // let pop-in/grow animations settle
        rule.waitForIdle()
        val bmp = rule.onNodeWithTag("shot").captureToImage().asAndroidBitmap()
        val suffix = (if (arabic) "ar" else "en") + "_" + (if (dark) "dark" else "light")
        File(outDir, "${name}_$suffix.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private val configs = listOf(false to false, false to true, true to false, true to true)

    @Test fun boardReview() = configs.forEach { (ar, dark) -> render("board_review", ar, dark) { BoardReviewSection() } }

    @Test fun boardThemes() = listOf(false to false, true to true).forEach { (ar, dark) -> render("board_themes", ar, dark) { BoardThemesSection() } }

    @Test fun boardStates() = listOf(false to false, true to true).forEach { (ar, dark) -> render("board_states", ar, dark) { BoardStatesSection() } }

    @Test fun basics() = listOf(false to false, true to true).forEach { (ar, dark) ->
        render("components_basics", ar, dark) {
            SectionHeader("Buttons"); ButtonsSection()
            SectionHeader("Chips"); ChipsSection()
            SectionHeader("Segmented"); SegmentedSection()
            SectionHeader("Badges"); BadgesSection()
        }
    }

    @Test fun navigation() = listOf(false to false, true to true).forEach { (ar, dark) ->
        render("components_navigation", ar, dark) { SectionHeader("Top bars"); TopBarsSection(); SectionHeader("Tab bar"); TabBarSection() }
    }

    @Test fun cards() = listOf(false to false, true to true).forEach { (ar, dark) ->
        render("components_cards", ar, dark) { CardsSection() }
    }

    @Test fun chess() = listOf(false to false, true to true).forEach { (ar, dark) ->
        render("components_movelist_eval", ar, dark) { SectionHeader("Move list"); MoveListSection(); SectionHeader("Eval"); EvalSection() }
    }

    @Test fun coach() = listOf(false to false, true to true).forEach { (ar, dark) -> render("components_coach", ar, dark) { CoachSection() } }

    @Test fun forms() = listOf(false to false, true to true).forEach { (ar, dark) ->
        render("components_forms", ar, dark) { SectionHeader("Inputs"); InputsSection(); SectionHeader("Rows"); RowsSection() }
    }

    @Test fun feedback() = listOf(false to false, true to true).forEach { (ar, dark) ->
        render("components_feedback", ar, dark) { SectionHeader("Banners"); BannersSection(); SectionHeader("Progress"); ProgressSection() }
    }

    @Test fun states() = listOf(false to false, true to true).forEach { (ar, dark) -> render("components_states", ar, dark) { StatesSection() } }

    @Test fun sheet() = listOf(false to false, true to true).forEach { (ar, dark) -> render("components_sheet", ar, dark) { SheetSection() } }

    @Test fun majlis() = configs.forEach { (ar, dark) -> render("components_majlis", ar, dark) { MajlisSection() } }
}
