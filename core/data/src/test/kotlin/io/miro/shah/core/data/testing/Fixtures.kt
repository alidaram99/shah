package io.miro.shah.core.data.testing

import java.io.ByteArrayOutputStream
import java.util.zip.GZIPOutputStream
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/**
 * Synthetic test data only: invented players ("fixtureowner", "Rival"), invented uuids, textbook games.
 * No personal data (the real bundle is never read by tests).
 */
object Fixtures {
    const val OWNER = "fixtureowner"
    const val START = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"

    fun uuid(n: Int) = "aaaaaaaa-0000-4000-8000-%012d".format(n)

    /** Scholar's mate: 4.Qxf7# — Black's 3...Nf6?? allows mate in one. */
    val SCHOLAR_UCI = listOf("e2e4", "e7e5", "f1c4", "b8c6", "d1h5", "g8f6", "h5f7")

    fun scholarPgn(white: String = OWNER, black: String = "Rival", result: String = "1-0", movesResult: String = result) = """
        [Event "Live Chess"]
        [Site "Chess.com"]
        [Date "2026.11.30"]
        [White "$white"]
        [Black "$black"]
        [Result "$result"]
        [WhiteElo "700"]
        [BlackElo "690"]
        [TimeControl "600"]
        [ECO "C20"]
        [ECOUrl "https://www.chess.com/openings/Kings-Pawn-Opening-Wayward-Queen-Attack-2...Nc6"]
        [Termination "$white won by checkmate"]

        1. e4 {[%clk 0:09:58]} 1... e5 {[%clk 0:09:57]} 2. Bc4 {[%clk 0:09:50]} 2... Nc6 {[%clk 0:09:40]}
        3. Qh5 {[%clk 0:09:30]} 3... Nf6 {[%clk 0:09:00]} 4. Qxf7# {[%clk 0:09:20]} $movesResult
    """.trimIndent()

    fun gzip(text: String): ByteArray {
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { it.write(text.toByteArray(Charsets.UTF_8)) }
        return out.toByteArray()
    }

    private val ENGINE = buildJsonObject {
        put("engineId", "desktop/Stockfish 19/ffff/nn-test.nnue/4/256"); put("name", "Stockfish"); put("version", "19")
        put("device", "desktop"); put("binarySha256", "ffff"); put("nnue", "nn-test.nnue"); put("threads", 4); put("hashMb", 256)
        put("multipv", 1); put("nodesPerPosition", 1_000_000); put("msPerPosition", 6000); put("quality", "STANDARD")
        putJsonArray("configSamples") {}
    }

    fun bundle(
        games: List<JsonObject>,
        statsGames: Int = games.size,
        format: String = "shah.chesskey-import",
        version: Int = 1,
        trailingKey: Boolean = false,
    ): String = buildJsonObject {
        put("format", format)
        put("formatVersion", version)
        put("createdAt", "2026-12-05T22:53:05Z")
        putJsonObject("generator") { put("name", "shah/tools/chesskey-import"); put("version", "1.0.0") }
        putJsonObject("owner") { put("platform", "chess.com"); put("username", OWNER) }
        putJsonArray("sources") {
            add(buildJsonObject { put("id", "S1"); put("kind", "chesskey-archive-audit"); put("file", "audit.json") })
            add(buildJsonObject { put("id", "S2"); put("kind", "chesskey-room-db"); put("file", "chesskey.db") })
        }
        putJsonObject("engines") { put("E1", ENGINE) }
        putJsonObject("stats") { put("games", statsGames); put("unknownFutureField", "ignored") }
        putJsonObject("profile") {
            put("asOf", "2026-12-03T11:38:47Z")
            putJsonObject("computed") { put("analysedGames", games.size) }
            putJsonObject("chesskeyStatistics") { put("sourceId", "S1"); putJsonObject("windows") {} }
        }
        put("games", JsonArray(games))
        if (trailingKey) put("afterGames", "x")
    }.toString()

