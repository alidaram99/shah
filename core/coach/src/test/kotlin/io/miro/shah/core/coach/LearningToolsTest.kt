package io.miro.shah.core.coach

import io.miro.shah.core.coach.config.Provider
import io.miro.shah.core.coach.grounding.EvidenceLedger
import io.miro.shah.core.coach.llm.ToolCall
import io.miro.shah.core.coach.ports.CoachPorts
import io.miro.shah.core.coach.ports.DueReview
import io.miro.shah.core.coach.ports.LearnedFact
import io.miro.shah.core.coach.ports.LearnedPattern
import io.miro.shah.core.coach.ports.LearningMemory
import io.miro.shah.core.coach.ports.PlayerModelView
import io.miro.shah.core.coach.tools.CoachToolbox
import io.miro.shah.core.coach.trust.DataSharing
import io.miro.shah.core.coach.trust.Minimizer
import io.miro.shah.core.coach.trust.SharingCategory
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.buildJsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.2 read-only learning-memory tools: player_model, due_reviews (consent = PROFILE, minimiser applied). */
class LearningToolsTest {
    private class Memory : LearningMemory {
        var limits = ArrayList<Int>()
        override suspend fun playerModel() = PlayerModelView(
            studiedGames = 42, patternGames = 30,
            weaknesses = listOf(LearnedPattern("HANGING_PIECE", 12, 9, "RISING", trained = true, mastered = false, cleanGames = 1, lastOutcome = "REPEATED")),
            mastered = listOf(LearnedPattern("MISSED_MATE", 3, 3, "GONE", trained = true, mastered = true, cleanGames = 6, lastOutcome = "AVOIDED")),
            facts = listOf(
                LearnedFact("accuracy.recent20", "71.5", "MEASURED", 1.0),
                LearnedFact("goal", "reach 1000 rapid; ask ShahTester's friend", "SELF_REPORTED", 1.0),
            ),
            dueReviews = 4,
        )

        override suspend fun dueReviews(limit: Int): List<DueReview> {
            limits += limit
            return listOf(
                DueReview("MOMENT", "HANGING_PIECE", null, fromOwnGame = true, overdueDays = 2, reps = 3, lapses = 1),
                DueReview("PUZZLE", "FORK", "00sHx", fromOwnGame = false, overdueDays = 0, reps = 1, lapses = 0),
            ).take(limit)
        }
    }

    private val ledger = EvidenceLedger()
    private fun call(box: CoachToolbox, name: String, args: JsonObject = JsonObject(emptyMap()), m: Minimizer? = null) =
        runBlocking { box.execute(ToolCall("c1", name, args), ledger, m) }

    @Test fun playerModelReportsWeaknessesMasteryFactsAndDue() {
        val box = CoachToolbox(CoachPorts(learning = Memory()))
        val r = call(box, "player_model")
        assertFalse(r.content, r.isError)
        val j = Json.parseToJsonElement(r.content).jsonObject
        assertEquals(42, j["studied_games"]!!.jsonPrimitive.int)
        val w = j["weaknesses"]!!.jsonArray.single().jsonObject
        assertEquals("hanging_piece", w["pattern"]!!.jsonPrimitive.content)
        assertEquals("rising", w["trend"]!!.jsonPrimitive.content)
        assertEquals("repeated", w["last_check_in_a_game"]!!.jsonPrimitive.content)
        assertEquals("missed_mate", j["mastered"]!!.jsonArray.single().jsonObject["pattern"]!!.jsonPrimitive.content)
        val facts = j["facts"]!!.jsonArray.map { it.jsonObject }
        assertEquals(listOf("measured", "self_reported"), facts.map { it["basis"]!!.jsonPrimitive.content })
        assertEquals(4, j["reviews_due"]!!.jsonPrimitive.int)
    }

    @Test fun dueReviewsHaveNoGameIdsAndRespectTheLimit() {
        val memory = Memory()
        val box = CoachToolbox(CoachPorts(learning = memory))
        val r = call(box, "due_reviews", buildJsonObject { put("limit", 1) })
        assertFalse(r.content, r.isError)
        val due = Json.parseToJsonElement(r.content).jsonObject["due"]!!.jsonArray.map { it.jsonObject }
        assertEquals(1, due.size)
        assertEquals("moment", due[0]["kind"]!!.jsonPrimitive.content)
        assertEquals("true", due[0]["from_student_game"].toString())
        assertFalse("no game ids toward the provider", r.content.contains("game_id") || r.content.contains("chesscom:"))
        assertEquals(listOf(1), memory.limits)
        assertTrue(call(box, "due_reviews", buildJsonObject { put("limit", 50) }).isError)
        // Default limit.
        call(box, "due_reviews")
        assertEquals(5, memory.limits.last())
    }

    @Test fun withoutPortTheToolsSayNotAvailable() {
        val box = CoachToolbox(CoachPorts())
        assertFalse("not offered without the port", box.specs.any { it.name == "player_model" || it.name == "due_reviews" })
        assertEquals(listOf("player_model", "due_reviews"),
            CoachToolbox(CoachPorts(learning = Memory())).specs.map { it.name }.filter { it == "player_model" || it == "due_reviews" })
        assertEquals("false", Json.parseToJsonElement(call(box, "player_model").content).jsonObject["available"].toString())
        assertEquals("false", Json.parseToJsonElement(call(box, "due_reviews").content).jsonObject["available"].toString())
    }

    @Test fun consentIsTheProfileSwitchAndTheMinimiserApplies() {
        assertEquals(SharingCategory.PROFILE, SharingCategory.forTool("player_model"))
        assertEquals(SharingCategory.PROFILE, SharingCategory.forTool("due_reviews"))
        val denied = CoachToolbox(CoachPorts(learning = Memory()), sharing = DataSharing(listOf(Provider.ANTHROPIC), gameHistory = true, profile = false))
        assertFalse(denied.specs.any { it.name == "player_model" || it.name == "due_reviews" })
        val refused = call(denied, "player_model")
        assertTrue(refused.isError)
        assertFalse(refused.content.contains("HANGING", ignoreCase = true))

        val allowed = CoachToolbox(CoachPorts(learning = Memory()), sharing = DataSharing(listOf(Provider.ANTHROPIC), profile = true))
        assertTrue(allowed.specs.any { it.name == "player_model" } && allowed.specs.any { it.name == "due_reviews" })
        val m = Minimizer(keepNames = false, ownNames = listOf("ShahTester"))
        val r = call(allowed, "player_model", m = m)
        assertFalse(r.content, r.isError)
        assertFalse("own name pseudonymised in free text", r.content.contains("ShahTester"))
        assertTrue(r.content.contains(Minimizer.STUDENT))
    }
}
