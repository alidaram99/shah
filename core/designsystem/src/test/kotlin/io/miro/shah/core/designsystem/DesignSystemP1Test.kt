package io.miro.shah.core.designsystem

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import io.miro.shah.core.designsystem.board.badgeGlyphFontSizeSp
import io.miro.shah.core.designsystem.board.badgeGlyphLetterSpacingSp
import io.miro.shah.core.designsystem.board.resolveBadgeSize
import io.miro.shah.core.designsystem.components.CoachAvatarSilhouetteColor
import io.miro.shah.core.designsystem.components.Evaluation
import io.miro.shah.core.designsystem.components.LastFourMask
import io.miro.shah.core.designsystem.components.centeredScrollOffset
import io.miro.shah.core.designsystem.components.coachAvatarBackground
import io.miro.shah.core.designsystem.components.coachText
import io.miro.shah.core.designsystem.components.formatVariationLine
import io.miro.shah.core.designsystem.components.resolveFieldTextStyle
import io.miro.shah.core.designsystem.components.variationTokens
import io.miro.shah.core.designsystem.components.VariationMoveItem
import io.miro.shah.core.designsystem.icons.ShahIcons
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class DesignSystemP1Test {

    @Test fun variationMoveListProjectionKeepsBranchBadgeEvalAndPendingOnTheSameNode() {
        val rows = listOf(
            VariationMoveItem(1, 1, "e4", MoveQuality.Good, "+0.2", depth = 0),
            VariationMoveItem(2, 2, "c5", null, null, pending = true, passed = true, depth = 1, branch = true),
        )
        assertEquals(2, rows[1].id)
        assertEquals(1, rows[1].depth)
        assertTrue(rows[1].branch)
        assertTrue(rows[1].pending)
        assertTrue(rows[1].passed)
        assertEquals(null, rows[1].quality)
        assertEquals("+0.2", rows[0].evaluation)
    }

    // ---- P1-3: Mini badge 16/18dp + Inter Bold sizing + tracking ----

    @Test fun miniBadgeSizingExpandsAngularShapesTo18dp() {
        assertEquals(16.dp, BadgeTokens.miniSize)
        assertEquals(18.dp, BadgeTokens.miniAngularSize)
        assertEquals(18.dp, BadgeTokens.minSize)
        assertEquals(20.dp, BadgeTokens.fullSize)

        assertEquals(16.dp, BadgeTokens.miniSizeFor(BadgeShape.Circle))
        assertEquals(16.dp, BadgeTokens.miniSizeFor(BadgeShape.Rounded))
        assertEquals(18.dp, BadgeTokens.miniSizeFor(BadgeShape.Star8))
        assertEquals(18.dp, BadgeTokens.miniSizeFor(BadgeShape.Diamond))

        assertEquals(18.dp, resolveBadgeSize(MoveQuality.Brilliant, BadgeTokens.miniSize))
        assertEquals(18.dp, resolveBadgeSize(MoveQuality.Blunder, BadgeTokens.miniSize))
        assertEquals(16.dp, resolveBadgeSize(MoveQuality.Inaccuracy, BadgeTokens.miniSize))
        assertEquals(16.dp, resolveBadgeSize(MoveQuality.Great, BadgeTokens.miniSize))
        assertEquals(16.dp, resolveBadgeSize(MoveQuality.Mistake, BadgeTokens.miniSize))
        assertEquals(16.dp, resolveBadgeSize(MoveQuality.Miss, BadgeTokens.miniSize))
        assertEquals(20.dp, resolveBadgeSize(MoveQuality.Blunder, BadgeTokens.fullSize))
    }

    @Test fun miniBadgeGlyphFontSizeAndLetterSpacing() {
        assertEquals(9f, badgeGlyphFontSizeSp(16f, fontScale = 1f), 1e-4f)
        assertEquals(9.9f, badgeGlyphFontSizeSp(18f, fontScale = 1f), 1e-4f)
        assertEquals(4.95f, badgeGlyphFontSizeSp(18f, fontScale = 2f), 1e-4f)
        assertEquals(-0.5f, badgeGlyphLetterSpacingSp("!!", fontScale = 1f), 1e-4f)
        assertEquals(-0.5f, badgeGlyphLetterSpacingSp("??", fontScale = 1f), 1e-4f)
        assertEquals(-0.25f, badgeGlyphLetterSpacingSp("?!", fontScale = 2f), 1e-4f)
        assertEquals(0f, badgeGlyphLetterSpacingSp("?", fontScale = 1f), 1e-4f)
    }

    // ---- P1-6: Variation line reading direction in Arabic ----

    @Test fun variationTokensAndFormatIsolateEachTokenIndividually() {
        val raw = "4… e5 5. Nf3 Nc6"
        assertEquals(listOf("4…", "e5", "5.", "Nf3", "Nc6"), variationTokens(raw))

        val ltr = formatVariationLine(raw, rtl = false)
        assertEquals("\u20664…\u2069 \u2066e5\u2069 \u20665.\u2069 \u2066Nf3\u2069 \u2066Nc6\u2069", ltr)

        val rtl = formatVariationLine(raw, rtl = true)
        assertTrue(rtl.startsWith("\u200F"))
        assertEquals("\u200F$ltr", rtl)
        assertFalse(rtl.contains(ltrIsolate(raw)))
    }

    // ---- P1-7: Current move centred in MoveStrip ----

    @Test fun centeredScrollOffsetCentersItemInViewport() {
        // viewport 400, item 80, padding 8 -> -(400/2 - 80/2 - 8) = -152
        assertEquals(-152, centeredScrollOffset(viewportWidthPx = 400, itemWidthPx = 80, beforeContentPaddingPx = 8))
        assertEquals(-160, centeredScrollOffset(viewportWidthPx = 400, itemWidthPx = 80, beforeContentPaddingPx = 0))
        // Unmeasured viewport or oversized item never produces a positive scroll offset.
        assertEquals(0, centeredScrollOffset(viewportWidthPx = 0, itemWidthPx = 80))
        assertEquals(0, centeredScrollOffset(viewportWidthPx = 100, itemWidthPx = 120))
    }

    // ---- P1-8: Bidi isolation helper for signed numbers ----

    @Test fun formatEvalAndSignedNumberUseUnicodeMinusAndLtrIsolates() {
        assertEquals("\u2066+1.4\u2069", formatEval(140, null))
        assertEquals("\u2066\u22120.8\u2069", formatEval(-80, null))
        assertEquals("\u20660.0\u2069", formatEval(0, null))
        assertEquals("\u2066+12\u2069", formatEval(1240, null))
        assertEquals("\u2066\u221213\u2069", formatEval(-1260, null))
        assertEquals("\u2066M3\u2069", formatEval(null, 3))
        assertEquals("\u2066\u2212M2\u2069", formatEval(null, -2))
        assertEquals("", formatEval(null, null))
        assertEquals("\u2066\u22121.2\u2069", Evaluation.Cp(-120).formatted())
        assertEquals("\u2066M4\u2069", Evaluation.Mate(4).formatted())

        assertEquals("\u2066+3\u2069", formatSignedNumber(3))
        assertEquals("\u2066\u22122\u2069", formatSignedNumber(-2))
        assertEquals("\u20660\u2069", formatSignedNumber(0))
        // Never emit ASCII hyphen-minus for negative values.
        assertFalse(formatEval(-80, null).contains('-'))
        assertFalse(formatSignedNumber(-2).contains('-'))
    }

    // ---- P1-9: SAN move-chip rendering helper + Inter for SAN ----

    @Test fun coachTextBuildsMoveChipsForSanAndNotationStyleForSquares() {
        val chipBg = Color(0xFFECE9E1)
        val clicked = mutableListOf<String>()

        val en = coachText("You played Nxe5, missing O-O and e8=Q+ near g2 (not a10).", chipBg) { clicked += it }
        val enLinks = en.getLinkAnnotations(0, en.length)
        assertEquals(listOf("Nxe5", "O-O", "e8=Q+"), enLinks.map { (it.item as LinkAnnotation.Clickable).tag })

        // Verify each linked SAN token is wrapped in LTR isolate and styled with Inter + tnum + chipBg.
        for (range in enLinks) {
            val tag = (range.item as LinkAnnotation.Clickable).tag
            assertEquals(ltrIsolate(tag), en.text.substring(range.start, range.end))
            val spans = en.spanStyles.filter { it.start == range.start && it.end == range.end }
            assertTrue(spans.any { it.item.fontFamily == InterFamily && it.item.fontFeatureSettings == "tnum" && it.item.background == chipBg })
        }

        // Bare square g2 gets Inter + tnum + LTR isolate, but NO link and NO chip background.
        val g2Start = en.text.indexOf(ltrIsolate("g2"))
        assertTrue(g2Start >= 0)
        val g2End = g2Start + ltrIsolate("g2").length
        assertTrue(enLinks.none { it.start == g2Start && it.end == g2End })
        val g2Spans = en.spanStyles.filter { it.start == g2Start && it.end == g2End }
        assertTrue(g2Spans.any { it.item.fontFamily == InterFamily && it.item.fontFeatureSettings == "tnum" && it.item.background == Color.Unspecified })

        // Non-SAN token a10 is untouched.
        assertTrue(en.text.contains("a10"))
        assertFalse(en.text.contains(ltrIsolate("a10")))

        // Arabic prose with colon-adjacent SAN, bare square, and numbered pawn move.
        val ar = coachText("بعد Qg5: تفتح g2 و 1. e4 ثم 4… exd5#", chipBg) { clicked += it }
        val arLinks = ar.getLinkAnnotations(0, ar.length)
        assertEquals(listOf("Qg5", "e4", "exd5#"), arLinks.map { (it.item as LinkAnnotation.Clickable).tag })
        assertTrue(ar.text.contains(ltrIsolate("g2")))

        // Bare percentages in Arabic prose are LTR-isolated so RTL never flips % to the left (%53),
        // while already-isolated percentages are not double-wrapped.
        val pctAr = coachText("تحافظ على فرص فوز 53% مقابل ${ltrIsolate("54%")}.", chipBg, null)
        assertTrue(pctAr.text.contains(ltrIsolate("53%")))
        assertTrue(pctAr.text.contains(ltrIsolate("54%")))
        assertFalse(pctAr.text.contains("⁦⁦54%⁩⁩"))
    }

    // ---- P1-10 & P1-11: Coach avatar saffron dots & error bubble icon ----

    @Test fun coachAvatarColorsAndIconsMatchSpec() {
        assertEquals(LightShahColors.primary, coachAvatarBackground(LightShahColors))
        assertEquals(DarkShahColors.primaryContainer, coachAvatarBackground(DarkShahColors))
        assertEquals(Color(0xFFF6F4EF), CoachAvatarSilhouetteColor)
        assertNotNull(ShahIcons.CrownDome)
        assertNotNull(ShahIcons.CrownDotsOnly)
        assertNotEquals(ShahIcons.CrownDome.name, ShahIcons.CrownDotsOnly.name)
        assertNotNull(ShahIcons.Error)
    }

    // ---- P1-12: LTR field direction ----

    @Test fun resolveFieldTextStyleForcesLtrLeftInterWhenRequested() {
        val body = shahType(arabic = true).body
        val notation = shahType(arabic = true).notation
        val textColor = LightShahColors.textPrimary
        val forced = resolveFieldTextStyle(body, notation, forceLtr = true, color = textColor)
        assertEquals(TextDirection.Ltr, forced.textDirection)
        assertEquals(TextAlign.Left, forced.textAlign)
        assertEquals(InterFamily, forced.fontFamily)
        assertEquals(body.fontSize, forced.fontSize)
        assertEquals(textColor, forced.color)

        val normal = resolveFieldTextStyle(body, notation, forceLtr = false, color = textColor)
        assertEquals(body.copy(color = textColor), normal)
        assertEquals(PlexArabicFamily, normal.fontFamily)
    }

    // ---- P1-13: Secret field last-4 mask & Paste icon ----

    @Test fun lastFourMaskShowsOnlyFinalFourAndKeepsOffsetMappingInBounds() {
        val mask = LastFourMask()
        assertEquals("", mask.filter(AnnotatedString("")).text.text)
        assertEquals("••••••••", mask.filter(AnnotatedString("abcd")).text.text)
        assertEquals("••••••••3f9A", mask.filter(AnnotatedString("sk-ant-0000000000003f9A")).text.text)

        for (sample in listOf("", "a", "abcd", "abcde", "sk-ant-0000000000003f9A")) {
            val out = mask.filter(AnnotatedString(sample))
            val outLen = out.text.length
            for (i in 0..sample.length) {
                val mapped = out.offsetMapping.originalToTransformed(i)
                assertTrue("orig->trans out of bounds for $sample@$i: $mapped", mapped in 0..outLen)
            }
            for (i in 0..outLen) {
                val mapped = out.offsetMapping.transformedToOriginal(i)
                assertTrue("trans->orig out of bounds for $sample@$i: $mapped", mapped in 0..sample.length)
            }
        }
        assertNotNull(ShahIcons.Paste)
    }

    // ---- P1-14: Arabic six-form plurals ----

    @Test fun arabicPluralCategoryCoversAllSixCldrForms() {
        assertEquals(ArabicPluralCategory.Zero, arabicPluralCategory(0))
        assertEquals(ArabicPluralCategory.One, arabicPluralCategory(1))
        assertEquals(ArabicPluralCategory.Two, arabicPluralCategory(2))
        for (n in listOf(3, 5, 10, 103, 110)) {
            assertEquals("Expected Few for $n", ArabicPluralCategory.Few, arabicPluralCategory(n))
        }
        for (n in listOf(11, 25, 99, 111, 199)) {
            assertEquals("Expected Many for $n", ArabicPluralCategory.Many, arabicPluralCategory(n))
        }
        for (n in listOf(100, 101, 102, 200)) {
            assertEquals("Expected Other for $n", ArabicPluralCategory.Other, arabicPluralCategory(n))
        }
    }

    @Test fun arabicStringsXmlDefinesAllSixPluralQuantities() {
        val arXml = File("src/main/res/values-ar/strings_designsystem.xml")
        assertTrue("Expected ${arXml.absolutePath} to exist", arXml.exists())
        val content = arXml.readText(Charsets.UTF_8)
        val requiredQuantities = listOf("zero", "one", "two", "few", "many", "other")
        for (name in listOf("eval_a11y_mate", "eval_graph_a11y", "count_moves", "count_moments")) {
            val block = Regex("""<plurals name="$name">([\s\S]*?)</plurals>""").find(content)?.groupValues?.get(1)
            assertNotNull("Missing <plurals name=\"$name\"> in values-ar", block)
            for (q in requiredQuantities) {
                assertTrue("Missing quantity=\"$q\" in $name", block!!.contains("""quantity="$q""""))
            }
        }
    }
}
