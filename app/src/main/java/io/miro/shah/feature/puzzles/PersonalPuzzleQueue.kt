package io.miro.shah.feature.puzzles

import io.miro.shah.core.data.ShahData
import io.miro.shah.core.data.db.CardKind
import io.miro.shah.core.data.db.PuzzleEntity
import io.miro.shah.core.data.db.Rating
import io.miro.shah.core.data.db.ReviewSource
import io.miro.shah.core.data.db.transaction
import io.miro.shah.core.data.learning.PatternKeys
import io.miro.shah.feature.today.MomentKey
import io.miro.shah.feature.today.ShahTrainingRepository
import kotlinx.coroutines.flow.first

/** Serves due FSRS cards first and the earliest future cards next, including new positions from analysed games. */
internal class PersonalPuzzleQueue(private val data: ShahData) {
    private val training = ShahTrainingRepository(data)

    suspend fun load(limit: Int): List<PuzzlePosition> {
        val newMoments = training.observeCandidates(limit).first().associateBy { it.key }
        for (moment in newMoments.values) {
            data.reviews.ensureMomentCard(moment.key.gameKey, moment.key.ply, moment.pattern)
            moment.pattern?.takeIf { PatternKeys.puzzleTheme(it) != null }?.let { data.reviews.ensurePatternCard(it) }
        }
        val cards = data.reviews.observeCards().first().filter {
            !it.suspended && it.kind in setOf(CardKind.MOMENT.name, CardKind.PATTERN.name)
        }.sortedWith(compareBy({ it.due }, { it.id }))
        val used = mutableSetOf<String>()
        val target = data.profile.observePuzzleRecommendation().first().targetRating.coerceIn(400, 1600)
        return buildList {
            for (card in cards) {
                if (size >= limit) break
                if (card.kind == CardKind.MOMENT.name) {
                    val key = MomentKey(card.gameKey ?: continue, card.ply ?: continue)
                    val moment = newMoments[key] ?: training.observeMoments(listOf(key)).first().firstOrNull() ?: continue
                    val best = moment.solutions.firstOrNull() ?: continue
                    // The original exercise asks for the decision. A transfer puzzle can ask for a longer line.
                    val puzzle = PuzzleEntity("moment:${card.id}", moment.fen, best, 0, 0, 0, 0, "")
                    add(PuzzlePosition(puzzle, PersonalPuzzle(card.id, moment)))
                } else {
                    val theme = PatternKeys.puzzleTheme(card.refKey) ?: continue
                    val related = data.puzzles.training(theme, 400, 1600, target, limit)
                        .firstOrNull { used.add(it.id) } ?: continue
                    add(PuzzlePosition(related, PersonalPuzzle(card.id)))
                }
            }
        }
    }

    suspend fun record(position: PuzzlePosition, solved: Boolean, hintLevel: Int, elapsedMs: Long) {
        val personal = requireNotNull(position.personal)
        val grade = when {
            !solved -> Rating.AGAIN
            hintLevel > 0 -> Rating.HARD
            else -> Rating.GOOD
        }
        data.db.transaction {
            val moment = personal.moment
            if (moment != null) {
                data.profile.recordMomentAttempt(moment.key.gameKey, moment.key.ply, solved, hintLevel == 3)
            } else {
                val puzzle = position.puzzle
                val theme = data.reviews.card(personal.cardId)?.patternKey?.let(PatternKeys::puzzleTheme)
                data.puzzles.recordAttempt(puzzle, theme, solved, hintLevel > 0, elapsedMs, PuzzleMode.PERSONAL.name, hintLevel)
            }
            data.reviews.review(personal.cardId, grade, source = if (moment == null) ReviewSource.PUZZLE else ReviewSource.USER)
        }
    }
}
