package io.miro.shah.feature.explorer

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import io.miro.shah.core.chess.Move
import io.miro.shah.core.chess.PieceKind
import io.miro.shah.core.chess.Position
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.roundToInt

internal val populationBands = listOf("<400", "400–599", "600–799", "800–999", "1000–1199",
    "1200–1399", "1400–1599", "1600–1799", "1800–1999", "2000+")

internal enum class PopulationSpeed { BULLET, BLITZ, RAPID }

internal data class PopulationCell(val band: Int = 2, val speed: PopulationSpeed = PopulationSpeed.RAPID) {
    val id: Int get() = speed.ordinal * populationBands.size + band
}

internal data class PopulationReply(val move: Move, val games: Int) {
    fun percentage(total: Int): String {
        val rounded = (100.0 * games / total).roundToInt()
        return if (rounded == 0) "<1" else rounded.toString()
    }
}

internal data class PopulationPosition(val games: Int, val replies: List<PopulationReply>) {
    fun reply(from: Int, to: Int): PopulationReply? =
        replies.singleOrNull { it.move.from == from && it.move.to == to && it.move.promotion == null }
}

internal fun decodePopulationPosition(total: Int, packed: ByteArray): PopulationPosition {
    val bytes = ByteBuffer.wrap(packed).order(ByteOrder.LITTLE_ENDIAN)
    val promotions = listOf(null, PieceKind.KNIGHT, PieceKind.BISHOP, PieceKind.ROOK, PieceKind.QUEEN)
    val replies = buildList {
        while (bytes.hasRemaining()) {
            val code = bytes.short.toInt()
            val move = Move(code and 63, (code shr 6) and 63, promotions[code shr 12])
            add(PopulationReply(move, bytes.int))
        }
    }
    return PopulationPosition(total, replies)
}

internal data class PopulationSample(val games: Int, val position: PopulationPosition?)

internal object PopulationExplorer {
    private const val asset = "explorer/lichess-2026-11.sqlite"
    private var database: SQLiteDatabase? = null

    @Synchronized
    private fun open(context: Context): SQLiteDatabase {
        database?.let { return it }
        val file = File(context.noBackupFilesDir, "population-2026-11-v2.sqlite")
        if (!file.exists()) {
            val partial = File(context.noBackupFilesDir, "${file.name}.partial")
            context.assets.open(asset).use { input ->
                partial.outputStream().use { output -> input.copyTo(output) }
            }
            check(partial.renameTo(file))
        }
        return SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY)
            .also { database = it }
    }

    fun lookup(context: Context, cell: PopulationCell, position: Position): PopulationSample =
        open(context).rawQuery("""
            SELECT s.games, p.total, p.moves
            FROM samples s LEFT JOIN positions p ON p.cell = s.cell AND p.epd = ?
            WHERE s.cell = ?
        """.trimIndent(), arrayOf(position.key, cell.id.toString())).use { row ->
            check(row.moveToFirst())
            val data = if (row.isNull(1)) null else decodePopulationPosition(row.getInt(1), row.getBlob(2))
            PopulationSample(row.getInt(0), data)
        }
}
