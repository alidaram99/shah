package io.miro.shah.core.data.library

import io.miro.shah.core.data.AccountRepository
import io.miro.shah.core.data.Keys
import io.miro.shah.core.data.ProfileRepository
import io.miro.shah.core.data.ShahData
import io.miro.shah.core.data.db.GameEntity
import io.miro.shah.core.data.db.GameOrigin
import io.miro.shah.core.data.db.KvEntity
import io.miro.shah.core.data.db.ShahDatabase
import io.miro.shah.core.data.db.ShahMigrations
import io.miro.shah.core.data.db.SyncMonthEntity
import io.miro.shah.core.data.testing.TestDb
import java.io.File
import java.sql.DriverManager
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryDataTest {
    private val now = 1_800_000_000_000L

    private fun game(key: String, origin: String = GameOrigin.CHESSCOM_SYNC, black: String = "Rival", tc: String = "rapid", human: Boolean? = true) =
        GameEntity(key = key, origin = origin, white = "fixtureowner", black = black, myColor = "white", timeClass = tc,
            result = "1-0", myOutcome = "WIN", endTimeMs = now - 1000, human = human, declaredSource = if (origin in GameOrigin.PGN_IMPORTS) DeclaredSource.OWN else null,
            createdAt = now, updatedAt = now)

    private fun account(db: ShahDatabase): AccountRepository = ShahData(db, io.miro.shah.core.sources.http.SourceHttpClient(),
        io.miro.shah.core.sources.chesscom.ChessComClient(io.miro.shah.core.sources.http.SourceHttpClient()), { null },
        { error("no engine") }, { now }).account

    @Test fun profileCountsOnlyStudiedGames() = runBlocking {
        val db = TestDb.create()
        try {
            db.games().insert(game("rapid"))
            db.games().insert(game("blitz", tc = "blitz"))
            db.games().insert(game("bot", black = "Martin-BOT", human = false))
            db.games().insert(game("practice", origin = GameOrigin.SHAH_PLAY, black = "Engine L3", human = null))
            ExampleGame.ensure(db, now)
            val profile = ProfileRepository(db) { now }
            assertEquals(2, profile.observeSummary().first().games) // rapid + blitz; bot, practice, example excluded
            account(db).setTimeClasses(setOf("rapid"))
            assertEquals(1, profile.observeSummary().first().games)
            assertEquals(setOf("rapid"), account(db).timeClasses())
            assertEquals(5, db.games().count()) // nothing is deleted by filtering
        } finally {
            db.close()
        }
    }

    @Test fun disconnectKeepsOrRemovesSyncedGames() = runBlocking {
        val db = TestDb.create()
        try {
            val acc = account(db)
            db.sync().put(KvEntity(Keys.KV_USERNAME, "fixtureowner"))
            db.sync().put(KvEntity(Keys.KV_PLAYER_ID, "42"))
            db.sync().put(KvEntity(Keys.archivesEtag("fixtureowner"), "W/\"1\""))
            db.sync().putMonth(SyncMonthEntity("fixtureowner", 2026, 11, null, "e", null, now, 3, true))
            db.games().insert(game("synced"))
            db.games().insert(game("imported", origin = GameOrigin.CHESSKEY_IMPORT))
            db.games().insert(game("file", origin = GameOrigin.PGN_FILE))

            assertEquals(0, acc.disconnect(keepGames = true))
            assertNull(acc.username()); assertNull(db.sync().get(Keys.KV_PLAYER_ID)); assertNull(db.sync().get(Keys.archivesEtag("fixtureowner")))
            assertTrue(db.sync().months("fixtureowner").isEmpty())
            assertEquals(3, db.games().count())

            db.sync().put(KvEntity(Keys.KV_USERNAME, "fixtureowner"))
            assertEquals(1, acc.disconnect(keepGames = false))
            assertEquals(setOf("imported", "file"), db.games().all().map { it.key }.toSet())
        } finally {
            db.close()
        }
    }

    @Test fun autoSyncAndConsentSettings() = runBlocking {
        val db = TestDb.create()
        try {
            val acc = account(db)
            assertTrue(acc.autoSync()) // default on
            acc.setAutoSync(false)
            assertEquals(false, acc.observeAutoSync().first())
            assertEquals(false, acc.backgroundAnalysisAllowed()) // absent = not allowed
            acc.setBackgroundAnalysisAllowed(true)
            assertTrue(acc.backgroundAnalysisAllowed())
            val error = runCatching { acc.setTimeClasses(emptySet()) }.exceptionOrNull()
            assertTrue(error is IllegalArgumentException)
        } finally {
            db.close()
        }
    }


    /**
     * A real v1 database (built from the committed v1 schema JSON) is migrated with [ShahMigrations.V1_TO_V2]; every
     * table must then match the committed v2 schema column by column (name, type, NOT NULL, primary key: what
     * Room validates on open) and the v1 rows must be intact.
     */
    @Test fun migrationFromV1MatchesV2SchemaAndKeepsData() {
        fun schema(v: Int) = Json.parseToJsonElement(File("schemas/io.miro.shah.core.data.db.ShahDatabase/$v.json").readText())
            .jsonObject["database"]!!.jsonObject
        assertTrue(ShahDatabase.VERSION >= 2)
        assertEquals(1 to 2, ShahMigrations.ALL.first().let { it.startVersion to it.endVersion })
        DriverManager.getConnection("jdbc:sqlite::memory:").use { c ->
            c.createStatement().use { st ->
                val v1 = schema(1)
                for (e in v1["entities"]!!.jsonArray) {
                    val o = e.jsonObject
                    val table = o["tableName"]!!.jsonPrimitive.content
                    st.execute(o["createSql"]!!.jsonPrimitive.content.replace("\${TABLE_NAME}", table))
                    o["indices"]?.jsonArray?.forEach { i -> st.execute(i.jsonObject["createSql"]!!.jsonPrimitive.content.replace("\${TABLE_NAME}", table)) }
                }
                st.execute("INSERT INTO games (`key`, origin, white, createdAt, updatedAt) VALUES ('chesscom:old', 'chesscom-sync', 'Rival', 1, 1)")
                st.execute("INSERT INTO import_batches (startedAt, status, imported, updated, skipped, failed, pendingPgn) VALUES (1, 'ok', 1, 0, 0, 0, 0)")
                st.execute("INSERT INTO import_issues (batchId, kind, reason) VALUES (1, 'failed', 'x')")

                ShahMigrations.V1_TO_V2.forEach { st.execute(it) }

                for (e in schema(2)["entities"]!!.jsonArray) {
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
                }
                st.executeQuery("SELECT white, human, declaredSource FROM games WHERE `key` = 'chesscom:old'").use { rs ->
                    assertTrue(rs.next()); assertEquals("Rival", rs.getString(1)); assertNull(rs.getObject(2)); assertNull(rs.getObject(3))
                }
                st.executeQuery("SELECT COUNT(*), MAX(rawPgn) FROM import_issues").use { rs -> rs.next(); assertEquals(1, rs.getInt(1)); assertNull(rs.getObject(2)) }
            }
        }
    }

    /**
     * The real path: a v1 database file (made from the committed `1.json`, with Room's identity table and
     * `user_version = 1`) is opened by Room with [ShahMigrations.ALL]. Room runs the migration and then validates
     * every table against the v2 schema, so a missing or mistyped column fails here. The v1 rows must survive and
     * the new columns must be usable.
     */
    @Test fun roomOpensAV1DatabaseFileAndMigratesIt() = runBlocking {
        val dir = java.nio.file.Files.createTempDirectory("shah-v1").toFile()
        val file = File(dir, "shah-v1.db")
        try {
            val v1 = Json.parseToJsonElement(File("schemas/io.miro.shah.core.data.db.ShahDatabase/1.json").readText())
                .jsonObject["database"]!!.jsonObject
            assertEquals(1, v1["version"]!!.jsonPrimitive.content.toInt())
            DriverManager.getConnection("jdbc:sqlite:${file.path}").use { c ->
                c.createStatement().use { st ->
                    for (e in v1["entities"]!!.jsonArray) {
                        val o = e.jsonObject
                        val table = o["tableName"]!!.jsonPrimitive.content
                        st.execute(o["createSql"]!!.jsonPrimitive.content.replace("\${TABLE_NAME}", table))
                        o["indices"]?.jsonArray?.forEach { i -> st.execute(i.jsonObject["createSql"]!!.jsonPrimitive.content.replace("\${TABLE_NAME}", table)) }
                    }
                    v1["setupQueries"]!!.jsonArray.forEach { st.execute(it.jsonPrimitive.content) }
                    st.execute("PRAGMA user_version = 1")
                    st.execute("INSERT INTO games (`key`, origin, white, black, myColor, result, createdAt, updatedAt) VALUES ('chesscom:old', 'chesscom-sync', 'fixtureowner', 'Rival', 'white', '1-0', 1, 1)")
                    st.execute("INSERT INTO kv (`key`, value) VALUES ('chesscom.username', 'fixtureowner')")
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
                val old = db.games().get("chesscom:old")!!
                assertEquals("fixtureowner", old.white); assertEquals("1-0", old.result)
                assertNull(old.human); assertNull(old.declaredSource); assertNull(old.importBatchId)
                assertEquals("fixtureowner", db.sync().get("chesscom.username"))
                db.games().insert(game("pgn:new", origin = GameOrigin.PGN_FILE, human = false).copy(sourceName = "x.pgn", originalSha = "abc"))
                val fresh = db.games().get("pgn:new")!!
                assertEquals(false, fresh.human); assertEquals("x.pgn", fresh.sourceName)
            } finally {
                db.close()
            }
            DriverManager.getConnection("jdbc:sqlite:${file.path}").use { c ->
                c.createStatement().use { st ->
                    // Room walks every migration up to the current version (v1 → v2 → v3 since schema v3).
                    st.executeQuery("PRAGMA user_version").use { rs -> rs.next(); assertEquals(ShahDatabase.VERSION, rs.getInt(1)) }
                    val latest = Json.parseToJsonElement(File("schemas/io.miro.shah.core.data.db.ShahDatabase/${ShahDatabase.VERSION}.json").readText())
                        .jsonObject["database"]!!.jsonObject["identityHash"]!!.jsonPrimitive.content
                    st.executeQuery("SELECT identity_hash FROM room_master_table").use { rs ->
                        rs.next(); assertEquals(latest, rs.getString(1))
                    }
                }
            }
        } finally {
            dir.deleteRecursively()
        }
    }
}
