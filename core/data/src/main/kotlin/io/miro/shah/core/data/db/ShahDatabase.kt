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
        const val VERSION = 2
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
    /**
     * v1 → v2 (wave 4 library): bot flag, import-source declaration and original-file reference on games;
     * kind/encoding/original/declaration on import batches; verbatim record on import issues. Only nullable
     * columns are added, so every v1 row stays valid and nothing is rewritten.
     */
    val MIGRATION_1_2: Migration = object : Migration(1, 2) {
        // Driver mode (JVM tests) and SupportSQLite mode (the app) call different overloads.
        override fun migrate(connection: androidx.sqlite.SQLiteConnection) {
            V1_TO_V2.forEach { sql -> connection.prepare(sql).use { it.step() } }
        }

        override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
            V1_TO_V2.forEach(db::execSQL)
        }
    }

    internal val V1_TO_V2 = listOf(
        "ALTER TABLE `games` ADD COLUMN `human` INTEGER",
        "ALTER TABLE `games` ADD COLUMN `declaredSource` TEXT",
        "ALTER TABLE `games` ADD COLUMN `sourceName` TEXT",
        "ALTER TABLE `games` ADD COLUMN `importBatchId` INTEGER",
        "ALTER TABLE `games` ADD COLUMN `originalSha` TEXT",
        "ALTER TABLE `import_batches` ADD COLUMN `kind` TEXT",
        "ALTER TABLE `import_batches` ADD COLUMN `encoding` TEXT",
        "ALTER TABLE `import_batches` ADD COLUMN `originalSha` TEXT",
        "ALTER TABLE `import_batches` ADD COLUMN `declaredSource` TEXT",
        "ALTER TABLE `import_issues` ADD COLUMN `rawPgn` TEXT",
    )

    val ALL: Array<Migration> = arrayOf(MIGRATION_1_2)
}

/**
 * Runs [block] in one IMMEDIATE write transaction; an exception rolls everything back. DAO calls inside use the
 * same connection. (Room's older `withTransaction` needs a SupportSQLite helper; this works with drivers too.)
 */
suspend fun <R> ShahDatabase.transaction(block: suspend () -> R): R =
    useWriterConnection { transactor -> transactor.immediateTransaction { block() } }
