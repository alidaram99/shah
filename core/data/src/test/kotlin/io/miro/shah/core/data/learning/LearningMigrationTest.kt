package io.miro.shah.core.data.learning

import io.miro.shah.core.data.db.CardKind
import io.miro.shah.core.data.db.DailySessionEntity
import io.miro.shah.core.data.db.ReviewCardEntity
import io.miro.shah.core.data.db.SessionStepEntity
import io.miro.shah.core.data.db.ShahDatabase
import io.miro.shah.core.data.db.ShahMigrations
import java.io.File
import java.sql.DriverManager
import java.sql.Statement
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Schema v2 → v3: additive (seven new tables), checked against the committed `3.json` and through Room itself. */
class LearningMigrationTest {
    private fun schema(v: Int): JsonObject = Json.parseToJsonElement(File("schemas/io.miro.shah.core.data.db.ShahDatabase/$v.json").readText())
        .jsonObject["database"]!!.jsonObject

    private fun createFrom(st: Statement, v: JsonObject) {
        for (e in v["entities"]!!.jsonArray) {
            val o = e.jsonObject
            val table = o["tableName"]!!.jsonPrimitive.content
            st.execute(o["createSql"]!!.jsonPrimitive.content.replace("\${TABLE_NAME}", table))
            o["indices"]?.jsonArray?.forEach { i -> st.execute(i.jsonObject["createSql"]!!.jsonPrimitive.content.replace("\${TABLE_NAME}", table)) }
        }
    }

    private fun seedV2(st: Statement) {
        st.execute("INSERT INTO games (`key`, origin, white, myColor, result, createdAt, updatedAt, human, declaredSource) VALUES ('chesscom:v2', 'chesscom-sync', 'fixtureowner', 'white', '1-0', 1, 1, 1, NULL)")
        st.execute("INSERT INTO kv (`key`, value) VALUES ('chesscom.username', 'fixtureowner')")
        st.execute("INSERT INTO moment_attempts (gameKey, ply, found, revealed, attemptedAt) VALUES ('chesscom:v2', 7, 0, 1, 5)")
    }

    @Test fun v2ToV3MatchesTheV3SchemaAndKeepsData() {
        assertEquals(4, ShahDatabase.VERSION)
        assertEquals(listOf(1 to 2, 2 to 3, 3 to 4), ShahMigrations.ALL.map { it.startVersion to it.endVersion })
        val v2Tables = schema(2)["entities"]!!.jsonArray.map { it.jsonObject["tableName"]!!.jsonPrimitive.content }.toSet()
        val v3 = schema(3)
        // Additive only: every v2 table is identical in v3.
        val v2ByName = schema(2)["entities"]!!.jsonArray.associateBy { it.jsonObject["tableName"]!!.jsonPrimitive.content }
        for (e in v3["entities"]!!.jsonArray) {
            val name = e.jsonObject["tableName"]!!.jsonPrimitive.content
            if (name in v2Tables) assertEquals("table $name unchanged", v2ByName[name], e)
        }
        DriverManager.getConnection("jdbc:sqlite::memory:").use { c ->
            c.createStatement().use { st ->
                st.execute("PRAGMA foreign_keys = ON")
                createFrom(st, schema(2))
                seedV2(st)
                ShahMigrations.V2_TO_V3.forEach { st.execute(it) }
                for (e in v3["entities"]!!.jsonArray) {
                    val o = e.jsonObject
                    val table = o["tableName"]!!.jsonPrimitive.content
                    val pk = o["primaryKey"]!!.jsonObject["columnNames"]!!.jsonArray.map { it.jsonPrimitive.content }
                    val expected = o["fields"]!!.jsonArray.map { f ->
                        val fo = f.jsonObject
                        val name = fo["columnName"]!!.jsonPrimitive.content
                        listOf(name, fo["affinity"]!!.jsonPrimitive.content, (fo["notNull"]?.jsonPrimitive?.content?.toBoolean() ?: false).toString(),
                            (pk.indexOf(name) + 1).toString())
                    }.toSet()
                    val actual = HashSet<List<String>>()
                    st.executeQuery("PRAGMA table_info(`$table`)").use { rs ->
                        while (rs.next()) actual += listOf(rs.getString("name"), rs.getString("type"), (rs.getInt("notnull") == 1).toString(), rs.getInt("pk").toString())
                    }
                    assertEquals("table $table", expected, actual)
                    val indices = o["indices"]?.jsonArray?.map { it.jsonObject["name"]!!.jsonPrimitive.content }.orEmpty().toSet()
                    val actualIdx = HashSet<String>()
                    st.executeQuery("PRAGMA index_list(`$table`)").use { rs -> while (rs.next()) actualIdx += rs.getString("name") }
                    assertTrue("indices of $table: $indices in $actualIdx", actualIdx.containsAll(indices))
                }
                st.executeQuery("SELECT white FROM games WHERE `key` = 'chesscom:v2'").use { rs -> assertTrue(rs.next()); assertEquals("fixtureowner", rs.getString(1)) }
                st.executeQuery("SELECT COUNT(*) FROM moment_attempts").use { rs -> rs.next(); assertEquals(1, rs.getInt(1)) }
                st.executeQuery("SELECT COUNT(*) FROM review_cards").use { rs -> rs.next(); assertEquals(0, rs.getInt(1)) }
            }
        }
    }

