package io.miro.shah.feature.repertoire

import io.miro.shah.R
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Side
import io.miro.shah.core.data.db.CardState
import io.miro.shah.core.data.db.Rating
import io.miro.shah.core.data.learning.DuplicateRepertoireLineException
import io.miro.shah.core.data.learning.FsrsScheduler
import io.miro.shah.feature.review.MoveLabel
import io.miro.shah.core.data.learning.RepertoireIdea
import io.miro.shah.core.data.learning.RepertoireLine
import io.miro.shah.core.data.learning.repertoireMatch
import io.miro.shah.feature.learn.Lesson
import io.miro.shah.feature.learn.LText
import io.miro.shah.feature.learn.Step
import org.junit.Assert.*
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Test

class RepertoireTest {
    private val game = listOf("e2e4", "e7e5", "g1f3", "b8c6")

    @Test fun whiteStartsAndThenRespondsToBlack() {
        val line = RepertoireLine(moves = game, side = Side.WHITE)
        assertEquals(listOf(0, 2), line.answers)
        assertEquals(R.string.rep_your_turn to null, recallPrompt(line, 0))
        assertEquals(R.string.rep_opponent_played to "e5", recallPrompt(line, 2))
        assertEquals(Side.BLACK, line.positions[1].sideToMove)
    }

    @Test fun blackOnlyAnswersAfterWhiteMoves() {
        val line = RepertoireLine(moves = game, side = Side.BLACK)
        assertEquals(listOf(1, 3), line.answers)
        assertEquals(R.string.rep_opponent_played to "e4", recallPrompt(line, 1))
        assertEquals(R.string.rep_opponent_played to "Nf3", recallPrompt(line, 3))
        assertEquals(Side.WHITE, line.positions[2].sideToMove)
    }

    @Test fun promptUsesFenAndNotAbsolutePlyParity() {
        val blackToMove = Position.fromFen(Position.START_FEN).play("e2e4")
        val black = RepertoireLine(blackToMove.fen, game.drop(1), Side.BLACK)
        val white = black.copy(side = Side.WHITE)
        assertEquals(listOf(0, 2), black.answers)
        assertEquals(R.string.rep_your_turn to null, recallPrompt(black, 0))
        assertEquals(listOf(1), white.answers)
        assertEquals(R.string.rep_opponent_played to "e5", recallPrompt(white, 1))
    }

    @Test fun lessonIdeasFollowTheAuthorAndSetupMove() {
        for (side in Side.entries) {
            val setup = if (side == Side.BLACK) "e2e4" else null
            val solution = if (side == Side.BLACK) game.drop(1) else game
            val lesson = Lesson("OL.test.L01", LText("عنوان", "Title"), LText("هدف", "Goal"), steps = listOf(
                Step("find_move", "test", fen = Position.START_FEN, setupMove = setup,
                    orientation = side.name.lowercase(), solution = solution,
                    explain = LText("تلعب بـ{sol0}.", "You play {sol0}."))
            ))
            val line = lesson.repertoireLines(false).getValue(0)
            val first = line.answers.first()
            assertEquals(game, line.moves)
            assertEquals(side, line.positions[first].sideToMove)
            val expected = line.san[first]
            val idea = line.ideas.getValue(first)
            assertEquals("You play ${io.miro.shah.core.designsystem.ltrIsolate(expected)}.", idea.en)
            assertEquals("تلعب بـ${io.miro.shah.core.designsystem.ltrIsolate(expected)}.", idea.ar)
            assertEquals(setOf(first), line.ideas.keys)
        }
    }

    @Test fun localizedRecallAddressesTheMoverAndHisOpponent() {
        val required = mapOf(
            "rep_white" to ("You play White" to "تلعب بالأبيض"),
            "rep_black" to ("You play Black" to "تلعب بالأسود"),
            "rep_your_turn" to ("Your turn" to "دورك"),
            "rep_enter_opponent" to ("your opponent plays" to "يلعبها خصمك"),
            "rep_opponent_turn" to ("Your opponent is about to move" to "سيحرّك خصمك"),
            "rep_opponent_played" to ("Your opponent played %1\$s" to "لعب خصمك %1\$s"),
            "rep_correct" to ("You recalled %1\$s" to "تذكّرت %1\$s"),
            "rep_expected" to ("Your repertoire move" to "نقلة ذخيرتك"),
            "rep_engine_reply" to ("for your opponent after your saved move" to "لخصمك الردّ بـ%1\$s بعد نقلتك المحفوظة"),
            "rep_recall_only" to ("the move you saved" to "النقلة التي حفظتها"),
            "rep_next_due" to ("Next review" to "مراجعتك التالية"),
            "rep_play_answer" to ("your saved move" to "نقلتك المحفوظة"),
            "rep_return" to ("your line" to "خطّك"),
            "rep_match" to ("Your repertoire" to "ذخيرتك"),
        )
        for ((index, folder) in listOf("values", "values-ar").withIndex()) {
            val xml = DocumentBuilderFactory.newInstance().newDocumentBuilder()
                .parse(File("src/main/res/$folder/repertoire.xml")).getElementsByTagName("string")
            val strings = (0 until xml.length).associate {
                val node = xml.item(it)
                node.attributes.getNamedItem("name").nodeValue to node.textContent
            }
            for ((key, phrase) in required) {
                assertTrue("$folder $key", strings.getValue(key).contains(if (index == 0) phrase.first else phrase.second))
            }
        }
    }

