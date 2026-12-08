package io.miro.shah.feature.prep

import android.util.AtomicFile
import io.miro.shah.core.chess.GameResult
import io.miro.shah.core.chess.PgnReadResult
import io.miro.shah.core.chess.Pgn
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Side
import io.miro.shah.core.data.db.KvEntity
import io.miro.shah.core.data.db.ShahDatabase
import io.miro.shah.core.data.db.transaction
import io.miro.shah.core.sources.chesscom.ArchiveMonth
import io.miro.shah.core.sources.chesscom.ChessComClient
import io.miro.shah.core.sources.chesscom.ChessComGame
import io.miro.shah.core.sources.chesscom.TimeClass
import io.miro.shah.core.sources.http.SourceResult
import io.miro.shah.core.sources.http.Validators
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

private val prepJson = Json { ignoreUnknownKeys = true; coerceInputValues = true }

internal class SavedOpponents(private val db: ShahDatabase) {
    val names = db.invalidationTracker.createFlow("kv").map { read() }

    suspend fun save(name: String) = db.transaction {
        db.sync().put(KvEntity(KEY, (listOf(name) + read().filterNot { it == name }).joinToString("\n")))
    }

    suspend fun remove(name: String) = db.transaction {
        db.sync().put(KvEntity(KEY, read().filterNot { it == name }.joinToString("\n")))
    }

    private suspend fun read() = decodeSavedOpponents(db.sync().get(KEY))

    private companion object {
        const val KEY = "opponent-prep.names.v1"
    }
}

internal fun decodeSavedOpponents(raw: String?): List<String> =
    raw.orEmpty().lineSequence().mapNotNull(ChessComClient::normalizeUsername).distinct().toList()

@Serializable
internal data class PrepGame(
    val side: Side,
    val moves: List<String>,
    val otherRating: Int?,
    val rating: Int?,
    val result: String,
    val speed: String?,
    val endTime: Long?,
    val clock: List<ClockSample>,
)

@Serializable
internal data class ClockSample(val move: Int, val spentMs: Long)

internal fun prepGame(username: String, entry: ChessComGame): PrepGame? {
    if (!entry.isStandard || entry.rated != true) return null
    val white = entry.white.username.equals(username, ignoreCase = true)
    val black = entry.black.username.equals(username, ignoreCase = true)
    if (white == black) return null
    val game = (Pgn.read(entry.pgn ?: return null).singleOrNull() as? PgnReadResult.Ok)?.game ?: return null
    if (game.start.key != Position.fromFen(Position.START_FEN).key || game.result == GameResult.UNFINISHED || game.moves.isEmpty()) return null
    if (!game.white.equals(entry.white.username, ignoreCase = true) ||
        !game.black.equals(entry.black.username, ignoreCase = true)) return null
    val side = if (white) Side.WHITE else Side.BLACK
    val clock = runCatching { game.timeControl }.getOrNull()?.let { control ->
        var previous: Long? = control.baseMs
        game.moves.filterIndexed { index, _ -> index % 2 == if (white) 0 else 1 }
            .mapIndexedNotNull { index, move ->
                val start = previous
                val remaining = move.clockMs
                previous = remaining
                if (start == null || remaining == null) null
                else {
                    val spent = start + control.incrementSeconds * 1000L - remaining
                    spent.takeIf { it >= 0 }?.let { ClockSample(index + 1, it) }
                }
            }
    }.orEmpty()
    return PrepGame(side, game.uciMoves, if (white) entry.black.rating else entry.white.rating,
        if (white) entry.white.rating else entry.black.rating, game.result.pgn, entry.timeClassRaw, entry.endTime, clock)
}

internal class ArchiveException(val outcome: SourceResult<Nothing>) : Exception()

@Serializable
private data class CachedMonth(val games: List<PrepGame>, val etag: String? = null)

internal class PrepArchive(private val api: ChessComClient, private val directory: File) {
    suspend fun profile(name: String): Pair<String, Int?> {
        val profile = (api.profile(name) as? SourceResult.Success)?.value
        val stats = (api.stats(name) as? SourceResult.Success)?.value
        return (profile?.username ?: name) to stats?.current(TimeClass.RAPID)
    }

    suspend fun months(name: String): List<ArchiveMonth> =
        api.archives(name).required().distinctBy { it.key }.sortedDescending()

    suspend fun cachedGames(name: String): Map<ArchiveMonth, List<PrepGame>> = withContext(Dispatchers.IO) {
        val pattern = Regex("^" + Regex.escape(name) + """-(\d{4})-(1[0-2]|[1-9])\.json(?:\.bak)?$""")
        directory.listFiles().orEmpty().mapNotNull { file ->
            val match = pattern.matchEntire(file.name) ?: return@mapNotNull null
            val (_, year, month) = match.groupValues
            ArchiveMonth(year.toInt(), month.toInt(), "https://api.chess.com/pub/player/$name/games/$year/${month.padStart(2, '0')}")
        }.distinct().sortedDescending().mapNotNull { month ->
            readMonth(monthFile(name, month))?.let { month to it.games }
        }.toMap()
    }

    private fun monthFile(name: String, month: ArchiveMonth) =
        AtomicFile(File(directory, "$name-${month.year}-${month.month}.json"))

    private fun readMonth(file: AtomicFile): CachedMonth? =
        runCatching { prepJson.decodeFromString<CachedMonth>(file.readFully().decodeToString()) }.getOrNull()

    suspend fun games(name: String, month: ArchiveMonth): List<PrepGame> = withContext(Dispatchers.IO) {
        val file = monthFile(name, month)
        val cache = readMonth(file)
        when (val result = api.monthGames(name, month, Validators(etag = cache?.etag))) {
            SourceResult.NotModified -> checkNotNull(cache).games
            SourceResult.NotFound -> emptyList()
            is SourceResult.Success -> {
                val ids = mutableSetOf<String>()
                val games = result.value.mapNotNull { entry ->
                    ensureActive()
                    val id = entry.uuid ?: entry.url ?: entry.pgn
                    if (id == null || !ids.add(id)) null else prepGame(name, entry)
                }
                val output = CachedMonth(games, result.validators.etag)
                directory.mkdirs()
                try {
                    val stream = file.startWrite()
                    try {
                        stream.write(prepJson.encodeToString(CachedMonth.serializer(), output).encodeToByteArray())
                        file.finishWrite(stream)
                    } catch (e: IOException) {
                        file.failWrite(stream)
                    }
                } catch (_: IOException) {
                    // A full or cleared cache should not prevent the live results from appearing.
                }
                games
            }
            else -> result.required().let { error("Expected a loaded archive month") }
        }
    }

    private fun <T> SourceResult<T>.required(): T = when (this) {
        is SourceResult.Success -> value
        SourceResult.NotModified -> throw ArchiveException(SourceResult.NotModified)
        SourceResult.NotFound -> throw ArchiveException(SourceResult.NotFound)
        is SourceResult.Unauthorized -> throw ArchiveException(this)
        is SourceResult.RateLimited -> throw ArchiveException(this)
        is SourceResult.Failure -> throw ArchiveException(this)
    }
}
