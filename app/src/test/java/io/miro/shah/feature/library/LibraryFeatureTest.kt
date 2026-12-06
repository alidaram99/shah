package io.miro.shah.feature.library

import io.miro.shah.core.chess.Outcome
import io.miro.shah.core.chess.Position
import io.miro.shah.core.data.db.GameOrigin
import io.miro.shah.core.data.library.DeclaredSource
import io.miro.shah.core.data.library.PgnEncoding
import io.miro.shah.core.data.library.PgnImportReport
import io.miro.shah.core.data.library.PgnClassifier
import io.miro.shah.core.data.library.PgnPreview
import io.miro.shah.core.data.sync.SyncReport
import io.miro.shah.navigation.ShellRoutes
import java.io.ByteArrayInputStream
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FenInputTest {
    @Test fun legalPositionsOpen() {
        val start = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"
        assertEquals(FenCheck.Ok(start), FenInput.check("  $start  "))
        // Board + side only: castling, en passant and counters default.
        assertTrue(FenInput.check("6k1/5ppp/8/8/8/8/5PPP/R5K1 w") is FenCheck.Ok)
        assertTrue(FenInput.check("6k1/5ppp/8/8/8/8/5PPP/R5K1 b -") is FenCheck.Ok)
    }

    @Test fun everyProblemHasItsOwnReason() {
        fun problem(fen: String) = (FenInput.check(fen) as FenCheck.Invalid).problem
        assertEquals(FenProblem.EMPTY, problem("   "))
        assertEquals(FenProblem.FIELDS, problem("8/8/8/8/8/8/8/8"))
        assertEquals(FenProblem.BOARD, problem("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP w KQkq - 0 1"))
        assertEquals(FenProblem.BOARD, problem("rnbqkbnx/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"))
        assertEquals(FenProblem.SIDE, problem("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR x KQkq - 0 1"))
        assertEquals(FenProblem.KINGS, problem("rnbq1bnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQ - 0 1"))
        assertEquals(FenProblem.PAWNS, problem("rnbqkbnP/pppppppp/8/8/8/8/PPPPPPP1/RNBQKBNR w KQq - 0 1"))
        assertEquals(FenProblem.MATERIAL, problem("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1".replace("8/8/8/8", "QQQQ4/8/8/8")))
        assertEquals(FenProblem.CASTLING, problem("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQ1BNR w KQkq - 0 1".replace("RNBQ1BNR", "RNBQKBN1")))
        assertEquals(FenProblem.EN_PASSANT, problem("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq e3 0 1"))
        assertEquals(FenProblem.COUNTERS, problem("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - x 1"))
        assertEquals(FenProblem.CHECK, problem("4k3/8/8/8/8/8/4R3/4K3 w - - 0 1")) // Black, not to move, is in check
    }

    @Test fun positionOfAGameInProgressIsRefused() {
        val live = "r1bqkbnr/pppp1ppp/2n5/4p3/4P3/5N2/PPPP1PPP/RNBQKB1R w KQkq - 2 3"
        assertEquals(FenCheck.Invalid(FenProblem.IN_PROGRESS), FenInput.check(live, listOf("r1bqkbnr/pppp1ppp/2n5/4p3/4P3/5N2/PPPP1PPP/RNBQKB1R w KQkq - 5 9")))
        assertTrue(FenInput.check(live, listOf("r1bqkbnr/pppp1ppp/2n5/4p3/4P3/5N2/PPPP1PPP/RNBQKB1R b KQkq - 2 3")) is FenCheck.Ok)
    }
}

class AnalysisBoardViewModelTest {
    private val scope = CoroutineScope(Dispatchers.Unconfined)

    @Test fun movesBranchAndStepWithoutAnEngine() {
        val vm = AnalysisBoardViewModel(Position.START_FEN, engine = null, scope = scope)
        vm.move("e2e4"); vm.move("e7e5"); vm.move("g1f3")
        assertEquals(3, vm.state.value.index)
        vm.move("e1e3") // illegal: ignored
        assertEquals(3, vm.state.value.moves.size)
        vm.back(); vm.back()
        assertEquals("e2e4", vm.state.value.lastMove?.uci)
        vm.move("c7c5") // a new line replaces what followed
        assertEquals(listOf("e2e4", "c7c5"), vm.state.value.moves)
        vm.goTo(0)
        assertNull(vm.state.value.lastMove)
        vm.forward()
        assertEquals(1, vm.state.value.index)
    }

