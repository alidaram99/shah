package io.miro.shah.debug

import android.util.Log
import io.miro.shah.core.chess.Position
import io.miro.shah.core.coach.config.CoachLanguage
import io.miro.shah.core.coach.config.Provider
import io.miro.shah.core.coach.course.CourseDesignJson
import io.miro.shah.core.coach.course.CourseFactPack
import io.miro.shah.core.coach.course.DesignedChapter
import io.miro.shah.core.coach.course.DesignedCourse
import io.miro.shah.core.coach.course.DesignedItem
import io.miro.shah.core.coach.llm.ChatItem
import io.miro.shah.core.coach.llm.LlmClient
import io.miro.shah.core.coach.llm.LlmError
import io.miro.shah.core.coach.llm.LlmEvent
import io.miro.shah.core.coach.llm.LlmException
import io.miro.shah.core.coach.llm.LlmRequest
import io.miro.shah.core.coach.llm.ModelInfo
import io.miro.shah.core.coach.llm.StopReason
import io.miro.shah.core.coach.llm.Usage
import io.miro.shah.core.coach.trust.UsageGuard
import io.miro.shah.core.data.ShahData
import io.miro.shah.core.data.db.AnalysisEntity
import io.miro.shah.core.data.db.GameEntity
import io.miro.shah.core.data.db.MomentEntity
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.json.Json

/** Debug receiver opt-in. Exercises the real Learn card, prompt, validator and store entirely offline. */
internal class DebugCourseClient(private val fail: Boolean = false) : LlmClient {
    override val provider = Provider.OPENAI
    override suspend fun listModels(): List<ModelInfo> = emptyList()

    override fun stream(request: LlmRequest) = flow<LlmEvent> {
        if (fail) throw LlmException(LlmError.NoNetwork(null))
        val prompt = (request.items.single() as ChatItem.User).text
        val payload = prompt.substringAfter("\nFACT_PACK=\n")
        val pack = Json.decodeFromString<CourseFactPack>(payload)
        val counts = pack.candidates.groupingBy { it.kind }.eachCount()
        Log.i("ShahCourseFixture", "Candidate counts $counts, pack bytes ${payload.toByteArray().size}, estimated input ${UsageGuard.estimateInputTokens(request)}")

        val ar = request.settings.language == CoachLanguage.AR
        fun copy(en: String, arabic: String) = if (ar) arabic else en
        fun item(id: String, why: String, watch: String, mastery: String) =
            DesignedItem(id, why, watch, mastery, listOf(id))
        val opening = pack.candidates.firstOrNull { it.id == "lesson:OL.italian.L01" }?.let { candidate -> item(
            candidate.id,
            copy("The Italian gives you a clear way to develop your pieces and prepare the centre.",
                "يمنحك الافتتاح الإيطالي طريقة واضحة لتطوير قطعك وتهيئة المركز."),
            copy("Look at the centre before you bring out a piece.", "انظر إلى المركز قبل أن تطوّر إحدى قطعك."),
            copy("Explain how your development supports the centre.", "اشرح كيف يدعم تطوير قطعك السيطرة على المركز."),
        ) }
        val practice = buildList {
            pack.candidates.firstOrNull { it.kind == "own_game_moment" && it.facts["progress"] != "done" }?.let {
                add(item(it.id, copy("Revisit a decision from your own game.", "راجع قرارًا اتخذته في إحدى مبارياتك."),
                    copy("Look for the opponent’s threat first.", "ابحث أولًا عن تهديد الخصم."),
                    copy("Find a reply that stops the threat.", "اعثر على ردّ يوقف التهديد.")))
            }
            pack.candidates.firstOrNull { it.kind == "puzzle" && it.facts["progress"] != "done" }?.let {
                add(item(it.id, copy("Practise spotting a tactical idea in a fresh position.", "تدرّب على اكتشاف فكرة تكتيكية في موقف جديد."),
                    copy("Check the reply before choosing your move.", "افحص ردّ الخصم قبل اختيار نقلتك."),
                    copy("Solve the position and explain your choice.", "حلّ الموقف واشرح سبب اختيارك.")))
            }
        }
        val chapters = listOfNotNull(opening?.let {
            DesignedChapter(copy("Develop with a plan", "طوّر قطعك بخطّة"), listOf(it.candidateId), listOf(it))
        }) +
            listOfNotNull(practice.takeIf { it.isNotEmpty() }?.let {
                DesignedChapter(copy("See the threat", "انتبه إلى التهديد"), it.map { row -> row.candidateId }, it)
            })
        val design = DesignedCourse(
            copy("Develop with purpose and check your opponent’s threats.", "طوّر قطعك بهدف واضح وتحقّق من تهديدات خصمك."),
            listOf("f1"), chapters,
        )
        emit(LlmEvent.Completed(CourseDesignJson.encode(design), emptyList(), StopReason.END_TURN, Usage(), null))
    }

    companion object {
        const val ORIGIN = "seed-course-debug"

        suspend fun seedMoments(data: ShahData) {
            val db = data.db
            val fen = listOf("e2e4", "e7e5", "f1c4", "b8c6", "d1h5")
                .fold(Position.fromFen(Position.START_FEN)) { position, move -> position.play(move) }.fen
            val now = System.currentTimeMillis()
            for (index in 1..24) {
                val key = "course-fixture:$index"
                if (data.games.game(key) != null) continue
                db.games().insert(GameEntity(
                    key = key, origin = ORIGIN, pgn = "", white = "Sara", black = "Learner", myColor = "black",
                    result = "1-0", myOutcome = "LOSS", timeClass = "rapid", human = true,
                    endTimeMs = now - index * 86_400_000L, createdAt = now, updatedAt = now,
                ))
                val analysis = db.analyses().insert(AnalysisEntity(
                    gameKey = key, source = "shah-engine", level = "full", status = "ready", createdAt = now,
                ))
                db.analyses().insertMoments(listOf(MomentEntity(
                    analysisId = analysis, gameKey = key, source = "shah-engine", ply = 6, side = "black",
                    kind = "BLUNDER", moveClass = "BLUNDER", loss = 45.0, themes = "MISSED_THREAT",
                    fen = fen, playedUci = "g8f6", bestUci = "g7g6", line = "g7g6 h5f3",
                )))
            }
        }
    }
}
