package io.miro.shah.core.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.immediateTransaction
import androidx.room.useWriterConnection
import androidx.room.migration.Migration

/**
 * Shah's local database. Schema JSONs are exported to `core/data/schemas/` (committed) for every version;
 * a version bump must add a [Migration] to [ShahMigrations.ALL] and a test — data is never dropped silently.
 */
@Database(
    version = ShahDatabase.VERSION,
    exportSchema = true,
    entities = [
        GameEntity::class,
        AnalysisEntity::class,
        MoveEntity::class,
        MomentEntity::class,
        MomentAttemptEntity::class,
        PositionEvalEntity::class,
        AnalysisJobEntity::class,
        ProfileSnapshotEntity::class,
        PuzzleEntity::class,
        PuzzleThemeEntity::class,
        PuzzleAttemptEntity::class,
        OpeningStatEntity::class,
        SyncMonthEntity::class,
        KvEntity::class,
        ImportBatchEntity::class,
        ImportIssueEntity::class,
    ],
)
abstract class ShahDatabase : RoomDatabase() {
    abstract fun games(): GameDao
    abstract fun analyses(): AnalysisDao
    abstract fun training(): TrainingDao
    abstract fun jobs(): JobDao
    abstract fun profile(): ProfileDao
    abstract fun puzzles(): PuzzleDao
    abstract fun sync(): SyncDao
    abstract fun imports(): ImportDao

    companion object {
        const val VERSION = 1
        const val NAME = "shah.db"

        /** The app database (WAL, all known migrations; no destructive fallback). */
        fun open(context: Context, name: String = NAME): ShahDatabase =
            Room.databaseBuilder(context.applicationContext, ShahDatabase::class.java, name)
                .addMigrations(*ShahMigrations.ALL)
                .build()
    }
}

/** Migrations from v1 on. v1 is the first shipped schema (`schemas/…ShahDatabase/1.json`). */
object ShahMigrations {
    val ALL: Array<Migration> = arrayOf()
}

/**
 * Runs [block] in one IMMEDIATE write transaction; an exception rolls everything back. DAO calls inside use the
 * same connection. (Room's older `withTransaction` needs a SupportSQLite helper; this works with drivers too.)
 */
suspend fun <R> ShahDatabase.transaction(block: suspend () -> R): R =
    useWriterConnection { transactor -> transactor.immediateTransaction { block() } }
