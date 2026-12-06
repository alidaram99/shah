package io.miro.shah.debug

import io.miro.shah.core.data.db.PatternTrend
import io.miro.shah.core.data.db.RecurrenceEventEntity
import io.miro.shah.core.data.db.ReviewCardEntity
import io.miro.shah.core.data.db.ReviewLogEntity
import io.miro.shah.core.data.learning.PatternStatus
import io.miro.shah.core.data.learning.PlayerModel
import io.miro.shah.feature.memory.ExampleMove
import io.miro.shah.feature.memory.GameBrief
import io.miro.shah.feature.memory.MemoryRows
import io.miro.shah.feature.memory.PatternExtras

/** Synthetic rows for the debug gallery (invented opponents and games; nothing from a real account). */
object GalleryData {
    private const val DAY = 86_400_000L
    val NOW: Long get() = System.currentTimeMillis()
    private val OPPONENTS = listOf("Sara", "Ahmed", "Karim", "Omar", "Layla", "Yusuf", "Mariam", "Hassan")

    private fun status(key: String, trend: PatternTrend, recent: Double, previous: Double, trained: Long?, mastered: Long? = null, theme: String? = "hangingPiece") =
        PatternStatus(key, 9, 7, trend, recent, previous, NOW - 40 * DAY, NOW - DAY, "seed:g24", trained, mastered, if (mastered != null) 5 else 0, theme, 0, null)

    private fun model(patternGames: Int, studied: Int = 24) = PlayerModel(
        studiedGames = studied, patternGames = patternGames,
        weaknesses = if (patternGames < 5) emptyList() else listOf(
            status("HANGING_PIECE", PatternTrend.FALLING, 0.2, 0.5, NOW - 30 * DAY),
            status("MISSED_THREAT", PatternTrend.STEADY, 0.4, 0.4, NOW - 25 * DAY, theme = "hangingPiece"),
            status("MISSED_TACTIC", PatternTrend.RISING, 0.3, 0.0, NOW - 8 * DAY, theme = "fork"),
            status("OPENING_PHASE", PatternTrend.NEW, 0.1, 0.0, null, theme = "opening"),
        ),
        mastered = if (patternGames < 5) emptyList() else listOf(status("MISSED_MATE", PatternTrend.GONE, 0.0, 0.1, NOW - 40 * DAY, NOW - 9 * DAY, "mateIn1")),
        all = if (patternGames < 5) emptyList() else listOf(
            status("HANGING_PIECE", PatternTrend.FALLING, 0.2, 0.5, NOW - 30 * DAY), status("MISSED_THREAT", PatternTrend.STEADY, 0.4, 0.4, NOW - 25 * DAY),
            status("MISSED_TACTIC", PatternTrend.RISING, 0.3, 0.0, NOW - 8 * DAY, theme = "fork"), status("OPENING_PHASE", PatternTrend.NEW, 0.1, 0.0, null, theme = "opening"),
            status("MISSED_MATE", PatternTrend.GONE, 0.0, 0.1, NOW - 40 * DAY, NOW - 9 * DAY, "mateIn1"),
            status("ALLOWED_TACTIC", PatternTrend.STEADY, 0.2, 0.2, NOW - 20 * DAY, theme = "fork"),
        ),
        dueCount = 3, due = emptyList(), facts = emptyList(), recentRecurrences = emptyList(),
    )

    private fun ev(p: String, i: Int, outcome: String, ply: Int?, rep: Int = 0, av: Int = 0) =
        RecurrenceEventEntity(id = (p.hashCode() + i).toLong(), patternKey = p, gameKey = "seed:g%02d".format(i), ply = ply, outcome = outcome,
            repeatedCount = rep, avoidedCount = av, gameEndMs = NOW - (25 - i) * 2 * DAY, detectedAt = NOW - (25 - i) * 2 * DAY + 1000)

