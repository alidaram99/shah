package io.miro.shah.core.data.learning

import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Side
import io.miro.shah.core.data.db.CardState
import io.miro.shah.core.data.db.KvEntity
import io.miro.shah.core.data.db.Rating
import io.miro.shah.core.data.db.ReviewCardEntity
import io.miro.shah.core.data.db.ShahDatabase
import io.miro.shah.core.data.db.transaction
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class RepertoireIdea(val en: String, val ar: String)

@Serializable
data class RepertoireLine(
    val fen: String = Position.START_FEN,
    val moves: List<String> = emptyList(),
    val side: Side = Side.WHITE,
    val name: String = "",
    val ideas: Map<Int, RepertoireIdea> = emptyMap(),
    val id: String = UUID.randomUUID().toString(),
    val due: Long = 0,
    val stability: Double = 0.0,
    val difficulty: Double = 0.0,
    val reps: Int = 0,
    val lapses: Int = 0,
    val lastReview: Long? = null,
    val rating: Rating? = null,
) {
    val positions: List<Position> by lazy {
        moves.runningFold(Position.fromFen(fen)) { position, move -> position.play(move) }
    }

    val answers: List<Int> get() = moves.indices.filter { positions[it].sideToMove == side }
    val san: List<String> get() = moves.mapIndexed { index, move -> positions[index].uciToSan(move) }
    val state get() = when {
        reps == 0 -> CardState.NEW
        reps == 1 || rating == Rating.AGAIN -> CardState.RELEARNING
        else -> CardState.REVIEW
    }

    fun sameMoves(other: RepertoireLine) =
        positions.first().key == other.positions.first().key && moves == other.moves && side == other.side

    fun trimAfter(ply: Int) = copy(moves = moves.take(ply), ideas = ideas.filterKeys { it < ply })

    fun grade(result: Rating, now: Long, scheduler: FsrsScheduler): RepertoireLine {
        val card = ReviewCardEntity(
            kind = "REPERTOIRE", refKey = id, due = due, stability = stability, difficulty = difficulty,
            reps = reps, lapses = lapses, lastReview = lastReview, state = state.name,
            createdAt = now, updatedAt = now,
        )
        val next = scheduler.schedule(card, result, now).card
        return copy(
            due = if (result == Rating.AGAIN) now + 10 * 60_000 else next.due,
            stability = next.stability, difficulty = next.difficulty, reps = next.reps,
            lapses = next.lapses, lastReview = now, rating = result,
        )
    }
}

fun repertoireMatch(fen: String, moves: List<String>, side: Side?, lines: List<RepertoireLine>): Int {
    val prepared = lines.asSequence().filter { it.side == side }
        .flatMap { it.positions.asSequence().drop(1) }.map { it.key }.toHashSet()
    if (prepared.isEmpty()) return 0
    val played = moves.runningFold(Position.fromFen(fen)) { position, move -> position.play(move) }
    return played.indexOfLast { it.key in prepared }.coerceAtLeast(0)
}

/** Save the line and its memory state together using Room's existing KV table. */
class RepertoireRepository(private val db: ShahDatabase, private val retention: suspend () -> Double) {
    val lines = db.invalidationTracker.createFlow("kv").map { read() }.distinctUntilChanged()

    suspend fun save(draft: RepertoireLine) {
        require(draft.answers.isNotEmpty())
        db.transaction {
            val lines = read()
            val previous = lines.firstOrNull { it.id == draft.id }
            require(lines.none { it.id != draft.id && it.sameMoves(draft) })
            val saved = if (previous?.sameMoves(draft) == true) previous.copy(name = draft.name, ideas = draft.ideas)
            else draft.copy(due = 0, stability = 0.0, difficulty = 0.0, reps = 0, lapses = 0, lastReview = null, rating = null)
            write(lines.filterNot { it.id == saved.id } + saved)
        }
    }

    suspend fun remove(id: String) = db.transaction { write(read().filterNot { it.id == id }) }

    suspend fun grade(line: RepertoireLine, rating: Rating, now: Long): RepertoireLine {
        val scheduler = FsrsScheduler(FsrsParameters(requestRetention = retention()), ZoneId.systemDefault())
        return db.transaction {
            val lines = read()
            val current = lines.first { it.id == line.id && it.sameMoves(line) }
            val next = current.grade(rating, now, scheduler)
            write(lines.map { if (it.id == next.id) next else it })
            next
        }
    }

    private suspend fun read() = decode(db.sync().get(KEY))
    private suspend fun write(lines: List<RepertoireLine>) = db.sync().put(KvEntity(KEY, Json.encodeToString(lines)))

    companion object {
        internal const val KEY = "repertoire.v1"
        internal fun decode(raw: String?): List<RepertoireLine> = raw?.let { Json.decodeFromString(it) } ?: emptyList()
    }
}