    @Test fun blackToMoveStartsFlippedAndMateIsTerminal() {
        val vm = AnalysisBoardViewModel("rnb1kbnr/pppp1ppp/8/4p3/6Pq/5P2/PPPPP2P/RNBQKBNR w KQkq - 1 3", engine = null, scope = scope)
        assertEquals(Outcome.CHECKMATE, vm.state.value.outcome)
        assertFalse(vm.state.value.flipped)
        val black = AnalysisBoardViewModel("rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq - 0 1", engine = null, scope = scope)
        assertTrue(black.state.value.flipped)
    }
}

class PgnImportViewModelTest {
    private val game = """
        [White "fixtureowner"]
        [Black "Rival"]
        [Result "1-0"]

        1. e4 e5 2. Qh5 Nc6 3. Bc4 Nf6 4. Qxf7# 1-0
    """.trimIndent()

    private class FakePorts(val ongoing: Set<String> = emptySet()) : PgnImportPorts {

        var imported: List<Any?>? = null
        var after: Pair<PgnImportReport, String>? = null
        override suspend fun ownerNames() = setOf("fixtureowner")
        override suspend fun ongoingLinks() = ongoing
        override fun preview(text: String, ongoing: Set<String>): PgnPreview = PgnClassifier.preview(text, ongoing)
        override suspend fun import(text: String, bytes: ByteArray?, encoding: PgnEncoding?, origin: String, name: String?, declared: String, owners: Set<String>, ongoing: Set<String>): PgnImportReport {
            imported = listOf(text, bytes?.size, encoding, origin, name, declared, owners, ongoing)
            return PgnImportReport(PgnImportReport.Status.OK, added = 1, total = 1, firstKey = "pgn:x")
        }
        override suspend fun afterImport(report: PgnImportReport, declared: String) { after = report to declared }
    }

    private fun vm(ports: PgnImportPorts) = PgnImportViewModel(ports, CoroutineScope(Dispatchers.Unconfined), Dispatchers.Unconfined)

    @Test fun pastedTextNeedsADeclarationThenImports() {
        val ports = FakePorts()
        val vm = vm(ports)
        vm.setPasteText(game.replace("fixtureowner", "Someone"))
        vm.readPaste()
        val preview = vm.state.value.stage as PgnImportStage.Preview
        assertEquals(1, preview.preview.games)
        assertNull(vm.state.value.declared) // not the user's name: no guess
        assertFalse(vm.state.value.canImport)
        vm.import() // ignored without a declaration
        assertNull(ports.imported)
        vm.declare(DeclaredSource.PUBLISHED)
        vm.import()
        val done = vm.state.value.stage as PgnImportStage.Done
        assertEquals(1, done.report.added)
        assertEquals(GameOrigin.PGN_PASTE, ports.imported!![3])
        assertEquals(DeclaredSource.PUBLISHED, ports.imported!![5])
        assertEquals(DeclaredSource.PUBLISHED, ports.after!!.second)
    }

    @Test fun ownNameSuggestsOwnGamesAndFilesKeepTheirEncoding() {
        val ports = FakePorts()
        val vm = vm(ports)
        val bytes = game.replace("Rival", "Müller").toByteArray(Charsets.ISO_8859_1)
        vm.accept(IncomingPgn.File(bytes, "old.pgn"))
        val p = vm.state.value.stage as PgnImportStage.Preview
        assertEquals(PgnEncoding.WINDOWS_1252, p.encoding)
        assertFalse(p.encodingConfident)
        assertTrue("Müller" in p.sampleNames)
        assertEquals(DeclaredSource.OWN, vm.state.value.declared)
        vm.chooseEncoding(PgnEncoding.LATIN_1)
        assertEquals(PgnEncoding.LATIN_1, (vm.state.value.stage as PgnImportStage.Preview).encoding)
        vm.import()
        assertEquals(GameOrigin.PGN_FILE, ports.imported!![3]); assertEquals("old.pgn", ports.imported!![4]); assertEquals(bytes.size, ports.imported!![1])
    }

