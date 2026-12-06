package io.miro.shah.core.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class VersionAndManifestTest {

    @Test fun versionNamesCompareNumerically() {
        val v = { s: String -> VersionName.parse(s)!! }
        assertTrue(v("0.1.10") > v("0.1.9"))
        assertTrue(v("0.2.0") > v("0.1.99"))
        assertTrue(v("1.0.0") > v("0.99.99"))
        assertEquals(0, v("0.1.0").compareTo(v("0.1.0-debug")))
        assertEquals("0.1.0", v("0.1.0-debug").toString())
        assertNull(VersionName.parse("0.1"))
        assertNull(VersionName.parse("v0.1.0"))
        assertNull(VersionName.parse("0.1.0.1"))
        assertNull(VersionName.parse(""))
    }

    @Test fun versionCodeDecidesNewer() {
        assertTrue(VersionPolicy.isNewer(2, 1))
        assertFalse(VersionPolicy.isNewer(1, 1))
        assertFalse(VersionPolicy.isNewer(1, 2)) // never "update" to an older build
    }

    @Test fun requiredOnlyWhenBelowMinSupported() {
        val m = UpdateManifestParser.parse(manifestJson(versionCode = 5, minSupported = 3), APP_ID)
        assertTrue(VersionPolicy.isRequired(m, 2))
        assertFalse(VersionPolicy.isRequired(m, 3))
        assertFalse(VersionPolicy.isRequired(m, 5))
        assertTrue(UpdateInfo.from(m, 2).required)
    }

    @Test fun parsesValidManifestAndIgnoresUnknownFields() {
        val m = UpdateManifestParser.parse(manifestJson(extra = """, "futureField": {"x": 1}"""), APP_ID)
        assertEquals(2L, m.versionCode)
        assertEquals("0.2.0", m.versionName)
        assertEquals(1000L, m.apk.size)
        assertEquals(listOf("المدرّب يتذكّر أخطاءك"), m.notes.ar)
        assertEquals(listOf("The coach remembers your mistakes"), m.notes.en)
        val info = UpdateInfo.from(m, 1)
        assertEquals(m.notes.ar, info.notesFor("ar-IQ"))
        assertEquals(m.notes.en, info.notesFor("en"))
    }

    @Test fun notesFallBackToOtherLanguageAndCapAtFive() {
        val info = UpdateInfo(
            "0.2.0", 2, 1, notesAr = emptyList(), notesEn = (1..7).map { "n$it" }, publishedAt = null,
            required = false, apkUrl = "https://x", sha256 = "a".repeat(64), signerSha256 = null,
        )
        assertEquals((1..5).map { "n$it" }, info.notesFor("ar"))
    }

    @Test fun roundTripsThroughJson() {
        val m = UpdateManifestParser.parse(manifestJson(), APP_ID)
        assertEquals(m, UpdateManifestParser.parse(UpdateManifestParser.toJson(m), APP_ID))
    }

    @Test fun rejectsUntrustworthyManifests() {
        fun rejects(json: String, why: String) {
            try {
                UpdateManifestParser.parse(json, APP_ID); fail("accepted: $why")
            } catch (e: InvalidManifestException) { /* expected */ }
        }
        rejects("not json", "garbage")
        rejects("{}", "missing fields")
        rejects(manifestJson(applicationId = "io.miro.shah.debug"), "other package")
        rejects(manifestJson(applicationId = "com.evil"), "other package")
        rejects(manifestJson(sha = "abc"), "short sha")
        rejects(manifestJson(sha = "A".repeat(64)), "uppercase sha")
        rejects(manifestJson(sha = "g".repeat(64)), "non-hex sha")
        rejects(manifestJson(url = "http://github.com/x.apk"), "plain http")
        rejects(manifestJson(size = 0), "zero size")
        rejects(manifestJson(versionCode = 0), "zero versionCode")
        rejects(manifestJson(versionName = "latest"), "bad versionName")
        rejects(manifestJson(versionCode = 2, minSupported = 3), "minSupported > versionCode")
        rejects(manifestJson(schema = 2), "future schema")
    }

    @Test fun httpAllowedOnlyWhenExplicitlyRelaxed() {
        val m = UpdateManifestParser.parse(manifestJson(url = "http://127.0.0.1/shah.apk"), APP_ID, requireHttps = false)
        assertEquals("http://127.0.0.1/shah.apk", m.apk.url)
    }
}
