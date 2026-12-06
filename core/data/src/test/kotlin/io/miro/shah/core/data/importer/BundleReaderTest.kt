package io.miro.shah.core.data.importer

import java.io.StringReader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class BundleReaderTest {
    @Test fun streamsGamesWithTrickyStrings() {
        val g1 = """{"key":"chesscom:1","pgn":"[Event \"x]{\"]\n1. e4 {[%clk 0:09:58]} 1-0","name":"علي [] {}"}"""
        val g2 = """{"key":"chesscom:2","n":[1,2,{"a":"}"}],"ok":true,"z":null}"""
        val text = """ {"format":"shah.chesskey-import","formatVersion":1,"stats":{"games":2},"games":[ $g1 , $g2 ],"tail":{"x":"]"}} """
        val r = BundleReader(StringReader(text))
        val head = r.begin()
        assertEquals("\"shah.chesskey-import\"", head["format"])
        assertEquals("1", head["formatVersion"])
        assertEquals(g1, r.nextGame())
        assertEquals(g2, r.nextGame())
        assertNull(r.nextGame())
        val full = r.finish()
        assertEquals("{\"x\":\"]\"}", full["tail"])
        // Each element decodes on its own.
        assertEquals("chesscom:1", BundleJson.decodeFromString(GameDto.serializer(), g1).key)
    }

    @Test fun emptyGamesAndMissingGames() {
        val a = BundleReader(StringReader("""{"format":"f","games":[]}"""))
        a.begin(); assertNull(a.nextGame()); assertEquals("[]", a.finish()["games"])
        val b = BundleReader(StringReader("""{"format":"f"}"""))
        assertEquals("\"f\"", b.begin()["format"]); assertNull(b.nextGame())
    }

    @Test fun truncatedInputFails() {
        val r = BundleReader(StringReader("""{"format":"f","games":[{"key":"a"""))
        r.begin()
        assertThrows(BundleReader.FormatException::class.java) { r.nextGame() }
    }
}
