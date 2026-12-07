package io.miro.shah.core.data.puzzles

import io.miro.shah.core.data.db.transaction
import io.miro.shah.core.data.Keys
import io.miro.shah.core.data.db.KvEntity
import io.miro.shah.core.data.db.PuzzleAttemptEntity
import io.miro.shah.core.data.db.PuzzleEntity
import io.miro.shah.core.data.db.PuzzleThemeEntity
import io.miro.shah.core.data.db.ShahDatabase
import io.miro.shah.core.sources.puzzles.LichessPuzzle
import io.miro.shah.core.sources.puzzles.PuzzleCsvParser
import java.io.InputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Per-theme training record. */
data class ThemeProgress(val theme: String, val attempts: Int, val solved: Int) {
    val rate: Double get() = if (attempts == 0) 0.0 else solved.toDouble() / attempts
}

/**
 * The bundled Lichess puzzle subset (CC0, `:core:sources` asset `puzzles/lichess_puzzles_subset.csv.gz`) in Room,
 * queryable by theme + rating, with attempts. [ensureLoaded] copies the asset into the database once per asset
 * version ([ASSET_VERSION]); it is idempotent and safe to call before every query.
 */
class PuzzleRepository(
    private val db: ShahDatabase,
    /** Opens the puzzle CSV, plain or gzip-compressed, or returns null when the build has no asset. */
    private val openAsset: () -> InputStream?,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    companion object {
        /** Bump when the bundled subset changes so devices re-import it. */
        const val ASSET_VERSION = "lichess-subset-v1"
        private const val BATCH = 2_000
    }

    private val loadLock = Mutex()

    /** Number of puzzles available (loads the asset on first use). */
    suspend fun ensureLoaded(): Int = loadLock.withLock {
        withContext(Dispatchers.IO) {
            if (db.sync().get(Keys.KV_PUZZLES_ASSET) == ASSET_VERSION) return@withContext db.puzzles().count()
            val input = openAsset() ?: return@withContext db.puzzles().count()
            val n = input.use { load(it) }
            db.sync().put(KvEntity(Keys.KV_PUZZLES_ASSET, ASSET_VERSION))
            n
        }
    }

    /** Imports a plain or gzip-compressed puzzle CSV (header-driven, bad rows skipped). Returns the number of puzzles read. */
    suspend fun load(gzipCsv: InputStream): Int = withContext(Dispatchers.IO) {
        var n = 0
        val input = gzipCsv.buffered()
        input.mark(2)
        val compressed = input.read() == 0x1f && input.read() == 0x8b
        input.reset()
        val parser = PuzzleCsvParser()
        val puzzles = if (compressed) parser.parseGzip(input) else parser.parse(input.reader(Charsets.UTF_8))
        puzzles.chunked(BATCH).forEach { chunk ->
            db.transaction {
                db.puzzles().insertPuzzles(chunk.map { it.toEntity() })
                db.puzzles().insertThemes(chunk.flatMap { p -> p.themes.distinct().map { PuzzleThemeEntity(it, p.id, p.rating) } })
            }
            n += chunk.size
        }
        n
    }

    /** Never-solved puzzles of [theme] in the rating band; unseen first, then the most popular. */
    suspend fun byTheme(theme: String, minRating: Int, maxRating: Int, limit: Int = 10): List<PuzzleEntity> {
        ensureLoaded()
        return db.puzzles().byTheme(theme, minRating, maxRating, limit)
    }

    suspend fun byRating(minRating: Int, maxRating: Int, limit: Int = 10): List<PuzzleEntity> {
        ensureLoaded()
        return db.puzzles().byRating(minRating, maxRating, limit)
    }

    suspend fun training(theme: String?, minRating: Int, maxRating: Int, target: Int, limit: Int): List<PuzzleEntity> {
        ensureLoaded()
        return db.puzzles().training(theme, minRating, maxRating, target, limit)
    }

    suspend fun daily(day: Long): PuzzleEntity? {
        val count = ensureLoaded()
        return if (count == 0) null else db.puzzles().puzzleAt(Math.floorMod(day, count.toLong()).toInt())
    }

    suspend fun get(id: String): PuzzleEntity? = db.puzzles().get(id)

    suspend fun themes(): List<String> { ensureLoaded(); return db.puzzles().themes() }

    suspend fun recordAttempt(puzzle: PuzzleEntity, theme: String?, solved: Boolean, hintUsed: Boolean = false, msSpent: Long? = null,
        mode: String? = null, hintLevel: Int? = null,
    ): Long =
        db.puzzles().insertAttempt(
            PuzzleAttemptEntity(puzzleId = puzzle.id, theme = theme, puzzleRating = puzzle.rating, solved = solved, hintUsed = hintUsed, msSpent = msSpent, attemptedAt = clock(), mode = mode, hintLevel = hintLevel),
        )

    suspend fun attemptedDeviations() = db.puzzles().attemptedPuzzles().associate { it.id to it.ratingDeviation }

    fun observeAttempts(): Flow<List<PuzzleAttemptEntity>> = db.puzzles().observeAttempts()

    fun observeThemeProgress(): Flow<List<ThemeProgress>> = observeAttempts().map { list ->
        list.filter { it.theme != null }.groupBy { it.theme!! }
            .map { (t, a) -> ThemeProgress(t, a.size, a.count { it.solved }) }
            .sortedByDescending { it.attempts }
    }
}

internal fun LichessPuzzle.toEntity() = PuzzleEntity(
    id = id, fen = fen, moves = moves.joinToString(" "), rating = rating, ratingDeviation = ratingDeviation,
    popularity = popularity, nbPlays = nbPlays, themes = themes.joinToString(" "), gameUrl = gameUrl,
    openingTags = openingTags.joinToString(" ").ifEmpty { null },
)

/** Back to the `:core:sources` model (setup move, solution, solver side helpers). */
fun PuzzleEntity.toLichessPuzzle() = LichessPuzzle(
    id = id, fen = fen, moves = moves.split(' ').filter { it.isNotEmpty() }, rating = rating, ratingDeviation = ratingDeviation,
    popularity = popularity, nbPlays = nbPlays, themes = themes.split(' ').filter { it.isNotEmpty() }, gameUrl = gameUrl,
    openingTags = openingTags?.split(' ')?.filter { it.isNotEmpty() }.orEmpty(),
)
