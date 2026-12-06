package io.miro.shah.core.data.testing

import android.content.ContextWrapper
import androidx.room.Room
import androidx.room.RoomDatabase
import io.miro.shah.core.data.db.ShahDatabase
import kotlinx.coroutines.Dispatchers

/** An in-memory [ShahDatabase] backed by real SQLite (sqlite-jdbc) on the JVM. */
object TestDb {
    fun create(): ShahDatabase =
        Room.inMemoryDatabaseBuilder(object : ContextWrapper(null) {}, ShahDatabase::class.java)
            .setDriver(JdbcSQLiteDriver())
            .setJournalMode(RoomDatabase.JournalMode.TRUNCATE)
            .setQueryCoroutineContext(Dispatchers.IO)
            .allowMainThreadQueries()
            .build()
}
