package io.miro.shah.core.sources

import io.miro.shah.core.sources.puzzles.PuzzleAsset
import io.miro.shah.core.sources.puzzles.PuzzleCsvParser
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

class PuzzleCsvParserTest {

    @Test fun parsesDumpFormat_skipsMalformedRows() {
        val skipped = mutableListOf<String>()
        val parser = PuzzleCsvParser { _, reason -> skipped += reason }
        val puzzles = Fixtures.text("puzzles/dump_head.csv").reader().use { parser.parse(it).toList() }

        assertEquals(6, puzzles.size)
        assertEquals(3, skipped.size)
        assertTrue(skipped[0].startsWith("BAD01"))

        val p = puzzles.first()
        assertEquals("00008", p.id)
        assertEquals("r6k/pp2r2p/4Rp1Q/3p4/8/1N1P2R1/PqP2bPP/7K b - - 0 24", p.fen)
        assertEquals(listOf("f2g3", "e6e7", "b2b1", "b3c1", "b1c1", "h6c1"), p.moves)
        assertEquals("f2g3", p.setupMove)
        assertEquals(listOf("e6e7", "b2b1", "b3c1", "b1c1", "h6c1"), p.solution)
        assertEquals(listOf("e6e7", "b3c1", "h6c1"), p.playerMoves)
        assertTrue("black to move in FEN → white solves", p.solverIsWhite)
        assertEquals(1866, p.rating)
        assertEquals(76, p.ratingDeviation)
        assertEquals(95, p.popularity)
        assertEquals(10675, p.nbPlays)
        assertEquals(listOf("crushing", "hangingPiece", "long", "middlegame"), p.themes)
        assertEquals("https://lichess.org/game/787zsVup/black#48", p.gameUrl)
        assertTrue(p.openingTags.isEmpty())

        val h = puzzles.first { it.id == "0000H" }
        assertEquals(listOf("French_Defense", "French_Defense_Tarrasch_Variation"), h.openingTags)
        assertTrue(h.hasTheme("mateIn1"))
        assertFalse(h.solverIsWhite)
    }

    @Test fun parsesGzipSubsetFormat() {
        val puzzles = PuzzleCsvParser().parseGzip(Fixtures.bytes("puzzles/subset_head.csv.gz").inputStream()).toList()
        assertEquals(5, puzzles.size)
        puzzles.forEach { assertEquals(400, it.rating) }
        assertNull(puzzles.first().openingTags.firstOrNull())
    }

    @Test fun quotedCsvAndMissingTrailingColumn() {
        assertEquals(listOf("a", "b,c", "d\"e", ""), PuzzleCsvParser.splitCsv("a,\"b,c\",\"d\"\"e\","))
        val csv = "PuzzleId,FEN,Moves,Rating,RatingDeviation,Popularity,NbPlays,Themes,GameUrl\n" +
            "X1,8/8/8/8/8/8/4k3/K6Q w - - 0 1,h1h2 e2e3,700,80,90,300,\"endgame queenEndgame\",https://lichess.org/abc\n"
        val p = PuzzleCsvParser().parse(csv.reader()).single()
        assertEquals(listOf("endgame", "queenEndgame"), p.themes)
        assertTrue(p.openingTags.isEmpty())
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsWrongHeader() {
        PuzzleCsvParser().parse("id,fen\n1,x".reader()).toList()
    }

    /** Checks the generated asset when it is present in the source tree (it is committed; see NOTES-sources.md). */
    @Test fun bundledAssetIsValid() {
        val asset = File("src/main/assets/" + PuzzleAsset.ASSET_PATH)
        assumeTrue("asset not generated in this checkout", asset.isFile)
        var skipped = 0
        val puzzles = asset.inputStream().use { PuzzleCsvParser { _, _ -> skipped++ }.parseGzip(it).toList() }
        assertEquals(0, skipped)
        assertTrue("30-60k puzzles, got ${puzzles.size}", puzzles.size in 30_000..60_000)
        assertEquals(puzzles.size, puzzles.map { it.id }.toSet().size)
        assertTrue(puzzles.all { it.rating in 400..1600 })
        val themes = puzzles.flatMap { it.themes }.toSet()
        listOf("fork", "pin", "skewer", "hangingPiece", "mateIn1", "mateIn2", "backRankMate", "rookEndgame")
            .forEach { assertTrue("theme $it missing", it in themes) }
        assertTrue(puzzles.count { it.rating < 800 } > 5_000)
    }
}