    /** An audit-style game: owner classifications only, no PGN (FORMAT §4 `classifications`). */
    fun classificationGame(
        n: Int,
        ownerColor: String = "white",
        evidence: String = "ev-$n",
        endTimeMs: Long = 1_796_000_000_000L + n * 60_000L,
        moves: List<Triple<Int, String, String>> = defaultOwnerMoves(ownerColor),
        accuracy: Double = 71.5,
        pgn: String? = null,
        classification: String? = null,
    ): JsonObject = buildJsonObject {
        put("key", "chesscom:${uuid(n)}")
        putJsonObject("chesscom") { put("uuid", uuid(n)); put("url", JsonNull); put("kind", JsonNull); put("numericId", JsonNull) }
        putJsonObject("chesskey") { put("gameId", "g-$n"); put("revision", "rev-$n"); put("origin", "CHESSCOM") }
        putJsonArray("sourceIds") { add(JsonPrimitive("S1")) }
        put("ownerColor", ownerColor)
        put("endTimeMs", endTimeMs)
        put("endTime", JsonNull)
        put("rated", true)
        for (k in listOf("timeClass", "timeControl", "white", "black", "result", "termination", "startFen", "plies")) put(k, JsonNull)
        put("pgn", pgn?.let(::JsonPrimitive) ?: JsonNull)
        putJsonObject("analysis") {
            put("level", "classifications"); put("engineRef", "E1"); put("pass", "STANDARD"); put("classifier", "ck-class-7")
            put("accuracyVersion", "ck-acc-4"); put("knowledgeVersion", "review-7/cie-1.3"); put("evidenceKey", evidence)
            put("publishedAt", "2026-11-30T00:53:21Z")
            putJsonObject("accuracy") { put("white", if (ownerColor == "white") JsonPrimitive(accuracy) else JsonNull); put("black", if (ownerColor == "black") JsonPrimitive(accuracy) else JsonNull); put("owner", accuracy) }
            put("phaseAccuracy", JsonNull); put("winGraph", JsonNull); put("humanEligible", false); put("searchStats", JsonNull)
            putJsonArray("moves") {
                for ((ply, cls, state) in moves) add(buildJsonObject {
                    put("ply", ply); put("side", if (ply % 2 == 1) "white" else "black"); put("owner", true)
                    put("classification", classification ?: cls); put("state", state)
                })
            }
            putJsonArray("moments") {}
            putJsonObject("ownerFindings") {}
        }
    }

    fun defaultOwnerMoves(color: String): List<Triple<Int, String, String>> =
        if (color == "white") listOf(Triple(1, "BOOK", "VERIFIED"), Triple(3, "BEST", "VERIFIED"), Triple(5, "MISTAKE", "VERIFIED"), Triple(7, "BEST", "FORCED"))
        else listOf(Triple(2, "BOOK", "VERIFIED"), Triple(4, "GOOD", "VERIFIED"), Triple(6, "BLUNDER", "VERIFIED"))

