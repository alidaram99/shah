package io.miro.shah.feature.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.miro.shah.core.data.Keys
import io.miro.shah.core.data.ShahData
import io.miro.shah.core.data.analysis.AnalysisScheduler
import io.miro.shah.core.data.db.GameOrigin
import io.miro.shah.core.data.library.DeclaredSource
import io.miro.shah.core.data.library.PgnDecoder
import io.miro.shah.core.data.library.PgnEncoding
import io.miro.shah.core.data.library.PgnImportReport
import io.miro.shah.core.data.library.PgnPreview
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What the import screen needs from the app (`:core:data` in production, fakes in tests). */
interface PgnImportPorts {
    /** The user's known handles (linked Chess.com name, chesskey owner) to find their side. */
    suspend fun ownerNames(): Set<String>
    /** Links of the user's Chess.com games still being played (fair play); empty when unknown. */
    suspend fun ongoingLinks(): Set<String>
    fun preview(text: String, ongoing: Set<String>): PgnPreview
    suspend fun import(
        text: String, bytes: ByteArray?, encoding: PgnEncoding?, origin: String, name: String?, declared: String,
        owners: Set<String>, ongoing: Set<String>,
    ): PgnImportReport
    /** Background analysis of the newly added own games, when the user allows it (E7). */
    suspend fun afterImport(report: PgnImportReport, declared: String)
}

sealed interface PgnImportStage {
    /** Paste box (or waiting for a shared file). */
    data object Input : PgnImportStage
    data object Reading : PgnImportStage
    data class Preview(
        val preview: PgnPreview,
        /** Encoding used for a file (null for pasted text). */
        val encoding: PgnEncoding?,
        /** False when the encoding was guessed: the chooser is shown up front. */
        val encodingConfident: Boolean,
        /** Names in the first games, to check the encoding at a glance. */
        val sampleNames: List<String>,
    ) : PgnImportStage
    data object Importing : PgnImportStage
    data class Done(val report: PgnImportReport) : PgnImportStage
    data class Failed(val reason: Reason) : PgnImportStage {
        enum class Reason { EMPTY, TOO_LARGE, UNREADABLE_FILE, NO_GAMES, ERROR }
    }
}

data class PgnImportState(
    val stage: PgnImportStage = PgnImportStage.Input,
    val pasteText: String = "",
    /** F18: where the games come from; asked once per import, required before importing. */
    val declared: String? = null,
    val fileName: String? = null,
) {
    val canImport: Boolean get() = stage is PgnImportStage.Preview && (stage.preview.games > 0) && declared != null
}

/**
 * PGN import (C2–C4, C6–C8, F18): decode (with an encoding chooser), preview what will be imported and refused,
 * ask where the games come from, import, report. A shared or opened file (A5) arrives through [IncomingImports].
 */