    @Test fun editsDropIdeasForDeletedMoves() {
        val line = RepertoireLine(moves = game, ideas = mapOf(2 to RepertoireIdea("Your knight", "حصانك")))
        assertTrue(line.trimAfter(2).ideas.isEmpty())
        assertEquals(line.ideas, line.trimAfter(3).ideas)
    }

    @Test fun fsrsKeepsPracticeAvailableAndRequeuesAMiss() {
        val scheduler = FsrsScheduler()
        val line = RepertoireLine(moves = game)
        val now = 1_800_000_000_000L
        assertEquals(CardState.NEW, line.state)
        val learning = line.grade(Rating.GOOD, now, scheduler)
        assertEquals(CardState.RELEARNING, learning.state)
        assertTrue(learning.due > now)
        val solid = learning.grade(Rating.GOOD, now + 1, scheduler)
        assertEquals(CardState.REVIEW, solid.state)
        val missed = solid.grade(Rating.AGAIN, now + 2, scheduler)
        assertEquals(CardState.RELEARNING, missed.state)
        assertEquals(now + 600_002, missed.due)
        assertEquals(1, missed.lapses)
    }

    @Test fun reviewFindsDeepestTranspositionForTheOwnersSide() {
        val line = RepertoireLine(moves = game)
        val played = listOf("g1f3", "b8c6", "e2e4", "e7e5", "f1b5")
        assertEquals(4, repertoireMatch(line.fen, played, Side.WHITE, listOf(line)))
        assertEquals(0, repertoireMatch(line.fen, played, Side.BLACK, listOf(line)))
        val segment = line.copy(fen = line.positions[2].fen, moves = game.drop(2))
        assertEquals(4, repertoireMatch(line.fen, game, Side.WHITE, listOf(segment)))
    }

    @Test fun duplicateSaveErrorMapsToAlreadySavedMessageInArabicAndEnglish() {
        assertNull(repertoireSaveErrorRes(null))
        assertEquals(R.string.rep_duplicate_error, repertoireSaveErrorRes(DuplicateRepertoireLineException()))
        assertEquals(R.string.rep_save_error, repertoireSaveErrorRes(IllegalStateException("disk")))
        for ((folder, phrase) in listOf("values" to "already saved", "values-ar" to "محفوظ في ذخيرتك بالفعل")) {
            val xml = DocumentBuilderFactory.newInstance().newDocumentBuilder()
                .parse(File("src/main/res/$folder/repertoire.xml")).getElementsByTagName("string")
            val strings = (0 until xml.length).associate {
                val node = xml.item(it)
                node.attributes.getNamedItem("name").nodeValue to node.textContent
            }
            assertTrue("$folder rep_duplicate_error", strings.getValue("rep_duplicate_error").contains(phrase))
        }
    }

    @Test fun drillSessionKeepsTriedVariationsAsBranchesAcrossMovesAndQuestions() {
        val line = RepertoireLine(moves = game, side = Side.WHITE)
        val anchor0 = line.positions[0].fen
        val anchor2 = line.positions[2].fen

        // Try 1. d4 d5 at question 0, then return and try 1. c4 as a sibling branch.
        var session = DrillSession()
        session = session.startOrAddBranch(0, anchor0, "d2d4")!!
        val d4Id = session.activeBranch!!.model.currentId
        session = session.playOnActiveBranch("d7d5")!!
        session = session.returnToLine()
        assertFalse(session.exploring)
        session = session.startOrAddBranch(0, anchor0, "c2c4")!!
        val q0Rows = session.branches.getValue(0).rows()
        assertEquals(listOf("d4", "c4", "d5"), q0Rows.map { it.node.move!!.san })
        assertTrue("second try at root is a sibling branch", q0Rows[1].branch)

        // Jump back to 1. d4 and play 1... Nf6 — adds a sibling continuation without wiping 1... d5.
        session = session.selectNode(0, d4Id)
        session = session.playOnActiveBranch("g8f6")!!
        assertEquals(listOf("d4", "c4", "d5", "Nf6"), session.branches.getValue(0).rows().map { it.node.move!!.san })

        // Advance to question 2 (after 1. e4 e5) and try 2. Bc4: question 0's branch tree stays kept!
        session = session.returnToLine()
        session = session.startOrAddBranch(2, anchor2, "f1c4")!!
        assertEquals(listOf(0, 2), session.orderedBranches().map { it.anchor })

        // Reopen 1. d4 from question 0, then apply delayed judgements from an older snapshot: newer moves stay intact.
        val snapshot = session.branches.getValue(0)
        val judged = snapshot.selectNode(d4Id).withLabel(MoveLabel.GOOD)
        session = session.selectNode(0, d4Id)
        session = session.playOnActiveBranch("e7e6")!!
        session = session.applyJudgements(0, judged)
        val afterJudge = session.branches.getValue(0)
        assertEquals(MoveLabel.GOOD, afterJudge.model.nodes.getValue(d4Id).move!!.label)
        assertEquals(listOf("d4", "c4", "d5", "Nf6", "e6"), afterJudge.rows().map { it.node.move!!.san })
    }

    @Test fun drillSessionRejectsWrongColourAndConsecutiveSameColourMoves() {
        val start = Position.START_FEN
        val session = DrillSession()
        // White to move: Black's move is rejected.
        assertNull(session.startOrAddBranch(0, start, "e7e5"))

        val afterE4 = session.startOrAddBranch(0, start, "e2e4")!!
        // Black to move: second consecutive White move is rejected.
        assertNull(afterE4.playOnActiveBranch("d2d4"))

        val afterE5 = afterE4.playOnActiveBranch("e7e5")!!
        // White to move: second consecutive Black move is rejected.
        assertNull(afterE5.playOnActiveBranch("d7d5"))
    }
}