    /**
     * The real path: a v2 database **file** (from the committed `2.json`, Room's identity table, `user_version = 2`)
     * opened by Room with every migration. Room runs v2 → v3 and validates all tables against v3; the v2 rows stay and
     * the new DAOs work (including the session → steps foreign key).
     */
    @Test fun roomOpensAV2DatabaseFileAndMigratesIt() = runBlocking {
        val dir = java.nio.file.Files.createTempDirectory("shah-v2").toFile()
        val file = File(dir, "shah-v2.db")
        try {
            val v2 = schema(2)
            DriverManager.getConnection("jdbc:sqlite:${file.path}").use { c ->
                c.createStatement().use { st ->
                    createFrom(st, v2)
                    v2["setupQueries"]!!.jsonArray.forEach { st.execute(it.jsonPrimitive.content) }
                    st.execute("PRAGMA user_version = 2")
                    seedV2(st)
                }
            }
            val context = object : android.content.ContextWrapper(null) {
                override fun getDatabasePath(name: String): File = File(name)
            }
            val db = androidx.room.Room.databaseBuilder(context, ShahDatabase::class.java, file.path)
                .setDriver(io.miro.shah.core.data.testing.JdbcSQLiteDriver())
                .setJournalMode(androidx.room.RoomDatabase.JournalMode.WRITE_AHEAD_LOGGING)
                .addMigrations(*ShahMigrations.ALL)
                .setQueryCoroutineContext(kotlinx.coroutines.Dispatchers.IO)
                .allowMainThreadQueries()
                .build()
            try {
                assertEquals("fixtureowner", db.games().get("chesscom:v2")!!.white)
                assertEquals(1, db.training().all().size)
                val id = db.learning().insertCard(ReviewCardEntity(kind = CardKind.PATTERN.name, refKey = "FORK", due = 1, createdAt = 1, updatedAt = 1))
                assertEquals("FORK", db.learning().card(id)!!.refKey)
                db.learning().insertSession(DailySessionEntity("2027-01-01", 10, 1, 1, updatedAt = 1))
                db.learning().putSteps(listOf(SessionStepEntity("2027-01-01", "PLAY", 3, "PENDING", "{}")))
                db.learning().updateSession(DailySessionEntity("2027-01-01", 20, 1, 1, updatedAt = 2))
                assertEquals("updating a session keeps its steps", 1, db.learning().steps("2027-01-01").size)
            } finally {
                db.close()
            }
            DriverManager.getConnection("jdbc:sqlite:${file.path}").use { c ->
                c.createStatement().use { st ->
                    st.executeQuery("PRAGMA user_version").use { rs -> rs.next(); assertEquals(4, rs.getInt(1)) }
                    st.executeQuery("SELECT identity_hash FROM room_master_table").use { rs ->
                        rs.next(); assertEquals(schema(4)["identityHash"]!!.jsonPrimitive.content, rs.getString(1))
                    }
                }
            }
        } finally {
            dir.deleteRecursively()
        }
    }
    @Test fun releaseV3DatabaseKeepsGamesAnalysisLessonStateAndAttempts() = runBlocking {
        val dir = java.nio.file.Files.createTempDirectory("shah-release-v3").toFile()
        val file = File(dir, "shah.db")
        try {
            val v3 = schema(3)
            DriverManager.getConnection("jdbc:sqlite:${file.path}").use { c ->
                c.createStatement().use { st ->
                    createFrom(st, v3)
                    v3["setupQueries"]!!.jsonArray.forEach { st.execute(it.jsonPrimitive.content) }
                    st.execute("PRAGMA user_version = 3")
                    seedV2(st)
                    st.execute("INSERT INTO analyses (id, gameKey, source, level, status, createdAt) VALUES (1, 'chesscom:v2', 'shah-engine', 'full', 'ready', 1)")
                    st.execute("""INSERT INTO kv (key, value) VALUES ('learn.lessons', '[{"lessonId":"fixture","step":2}]')""")
                    st.execute("INSERT INTO puzzle_attempts (puzzleId, theme, puzzleRating, solved, hintUsed, msSpent, attemptedAt) VALUES ('demo', 'fork', 950, 0, 1, 1234, 1)")
                }
            }
            val context = object : android.content.ContextWrapper(null) {
                override fun getDatabasePath(name: String): File = File(name)
            }
            val db = androidx.room.Room.databaseBuilder(context, ShahDatabase::class.java, file.path)
                .setDriver(io.miro.shah.core.data.testing.JdbcSQLiteDriver())
                .setJournalMode(androidx.room.RoomDatabase.JournalMode.WRITE_AHEAD_LOGGING)
                .addMigrations(*ShahMigrations.ALL)
                .setQueryCoroutineContext(kotlinx.coroutines.Dispatchers.IO)
                .allowMainThreadQueries().build()
            try {
                assertEquals("fixtureowner", db.games().get("chesscom:v2")!!.white)
                assertEquals("fixtureowner", db.sync().get("chesscom.username"))
                    assertTrue(db.sync().get("learn.lessons")!!.contains("fixture"))
                val attempt = db.puzzles().attempts().single()
                assertEquals("demo", attempt.puzzleId)
                assertEquals(1234L, attempt.msSpent)
                assertEquals(null, attempt.mode)
                assertEquals(null, attempt.hintLevel)
                db.puzzles().insertAttempt(attempt.copy(id = 0, mode = "THEME", hintLevel = 2))
                assertEquals(2, db.puzzles().attempts().size)
            } finally {
                db.close()
            }
            DriverManager.getConnection("jdbc:sqlite:${file.path}").use { c ->
                c.createStatement().use { st ->
                    st.executeQuery("SELECT status FROM analyses WHERE id = 1").use { rs ->
                        assertTrue(rs.next())
                        assertEquals("ready", rs.getString(1))
                    }
                }
            }
        } finally {
            dir.deleteRecursively()
        }
    }

}
