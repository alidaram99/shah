package io.miro.shah.core.data.library

import io.miro.shah.core.data.Keys
import io.miro.shah.core.data.analysis.AnalysisPipeline
import io.miro.shah.core.data.db.GameEntity
import io.miro.shah.core.data.db.GameOrigin
import io.miro.shah.core.data.db.KvEntity
import io.miro.shah.core.data.testing.TestDb
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PgnImporterTest {
    private val db = TestDb.create()
    private val now = 1_800_000_000_000L
    private val originals = Files.createTempDirectory("shah-originals").toFile()
    private val importer = PgnImporter(db, { originals }, { now })

    @After fun close() {
        db.close()
        originals.deleteRecursively()
    }

    /** Synthetic records (invented players): annotated game with RAV/NAG/comments, setup position, bot game. */
    private val annotated = """
        [Event "Club night"]
        [Site "https://www.chess.com/game/live/111"]
        [Date "2026.11.02"]
        [White "fixtureowner"]
        [Black "Rival"]
        [Result "0-1"]
        [TimeControl "600+5"]
        [WhiteElo "700"]
        [BlackElo "690"]
        [Opening "Italian Game"]
        [ECO "C50"]

        {Game comment} 1. e4 e5 2. Nf3 (2. Bc4 Nf6 $6) 2... Nc6 3. Bc4 $1 {Best} Nd4? 4. Nxe5 Qg5 5. Nxf7 Qxg2 6. Rf1 Qxe4+ 7. Be2 Nf3# 0-1
    """.trimIndent()

    private val ownWin = """
        [Event "Casual"]
        [Date "2026.11.03"]
        [White "Rival"]
        [Black "FixtureOwner"]
        [Result "0-1"]
        [TimeControl "60"]

        1. f3 e5 2. g4 Qh4# 0-1
    """.trimIndent()

    private val setup = """
        [Event "Study"]
        [White "Coach"]
        [Black "Student"]
        [Result "1-0"]
        [SetUp "1"]
        [FEN "6k1/5ppp/8/8/8/8/5PPP/R5K1 w - - 0 1"]

        1. Ra8# 1-0
    """.trimIndent()

    private val unfinished = """
        [Event "Live Chess"]
        [White "fixtureowner"]
        [Black "Rival"]
        [Result "*"]

        1. e4 e5 2. Nf3 *
    """.trimIndent()

    private val variant = """
        [Event "960"]
        [White "A"]
        [Black "B"]
        [Result "1-0"]
        [Variant "Chess960"]
        [SetUp "1"]
        [FEN "bqnb1rkr/pp3ppp/3ppn2/2p5/5P2/P2P4/NPP1P1PP/BQ1BNRKR w HFhf - 2 9"]

        9. g3 1-0
    """.trimIndent()

    private val illegal = """
        [Event "Broken"]
        [White "A"]
        [Black "B"]
        [Result "1-0"]

        1. e4 e5 2. Ke3 Ke6 3. Qxh8 1-0
    """.trimIndent()

    private val botGame = """
        [Event "Practice"]
        [White "fixtureowner"]
        [Black "Martin-BOT"]
        [Result "1-0"]

        1. e4 e5 2. Qh5 Nc6 3. Bc4 Nf6 4. Qxf7# 1-0
    """.trimIndent()

    private fun file(vararg records: String) = records.joinToString("\n\n") + "\n"

    @Test fun multiGameFileIsClassifiedAndStored() = runBlocking {
        db.sync().put(KvEntity(Keys.KV_USERNAME, "fixtureowner"))
        val text = file(annotated, ownWin, setup, unfinished, variant, illegal, botGame)
        val bytes = text.toByteArray(Charsets.UTF_8)
        val r = importer.import(text, bytes, PgnEncoding.UTF_8, GameOrigin.PGN_FILE, "club.pgn", DeclaredSource.OWN, setOf("fixtureowner"))

        assertEquals(PgnImportReport.Status.OK, r.status)
        assertEquals(7, r.total)
        assertEquals(4, r.added) // annotated, ownWin, setup, botGame
        assertEquals(1, r.refusedUnfinished)
        assertEquals(1, r.variants)
        assertEquals(1, r.unreadable)

        val games = db.games().all()
        assertEquals(4, games.size)
        val a = games.single { it.white == "fixtureowner" && it.black == "Rival" }
        assertEquals("white", a.myColor); assertEquals("LOSS", a.myOutcome); assertEquals("0-1", a.result)
        assertEquals(GameOrigin.PGN_FILE, a.origin); assertEquals(DeclaredSource.OWN, a.declaredSource); assertEquals("club.pgn", a.sourceName)
        assertEquals("rapid", a.timeClass); assertEquals("Italian Game", a.openingName); assertEquals("111", a.chesscomId)
        assertEquals(true, a.human)
        // The record is kept exactly as written: comments, variation and NAGs included.
        assertTrue(a.pgn!!.contains("(2. Bc4 Nf6 \$6)")); assertTrue(a.pgn!!.contains("{Best}"))
        val b = games.single { it.white == "Rival" }
        assertEquals("black", b.myColor); assertEquals("WIN", b.myOutcome); assertEquals("bullet", b.timeClass)
        val s = games.single { it.white == "Coach" }
        assertEquals("6k1/5ppp/8/8/8/8/5PPP/R5K1 w - - 0 1", s.startFen); assertNull(s.myColor)
        val bot = games.single { it.black == "Martin-BOT" }
        assertEquals(false, bot.human)

        // Refused and unsupported records are kept verbatim in the report (C6/C7).
        val issues = db.imports().issues(r.batchId!!)
        assertEquals(unfinished, issues.single { it.kind == "unfinished" }.rawPgn)
        assertEquals(variant, issues.single { it.kind == "variant" }.rawPgn)
        assertEquals(illegal, issues.single { it.kind == "unreadable" }.rawPgn)

        // The original bytes are kept once (C8).
        val batch = db.imports().batch(r.batchId!!)!!
        assertEquals("pgn-file", batch.kind); assertEquals("UTF-8", batch.encoding); assertEquals(DeclaredSource.OWN, batch.declaredSource)
        assertEquals(4, batch.imported)
        val kept = java.io.File(originals, "${r.originalSha}.pgn")
        assertArrayEquals(bytes, kept.readBytes())
        assertEquals(PgnImporter.sha256(bytes), r.originalSha)

        // Bot games are not queued for background analysis; own human games are.
        val pending = AnalysisPipeline(db, io.miro.shah.core.data.analysis.FakeEvaluator(), { now }).pending().map { it.key }.toSet()
        assertTrue(a.key in pending); assertTrue(b.key in pending)
        assertFalse(bot.key in pending)
    }

    @Test fun reimportFindsDuplicatesAndSyncedGames() = runBlocking {
        // A synced Chess.com game with id 111 already exists.
        db.games().insert(GameEntity(key = "chesscom:u1", chesscomId = "111", origin = GameOrigin.CHESSCOM_SYNC, createdAt = now, updatedAt = now))
        val text = file(annotated, ownWin)
        val first = importer.import(text, null, null, GameOrigin.PGN_PASTE, null, DeclaredSource.OWN)
        assertEquals(1, first.added); assertEquals(1, first.duplicates)
        val again = importer.import(text, null, null, GameOrigin.PGN_PASTE, null, DeclaredSource.OWN)
        assertEquals(0, again.added); assertEquals(2, again.duplicates)
        assertEquals(2, db.games().count())
        // Both pastes reference the same kept original.
        assertEquals(first.originalSha, again.originalSha)
        assertEquals(1, originals.listFiles()!!.count { it.name.endsWith(".pgn") })
    }

    @Test fun gamesStillInProgressAreRefused() = runBlocking {
        val live = annotated.replace("https://www.chess.com/game/live/111", "https://www.chess.com/game/daily/555")
        val preview = importer.preview(live, ongoingLinks = setOf("https://www.chess.com/game/daily/555"))
        assertEquals(PgnEntryKind.IN_PROGRESS, preview.entries.single().kind)
        val r = importer.import(live, null, null, GameOrigin.PGN_PASTE, null, DeclaredSource.OWN, ongoingLinks = setOf("https://www.chess.com/game/daily/555"))
        assertEquals(0, r.added); assertEquals(1, r.refusedUnfinished)
        assertEquals(0, db.games().count())
    }

    @Test fun publishedGamesAreKeptButNeverQueuedOrCounted() = runBlocking {
        val r = importer.import(file(ownWin), null, null, GameOrigin.PGN_FILE, "masters.pgn", DeclaredSource.PUBLISHED, setOf("fixtureowner"))
        assertEquals(1, r.added)
        val g = db.games().all().single()
        assertEquals(DeclaredSource.PUBLISHED, g.declaredSource)
        assertFalse(StudyFilter().studied(g))
        assertTrue(AnalysisPipeline(db, io.miro.shah.core.data.analysis.FakeEvaluator(), { now }).pending().isEmpty())
    }

    @Test fun emptyAndOversizedInputs() = runBlocking {
        assertEquals(PgnImportReport.Status.EMPTY, importer.import("   \n", null, null, GameOrigin.PGN_PASTE, null, DeclaredSource.OWN).status)
        val huge = ByteArray(PgnDecoder.MAX_BYTES + 1)
        assertEquals(PgnImportReport.Status.TOO_LARGE, importer.import("x", huge, PgnEncoding.UTF_8, GameOrigin.PGN_FILE, "big.pgn", DeclaredSource.OWN).status)
        assertEquals(0, db.games().count())
    }

    @Test fun latin1FileImportsNamesCorrectly() = runBlocking {
        val text = ownWin.replace("Rival", "Müller")
        val bytes = text.toByteArray(Charsets.ISO_8859_1)
        val decoded = PgnDecoder.decode(bytes)
        val r = importer.import(decoded.text, bytes, decoded.encoding, GameOrigin.PGN_FILE, "old.pgn", DeclaredSource.OWN, setOf("fixtureowner"))
        assertEquals(1, r.added)
        assertEquals("Müller", db.games().all().single().white)
        assertNotNull(db.imports().batch(r.batchId!!)!!.encoding)
    }
}
