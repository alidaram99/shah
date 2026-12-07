package io.miro.shah.feature.repertoire

import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Side
import io.miro.shah.core.data.learning.RepertoireIdea
import io.miro.shah.core.data.learning.RepertoireLine
import io.miro.shah.core.designsystem.ltrIsolate
import io.miro.shah.feature.learn.Lesson
import io.miro.shah.feature.learn.Placeholders

/** Import only the actual lesson solution, with its teaching text tied to the authored player's move. */
internal fun Lesson.repertoireLines(arabic: Boolean): Map<Int, RepertoireLine> =
    if (!id.startsWith("OL.")) emptyMap() else steps.mapIndexedNotNull { index, step ->
        val fen = step.fen ?: return@mapIndexedNotNull null
        if (step.solution.isEmpty()) return@mapIndexedNotNull null
        val line = runCatching {
            val root = Position.fromFen(fen)
            val setup = listOfNotNull(step.setupMove)
            val start = step.setupMove?.let(root::play) ?: root
            val side = when (step.orientation) {
                "white" -> Side.WHITE
                "black" -> Side.BLACK
                else -> start.sideToMove
            }
            val draft = RepertoireLine(root.fen, setup + step.solution, side, title.get(arabic))
            if (draft.answers.isEmpty()) return@mapIndexedNotNull null
            val sans = draft.san.drop(setup.size).map(::ltrIsolate)
            val ideas = draft.answers.mapNotNull { indexInLine ->
                val ply = indexInLine - setup.size
                val idea = step.perPlyExplain[(ply + 1).toString()] ?: step.explain.takeIf { ply == 0 }
                idea?.let { indexInLine to RepertoireIdea(Placeholders.fill(it.en, sans), Placeholders.fill(it.get(true), sans)) }
            }.toMap()
            index to draft.copy(ideas = ideas)
        }.getOrNull()
        line
    }.toMap()