    /** A Room-DB-style game with every move, evals, lines and a moment (FORMAT §4 `full`). */
    fun fullGame(n: Int, uci: List<String> = SCHOLAR_UCI, pgn: String? = scholarPgn(), evidence: String = "full-ev-$n"): JsonObject = buildJsonObject {
        put("key", "chesscom:${uuid(n)}")
        putJsonObject("chesscom") { put("uuid", uuid(n)); put("url", "https://www.chess.com/game/live/12345$n"); put("kind", "live"); put("numericId", "12345$n") }
        putJsonObject("chesskey") { put("gameId", "g-$n"); put("revision", "rev-$n"); put("origin", "CHESSCOM") }
        putJsonArray("sourceIds") { add(JsonPrimitive("S2")) }
        put("ownerColor", "white"); put("endTimeMs", 1_796_000_000_000L + n); put("endTime", "2026-11-30T00:53:20Z"); put("rated", true)
        put("timeClass", "rapid"); put("timeControl", "600")
        putJsonObject("white") { put("name", OWNER); put("rating", 700) }
        putJsonObject("black") { put("name", "Rival"); put("rating", 690) }
        put("result", "1-0"); put("termination", JsonNull); put("startFen", START); put("plies", uci.size)
        put("pgn", pgn?.let(::JsonPrimitive) ?: JsonNull)
        putJsonObject("analysis") {
            put("level", "full"); put("engineRef", "E1"); put("pass", "DEEP"); put("classifier", "ck-class-7")
            put("accuracyVersion", "ck-acc-4"); put("knowledgeVersion", "review-7/cie-1.3"); put("evidenceKey", evidence)
            put("publishedAt", "2026-11-30T00:53:21Z")
            putJsonObject("accuracy") { put("white", 90.0); put("black", 40.0); put("owner", 90.0) }
            put("phaseAccuracy", buildJsonObject { putJsonObject("WHITE") { put("OPENING", 90.0); put("MIDDLEGAME", JsonNull); put("ENDGAME", JsonNull) } })
            put("winGraph", buildJsonArray { repeat(uci.size + 1) { add(JsonPrimitive(50)) } })
            put("humanEligible", false); put("searchStats", JsonNull)
            putJsonArray("moves") {
                uci.forEachIndexed { i, u ->
                    val ply = i + 1
                    add(buildJsonObject {
                        put("ply", ply); put("side", if (ply % 2 == 1) "white" else "black"); put("owner", ply % 2 == 1)
                        put("uci", u); put("san", JsonNull); put("fenBefore", if (ply == 1) START else null as String?)
                        put("classification", if (ply == 6) "BLUNDER" else "BEST"); put("state", "VERIFIED"); put("previousClassification", JsonNull)
                        put("winBefore", 50); put("winAfter", if (ply == 6) 0 else 50); put("loss", if (ply == 6) 50 else 0); put("accuracy", 99)
                        put("bestUci", u)
                        putJsonObject("evalBefore") { put("cp", 30) }
                        putJsonObject("evalAfter") { if (ply == 6) put("mate", 1) else put("cp", 30) }
                        put("playedRank", 1); put("evalSource", "root"); put("depth", 20); put("nodes", 1)
                        putJsonArray("lines") {
                            add(buildJsonObject {
                                put("rank", 1); put("depth", 20); putJsonObject("score") { put("cp", 30) }; put("bound", "EXACT")
                                putJsonArray("pv") { add(JsonPrimitive(u)) }; put("wdl", JsonNull)
                            })
                        }
                        putJsonArray("themes") { if (ply == 6) add(JsonPrimitive("ALLOWED_MATE")) }
                        put("phase", "opening"); put("opening", "King's Pawn Game"); put("clockMsAfter", 598000); put("spentMs", 1200)
                    })
                }
            }
            putJsonArray("moments") {
                add(buildJsonObject { put("ply", 6); put("kind", "critical"); put("source", "review") })
                add(buildJsonObject {
                    put("ply", 5); put("kind", "exercise"); put("source", "exercise"); put("theme", "MISSED_MATE"); put("classification", "MISTAKE")
                    put("fen", "r1bqkbnr/pppp1ppp/2n5/4p3/2B1P3/8/PPPP1PPP/RNBQK1NR w KQkq - 2 3")
                    put("playedUci", "d1h5"); putJsonArray("solutions") { add(JsonPrimitive("d1h5")) }; putJsonArray("secondSolutions") {}
                    putJsonArray("line") { add(JsonPrimitive("d1h5")) }; put("state", "ACTIVE")
                })
            }
            putJsonObject("ownerFindings") { put("fork", 2) }
        }
    }

    fun JsonObject.with(key: String, value: JsonElement): JsonObject = JsonObject(this + (key to value))
}
