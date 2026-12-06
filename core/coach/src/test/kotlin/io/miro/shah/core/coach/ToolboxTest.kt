package io.miro.shah.core.coach

import io.miro.shah.core.chess.Position
import io.miro.shah.core.coach.grounding.EvidenceLedger
import io.miro.shah.core.coach.llm.ToolCall
import io.miro.shah.core.coach.llm.ToolResult
import io.miro.shah.core.coach.ports.CoachPorts
import io.miro.shah.core.coach.tools.CoachToolbox
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolboxTest {
    private val engine = FakeEngine(Fixtures.engineAnswers)
    private val puzzles = Fixtures.Puzzles()
    private val openings = Fixtures.Openings()
    private val toolbox = CoachToolbox(Fixtures.ports(engine, puzzles, openings))
    private val ledger = EvidenceLedger()

    private fun run(name: String, args: JsonObject = obj { }): ToolResult = runBlocking { toolbox.execute(ToolCall("c1", name, args), ledger) }
    private fun json(r: ToolResult) = Json.parseToJsonElement(r.content).jsonObject

    @Test fun specs_areValidObjectSchemas() {
        assertEquals(listOf("analyse_position", "explain_move", "get_game", "list_recent_games", "get_key_moments", "get_profile",
            "opening_stats", "find_puzzles"), toolbox.specs.map { it.name })
        toolbox.specs.forEach { s ->
            assertEquals("object", s.schema["type"]!!.jsonPrimitive.content)
            assertEquals("false", s.schema["additionalProperties"].toString())
            assertTrue(s.description.length > 30)
        }
    }

    @Test fun analysePosition_engineLinesInSan_registeredInLedger() {
        val r = run("analyse_position", obj { put("fen", Fixtures.AFTER_NF3.fen); put("lines", 2) })
        assertFalse(r.content, r.isError)
        val j = json(r)
        assertEquals("black", j["side_to_move"]!!.jsonPrimitive.content)
        val lines = j["lines"]!!.jsonArray.map { it.jsonObject }
        assertEquals("2... Nc6 3. Bb5 a6", lines[0]["moves"]!!.jsonPrimitive.content)
        assertEquals("+0.3", lines[0]["eval"]!!.jsonPrimitive.content)
        assertEquals("+0.5", lines[1]["eval"]!!.jsonPrimitive.content)
        assertTrue(j["verdict"]!!.jsonPrimitive.content.isNotBlank())
        assertTrue(ledger.knowsPawns(0.34) && ledger.knowsPawns(0.45))
        assertTrue(ledger.backs(Fixtures.AFTER_NF3, listOf("b8c6", "f1b5", "a7a6")))
        assertTrue(ledger.positions().any { it.fen == Fixtures.AFTER_NF3.fen })
    }

    @Test fun analysePosition_errorsAndTerminal() {
        assertTrue(run("analyse_position", obj { put("fen", "not a fen") }).isError)
        assertTrue(run("analyse_position", obj { put("fen", Fixtures.AFTER_NF3.fen); put("lines", 9) }).isError)
        assertTrue(run("analyse_position", obj { }).isError)
        val noEngine = CoachToolbox(CoachPorts())
        val r = runBlocking { noEngine.execute(ToolCall("c", "analyse_position", obj { put("fen", Fixtures.AFTER_NF3.fen) }), ledger) }
        assertTrue(r.isError); assertTrue(r.content.contains("engine is not available"))
        // Checkmate is known from the rules: no engine needed.
        val mated = Position.START.playSan("f3").playSan("e5").playSan("g4").playSan("Qh4#")
        val t = runBlocking { noEngine.execute(ToolCall("c", "analyse_position", obj { put("fen", mated.fen) }), ledger) }
        assertEquals("checkmate", json(t)["game_over"]!!.jsonPrimitive.content)
        assertTrue(run("no_such_tool").isError)
    }

    @Test fun explainMove_blunderWithVerifiedFacts() {
        val r = run("explain_move", obj { put("fen", Fixtures.AFTER_NF3.fen); put("move", "Qh4") })
        assertFalse(r.content, r.isError)
        val j = json(r)
        assertEquals("2... Qh4", j["move"]!!.jsonPrimitive.content)
        assertEquals("blunder", j["class"]!!.jsonPrimitive.content)
        assertEquals("true", j["engine_checked"].toString())
        val facts = j["facts"]!!.jsonArray.map { it.jsonObject }
        val hanging = facts.first { it["type"]!!.jsonPrimitive.content == "hanging_piece" }
        assertEquals("3. Nxh4", hanging["capture"]!!.jsonPrimitive.content)
        assertTrue(j["plain_explanation"]!!.jsonPrimitive.content.contains("Nxh4"))
        assertTrue(ledger.knowsMaterial(9))
        assertTrue(ledger.backs(Fixtures.AFTER_QH4, listOf("f3h4")))
        // UCI works too; illegal moves are refused.
        assertFalse(run("explain_move", obj { put("fen", Fixtures.AFTER_NF3.fen); put("move", "d8h4") }).isError)
        val bad = run("explain_move", obj { put("fen", Fixtures.AFTER_NF3.fen); put("move", "Qxh7") })
        assertTrue(bad.isError); assertTrue(bad.content.contains("illegal move"))
    }

    @Test fun explainMove_withoutEngine_hasNoClassAndSaysSo() = runBlocking {
        val tb = CoachToolbox(CoachPorts())
        val j = json(tb.execute(ToolCall("c", "explain_move", obj { put("fen", Fixtures.AFTER_NF3.fen); put("move", "Qh4") }), ledger))
        assertEquals("false", j["engine_checked"].toString())
        assertFalse("class" in j)
        assertTrue(j["facts"]!!.jsonArray.isNotEmpty())
        assertTrue(j["note"]!!.jsonPrimitive.content.contains("No engine"))
    }

    @Test fun games_listGetKeyMoments() {
        val list = json(run("list_recent_games")).getValue("games").jsonArray.map { it.jsonObject }
        assertEquals("g1", list.single()["id"]!!.jsonPrimitive.content)
        assertEquals("loss", list.single()["student_result"]!!.jsonPrimitive.content)
        val g = json(run("get_game", obj { put("game_id", "g1") }))
        assertEquals("1. e4 e5 2. Nf3 Qh4 3. Nxh4", g["moves"]!!.jsonPrimitive.content)
        val errors = g["errors"]!!.jsonArray.map { it.jsonObject }
        assertEquals("2... Qh4", errors.single { it["side"]!!.jsonPrimitive.content == "black" }["move"]!!.jsonPrimitive.content)
        assertTrue("every game position is known", Fixtures.qh4Game.positions().all { p -> ledger.positions().any { it.fen == p.fen } })
        val km = json(run("get_key_moments", obj { put("game_id", "g1") }))["moments"]!!.jsonArray.map { it.jsonObject }
        val m = km.first { it["by"]!!.jsonPrimitive.content == "student" }
        assertEquals("blunder", m["kind"]!!.jsonPrimitive.content)
        assertEquals(Fixtures.AFTER_NF3.fen, m["fen_before"]!!.jsonPrimitive.content)
        assertTrue(m["plain_explanation"]!!.jsonPrimitive.content.contains("your queen on h4"))
        assertTrue(run("get_game", obj { put("game_id", "nope") }).isError)
        assertTrue(runBlocking { CoachToolbox(CoachPorts()).execute(ToolCall("c", "list_recent_games", obj { }), ledger) }.isError)
    }

    @Test fun profile_openings_puzzles() {
        val p = json(run("get_profile"))
        assertEquals("20", p["games_analysed"].toString())
        assertEquals("hanging_piece", p["frequent_problems"]!!.jsonArray[0].jsonObject["theme"]!!.jsonPrimitive.content)
        assertTrue(ledger.knowsPercent(71.0))

        val o = json(run("opening_stats", obj { put("fen", Fixtures.AFTER_NF3.fen) }))
        assertEquals(Fixtures.AFTER_NF3.fen to 1050, openings.asked.single())
        val moves = o["moves"]!!.jsonArray.map { it.jsonObject["move"]!!.jsonPrimitive.content }
        assertEquals("illegal explorer move dropped", listOf("Nc6", "d6"), moves)
        assertTrue(ledger.knowsPercent(60.0) && ledger.knowsPercent(52.1))

        val z = json(run("find_puzzles", obj { put("theme", "fork"); put("count", 2) }))
        assertEquals(2, z["puzzles"]!!.jsonArray.size)
        assertEquals(Triple("fork", 950, 2), puzzles.asked.single())
        assertFalse("solutions are not given to the model", z.toString().contains("solution"))
        assertTrue(run("find_puzzles", obj { put("theme", "not-a-theme") }).isError)
        assertTrue(run("find_puzzles", obj { put("theme", "fork"); put("count", "many") }).isError)
    }
}
