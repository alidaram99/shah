package io.miro.shah.core.data.learning

import io.miro.shah.core.data.Keys
import io.miro.shah.core.data.ShahData
import io.miro.shah.core.data.Times
import io.miro.shah.core.data.analysis.FakeEvaluator
import io.miro.shah.core.data.analysis.GameAnalysisOutcome
import io.miro.shah.core.data.db.AnalysisEntity
import io.miro.shah.core.data.db.CardKind
import io.miro.shah.core.data.db.CardState
import io.miro.shah.core.data.db.FactProvenance
import io.miro.shah.core.data.db.GameEntity
import io.miro.shah.core.data.db.GameOrigin
import io.miro.shah.core.data.db.KvEntity
import io.miro.shah.core.data.db.MoveEntity
import io.miro.shah.core.data.db.Rating
import io.miro.shah.core.data.db.RecurrenceOutcome
import io.miro.shah.core.data.db.ReviewSource
import io.miro.shah.core.data.db.SessionStepKind
import io.miro.shah.core.data.db.ShahDatabase
import io.miro.shah.core.data.db.StepStatus
import io.miro.shah.core.data.testing.Fixtures
import io.miro.shah.core.data.testing.TestDb
import io.miro.shah.core.sources.chesscom.ChessComClient
import io.miro.shah.core.sources.http.SourceHttpClient
import java.time.LocalDateTime
import java.time.ZoneOffset
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The v3 repositories on a real (JVM) Room database. */
class LearningDataTest {
    private val db: ShahDatabase = TestDb.create()
    private var now = LocalDateTime.of(2027, 1, 10, 9, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
    private val data = ShahData(db, SourceHttpClient(), ChessComClient(SourceHttpClient()), { null }, { FakeEvaluator() }, { now },
        zone = { ZoneOffset.UTC })

    @After fun close() = db.close()

    private suspend fun scholar(key: String, end: Long, ownerBlack: Boolean = true, black: String = Fixtures.OWNER) =
        db.games().insert(GameEntity(key = key, origin = GameOrigin.CHESSCOM_SYNC, pgn = Fixtures.scholarPgn("Rival", black),
            white = "Rival", black = black, myColor = if (ownerBlack) "black" else "white", result = "1-0", timeClass = "rapid",
            endTimeMs = end, createdAt = end, updatedAt = end, human = true))

    @Test fun reviewsCreateScheduleAndList() = runBlocking {
        val r = data.reviews
        val c = r.ensureMomentCard("chesscom:x", 12, "HANGING_PIECE")
        assertEquals(c, r.ensureMomentCard("chesscom:x", 12, "FORK")) // idempotent: the existing card is returned
        assertEquals("chesscom:x@12", c.refKey); assertEquals(CardState.NEW.name, c.state)
        assertEquals(listOf(c.id), r.dueCards().map { it.id })
        assertEquals(mapOf(Rating.AGAIN to 1, Rating.HARD to 2, Rating.GOOD to 3, Rating.EASY to 16), r.preview(c.id))

        val res = r.review(c.id, Rating.GOOD)
        assertEquals(now + 3 * Times.DAY_MS, res.card.due)
        assertEquals(res.card, r.card(c.id))
        assertEquals(1, r.logs(c.id).size)
        // A user review of a card with a pattern marks the pattern trained and creates its PATTERN card (due now).
        val p = db.learning().pattern("HANGING_PIECE")!!
        assertEquals(now, p.trainedSince)
        val patternCard = r.card(CardKind.PATTERN, "HANGING_PIECE")!!
        assertEquals(listOf(patternCard.id), r.dueCards().map { it.id })
        assertEquals(1, r.observeDueCount().first())

        now += 3 * Times.DAY_MS
        assertEquals(listOf(c.id, r.card(CardKind.PATTERN, "HANGING_PIECE")!!.id).sorted(), r.dueCards().map { it.id }.sorted())
        r.setSuspended(c.id, true)
        assertFalse(r.dueCards().any { it.id == c.id })

        // Retention target: default 0.9, clamped, used by the scheduler.
        assertEquals(0.9, r.retention(), 0.0)
        r.setRetention(0.5); assertEquals(FsrsParameters.MIN_RETENTION, r.retention(), 0.0)
        r.setRetention(0.85); assertEquals(0.85, r.observeRetention().first(), 0.0)
        assertEquals(0.85, r.scheduler().params.requestRetention, 0.0)
        assertEquals(Rating.AGAIN, Ratings.fromAttempt(found = false))
        assertEquals(Rating.AGAIN, Ratings.fromAttempt(found = true, revealed = true))
        assertEquals(Rating.HARD, Ratings.fromAttempt(found = true, hintUsed = true))
        assertEquals(Rating.GOOD, Ratings.fromAttempt(found = true))
    }

    /**
     * End to end through the analysis pipeline hook: game 1 is analysed (3...Nf6?? allows mate), the model learns its
     * pattern, the user trains it, game 2 (later) repeats it → REPEATED, PATTERN card answered AGAIN by the game,
     * a MOMENT card for the repeat; game 3 (a game where the user is White and does not err) → no repeat.
     */
    @Test fun analysisHookRunsDidItRepeat() = runBlocking {
        scholar("chesscom:g1", now - 10 * Times.DAY_MS)
        assertEquals(GameAnalysisOutcome.ANALYSED, data.analysisPipeline().analyzeGame("chesscom:g1"))
        val model1 = data.playerModel.snapshot()
        assertEquals(1, model1.studiedGames); assertEquals(1, model1.patternGames)
        val pattern = model1.topWeakness!!.key
        assertTrue(model1.topWeakness!!.occurrences >= 1)
        assertTrue("no recurrence check before training", db.learning().recurrences().isEmpty())

        data.playerModel.markTrained(pattern, now - 5 * Times.DAY_MS)
        val end2 = now - Times.DAY_MS
        scholar("chesscom:g2", end2)
        now += 1000
        assertEquals(GameAnalysisOutcome.ANALYSED, data.analysisPipeline().analyzeGame("chesscom:g2"))
        val ev = db.learning().recurrence(pattern, "chesscom:g2")!!
        assertEquals(RecurrenceOutcome.REPEATED.name, ev.outcome)
        assertEquals(6, ev.ply)
        val pcard = data.reviews.card(CardKind.PATTERN, pattern)!!
        val logs = data.reviews.logs(pcard.id)
        assertEquals(listOf(Rating.AGAIN.name to ReviewSource.GAME.name), logs.map { it.rating to it.source })
        assertEquals("chesscom:g2", logs.single().gameKey)
        assertNotNull(data.reviews.card(CardKind.MOMENT, "chesscom:g2@6"))
        val row = db.learning().pattern(pattern)!!
        assertEquals(0, row.cleanGames); assertEquals(end2, row.lastRepeatedAt)
        assertEquals(RecurrenceOutcome.REPEATED, data.playerModel.snapshot().all.first { it.key == pattern }.lastOutcome)

        // Running it again for the same game changes nothing (one verdict per pattern and game).
        val again = data.learningLoop.onGameAnalysed("chesscom:g2")
        assertEquals(LearningUpdate.Status.UPDATED, again.status); assertTrue(again.findings.isEmpty())
        assertEquals(1, data.reviews.logs(pcard.id).size)

        // A game the user won as White without that error → not a repeat; cleanGames grows.
        scholar("chesscom:g3", now, ownerBlack = false, black = "Rival2")
        db.games().update(db.games().get("chesscom:g3")!!.copy(white = Fixtures.OWNER, pgn = Fixtures.scholarPgn(Fixtures.OWNER, "Rival2")))
        now += 1000
        data.analysisPipeline().analyzeGame("chesscom:g3")
        val ev3 = db.learning().recurrence(pattern, "chesscom:g3")!!
        assertTrue(ev3.outcome != RecurrenceOutcome.REPEATED.name)
        assertEquals(1, db.learning().pattern(pattern)!!.cleanGames)
    }

    @Test fun masteryAfterFiveCleanGamesAndResetOnRepeat() = runBlocking {
        // Synthetic analysed games: one Shah analysis each, owner moves only (no engine run needed).
        suspend fun game(i: Int, themes: String?) {
            val key = "chesscom:m$i"
            val end = now - (20 - i) * Times.DAY_MS
            db.games().insert(GameEntity(key = key, origin = GameOrigin.CHESSCOM_SYNC, myColor = "white", result = "1-0", timeClass = "rapid",
                endTimeMs = end, createdAt = end, updatedAt = end, human = true))
            val id = db.analyses().insert(AnalysisEntity(gameKey = key, source = "shah-engine", level = "full", status = "ready", createdAt = end))
            db.analyses().insertMoves(listOf(
                MoveEntity(analysisId = id, ply = 9, gameKey = key, source = "shah-engine", side = "white", owner = true,
                    classification = if (themes != null) "BLUNDER" else "BEST", state = "VERIFIED", phase = "MIDDLEGAME", themes = themes, fenBefore = "x"),
            ))
        }
        game(0, "FORK")
        data.learningLoop.onGameAnalysed("chesscom:m0")
        data.playerModel.markTrained("FORK", now - 19 * Times.DAY_MS - Times.DAY_MS / 2)
        val noProbe = LearningLoop(db, { now }, data.reviews, data.playerModel, probe = { _, _ -> emptySet() })
        for (i in 1..5) { game(i, null); now += 1; assertEquals(LearningUpdate.Status.UPDATED, noProbe.onGameAnalysed("chesscom:m$i").status) }
        val mastered = db.learning().pattern("FORK")!!
        assertEquals(5, mastered.cleanGames); assertNotNull(mastered.masteredAt)
        val snap = data.playerModel.snapshot()
        assertEquals(listOf("FORK"), snap.mastered.map { it.key })
        assertFalse(snap.weaknesses.any { it.key == "FORK" })
        game(6, "FORK"); now += 1
        noProbe.onGameAnalysed("chesscom:m6")
        val back = db.learning().pattern("FORK")!!
        assertEquals(0, back.cleanGames); assertNull(back.masteredAt)
        assertEquals(6, db.learning().recurrences().size)
        assertEquals(listOf("NOT_SEEN"), db.learning().recurrences().filter { it.gameKey == "chesscom:m3" }.map { it.outcome })

        // catchUp: a game whose hook never ran, and a pattern trained after games were checked.
        game(7, null); now += 1
        data.playerModel.markTrained("OPENING_PHASE", now - 14 * Times.DAY_MS - Times.DAY_MS / 2)
        val caught = noProbe.catchUp()
        assertTrue(caught.any { it.gameKey == "chesscom:m7" })
        assertNotNull(db.learning().recurrence("FORK", "chesscom:m7"))
        // Games m6 and m7 ended after OPENING_PHASE was trained (m5 before): each now has a verdict for it.
        assertEquals(setOf("chesscom:m6", "chesscom:m7"),
            db.learning().recurrences().filter { it.patternKey == "OPENING_PHASE" }.map { it.gameKey }.toSet())
        assertTrue("idempotent", noProbe.catchUp().isEmpty())
    }

    @Test fun notStudiedGamesTeachNothing() = runBlocking {
        db.games().insert(GameEntity(key = "play:1", origin = GameOrigin.SHAH_PLAY, myColor = "white", result = "1-0", createdAt = now, updatedAt = now))
        db.games().insert(GameEntity(key = "chesscom:b", origin = GameOrigin.CHESSCOM_SYNC, timeClass = "bullet", myColor = "white", result = "1-0", createdAt = now, updatedAt = now))
        db.sync().put(KvEntity(Keys.KV_TIME_CLASSES, "rapid"))
        assertEquals(LearningUpdate.Status.NOT_STUDIED, data.learningLoop.onGameAnalysed("play:1").status)
        assertEquals(LearningUpdate.Status.NOT_STUDIED, data.learningLoop.onGameAnalysed("chesscom:b").status)
        assertEquals(LearningUpdate.Status.NOT_FOUND, data.learningLoop.onGameAnalysed("nope").status)
    }

    @Test fun factsKeepSelfReportedOverMeasured() = runBlocking {
        data.playerModel.putFact("goal", "1000 rapid")
        data.playerModel.putFact(FactKeys.RAPID_RATING, "900", FactProvenance.SELF_REPORTED)
        data.playerModel.rebuild()
        val facts = data.playerModel.observeFacts().first().associateBy { it.key }
        assertEquals("1000 rapid", facts.getValue("goal").value)
        assertEquals(FactProvenance.SELF_REPORTED.name, facts.getValue(FactKeys.RAPID_RATING).provenance)
        assertEquals("0", facts.getValue(FactKeys.STUDIED_GAMES).value)
        data.playerModel.removeFact("goal")
        assertNull(db.learning().fact("goal"))
    }

    @Test fun dailySessionPlanStatusAndStreak() = runBlocking {
        val s = data.sessions
        assertEquals(10, s.goalMinutes())
        s.setGoalMinutes(7); assertEquals(5, s.goalMinutes())
        data.reviews.ensurePatternCard("FORK")
        val day1 = s.todaySession()
        assertEquals(java.time.LocalDate.of(2027, 1, 10), day1.date)
        assertEquals(5, day1.goalMinutes)
        assertEquals(day1, s.todaySession()) // stored: the same plan all day
        assertEquals(StepStatus.EMPTY, day1.step(SessionStepKind.FIX).status)
        assertEquals(StepStatus.PENDING, day1.step(SessionStepKind.REVIEW).status)
        val learn = day1.step(SessionStepKind.LEARN).payload as StepPayload.Learn
        assertEquals("default", learn.reason)

        s.setStepStatus(day1.date, SessionStepKind.LEARN, StepStatus.DONE)
        assertNotNull("finishing Learn marks its pattern trained", db.learning().pattern(learn.pattern!!)!!.trainedSince)
        s.setStepStatus(day1.date, SessionStepKind.REVIEW, StepStatus.DONE)
        assertFalse(s.session(day1.date)!!.isComplete)
        val done1 = s.setStepStatus(day1.date, SessionStepKind.PLAY, StepStatus.SKIPPED)
        assertTrue(done1.isComplete); assertEquals(1, done1.streak)
        assertEquals(1, s.observeStreak().first())

        now += Times.DAY_MS
        val day2 = s.todaySession()
        assertEquals(java.time.LocalDate.of(2027, 1, 11), day2.date)
        assertEquals(1, s.observeStreak().first()) // still alive today
        for (k in listOf(SessionStepKind.LEARN, SessionStepKind.REVIEW, SessionStepKind.PLAY)) {
            if (day2.step(k).status != StepStatus.EMPTY) s.setStepStatus(day2.date, k, StepStatus.DONE)
        }
        assertEquals(2, s.session(day2.date)!!.streak)
        assertEquals(2, s.observeSession(day2.date).first()!!.streak)

        // Re-plan keeps finished steps.
        val again = s.replan(day2.date)
        assertEquals(StepStatus.DONE, again.step(SessionStepKind.PLAY).status)

        now += 3 * Times.DAY_MS
        assertEquals("a missed day breaks the streak", 0, s.observeStreak().first())
    }
}