    @Test fun refusalsAndFailuresAreReported() {
        val vm = vm(FakePorts())
        vm.setPasteText(game.replace("1-0", "*"))
        vm.readPaste()
        val p = vm.state.value.stage as PgnImportStage.Preview
        assertEquals(0, p.preview.games); assertEquals(1, p.preview.unfinished)
        assertFalse(vm.state.value.canImport)
        vm.restart()
        vm.readPaste()
        assertEquals(PgnImportStage.Failed(PgnImportStage.Failed.Reason.EMPTY), vm.state.value.stage)
        vm.accept(IncomingPgn.Unreadable(tooLarge = true))
        assertEquals(PgnImportStage.Failed(PgnImportStage.Failed.Reason.TOO_LARGE), vm.state.value.stage)
        vm.accept(IncomingPgn.Text("hello, no chess here"))
        // Not PGN: nothing can be added (shown as an unreadable record or as "no games").
        val stage = vm.state.value.stage
        assertTrue(stage is PgnImportStage.Failed || (stage is PgnImportStage.Preview && stage.preview.games == 0))
        assertFalse(vm.state.value.canImport)
    }

    @Test fun readCappedStopsAtTheLimit() {
        assertEquals(5, PgnIntents.readCapped(ByteArrayInputStream(ByteArray(5)), 5)!!.size)
        assertNull(PgnIntents.readCapped(ByteArrayInputStream(ByteArray(6)), 5))
    }

    @Test fun importLinkOpensTheImportScreen() {
        assertEquals("library/import?mode=shared", ShellRoutes.externalRoute(PgnIntents.IMPORT_LINK))
        assertEquals("library/import?mode=file", ShellRoutes.pgnImport("file"))
        assertTrue(ShellRoutes.board(Position.START_FEN).startsWith("board/rnbqkbnr%2F"))
    }
}

class LibraryViewModelTest {
    private class FakePorts : LibraryPorts {
        val user = MutableStateFlow<String?>("fixtureowner")
        val classes = MutableStateFlow(setOf("rapid", "blitz", "bullet", "daily"))
        var disconnectedWith: Boolean? = null
        var auto: Boolean? = null
        override fun username() = user
        override fun autoSync() = flowOf(true)
        override fun timeClasses() = classes
        override fun lastSync() = flowOf<Long?>(null)
        override suspend fun syncNow(onProgress: (Int, Int) -> Unit): SyncReport { onProgress(1, 2); return SyncReport(SyncReport.Status.OK, newGames = 3) }
        override suspend fun setAutoSync(enabled: Boolean) { auto = enabled }
        override suspend fun setTimeClasses(classes: Set<String>) { this.classes.value = classes }
        override suspend fun disconnect(keepGames: Boolean): Int { disconnectedWith = keepGames; user.value = null; return if (keepGames) 0 else 4 }
        override suspend fun example() = "example:legal-1750"
        override suspend fun ongoingFens() = listOf("4k3/8/8/8/8/8/8/4K2R w K - 0 1")
    }

    private val scope = CoroutineScope(Dispatchers.Unconfined)

    @Test fun syncTimeClassesAndDisconnect() {
        val ports = FakePorts()
        val vm = LibraryViewModel(ports, scope)
        vm.syncNow()
        assertEquals(3, vm.state.value.lastReport!!.newGames)
        assertFalse(vm.state.value.syncing)
        listOf("rapid", "blitz", "bullet").forEach(vm::toggleTimeClass)
        assertEquals(setOf("daily"), ports.classes.value)
        vm.toggleTimeClass("daily") // the last class stays
        assertEquals(setOf("daily"), ports.classes.value)
        vm.setAutoSync(false)
        assertEquals(false, ports.auto)
        vm.disconnect(keepGames = false)
        assertEquals(false, ports.disconnectedWith)
        assertEquals(4, vm.state.value.disconnected)
        assertNull(vm.state.value.username)
        vm.syncNow() // nothing to sync once disconnected
        assertNull(vm.state.value.lastReport)
    }

    @Test fun fenAndExample() {
        val vm = LibraryViewModel(FakePorts(), scope)
        var opened: String? = null
        vm.setFen("not a fen")
        vm.openFen { opened = it }
        assertNull(opened); assertEquals(FenProblem.BOARD, vm.state.value.fenProblem) // three words read as board + side + castling
        vm.setFen("4k3/8/8/8/8/8/8/4K2R w K - 0 1")
        vm.openFen { opened = it }
        assertNull(opened); assertEquals(FenProblem.IN_PROGRESS, vm.state.value.fenProblem)
        vm.setFen("4k3/8/8/8/8/8/8/R3K3 w Q - 0 1")
        vm.openFen { opened = it }
        assertEquals("4k3/8/8/8/8/8/8/R3K3 w Q - 0 1", opened)
        var example: String? = null
        vm.openExample { example = it }
        assertEquals("example:legal-1750", example)
    }
}
