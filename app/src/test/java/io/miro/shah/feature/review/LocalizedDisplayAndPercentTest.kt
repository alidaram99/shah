package io.miro.shah.feature.review

import io.miro.shah.feature.games.GameLabels
import io.miro.shah.feature.play.BotCatalog
import io.miro.shah.feature.play.ShadowOpponent
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalizedDisplayAndPercentTest {

    @Test
    fun formatPercentUsesArabicPercentSignInArabicAndLatinInEnglish() {
        val arInt = GameLabels.formatPercent(84, arabic = true)
        assertTrue("Arabic percent should contain U+066A: $arInt", arInt.contains("84٪"))
        assertFalse("Arabic percent must not contain Latin %: $arInt", arInt.contains('%'))

        val enInt = GameLabels.formatPercent(84, arabic = false)
        assertTrue("English percent should contain %: $enInt", enInt.contains("84%"))
        assertFalse("English percent must not contain U+066A: $enInt", enInt.contains('٪'))

        val arDec = GameLabels.formatPercent(82.46, arabic = true, decimals = 1)
        assertTrue("Arabic decimal percent should round cleanly: $arDec", arDec.contains("82.5٪"))
        assertFalse(arDec.contains('%'))

        val enDec = GameLabels.formatPercent(82.46, arabic = false, decimals = 1)
        assertTrue("English decimal percent should round cleanly: $enDec", enDec.contains("82.5%"))

        val arLess = GameLabels.formatPercentText("<1", arabic = true)
        assertTrue(arLess.contains("<1٪"))
        assertFalse(arLess.contains('%'))
        val enLess = GameLabels.formatPercentText("<1", arabic = false)
        assertTrue(enLess.contains("<1%"))
    }

    @Test
    fun botPersonasDisplayInArabicWhenArabicUiActiveWhileKeepingAsciiPgnTags() {
        val expectedArabic = mapOf(
            "Layla" to "ليلى",
            "Tariq" to "طارق",
            "Reem" to "ريم",
            "Zaid" to "زيد",
            "Salma" to "سلمى",
            "Omar" to "عمر",
            "Harith" to "حارث",
        )
        assertEquals(expectedArabic.size, BotCatalog.all.size)
        BotCatalog.all.forEach { persona ->
            assertNotNull("Catalog lookup by PGN name must match ${persona.pgnName}", GameLabels.botPersona(persona.pgnName))
            assertEquals(expectedArabic[persona.pgnName], GameLabels.formatOpponentName(persona.pgnName, arabic = true))
            assertEquals(persona.pgnName, GameLabels.formatOpponentName(persona.pgnName, arabic = false))
            // Case-insensitive match
            assertEquals(expectedArabic[persona.pgnName], GameLabels.formatOpponentName(persona.pgnName.lowercase(), arabic = true))
        }
    }

    @Test
    fun shadowOpponentPgnTagLocalizesCleanlyInArabicAndEnglish() {
        val tag = "${ShadowOpponent.PGN_PREFIX}Samer_IQ"
        assertEquals("Samer_IQ", GameLabels.shadowUsername(tag))
        assertNull(GameLabels.shadowUsername("Samer_IQ"))
        assertNull(GameLabels.shadowUsername("Shadow:   "))

        val ar = GameLabels.formatOpponentName(tag, arabic = true)
        assertTrue("Arabic shadow name should start with ظلّ: $ar", ar.startsWith("ظلّ "))
        assertTrue("Arabic shadow name should preserve username: $ar", ar.contains("Samer_IQ"))

        val en = GameLabels.formatOpponentName(tag, arabic = false)
        assertTrue("English shadow name should preserve username: $en", en.contains("Samer_IQ"))
        assertTrue("English shadow name should say shadow: $en", en.contains("shadow"))
    }

    @Test
    fun engineLevelsAndHumanNamesFormatCleanly() {
        assertEquals(4, GameLabels.engineLevel("Engine L4"))
        assertEquals("المحرّك · المستوى 4", GameLabels.formatOpponentName("Engine L4", arabic = true))
        assertEquals("Engine L4", GameLabels.formatOpponentName("Engine L4", arabic = false))

        val human = GameLabels.formatOpponentName("BaghdadKnight", arabic = true)
        assertTrue(human.contains("BaghdadKnight"))

        assertEquals("خصم غير معروف", GameLabels.formatOpponentName("", arabic = true))
        assertEquals("Unknown opponent", GameLabels.formatOpponentName(null, arabic = false))
    }

    @Test
    fun arabicAccuracyStringsUseArabicPercentSignAndPrepHasShadowStrings() {
        val resRoot = listOf(File("src/main/res"), File("app/src/main/res")).first { it.isDirectory }
        val arStrings = File(resRoot, "values-ar/strings.xml").readText(Charsets.UTF_8)
        listOf(
            "review_analysing_background",
            "review_analysing_now",
            "review_summary_accuracy",
            "games_accuracy_value",
        ).forEach { key ->
            val line = arStrings.lineSequence().firstOrNull { it.contains("name=\"$key\"") }
            assertNotNull("Missing Arabic string $key", line)
            assertTrue("Arabic $key must use ٪ (U+066A): $line", line!!.contains('٪'))
            assertFalse("Arabic $key must not use Latin %%: $line", line.contains("%%"))
        }

        val enPrep = File(resRoot, "values/strings_prep.xml").readText(Charsets.UTF_8)
        val arPrep = File(resRoot, "values-ar/strings_prep.xml").readText(Charsets.UTF_8)
        listOf("prep_play_shadow", "prep_play_shadow_here").forEach { key ->
            assertTrue("EN prep missing $key", enPrep.contains("name=\"$key\""))
            assertTrue("AR prep missing $key", arPrep.contains("name=\"$key\""))
        }
    }
}
