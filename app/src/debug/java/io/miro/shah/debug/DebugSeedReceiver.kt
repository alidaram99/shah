package io.miro.shah.debug

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import io.miro.shah.AppContainer
import io.miro.shah.core.chess.Position
import io.miro.shah.core.data.ShahData
import io.miro.shah.core.data.db.AnalysisEntity
import io.miro.shah.core.data.db.DailySessionEntity
import io.miro.shah.core.data.db.GameEntity
import io.miro.shah.core.data.db.MoveEntity
import io.miro.shah.core.data.db.PlayerPatternEntity
import io.miro.shah.core.data.db.Rating
import io.miro.shah.core.data.db.SessionStepEntity
import io.miro.shah.core.data.learning.StepPayload
import io.miro.shah.settings.AppLanguage
import io.miro.shah.settings.AppLocale
import io.miro.shah.settings.ReminderCopy
import io.miro.shah.settings.ReminderScheduler
import io.miro.shah.settings.ThemeMode
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.launch

/**
 * Debug-only: `adb shell am broadcast -n io.miro.shah.debug/io.miro.shah.debug.DebugSeedReceiver --es cmd seed`.
 * Commands: `seed` (24 synthetic studied games + learning record), `few` (3 games), `clear` (removes seeded rows and the learning record),
 * `ui` (`--es lang ar|en --es theme light|dark`), `notify` (posts the study-reminder notification now).
 * `course-ai` enables a fake provider, optionally with `--ez fixture true` or `--ez fail true`.
 * `course-ai-off` disables it. `course-fixture-clear` removes only the course fixture games.
 * All data is invented (opponents Sara, Ahmed, …); nothing touches Chess.com.
 */
class DebugSeedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val c = AppContainer.from(context)
        val pending = goAsync()
        c.appScope.launch {
            try {
                when (val cmd = intent.getStringExtra("cmd")) {
                    "seed" -> { keep(context, c.data); clear(c.data); seed(c.data, 24) }
                    "few" -> { keep(context, c.data); clear(c.data); seed(c.data, 3) }
                    "clear" -> clear(c.data)
                    "restore" -> java.io.File(context.filesDir, KEPT).takeIf { it.isFile }?.let { clear(c.data); c.data.learningBackup.restore(it.readText(), io.miro.shah.core.data.learning.RestoreMode.REPLACE) }
                    "ui" -> {
                        intent.getStringExtra("lang")?.let { l ->
                            val lang = if (l == "ar") AppLanguage.ARABIC else AppLanguage.ENGLISH
                            c.settings.update { it.copy(language = lang) }; AppLocale.apply(context, lang)
                        }
                        intent.getStringExtra("theme")?.let { t -> c.settings.update { it.copy(theme = if (t == "dark") ThemeMode.DARK else ThemeMode.LIGHT) } }
                    }
                    "notify" -> ReminderScheduler.postNow(context, ReminderCopy.Due(3, true))
                    "course-ai" -> {
                        if (intent.getBooleanExtra("fixture", false)) DebugCourseClient.seedMoments(c.data)
                        c.debugCourseClient.value = DebugCourseClient(intent.getBooleanExtra("fail", false))
                    }
                    "course-ai-off" -> c.debugCourseClient.value = null
                    "course-fixture-clear" -> c.data.db.games().deleteByOrigin(DebugCourseClient.ORIGIN)
                    else -> Log.w("ShahDebug", "unknown cmd $cmd")
                }
                Log.i("ShahDebug", "done: ${intent.getStringExtra("cmd")}")
            } catch (e: Exception) {
                Log.e("ShahDebug", "seed failed", e)
            } finally {
                pending.finish()
            }
        }
    }

    /** Keeps the learning record that was on the phone before the first seed (once), so "restore" can put it back. */
    private suspend fun keep(context: Context, data: ShahData) {
        val f = java.io.File(context.filesDir, KEPT)
        if (!f.exists()) f.writeText(data.learningBackup.exportJson("debug-before-seed"))
    }

    private suspend fun clear(data: ShahData) {
        data.db.games().deleteByOrigin(ORIGIN)
        data.learningBackup.wipe()
    }

    private suspend fun seed(data: ShahData, games: Int) {
        val db = data.db
        val now = System.currentTimeMillis()
        val day = 86_400_000L
        val opponents = listOf("Sara", "Ahmed", "Karim", "Omar", "Layla", "Yusuf", "Mariam", "Hassan")
        val moves = listOf("e2e4", "e7e5", "f1c4", "b8c6", "d1h5", "g8f6", "h5f7")
        val san = listOf("e4", "e5", "Bc4", "Nc6", "Qh5", "Nf6", "Qxf7#")
        val fens = ArrayList<String>().also { l -> var p = Position.fromFen(START); moves.forEach { m -> l += p.fen; p = p.play(m) } }
        val hanging = setOf(6, 7, 9, 10, 12, 17, 22); val threat = setOf(5, 8, 11, 14, 16, 19, 21, 24); val tactic = setOf(18, 20, 23)
        for (i in 1..games) {
            val key = "seed:g%02d".format(i)
            val end = now - (25 - i) * 2 * day
            val opp = opponents[i % opponents.size]
            db.games().insert(GameEntity(
                key = key, origin = ORIGIN, pgn = pgn(opp, ME, end), white = opp, black = ME, myColor = "black", result = "1-0", myOutcome = "LOSS",
                timeClass = "rapid", timeControl = "600", endTimeMs = end, createdAt = end, updatedAt = end, human = true, plies = 7, openingName = "Wayward Queen Attack",
            ))
            val id = db.analyses().insert(AnalysisEntity(gameKey = key, source = "shah-engine", level = "full", status = "ready", createdAt = end))
            val themes = when (i) { in hanging -> "HANGING_PIECE"; in threat -> "MISSED_THREAT"; in tactic -> "MISSED_TACTIC"; else -> null }
            db.analyses().insertMoves(listOf(2, 4, 6).map { ply ->
                val error = ply == 6 && themes != null
                MoveEntity(analysisId = id, ply = ply, gameKey = key, source = "shah-engine", side = "black", owner = true, uci = moves[ply - 1], san = san[ply - 1],
                    fenBefore = fens[ply - 1], classification = if (error) "BLUNDER" else "BEST", state = "VERIFIED", phase = "MIDDLEGAME",
                    bestUci = if (error) "g7g6" else moves[ply - 1], themes = if (error) themes else null)
            })
        }
        if (games < 5) return
        data.playerModel.rebuild()
        val dao = db.learning()
        data.playerModel.markTrained("HANGING_PIECE", now - 30 * day)
        data.playerModel.markTrained("MISSED_THREAT", now - 25 * day)
        data.playerModel.markTrained("MISSED_TACTIC", now - 8 * day)
        dao.putPatterns(listOf(
            PlayerPatternEntity("MISSED_MATE", 0, 0, null, null, null, "GONE", 0.0, 0.0, now - 40 * day, null, 5, now - 9 * day, now),
            PlayerPatternEntity("ALLOWED_TACTIC", 3, 3, now - 30 * day, now - 5 * day, null, "STEADY", 0.2, 0.2, now - 20 * day, null, 0, null, now),
        ))
        dao.putRecurrence(GalleryData.events().map { it.copy(id = 0, detectedAt = it.detectedAt) })
        GalleryData.cards().take(24).forEach { dao.insertCard(it.copy(id = 0)) }
        val due = dao.cards().filter { it.due <= now && it.kind == "MOMENT" }.take(2)
        due.forEach { data.reviews.review(it.id, Rating.GOOD) }
        data.memory.hide("ALLOWED_TACTIC")
        val zone = ZoneId.systemDefault()
        for (back in 6L downTo 1L) {
            val date = Instant.ofEpochMilli(now).atZone(zone).toLocalDate().minusDays(back)
            dao.insertSession(DailySessionEntity(date.toString(), 10, back, now - back * day, now - back * day, (7 - back).toInt(), now - back * day))
            dao.putSteps(listOf(
                SessionStepEntity(date.toString(), "FIX", 0, "DONE", StepPayload.encode(StepPayload.Fix("HANGING_PIECE", emptyList())), now),
                SessionStepEntity(date.toString(), "LEARN", 1, "DONE", StepPayload.encode(StepPayload.Learn("HANGING_PIECE", "hangingPiece", "top-weakness")), now),
                SessionStepEntity(date.toString(), "REVIEW", 2, "EMPTY", StepPayload.encode(StepPayload.Review(emptyList())), null),
                SessionStepEntity(date.toString(), "PLAY", 3, "PENDING", StepPayload.encode(StepPayload.Play("rapid", "10+0", null)), null),
            ))
        }
        data.playerModel.rebuild()
    }

    private fun pgn(white: String, black: String, end: Long): String {
        val d = Instant.ofEpochMilli(end).atZone(ZoneId.systemDefault()).toLocalDate()
        return """
            [Event "Live Chess"]
            [Site "Chess.com"]
            [Date "${d.toString().replace('-', '.')}"]
            [White "$white"]
            [Black "$black"]
            [Result "1-0"]
            [TimeControl "600"]
            [ECO "C20"]

            1. e4 e5 2. Bc4 Nc6 3. Qh5 Nf6 4. Qxf7# 1-0
        """.trimIndent()
    }

    companion object {
        const val ORIGIN = "seed-debug"
        const val KEPT = "debug-learning-before-seed.json"
        const val ME = "shahplayer"
        const val START = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"
    }
}
