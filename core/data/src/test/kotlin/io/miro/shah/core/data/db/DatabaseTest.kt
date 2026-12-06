package io.miro.shah.core.data.db

import io.miro.shah.core.data.testing.TestDb
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DatabaseTest {
    private val db = TestDb.create()

    @After fun close() = db.close()

    @Test fun insertAndObserveGame() = runBlocking {
        db.games().insert(GameEntity(key = "chesscom:x", chesscomUuid = "x", origin = GameOrigin.CHESSCOM_SYNC, endTimeMs = 5, createdAt = 1, updatedAt = 1))
        assertEquals("x", db.games().get("chesscom:x")?.chesscomUuid)
        assertEquals(1, db.games().observeAll().first().size)
        assertNull(db.games().get("nope"))
    }
}
