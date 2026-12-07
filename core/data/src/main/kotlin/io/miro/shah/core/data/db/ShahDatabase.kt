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
        // v3 (v0.2 learning memory, see LearningEntities.kt)
        ReviewCardEntity::class,
        ReviewLogEntity::class,
        PlayerPatternEntity::class,
        PlayerFactEntity::class,
        RecurrenceEventEntity::class,
        DailySessionEntity::class,
        SessionStepEntity::class,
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
    abstract fun learning(): LearningDao

    companion object {
        const val VERSION = 4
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

    /**
     * v2 → v3 (v0.2 "the coach remembers"): seven new tables for spaced repetition, the player model, "did it
     * repeat?" and the daily session. Additive only: no existing table is touched. The CREATE statements are
     * Room's own (copied from `schemas/…/3.json`; `LearningMigrationTest` checks them column by column).
     */
    val MIGRATION_2_3: Migration = object : Migration(2, 3) {
        override fun migrate(connection: androidx.sqlite.SQLiteConnection) {
            V2_TO_V3.forEach { sql -> connection.prepare(sql).use { it.step() } }
        }

        override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
            V2_TO_V3.forEach(db::execSQL)
        }
    }

    internal val V2_TO_V3 = listOf(
        "CREATE TABLE IF NOT EXISTS `review_cards` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `kind` TEXT NOT NULL, `refKey` TEXT NOT NULL, `patternKey` TEXT, `gameKey` TEXT, `ply` INTEGER, `due` INTEGER NOT NULL, `stability` REAL NOT NULL, `difficulty` REAL NOT NULL, `reps` INTEGER NOT NULL, `lapses` INTEGER NOT NULL, `lastReview` INTEGER, `state` TEXT NOT NULL, `suspended` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL)",
        "CREATE UNIQUE INDEX IF NOT EXISTS `index_review_cards_kind_refKey` ON `review_cards` (`kind`, `refKey`)",
        "CREATE INDEX IF NOT EXISTS `index_review_cards_due` ON `review_cards` (`due`)",
        "CREATE INDEX IF NOT EXISTS `index_review_cards_patternKey` ON `review_cards` (`patternKey`)",
        "CREATE TABLE IF NOT EXISTS `review_logs` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `cardId` INTEGER NOT NULL, `rating` TEXT NOT NULL, `state` TEXT NOT NULL, `elapsedDays` INTEGER NOT NULL, `scheduledDays` INTEGER NOT NULL, `stability` REAL NOT NULL, `difficulty` REAL NOT NULL, `previousDue` INTEGER, `reviewedAt` INTEGER NOT NULL, `source` TEXT NOT NULL, `gameKey` TEXT, FOREIGN KEY(`cardId`) REFERENCES `review_cards`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        "CREATE UNIQUE INDEX IF NOT EXISTS `index_review_logs_cardId_reviewedAt_source` ON `review_logs` (`cardId`, `reviewedAt`, `source`)",
        "CREATE INDEX IF NOT EXISTS `index_review_logs_reviewedAt` ON `review_logs` (`reviewedAt`)",
        "CREATE TABLE IF NOT EXISTS `player_patterns` (`patternKey` TEXT NOT NULL, `occurrences` INTEGER NOT NULL, `games` INTEGER NOT NULL, `firstSeen` INTEGER, `lastSeen` INTEGER, `lastGame` TEXT, `trend` TEXT NOT NULL, `recentRate` REAL NOT NULL, `previousRate` REAL NOT NULL, `trainedSince` INTEGER, `lastRepeatedAt` INTEGER, `cleanGames` INTEGER NOT NULL, `masteredAt` INTEGER, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`patternKey`))",
        "CREATE TABLE IF NOT EXISTS `player_facts` (`key` TEXT NOT NULL, `value` TEXT NOT NULL, `provenance` TEXT NOT NULL, `confidence` REAL NOT NULL, `sourceGames` TEXT, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`key`))",
        "CREATE TABLE IF NOT EXISTS `recurrence_events` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `patternKey` TEXT NOT NULL, `gameKey` TEXT NOT NULL, `ply` INTEGER, `outcome` TEXT NOT NULL, `repeatedCount` INTEGER NOT NULL, `avoidedCount` INTEGER NOT NULL, `gameEndMs` INTEGER, `detectedAt` INTEGER NOT NULL)",
        "CREATE UNIQUE INDEX IF NOT EXISTS `index_recurrence_events_patternKey_gameKey` ON `recurrence_events` (`patternKey`, `gameKey`)",
        "CREATE INDEX IF NOT EXISTS `index_recurrence_events_gameKey` ON `recurrence_events` (`gameKey`)",
        "CREATE INDEX IF NOT EXISTS `index_recurrence_events_detectedAt` ON `recurrence_events` (`detectedAt`)",
        "CREATE TABLE IF NOT EXISTS `daily_sessions` (`date` TEXT NOT NULL, `goalMinutes` INTEGER NOT NULL, `seed` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, `completedAt` INTEGER, `streak` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`date`))",
        "CREATE TABLE IF NOT EXISTS `session_steps` (`date` TEXT NOT NULL, `kind` TEXT NOT NULL, `position` INTEGER NOT NULL, `status` TEXT NOT NULL, `payloadJson` TEXT NOT NULL, `completedAt` INTEGER, PRIMARY KEY(`date`, `kind`), FOREIGN KEY(`date`) REFERENCES `daily_sessions`(`date`) ON UPDATE NO ACTION ON DELETE CASCADE )",
    )

    private val V3_TO_V4 = listOf(
        "ALTER TABLE `puzzle_attempts` ADD COLUMN `mode` TEXT",
        "ALTER TABLE `puzzle_attempts` ADD COLUMN `hintLevel` INTEGER",
    )

    val MIGRATION_3_4: Migration = object : Migration(3, 4) {
        override fun migrate(connection: androidx.sqlite.SQLiteConnection) {
            V3_TO_V4.forEach { sql -> connection.prepare(sql).use { it.step() } }
        }

        override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
            V3_TO_V4.forEach(db::execSQL)
        }
    }

    val ALL: Array<Migration> = arrayOf(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
}

/**
 * Runs [block] in one IMMEDIATE write transaction; an exception rolls everything back. DAO calls inside use the
 * same connection. (Room's older `withTransaction` needs a SupportSQLite helper; this works with drivers too.)
 */
suspend fun <R> ShahDatabase.transaction(block: suspend () -> R): R =
    useWriterConnection { transactor -> transactor.immediateTransaction { block() } }
