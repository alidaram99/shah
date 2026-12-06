package io.miro.shah.core.data.learning

import io.miro.shah.core.data.Keys
import io.miro.shah.core.data.ShahData
import io.miro.shah.core.data.Times
import io.miro.shah.core.data.analysis.FakeEvaluator
import io.miro.shah.core.data.db.CardKind
import io.miro.shah.core.data.db.GameEntity
import io.miro.shah.core.data.db.GameOrigin
import io.miro.shah.core.data.db.Rating
import io.miro.shah.core.data.db.ProfileSnapshotEntity
import io.miro.shah.core.data.db.RecurrenceEventEntity
import io.miro.shah.core.data.db.ShahDatabase
import io.miro.shah.core.data.db.SnapshotKind
import io.miro.shah.core.data.testing.Fixtures
import io.miro.shah.core.data.testing.TestDb
import io.miro.shah.core.sources.chesscom.ChessComClient
import io.miro.shah.core.sources.http.SourceHttpClient
import java.time.LocalDateTime
import java.time.ZoneOffset
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.2 memory UI support in `:core:data`: hide/show, restore preview, replace, undo snapshot, and the "nothing personal" scan. */
class MemoryControlsAndBackupTest {
    private var now = LocalDateTime.of(2027, 1, 10, 9, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
    private val dbA: ShahDatabase = TestDb.create()
    private val dbB: ShahDatabase = TestDb.create()
    private fun data(db: ShahDatabase) =
        ShahData(db, SourceHttpClient(), ChessComClient(SourceHttpClient()), { null }, { FakeEvaluator() }, { now }, zone = { ZoneOffset.UTC })
    private val a = data(dbA)
    private val b = data(dbB)

    @After fun close() { dbA.close(); dbB.close() }

    private suspend fun scholar(db: ShahDatabase, key: String, end: Long, opponent: String) =
        db.games().insert(GameEntity(key = key, origin = GameOrigin.CHESSCOM_SYNC, pgn = Fixtures.scholarPgn(opponent, Fixtures.OWNER),
            white = opponent, black = Fixtures.OWNER, myColor = "black", result = "1-0", timeClass = "rapid", endTimeMs = end,
            createdAt = end, updatedAt = end, human = true, url = "https://www.chess.com/game/live/9876543210",
            whiteRating = 1873, blackRating = 1850, openingName = "Wayward Queen Attack"))

    /** Phone A: two analysed games of "Rival" (the second repeats the pattern), cards, a self-reported goal, a rating snapshot. */
    private suspend fun history() {
        scholar(dbA, "chesscom:g1", now - 10 * Times.DAY_MS, "Rival")
        a.analysisPipeline().analyzeGame("chesscom:g1")
        val pattern = a.playerModel.snapshot().topWeakness!!.key
        a.playerModel.markTrained(pattern, now - 5 * Times.DAY_MS)
        scholar(dbA, "chesscom:g2", now - Times.DAY_MS, "Rival")
        now += 1000
        a.analysisPipeline().analyzeGame("chesscom:g2")
        dbA.profile().insert(ProfileSnapshotEntity(kind = SnapshotKind.CHESSCOM_RATING, takenAt = now, timeClass = "rapid", rating = 1873))
        a.playerModel.putFact("goal", "1000 rapid")
        a.playerModel.putFact("rating.self", "1873")
        a.playerModel.rebuild()
        a.reviews.reviewPuzzle("00sHx", Rating.GOOD, "FORK")
    }

    @Test fun hideSuspendsAndShowResumesSpreadingOverdueCards() = runBlocking {
        a.reviews.ensureMomentCard("chesscom:x", 3, "HANGING_PIECE")
        a.reviews.ensureMomentCard("chesscom:x", 5, "HANGING_PIECE")
        a.reviews.ensureMomentCard("chesscom:x", 7, "HANGING_PIECE")
        a.reviews.ensureMomentCard("chesscom:x", 9, "FORK")
        a.playerModel.markTrained("HANGING_PIECE")
        val before = a.reviews.dueCards().count { it.patternKey == "HANGING_PIECE" }
        assertTrue(before >= 3)
        a.memory.hide("HANGING_PIECE")
        assertEquals(setOf("HANGING_PIECE"), a.memory.hidden())
        assertTrue(a.reviews.dueCards().none { it.patternKey == "HANGING_PIECE" })
        assertTrue("other patterns stay", a.reviews.dueCards().any { it.patternKey == "FORK" })
        a.memory.hide("HANGING_PIECE") // idempotent
        now += 20 * Times.DAY_MS
        a.memory.show("HANGING_PIECE")
        assertTrue(a.memory.hidden().isEmpty())
        val cards = a.reviews.cardsForPattern("HANGING_PIECE")
        assertTrue(cards.none { it.suspended })
        val dueDays = cards.map { (it.due - now) / Times.DAY_MS }.sorted()
        assertTrue("overdue cards are spread over the next 3 days, not all today: $dueDays", dueDays.max() in 1..2 && dueDays.min() == 0L)
    }

    @Test fun hiddenPatternIsNotUsedForTodaysSession() = runBlocking {
        history()
        val pattern = a.playerModel.snapshot().topWeakness!!.key
        a.memory.hide(pattern)
        val input = a.sessions.plannerInput(a.sessions.today())
        assertTrue(input.model.weaknesses.none { it.key == pattern })
        assertTrue("the model itself still knows it (M1 lists it under Hidden)", a.playerModel.snapshot().all.any { it.key == pattern })
    }

    @Test fun exportHoldsNoUsernamesOpponentsPgnUrlsRatingsOrSecrets() = runBlocking {
        history()
        a.memory.hide("FORK")
        val json = a.learningBackup.exportJson("0.2.0")
        assertTrue("fixture really produced learning data", json.contains("chesscom:g2") && json.contains("\"cards\":[{"))
        val forbidden = listOf(
            Fixtures.OWNER, "Rival", "[Event", "[White", "1. e4", "http", "chess.com", "Chess.com", "www.", "WhiteElo", "1873", "1850",
            "rating.", "Wayward", "apiKey", "token", "secret", "password", "sk-",
        )
        for (word in forbidden) assertFalse("export must not contain \"$word\"", json.contains(word))
        assertTrue(json.contains("\"hiddenPatterns\":[\"FORK\"]"))
        assertTrue("a self-reported fact the user wrote stays", json.contains("1000 rapid"))
        // And nothing the games table knows about the people leaks, whatever the field.
        val identities = dbA.games().all().flatMap { listOfNotNull(it.white, it.black, it.url, it.pgn, it.openingName) }
        for (secret in identities) assertFalse("leaked: $secret", json.contains(secret))
    }

    @Test fun previewCountsMergeAndReplaceAndWritesNothing() = runBlocking {
        history()
        val text = a.learningBackup.exportJson("0.2.0")
        // Phone B: one position in common (older copy), one of its own, no games.
        b.reviews.ensureMomentCard("chesscom:g2", 6, "HANGING_PIECE")
        b.reviews.ensurePuzzleCard("localOnly", "FORK")
        val beforeB = b.learningBackup.exportJson()
        val p = b.learningBackup.preview(text)
        assertEquals(RestoreReport.Status.OK, p.status)
        assertEquals("preview must not write", beforeB, b.learningBackup.exportJson())
        val fileCards = a.learningBackup.export().cards.filter { it.kind != CardKind.PATTERN.name }
        assertEquals(fileCards.size, p.file!!.positions)
        assertEquals(2, p.phone!!.positions)
        assertEquals(fileCards.size, p.newPositions + p.updatedPositions + p.upToDatePositions)
        assertTrue(p.newPositions >= 1)
        assertTrue(p.pendingLinks <= p.newPositions + p.updatedPositions)
        assertFalse(p.emptyFile); assertFalse(p.nothingToMerge)
        // Real merge matches the preview.
        val r = b.learningBackup.restore(text, RestoreMode.MERGE)
        assertEquals(p.newPositions, r.cards.added - (a.learningBackup.export().cards.count { it.kind == CardKind.PATTERN.name }))
        // Merging the same file again changes nothing.
        assertTrue(b.learningBackup.preview(text).nothingToMerge)
    }

    @Test fun replaceMakesPhoneEqualToFileAndSnapshotUndoRestoresEverything() = runBlocking {
        history()
        a.memory.hide("FORK")
        val file = a.learningBackup.exportJson("0.2.0")
        b.reviews.ensureMomentCard("chesscom:only-b", 4, "PIN")
        b.playerModel.putFact("note", "mine")
        b.memory.hide("PIN")
        val snapshot = b.learningBackup.exportJson("0.2.0") // what the app writes before a restore
        val r = b.learningBackup.restore(file, RestoreMode.REPLACE)
        assertEquals(RestoreReport.Status.OK, r.status)
        assertEquals(a.learningBackup.export().copy(exportedAt = 0, app = null), b.learningBackup.export().copy(exportedAt = 0, app = null))
        assertEquals(setOf("FORK"), b.memory.hidden())
        assertTrue(b.reviews.card(CardKind.MOMENT, "chesscom:only-b@4") == null)
        // Undo = replace with the snapshot.
        b.learningBackup.restore(snapshot, RestoreMode.REPLACE)
        assertTrue(b.reviews.card(CardKind.MOMENT, "chesscom:only-b@4") != null)
        assertEquals(setOf("PIN"), b.memory.hidden())
        assertEquals("mine", dbB.learning().fact("note")!!.value)
        assertTrue(b.reviews.card(CardKind.MOMENT, "chesscom:g2@6") == null)
    }

    @Test fun merge_mergesHiddenAsUnionAndBadFilesWriteNothing() = runBlocking {
        history(); a.memory.hide("FORK")
        b.memory.hide("PIN")
        b.learningBackup.restore(a.learningBackup.exportJson())
        assertEquals(setOf("FORK", "PIN"), b.memory.hidden())
        val bad = b.learningBackup.preview("{\"schema\":\"shah.learning/v9\"}")
        assertEquals(RestoreReport.Status.UNSUPPORTED_VERSION, bad.status)
        assertEquals(RestoreReport.Status.NOT_A_BACKUP, b.learningBackup.preview("hello").status)
        assertEquals(RestoreReport.Status.NOT_A_BACKUP, b.learningBackup.preview("{\"x\":1}").status)
        assertEquals(RestoreReport.Status.INVALID, b.learningBackup.preview("{\"schema\":\"shah.learning/v1\",\"cards\":3}").status)
        val empty = b.learningBackup.preview("{\"schema\":\"shah.learning/v1\",\"exportedAt\":5}")
        assertTrue(empty.emptyFile)
    }

    @Test fun pendingLinksCountPositionsWhoseGameIsNotOnThePhone() = runBlocking {
        history()
        val p = b.learningBackup.preview(a.learningBackup.exportJson())
        val withGame = a.learningBackup.export().cards.count { it.kind == CardKind.MOMENT.name && it.gameKey != null }
        assertTrue(withGame >= 1)
        assertEquals(withGame, p.pendingLinks)
        // once the games are on the phone nothing is pending
        scholar(dbB, "chesscom:g1", now - 10 * Times.DAY_MS, "Rival"); scholar(dbB, "chesscom:g2", now - Times.DAY_MS, "Rival")
        assertEquals(0, b.learningBackup.preview(a.learningBackup.exportJson()).pendingLinks)
    }

    private fun assertEquals(message: String, expected: String, actual: String) = org.junit.Assert.assertEquals(message, expected, actual)
}
