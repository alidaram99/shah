package io.miro.shah.core.sources.lichess

import io.miro.shah.core.sources.http.HostPolicy
import io.miro.shah.core.sources.http.SourceHttpClient
import io.miro.shah.core.sources.http.SourceJson
import io.miro.shah.core.sources.http.SourceResult
import io.miro.shah.core.sources.http.decode
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl

/**
 * Tablebase verdict, always from the point of view of the side to move in the position it describes.
 * For a move entry, that is the *opponent* after the move: a move with [LOSS] wins for the mover.
 */
@Serializable(with = TablebaseCategory.Serializer::class)
enum class TablebaseCategory(val apiName: String) {
    WIN("win"), CURSED_WIN("cursed-win"), MAYBE_WIN("maybe-win"), SYZYGY_WIN("syzygy-win"),
    DRAW("draw"),
    SYZYGY_LOSS("syzygy-loss"), MAYBE_LOSS("maybe-loss"), BLESSED_LOSS("blessed-loss"), LOSS("loss"),
    UNKNOWN("unknown");

    /** Exact result under the 50-move rule (win/loss/draw/cursed/blessed). */
    val isExact: Boolean get() = this in setOf(WIN, CURSED_WIN, DRAW, BLESSED_LOSS, LOSS)

    /** Result of the game with the 50-move rule applied (cursed/blessed count as draws). */
    val practical: Int?
        get() = when (this) {
            WIN -> 1
            LOSS -> -1
            DRAW, CURSED_WIN, BLESSED_LOSS -> 0
            else -> null
        }

    /** Same verdict seen from the other side. */
    fun flipped(): TablebaseCategory = when (this) {
        WIN -> LOSS; LOSS -> WIN
        CURSED_WIN -> BLESSED_LOSS; BLESSED_LOSS -> CURSED_WIN
        MAYBE_WIN -> MAYBE_LOSS; MAYBE_LOSS -> MAYBE_WIN
        SYZYGY_WIN -> SYZYGY_LOSS; SYZYGY_LOSS -> SYZYGY_WIN
        DRAW -> DRAW; UNKNOWN -> UNKNOWN
    }

    internal object Serializer : KSerializer<TablebaseCategory> {
        override val descriptor = PrimitiveSerialDescriptor("TablebaseCategory", PrimitiveKind.STRING)
        override fun deserialize(decoder: Decoder): TablebaseCategory {
            val s = decoder.decodeString()
            return entries.firstOrNull { it.apiName == s } ?: UNKNOWN
        }
        override fun serialize(encoder: Encoder, value: TablebaseCategory) = encoder.encodeString(value.apiName)
    }
}

@Serializable
data class TablebaseMove(
    val uci: String,
    val san: String,
    /** Verdict for the side to move *after* this move (the opponent). Use [moverCategory] for the mover. */
    val category: TablebaseCategory = TablebaseCategory.UNKNOWN,
    val dtz: Int? = null,
    @SerialName("precise_dtz") val preciseDtz: Int? = null,
    val dtm: Int? = null,
    val dtc: Int? = null,
    val zeroing: Boolean = false,
    val conversion: Boolean = false,
    val checkmate: Boolean = false,
    val stalemate: Boolean = false,
    @SerialName("insufficient_material") val insufficientMaterial: Boolean = false,
) {
    /** Verdict for the player who makes this move. */
    val moverCategory: TablebaseCategory get() = category.flipped()
}

/** `GET https://tablebase.lichess.org/standard?fen=…` — moves are sorted best first by the server. */
@Serializable
data class TablebaseResult(
    val category: TablebaseCategory = TablebaseCategory.UNKNOWN,
    val dtz: Int? = null,
    @SerialName("precise_dtz") val preciseDtz: Int? = null,
    /** Plies to mate (≤ 6 pieces only); null when unknown. */
    val dtm: Int? = null,
    val dtc: Int? = null,
    val checkmate: Boolean = false,
    val stalemate: Boolean = false,
    @SerialName("insufficient_material") val insufficientMaterial: Boolean = false,
    val moves: List<TablebaseMove> = emptyList(),
) {
    /** Moves that keep the best available verdict for the side to move. */
    val bestMoves: List<TablebaseMove>
        get() {
            val best = moves.firstOrNull()?.moverCategory ?: return emptyList()
            return moves.filter { it.moverCategory == best }
        }
}

/**
 * Lichess Syzygy tablebase (≤ 7 pieces, no castling rights). Public, no auth.
 * Results are immutable facts, so callers should cache them indefinitely (server sends max-age 14 days).
 */
class TablebaseClient(
    private val http: SourceHttpClient,
    private val baseUrl: HttpUrl = DEFAULT_BASE_URL.toHttpUrl(),
    private val policy: HostPolicy = HostPolicy.TABLEBASE,
) {
    companion object {
        /** tablebase.lichess.ovh serves the same API; the current spec names tablebase.lichess.org. */
        const val DEFAULT_BASE_URL = "https://tablebase.lichess.org/"
        const val MAX_PIECES = 7

        /** Cheap pre-check before spending a request: ≤ 7 pieces and no castling rights. */
        fun isEligible(fen: String): Boolean {
            val parts = fen.trim().split(Regex("\\s+"))
            if (parts.isEmpty()) return false
            val pieces = parts[0].count { it.isLetter() }
            val castling = parts.getOrNull(2) ?: "-"
            return pieces in 2..MAX_PIECES && castling == "-"
        }
    }

    suspend fun standard(fen: String): SourceResult<TablebaseResult> {
        if (!isEligible(fen)) return SourceResult.Failure("position not in tablebase range (≤$MAX_PIECES pieces, no castling)")
        val url = baseUrl.newBuilder().addPathSegment("standard").addQueryParameter("fen", fen.trim()).build()
        return http.get(url, policy).decode { SourceJson.decodeFromString(TablebaseResult.serializer(), it) }
    }
}
