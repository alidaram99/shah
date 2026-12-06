package io.miro.shah.core.designsystem

import androidx.compose.ui.unit.dp
import io.miro.shah.core.designsystem.components.session.PatternTrend
import io.miro.shah.core.designsystem.components.session.RecallGrade
import io.miro.shah.core.designsystem.components.session.RecallIntervalBucket
import io.miro.shah.core.designsystem.components.session.RepeatOutcome
import io.miro.shah.core.designsystem.components.session.SessionSegment
import io.miro.shah.core.designsystem.components.session.SessionSegmentState
import io.miro.shah.core.designsystem.components.session.SessionStepState
import io.miro.shah.core.designsystem.components.session.addedToMemoryContentDescription
import io.miro.shah.core.designsystem.components.session.classifyPatternTrend
import io.miro.shah.core.designsystem.components.session.classifyRecallInterval
import io.miro.shah.core.designsystem.components.session.classifyTrendFromRates
import io.miro.shah.core.designsystem.components.session.recallRatingContentDescription
import io.miro.shah.core.designsystem.components.session.repeatOutcomeFromCounts
import io.miro.shah.core.designsystem.components.session.repeatRowContentDescription
import io.miro.shah.core.designsystem.components.session.sessionSegmentFillFraction
import io.miro.shah.core.designsystem.components.session.sessionStepContentDescription
import io.miro.shah.core.designsystem.components.session.shouldUseRecallRatingGrid
import io.miro.shah.core.designsystem.components.session.shouldUseVerticalStepperLayout
import io.miro.shah.core.designsystem.components.session.sliceRepeatTimeline
import io.miro.shah.core.designsystem.components.session.stepperConnectorFilled
import io.miro.shah.core.designsystem.components.session.stepperHorizontalConnectorSpan
import io.miro.shah.core.designsystem.components.session.streakChipContentDescription
import io.miro.shah.core.designsystem.components.session.suggestedRecallGrade
import io.miro.shah.core.designsystem.components.session.trendChipColors
import io.miro.shah.core.designsystem.components.session.trendChipIcon
import io.miro.shah.core.designsystem.components.session.visibleRecallGrades
import io.miro.shah.core.designsystem.icons.ShahIcons
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class DesignSystemV02Test {

    // ---- 1. Token parity with docs/design/tokens/tokens.json ----

    @Test fun v02ColorRoleAliasesResolveToExistingTokensWithNoNewHexValues() {
        for (c in listOf(LightShahColors, DarkShahColors)) {
            assertEquals(c.success, c.trendImproving)
            assertEquals(c.successContainer, c.trendImprovingContainer)
            assertEquals(c.onSuccessContainer, c.onTrendImprovingContainer)
            assertEquals(c.textSecondary, c.trendSteady)
            assertEquals(c.surfaceSunken, c.trendSteadyContainer)
            assertEquals(c.textSecondary, c.onTrendSteadyContainer)
            assertEquals(c.warning, c.trendAttention)
            assertEquals(c.warningContainer, c.trendAttentionContainer)
            assertEquals(c.onWarningContainer, c.onTrendAttentionContainer)
            assertEquals(c.warning, c.repeatRepeated)
            assertEquals(c.success, c.repeatAvoided)
            assertEquals(c.outlineStrong, c.repeatUntested)
            assertEquals(c.primary, c.stepDone)
            assertEquals(c.primaryContainer, c.stepCurrent)
            assertEquals(c.outlineStrong, c.stepBorder)
            assertEquals(c.accent, c.streak)
        }
        assertEquals(LightShahColors.surfaceSunken, LightShahColors.progressTrack)
        assertEquals(DarkShahColors.outline, DarkShahColors.progressTrack)
    }

    @Test fun v02LayoutMotionAndSoundTokensMatchTokensJson() {
        val tokensFile = File("../../docs/design/tokens/tokens.json")
        assertTrue("Expected ${tokensFile.absolutePath} to exist", tokensFile.exists())
        val root = Json.parseToJsonElement(tokensFile.readText(Charsets.UTF_8)).jsonObject

        val layout = root["layout"]!!.jsonObject
        val expectedLayout = mapOf(
            "stepperNode" to ShahLayout.stepperNode,
            "stepperNodeProgress" to ShahLayout.stepperNodeProgress,
            "stepperConnector" to ShahLayout.stepperConnector,
            "stepperMinHeight" to ShahLayout.stepperMinHeight,
            "stepperVerticalRow" to ShahLayout.stepperVerticalRow,
            "sessionProgressHeight" to ShahLayout.sessionProgressHeight,
            "sessionProgressGap" to ShahLayout.sessionProgressGap,
            "ratingButtonHeight" to ShahLayout.ratingButtonHeight,
            "streakChipHeight" to ShahLayout.streakChipHeight,
            "trendChipHeight" to ShahLayout.trendChipHeight,
            "trendChipHeightLarge" to ShahLayout.trendChipHeightLarge,
            "repeatMarker" to ShahLayout.repeatMarker,
            "repeatMarkerLarge" to ShahLayout.repeatMarkerLarge,
            "repeatTimelineGap" to ShahLayout.repeatTimelineGap,
            "sparklineHeightCard" to ShahLayout.sparklineHeightCard,
            "sparklineHeightDetail" to ShahLayout.sparklineHeightDetail,
            "patternExampleBoard" to ShahLayout.patternExampleBoard,
            "celebrationSize" to ShahLayout.celebrationSize,
        )
        for ((key, ktDp) in expectedLayout) {
            val jsonDp = layout[key]!!.jsonPrimitive.int.dp
            assertEquals("Layout token mismatch for $key", jsonDp, ktDp)
        }

        val motion = root["motion"]!!.jsonObject
        val stepperDraw = motion["stepperDraw"]!!.jsonObject
        assertEquals(stepperDraw["duration"]!!.jsonPrimitive.int, ShahMotion.stepperDrawMs)
        assertEquals(stepperDraw["stagger"]!!.jsonPrimitive.int, ShahMotion.stepperDrawStaggerMs)

        val celebration = motion["celebration"]!!.jsonObject
        assertEquals(celebration["total"]!!.jsonPrimitive.int, ShahMotion.celebrationTotalMs)
        assertEquals(celebration["rowsStagger"]!!.jsonPrimitive.int, ShahMotion.celebrationRowsStaggerMs)
        val dots = celebration["dots"]!!.jsonObject
        assertEquals(dots["stagger"]!!.jsonPrimitive.int, ShahMotion.celebrationDotsStaggerMs)
        val dotsSpring = dots["spring"]!!.jsonObject
        assertEquals(dotsSpring["dampingRatio"]!!.jsonPrimitive.double.toFloat(), ShahMotion.celebrationDotsDampingRatio, 1e-4f)
        assertEquals(dotsSpring["stiffness"]!!.jsonPrimitive.double.toFloat(), ShahMotion.celebrationDotsStiffness, 1e-4f)
        assertEquals(celebration["streakTick"]!!.jsonObject["duration"]!!.jsonPrimitive.int, ShahMotion.celebrationStreakTickMs)

        assertEquals(motion["timelineStagger"]!!.jsonPrimitive.int, ShahMotion.timelineStaggerMs)
        val streakPulse = motion["streakPulse"]!!.jsonObject
        assertEquals(streakPulse["duration"]!!.jsonPrimitive.int, ShahMotion.streakPulseMs)
        assertEquals(streakPulse["scale"]!!.jsonPrimitive.double.toFloat(), ShahMotion.streakPulseScale, 1e-4f)

        val sound = root["sound"]!!.jsonObject
        assertEquals(sound["sessionComplete"]!!.jsonPrimitive.content, ShahSound.sessionComplete)
    }

    @Test fun v02IconsAutoMirrorFlagsMatchSpec() {
        assertTrue(ShahIcons.TrendingUp.autoMirror)
        assertTrue(ShahIcons.TrendingFlat.autoMirror)
        assertTrue(ShahIcons.TrendingDown.autoMirror)
        assertFalse(ShahIcons.Dash.autoMirror)
        assertFalse(ShahIcons.EventRepeat.autoMirror)
        assertFalse(ShahIcons.Replay.autoMirror)
        assertFalse(ShahIcons.HourglassEmpty.autoMirror)
        assertFalse(ShahIcons.EightPointStar.autoMirror)
    }

    // ---- 2. String resources parity & 6-form Arabic plurals ----

    @Test fun enAndArDesignsystemStringsHaveIdenticalKeysAndSixFormArabicPlurals() {
        val enXml = File("src/main/res/values/strings_designsystem.xml").readText(Charsets.UTF_8)
        val arXml = File("src/main/res/values-ar/strings_designsystem.xml").readText(Charsets.UTF_8)

        val stringRegex = Regex("""<string name="([^"]+)">""")
        val pluralsRegex = Regex("""<plurals name="([^"]+)">([\s\S]*?)</plurals>""")

        val enStrings = stringRegex.findAll(enXml).map { it.groupValues[1] }.toSet()
        val arStrings = stringRegex.findAll(arXml).map { it.groupValues[1] }.toSet()
        assertEquals("EN and AR <string> keys must match", enStrings, arStrings)

        val enPlurals = pluralsRegex.findAll(enXml).map { it.groupValues[1] }.toSet()
        val arPluralsMap = pluralsRegex.findAll(arXml).associate { it.groupValues[1] to it.groupValues[2] }
        assertEquals("EN and AR <plurals> keys must match", enPlurals, arPluralsMap.keys)

        val requiredQuantities = listOf("zero", "one", "two", "few", "many", "other")
        for ((name, body) in arPluralsMap) {
            for (q in requiredQuantities) {
                assertTrue("Missing quantity=\"$q\" in AR <plurals name=\"$name\">", body.contains("""quantity="$q""""))
            }
        }
        // Guard against encoding corruption in AR resources.
        assertTrue(arXml.contains("خمّنتها"))
        assertTrue(arXml.contains("عرفتها"))
        assertTrue(arXml.contains("يتحسّن"))
        assertTrue(arXml.contains("تجنّبته"))
    }

    // ---- 3. Stepper layout maths & progress bar ----

    @Test fun stepperSwitchesToVerticalAtLargeFontOrNarrowWidth() {
        assertFalse(shouldUseVerticalStepperLayout(fontScale = 1.0f, availableWidthDp = 412f))
        assertFalse(shouldUseVerticalStepperLayout(fontScale = 1.49f, availableWidthDp = 320f))
        assertTrue(shouldUseVerticalStepperLayout(fontScale = 1.5f, availableWidthDp = 412f))
        assertTrue(shouldUseVerticalStepperLayout(fontScale = 2.0f, availableWidthDp = 600f))
        assertTrue(shouldUseVerticalStepperLayout(fontScale = 1.0f, availableWidthDp = 319.9f))
    }

    @Test fun stepperConnectorFilledOnlyWhenPreviousStepIsDone() {
        for (state in SessionStepState.entries) {
            assertEquals(state == SessionStepState.Done, stepperConnectorFilled(state))
        }
    }

    @Test fun stepperHorizontalConnectorSpanMirrorsCleanlyInRtl() {
        val width = 400f
        val nodeD = 32f
        val gap = 4f
        // 4 equal columns of 100px: centers at 50, 150, 250, 350; halfSpan = 20
        val (lStart0, lEnd0) = stepperHorizontalConnectorSpan(0, 4, width, nodeD, gap, isRtl = false)
        assertEquals(70f, lStart0, 1e-3f)
        assertEquals(130f, lEnd0, 1e-3f)
        assertTrue(lStart0 < lEnd0)

        val (rStart0, rEnd0) = stepperHorizontalConnectorSpan(0, 4, width, nodeD, gap, isRtl = true)
        assertEquals(width - lStart0, rStart0, 1e-3f)
        assertEquals(width - lEnd0, rEnd0, 1e-3f)
        assertTrue(rStart0 > rEnd0)

        // Degenerate cases
        assertEquals(0f to 0f, stepperHorizontalConnectorSpan(3, 4, width, nodeD, gap, isRtl = false))
        assertEquals(0f to 0f, stepperHorizontalConnectorSpan(0, 1, width, nodeD, gap, isRtl = false))
        assertEquals(0f to 0f, stepperHorizontalConnectorSpan(0, 4, 100f, nodeD, gap, isRtl = false))
    }

    @Test fun sessionSegmentFillFractionMatchesStateAndClamps() {
        assertEquals(1f, sessionSegmentFillFraction(SessionSegment(SessionSegmentState.Done)), 1e-5f)
        assertEquals(0f, sessionSegmentFillFraction(SessionSegment(SessionSegmentState.Upcoming, 0.5f)), 1e-5f)
        assertEquals(0f, sessionSegmentFillFraction(SessionSegment(SessionSegmentState.Skipped, 0.5f)), 1e-5f)
        assertEquals(0f, sessionSegmentFillFraction(SessionSegment(SessionSegmentState.Rest, 0.5f)), 1e-5f)
        assertEquals(0.67f, sessionSegmentFillFraction(SessionSegment(SessionSegmentState.InProgress, 0.67f)), 1e-5f)
        assertEquals(0f, sessionSegmentFillFraction(SessionSegment(SessionSegmentState.InProgress, -0.4f)), 1e-5f)
        assertEquals(1f, sessionSegmentFillFraction(SessionSegment(SessionSegmentState.InProgress, 1.8f)), 1e-5f)
    }

    // ---- 4. RecallRatingBar interval formatting & hint rules ----

    @Test fun classifyRecallIntervalCoversAllSpecBucketsAndRoundingBoundaries() {
        assertEquals(RecallIntervalBucket.Moment, classifyRecallInterval(-2))
        assertEquals(RecallIntervalBucket.Moment, classifyRecallInterval(0))
        assertEquals(RecallIntervalBucket.Tomorrow, classifyRecallInterval(1))
        assertEquals(RecallIntervalBucket.Days(2), classifyRecallInterval(2))
        assertEquals(RecallIntervalBucket.Days(5), classifyRecallInterval(5))
        assertEquals(RecallIntervalBucket.Days(6), classifyRecallInterval(6))
        assertEquals(RecallIntervalBucket.Weeks(1), classifyRecallInterval(7))
        assertEquals(RecallIntervalBucket.Weeks(1), classifyRecallInterval(13))
        assertEquals(RecallIntervalBucket.Weeks(2), classifyRecallInterval(14))
        assertEquals(RecallIntervalBucket.Weeks(2), classifyRecallInterval(17))
        assertEquals(RecallIntervalBucket.Weeks(3), classifyRecallInterval(18))
        assertEquals(RecallIntervalBucket.Weeks(3), classifyRecallInterval(24))
        assertEquals(RecallIntervalBucket.Weeks(4), classifyRecallInterval(29))
        assertEquals(RecallIntervalBucket.Months(1), classifyRecallInterval(30))
        assertEquals(RecallIntervalBucket.Months(1), classifyRecallInterval(59))
        assertEquals(RecallIntervalBucket.Months(2), classifyRecallInterval(60))
        assertEquals(RecallIntervalBucket.Months(2), classifyRecallInterval(74))
        assertEquals(RecallIntervalBucket.Months(3), classifyRecallInterval(75))
        assertEquals(RecallIntervalBucket.Months(4), classifyRecallInterval(120))
    }

    @Test fun recallRatingHintAndGridRulesMatchSpec() {
        assertEquals(
            listOf(RecallGrade.Again, RecallGrade.Hard, RecallGrade.Good, RecallGrade.Easy),
            visibleRecallGrades(hintUsed = false),
        )
        assertEquals(
            listOf(RecallGrade.Again, RecallGrade.Hard, RecallGrade.Good),
            visibleRecallGrades(hintUsed = true),
        )
        assertEquals(RecallGrade.Good, suggestedRecallGrade(hintUsed = false))
        assertEquals(RecallGrade.Hard, suggestedRecallGrade(hintUsed = true))

        assertFalse(shouldUseRecallRatingGrid(1.0f))
        assertFalse(shouldUseRecallRatingGrid(1.49f))
        assertTrue(shouldUseRecallRatingGrid(1.5f))
        assertTrue(shouldUseRecallRatingGrid(2.0f))
    }

    // ---- 5. Trend classification mapping ----

    @Test fun classifyPatternTrendMapsMemoryCoreTrendsAndPrecedence() {
        assertEquals(PatternTrend.Improving, classifyPatternTrend("FALLING"))
        assertEquals(PatternTrend.Steady, classifyPatternTrend("STEADY"))
        assertEquals(PatternTrend.Attention, classifyPatternTrend("RISING"))
        assertEquals(PatternTrend.Mastered, classifyPatternTrend("GONE"))
        assertEquals(PatternTrend.TooEarly, classifyPatternTrend("NEW"))
        assertEquals(PatternTrend.TooEarly, classifyPatternTrend(null))
        assertEquals(PatternTrend.Mastered, classifyPatternTrend("STEADY", isMastered = true))
        assertEquals(PatternTrend.CameBack, classifyPatternTrend("RISING", isMastered = true, cameBack = true))
    }

    @Test fun classifyTrendFromRatesAppliesWindowThresholdAndTolerance() {
        assertEquals(PatternTrend.TooEarly, classifyTrendFromRates(0.2, 0.8, recentGames = 5, previousGames = 10))
        assertEquals(PatternTrend.TooEarly, classifyTrendFromRates(0.2, 0.8, recentGames = 10, previousGames = 5))
        assertEquals(PatternTrend.Improving, classifyTrendFromRates(0.20, 0.50, recentGames = 10, previousGames = 10))
        assertEquals(PatternTrend.Attention, classifyTrendFromRates(0.60, 0.30, recentGames = 10, previousGames = 10))
        assertEquals(PatternTrend.Steady, classifyTrendFromRates(0.42, 0.40, recentGames = 10, previousGames = 10))
        assertEquals(PatternTrend.Mastered, classifyTrendFromRates(0.0, 0.0, recentGames = 8, previousGames = 8, isMastered = true))
        assertEquals(PatternTrend.CameBack, classifyTrendFromRates(0.5, 0.0, recentGames = 8, previousGames = 8, isMastered = true, cameBack = true))
    }

    @Test fun trendChipColorsAndIconsExistForAllTrends() {
        for (trend in PatternTrend.entries) {
            assertNotNull(trendChipIcon(trend))
            val light = LightShahColors.trendChipColors(trend)
            val dark = DarkShahColors.trendChipColors(trend)
            assertTrue(light.container != light.content)
            assertTrue(dark.container != dark.content)
        }
    }

    // ---- 6. RepeatMarker & RepeatTimeline helpers ----

    @Test fun repeatOutcomeFromCountsMapsAllFourStates() {
        assertEquals(RepeatOutcome.Untested, repeatOutcomeFromCounts(0, 0))
        assertEquals(RepeatOutcome.Repeated, repeatOutcomeFromCounts(2, 0))
        assertEquals(RepeatOutcome.Avoided, repeatOutcomeFromCounts(0, 3))
        assertEquals(RepeatOutcome.Mixed, repeatOutcomeFromCounts(1, 2))
    }

    @Test fun sliceRepeatTimelineCapsToTenNormallyAndFivePlusOverflowAtLargeFont() {
        val ten = List(10) { i -> RepeatOutcome.entries[i % RepeatOutcome.entries.size] }
        val normalSlice = sliceRepeatTimeline(ten, fontScale = 1.0f)
        assertEquals(10, normalSlice.visible.size)
        assertEquals(0, normalSlice.hiddenCount)

        val largeSlice = sliceRepeatTimeline(ten, fontScale = 1.5f)
        assertEquals(5, largeSlice.visible.size)
        assertEquals(ten.takeLast(5), largeSlice.visible)
        assertEquals(5, largeSlice.hiddenCount)

        val shortLargeSlice = sliceRepeatTimeline(ten.take(4), fontScale = 2.0f)
        assertEquals(4, shortLargeSlice.visible.size)
        assertEquals(0, shortLargeSlice.hiddenCount)

        val emptySlice = sliceRepeatTimeline(emptyList(), fontScale = 2.0f)
        assertTrue(emptySlice.visible.isEmpty())
        assertEquals(0, emptySlice.hiddenCount)
    }

    // ---- 7. Content descriptions (TalkBack) ----

    @Test fun contentDescriptionsFormatCleanlyInEnglishAndArabic() {
        assertEquals(
            "Step 2 of 4, Learn, Forks, in progress, 1 of 3 puzzles",
            sessionStepContentDescription(
                stepOfTotal = "Step 2 of 4",
                label = "Learn",
                caption = "Forks",
                stateLabel = "in progress",
                progressDescription = "1 of 3 puzzles",
                isArabic = false,
            ),
        )
        assertEquals(
            "الخطوة 2 من 4، تعلّم، الشوكة، جارية، 1 من 3 ألغاز",
            sessionStepContentDescription(
                stepOfTotal = "الخطوة 2 من 4",
                label = "تعلّم",
                caption = "الشوكة",
                stateLabel = "جارية",
                progressDescription = "1 من 3 ألغاز",
                isArabic = true,
            ),
        )
        assertEquals(
            "Step 1 of 4, Fix, done",
            sessionStepContentDescription(
                stepOfTotal = "Step 1 of 4",
                label = "Fix",
                caption = null,
                stateLabel = "done",
                progressDescription = null,
                isArabic = false,
            ),
        )

        assertEquals(
            "Streak: 5 days",
            streakChipContentDescription("5 days", true, "Streak: %1\$s", "Streak: %1\$s, today not counted yet"),
        )
        assertEquals(
            "السلسلة: 5 أيام، لم يُحتسب اليوم بعد",
            streakChipContentDescription("5 أيام", false, "السلسلة: %1\$s", "السلسلة: %1\$s، لم يُحتسب اليوم بعد"),
        )

        assertEquals(
            "Knew it. Next review In 5 days, Sunday 13 December. Suggested.",
            recallRatingContentDescription(
                gradeLabel = "Knew it",
                intervalLabel = "In 5 days",
                nextDateLabel = "Sunday 13 December",
                isSuggested = true,
                templateWithoutDate = "%1\$s. Next review %2\$s.",
                templateWithDate = "%1\$s. Next review %2\$s, %3\$s.",
                suggestedSuffix = "Suggested.",
            ),
        )
        assertEquals(
            "عرفتها. موعدها التالي بعد 5 أيام، الأحد 13 كانون الأول. مقترح.",
            recallRatingContentDescription(
                gradeLabel = "عرفتها",
                intervalLabel = "بعد 5 أيام",
                nextDateLabel = "الأحد 13 كانون الأول",
                isSuggested = true,
                templateWithoutDate = "%1\$s. موعدها التالي %2\$s.",
                templateWithDate = "%1\$s. موعدها التالي %2\$s، %3\$s.",
                suggestedSuffix = "مقترح.",
            ),
        )
        assertEquals(
            "Hard. Next review In 2 days.",
            recallRatingContentDescription(
                gradeLabel = "Hard",
                intervalLabel = "In 2 days",
                nextDateLabel = null,
                isSuggested = false,
                templateWithoutDate = "%1\$s. Next review %2\$s.",
                templateWithDate = "%1\$s. Next review %2\$s, %3\$s.",
                suggestedSuffix = "Suggested.",
            ),
        )

        assertEquals(
            "Added to your reviews. Back Tomorrow. Explains more.",
            addedToMemoryContentDescription("Added to your reviews", "Tomorrow", "%1\$s. Back %2\$s. Explains more."),
        )
        assertEquals(
            "القطع المعلّقة: تجنّبته. فرصتان، تعاملت معهما جيداً.",
            repeatRowContentDescription("القطع المعلّقة", "تجنّبته", "فرصتان، تعاملت معهما جيداً.", isArabic = true),
        )
    }
}