    fun events(): List<RecurrenceEventEntity> {
        val out = mutableListOf<RecurrenceEventEntity>()
        for (i in 9..24) {
            out += ev("HANGING_PIECE", i, if (i == 17 || i == 22) "REPEATED" else if (i % 2 == 0) "AVOIDED" else "NOT_SEEN", if (i == 17 || i == 22) 6 else if (i % 2 == 0) 4 else null,
                rep = if (i == 17 || i == 22) 1 else 0, av = if (i % 2 == 0 && i != 22) 2 else 0)
            out += ev("MISSED_THREAT", i, if (i in setOf(16, 19, 21, 24)) "REPEATED" else if (i % 3 == 0) "AVOIDED" else "NOT_SEEN", if (i in setOf(16, 19, 21, 24)) 6 else if (i % 3 == 0) 4 else null,
                rep = if (i in setOf(16, 19, 21, 24)) 1 else 0, av = if (i % 3 == 0) 1 else 0)
            if (i >= 17) out += ev("MISSED_TACTIC", i, if (i in setOf(18, 20, 23)) "REPEATED" else "NOT_SEEN", if (i in setOf(18, 20, 23)) 7 else null, rep = if (i in setOf(18, 20, 23)) 1 else 0)
        }
        return out
    }

    fun cards(): List<ReviewCardEntity> = (1L..27L).map { id ->
        val offset = when { id <= 3 -> 0L; id <= 5 -> 1L; id <= 9 -> (2L + id % 4L); else -> 10 + id }
        ReviewCardEntity(id = id, kind = if (id % 3L == 0L) "PUZZLE" else "MOMENT", refKey = "seed:g%02d@%d".format(id, id), patternKey = if (id % 2L == 0L) "HANGING_PIECE" else "MISSED_THREAT",
            gameKey = "seed:g%02d".format(id), ply = 6, due = NOW + offset * DAY - 3_600_000L, createdAt = NOW - 5 * DAY, updatedAt = NOW - DAY)
    }

    private fun logs() = listOf(10L, 11L).map { ReviewLogEntity(id = it, cardId = it - 9, rating = "GOOD", state = "REVIEW", elapsedDays = 2, scheduledDays = 4, stability = 4.0, difficulty = 5.0, reviewedAt = NOW - 3_600_000L, source = "USER") }

    private fun games(): Map<String, GameBrief> = (1..24).associate { i ->
        val k = "seed:g%02d".format(i); k to GameBrief(k, NOW - (25 - i) * 2 * DAY, OPPONENTS[i % OPPONENTS.size])
    }

    fun normal() = MemoryRows(model(24), setOf("ALLOWED_TACTIC"), events(), cards(), logs(), games())
    fun few() = MemoryRows(model(3, 3), emptySet(), emptyList(), cards().take(4), emptyList(), games().entries.take(3).associate { it.key to it.value })
    fun empty() = MemoryRows(PlayerModel.EMPTY)
    fun firstDay() = MemoryRows(model(24).copy(dueCount = 0), emptySet(), events().filter { it.patternKey == "HANGING_PIECE" }, emptyList(), emptyList(), games())
    fun nothingDue() = MemoryRows(model(24), emptySet(), events(), cards().map { it.copy(due = NOW + (2 + it.id % 3) * DAY) }, emptyList(), games())
    fun allMastered() = normal().let { n -> n.copy(model = n.model.copy(weaknesses = emptyList())) }

    val example = ExampleMove("seed:g17", "Ahmed", 6, "Nf6", "r1bqkbnr/pppp1ppp/2n5/4p2Q/2B1P3/8/PPPP1PPP/RNB1K1NR b KQkq - 3 3", "g8f6", "g7g6")
    val extras = PatternExtras(example, listOf(1, 2, 1, 2, 1, 1, 0, 1, 1, 0, 1, 0, 0, 1, 0, 0, 1, 0, 0, 0, 1, 0, 0).takeLast(20))
}