class PgnImportViewModel(
    private val ports: PgnImportPorts,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
    private val work: kotlinx.coroutines.CoroutineDispatcher = Dispatchers.Default,
) : ViewModel(scope) {
    private val _state = MutableStateFlow(PgnImportState())
    val state: StateFlow<PgnImportState> = _state.asStateFlow()

    private var bytes: ByteArray? = null
    private var text: String = ""
    private var ongoing: Set<String> = emptySet()
    private var owners: Set<String> = emptySet()

    /** Owner names and games in progress, loaded once; preview and import wait for it (fair-play check). */
    private val lookup = viewModelScope.launch {
        owners = runCatching { ports.ownerNames() }.getOrDefault(emptySet())
        ongoing = runCatching { ports.ongoingLinks() }.getOrDefault(emptySet())
    }

    /** A file, shared text or the result of the file picker. */
    fun accept(incoming: IncomingPgn) {
        when (incoming) {
            is IncomingPgn.File -> {
                bytes = incoming.bytes
                _state.update { it.copy(fileName = incoming.name) }
                decode(null)
            }
            is IncomingPgn.Text -> {
                bytes = null
                _state.update { it.copy(pasteText = incoming.text, fileName = null) }
                readPaste()
            }
            is IncomingPgn.Unreadable -> _state.update {
                it.copy(stage = PgnImportStage.Failed(if (incoming.tooLarge) PgnImportStage.Failed.Reason.TOO_LARGE else PgnImportStage.Failed.Reason.UNREADABLE_FILE))
            }
        }
    }

    fun setPasteText(value: String) = _state.update { it.copy(pasteText = value) }

    fun readPaste() {
        val t = state.value.pasteText
        if (t.isBlank()) { _state.update { it.copy(stage = PgnImportStage.Failed(PgnImportStage.Failed.Reason.EMPTY)) }; return }
        bytes = null
        classify(t, encoding = null, confident = true)
    }

    /** C4 chooser: read the file again with another encoding. */
    fun chooseEncoding(encoding: PgnEncoding) {
        if (bytes == null) return
        decode(encoding)
    }

    fun declare(source: String) {
        require(source in DeclaredSource.all)
        _state.update { it.copy(declared = source) }
    }

    /** Back to the paste box (or a new file). */
    fun restart() {
        bytes = null; text = ""
        _state.value = PgnImportState()
    }

    private fun decode(forced: PgnEncoding?) {
        val b = bytes ?: return
        if (b.size > PgnDecoder.MAX_BYTES) { _state.update { it.copy(stage = PgnImportStage.Failed(PgnImportStage.Failed.Reason.TOO_LARGE)) }; return }
        _state.update { it.copy(stage = PgnImportStage.Reading) }
        viewModelScope.launch {
            val decoded = withContext(work) { PgnDecoder.decode(b, forced) }
            classify(decoded.text, decoded.encoding, decoded.confident || forced != null)
        }
    }

    private fun classify(t: String, encoding: PgnEncoding?, confident: Boolean) {
        text = t
        _state.update { it.copy(stage = PgnImportStage.Reading) }
        viewModelScope.launch {
            lookup.join()
            val preview = try {
                withContext(work) { ports.preview(t, ongoing) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            _state.update { s ->
                when {
                    preview == null -> s.copy(stage = PgnImportStage.Failed(PgnImportStage.Failed.Reason.ERROR))
                    preview.isEmpty -> s.copy(stage = PgnImportStage.Failed(PgnImportStage.Failed.Reason.NO_GAMES))
                    else -> {
                        val names = preview.entries.mapNotNull { e -> e.game?.let { listOfNotNull(it.white, it.black) } }.flatten()
                            .filter { it.isNotBlank() && it != "?" }.distinct().take(4)
                        // The user's own name in the file makes "my games" the likely answer; it is still shown and changeable.
                        val mine = owners.isNotEmpty() && preview.entries.any { e ->
                            e.game?.let { g -> listOfNotNull(g.white, g.black).any { it.trim().lowercase() in owners } } == true
                        }
                        s.copy(
                            stage = PgnImportStage.Preview(preview, encoding, confident, names),
                            declared = s.declared ?: if (mine) DeclaredSource.OWN else null,
                        )
                    }
                }
            }
        }
    }

    fun import() {
        val s = state.value
        val p = s.stage as? PgnImportStage.Preview ?: return
        val declared = s.declared ?: return
        if (p.preview.games == 0) return
        val origin = if (bytes != null) GameOrigin.PGN_FILE else GameOrigin.PGN_PASTE
        _state.update { it.copy(stage = PgnImportStage.Importing) }
        viewModelScope.launch {
            lookup.join()
            val report = try {
                ports.import(text, bytes, p.encoding, origin, s.fileName, declared, owners, ongoing)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            if (report == null) {
                _state.update { it.copy(stage = PgnImportStage.Failed(PgnImportStage.Failed.Reason.ERROR)) }
                return@launch
            }
            _state.update { it.copy(stage = PgnImportStage.Done(report)) }
            runCatching { ports.afterImport(report, declared) }
        }
    }

    companion object {
        fun factory(data: ShahData, app: android.content.Context, ongoingLinks: suspend () -> Set<String>): ViewModelProvider.Factory = viewModelFactory {
            initializer { PgnImportViewModel(ShahPgnImportPorts(data, app, ongoingLinks)) }
        }
    }
}

/** [PgnImportPorts] over `:core:data`. */
class ShahPgnImportPorts(
    private val data: ShahData,
    private val app: android.content.Context,
    private val ongoing: suspend () -> Set<String>,
) : PgnImportPorts {
    override suspend fun ownerNames(): Set<String> = setOfNotNull(
        data.account.username(), data.db.sync().get(Keys.KV_IMPORT_OWNER),
    ).map { it.lowercase() }.toSet()

    override suspend fun ongoingLinks(): Set<String> = ongoing()

    override fun preview(text: String, ongoing: Set<String>): PgnPreview = data.pgnImporter.preview(text, ongoing)

    override suspend fun import(
        text: String, bytes: ByteArray?, encoding: PgnEncoding?, origin: String, name: String?, declared: String,
        owners: Set<String>, ongoing: Set<String>,
    ): PgnImportReport = data.pgnImporter.import(text, bytes, encoding, origin, name, declared, owners, ongoing)

    override suspend fun afterImport(report: PgnImportReport, declared: String) {
        if (report.added > 0 && declared == DeclaredSource.OWN && data.account.backgroundAnalysisAllowed()) AnalysisScheduler.runSoon(app)
    }
}
