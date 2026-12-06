package io.miro.shah.feature.session

import io.miro.shah.core.data.ShahData
import io.miro.shah.core.data.db.GameOrigin
import io.miro.shah.core.data.library.DeclaredSource

/**
 * Debug builds only (reached from the hub's debug menu): gives an empty install something to train on, for the
 * emulator walkthrough. Imports four short games of "Ali" with clear mistakes as his own PGN games, analyses them on
 * the phone, adds three bundled puzzles as due review positions and re-plans today. Never called in release.
 */
object SessionDemoSeed {
    private val PGN = """
        [Event "Rapid"] [White "Ali"] [Black "Rival One"] [Result "0-1"] [Date "2026.12.05"] [TimeControl "600+5"]
        1. e4 e5 2. Nf3 Nc6 3. Bc4 Nd4 4. Nxe5 Qg5 5. Nxf7 Qxg2 6. Rf1 Qxe4+ 7. Be2 Nf3# 0-1

        [Event "Rapid"] [White "Rival Two"] [Black "Ali"] [Result "1-0"] [Date "2026.12.04"] [TimeControl "600+5"]
        1. e4 e5 2. Bc4 Nc6 3. Qh5 Nf6 4. Qxf7# 1-0

        [Event "Rapid"] [White "Rival Three"] [Black "Ali"] [Result "1-0"] [Date "2026.12.03"] [TimeControl "600+5"]
        1. e4 e5 2. Nf3 d6 3. Bc4 Bg4 4. Nc3 g6 5. Nxe5 Bxd1 6. Bxf7+ Ke7 7. Nd5# 1-0

        [Event "Rapid"] [White "Ali"] [Black "Rival Four"] [Result "0-1"] [Date "2026.12.02"] [TimeControl "600+5"]
        1. e4 d5 2. Bc4 dxc4 3. Nf3 Nf6 4. Nc3 e6 5. O-O Be7 6. d3 cxd3 7. Qxd3 Qxd3 8. cxd3 O-O 0-1
    """.trimIndent().replace("] [", "]\n[")

    suspend fun seed(data: ShahData): String {
        val report = data.pgnImporter.import(PGN, null, null, GameOrigin.PGN_PASTE, "demo", DeclaredSource.OWN, setOf("Ali"))
        val run = data.analysisPipeline().runPending(maxGames = 6)
        runCatching { data.learningLoop.catchUp() }
        runCatching { data.playerModel.rebuild() }
        val puzzles = data.puzzles.byRating(600, 1200, 3)
        puzzles.forEach { data.reviews.ensurePuzzleCard(it.id, "FORK") }
        data.sessions.replan()
        return "added ${report.added}, analysed $run, review puzzles ${puzzles.size}"
    }
}
