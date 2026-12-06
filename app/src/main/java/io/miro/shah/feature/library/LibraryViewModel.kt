package io.miro.shah.feature.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.miro.shah.core.chess.FenResult
import io.miro.shah.core.chess.Rules
import io.miro.shah.core.data.ShahData
import io.miro.shah.core.data.library.ExampleGame
import io.miro.shah.core.data.library.TimeClasses
import io.miro.shah.core.data.sync.LibrarySync
import io.miro.shah.core.data.sync.SyncReport
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** C9: why a typed FEN cannot open a board (each reason has its own message). */
enum class FenProblem { EMPTY, FIELDS, BOARD, SIDE, KINGS, PAWNS, MATERIAL, CASTLING, EN_PASSANT, COUNTERS, CHECK, IN_PROGRESS }

sealed interface FenCheck {
    data class Ok(val fen: String) : FenCheck
    data class Invalid(val problem: FenProblem) : FenCheck
}

/**
 * C9 validation: the `:core:chess` rules decide (one king each, no pawns on the back ranks, reachable material,
 * castling rights matching kings and rooks, a real en passant square, the side not to move not in check…).
 * A position from one of the user's games still being played is refused (fair play). Pure; unit-tested.
 */
object FenInput {
    fun check(text: String, ongoingFens: Collection<String> = emptyList()): FenCheck {
        val fen = text.trim().replace(Regex("\\s+"), " ")
        if (fen.isEmpty()) return FenCheck.Invalid(FenProblem.EMPTY)
        // Accept the board and side alone ("… w"): standard defaults for the rest.
        val fields = fen.split(' ')
        val full = when (fields.size) {
            2 -> "$fen - - 0 1"
            3 -> "$fen - 0 1"
            else -> fen
        }
        return when (val r = Rules.parseFen(full)) {
            is FenResult.Ok -> {
                val key = r.position.fen.split(' ').take(2)
                if (ongoingFens.any { it.trim().split(Regex("\\s+")).take(2) == key }) FenCheck.Invalid(FenProblem.IN_PROGRESS)
                else FenCheck.Ok(r.position.fen)
            }
            is FenResult.Invalid -> FenCheck.Invalid(problemOf(r.reason))
        }
    }

    internal fun problemOf(reason: String): FenProblem {
        val r = reason.lowercase()
        return when {
            "4 to 6 fields" in r -> FenProblem.FIELDS
            "side to move" in r -> FenProblem.SIDE
            "king" in r && "exactly one" in r -> FenProblem.KINGS
            "pawns cannot" in r -> FenProblem.PAWNS
            "castling" in r -> FenProblem.CASTLING
            "en passant" in r -> FenProblem.EN_PASSANT
            "halfmove" in r || "move number" in r || "counters" in r -> FenProblem.COUNTERS
            "check" in r -> FenProblem.CHECK
            "more than" in r || "promoted" in r -> FenProblem.MATERIAL
            else -> FenProblem.BOARD
        }
    }
}

/** What the hub needs (`:core:data` + WorkManager in the app; fakes in tests). */
interface LibraryPorts {
    fun username(): Flow<String?>
    fun autoSync(): Flow<Boolean>
    fun timeClasses(): Flow<Set<String>>
    fun lastSync(): Flow<Long?>
    suspend fun syncNow(onProgress: (done: Int, total: Int) -> Unit): SyncReport
    suspend fun setAutoSync(enabled: Boolean)
    suspend fun setTimeClasses(classes: Set<String>)
    /** D8; returns the number of games removed. */
    suspend fun disconnect(keepGames: Boolean): Int
    /** C16: adds the example (once) and returns its key. */
    suspend fun example(): String
    /** FENs of the user's Chess.com games still being played (fair play for C9); empty when unknown. */
    suspend fun ongoingFens(): List<String>
}

data class LibraryState(
    val username: String? = null,
    val autoSync: Boolean = true,
    val timeClasses: Set<String> = TimeClasses.all.toSet(),
    val lastSyncMs: Long? = null,
    val syncing: Boolean = false,
    val syncDone: Int = 0,
    val syncTotal: Int = 0,
    val lastReport: SyncReport? = null,
    /** Set after a disconnect: number of games removed (0 = kept). */
    val disconnected: Int? = null,
    val fenText: String = "",
    val fenProblem: FenProblem? = null,
    val checkingFen: Boolean = false,
)

/** Library hub ("Add games"): Chess.com link and sync, imports, a board from a position, the example review. */
class LibraryViewModel(
    private val ports: LibraryPorts,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
) : ViewModel(scope) {
    private val _state = MutableStateFlow(LibraryState())
    val state: StateFlow<LibraryState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            combine(ports.username(), ports.autoSync(), ports.timeClasses(), ports.lastSync()) { u, a, t, l -> listOf(u, a, t, l) }
                .collect { (u, a, t, l) ->
                    @Suppress("UNCHECKED_CAST")
                    _state.update { it.copy(username = u as String?, autoSync = a as Boolean, timeClasses = t as Set<String>, lastSyncMs = l as Long?) }
                }
        }
    }

    fun syncNow() {
        if (state.value.syncing || state.value.username == null) return
        _state.update { it.copy(syncing = true, syncDone = 0, syncTotal = 0, lastReport = null) }
        viewModelScope.launch {
            val report = try {
                ports.syncNow { done, total -> _state.update { it.copy(syncDone = done, syncTotal = total) } }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                SyncReport(SyncReport.Status.FAILED)
            }
            _state.update { it.copy(syncing = false, lastReport = report) }
        }
    }

    fun setAutoSync(enabled: Boolean) {
        _state.update { it.copy(autoSync = enabled) }
        viewModelScope.launch { ports.setAutoSync(enabled) }
    }

    /** D4: toggles one class; the last selected class cannot be turned off. */
    fun toggleTimeClass(tc: String) {
        val current = state.value.timeClasses
        val next = if (tc in current) current - tc else current + tc
        if (next.isEmpty() || tc !in TimeClasses.all) return
        _state.update { it.copy(timeClasses = next) }
        viewModelScope.launch { ports.setTimeClasses(next) }
    }

    fun disconnect(keepGames: Boolean) {
        viewModelScope.launch {
            val removed = try { ports.disconnect(keepGames) } catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { return@launch }
            _state.update { it.copy(disconnected = removed, lastReport = null) }
        }
    }

    fun dismissDisconnected() = _state.update { it.copy(disconnected = null) }

    fun openExample(open: (String) -> Unit) {
        viewModelScope.launch { runCatching { ports.example() }.getOrNull()?.let(open) }
    }

    fun setFen(text: String) = _state.update { it.copy(fenText = text, fenProblem = null) }

    /** Validates the typed position and opens the board when it is legal and not from a game in progress. */
    fun openFen(open: (String) -> Unit) {
        if (state.value.checkingFen) return
        _state.update { it.copy(checkingFen = true) }
        viewModelScope.launch {
            val ongoing = runCatching { ports.ongoingFens() }.getOrDefault(emptyList())
            when (val r = FenInput.check(state.value.fenText, ongoing)) {
                is FenCheck.Ok -> {
                    _state.update { it.copy(checkingFen = false, fenProblem = null) }
                    open(r.fen)
                }
                is FenCheck.Invalid -> _state.update { it.copy(checkingFen = false, fenProblem = r.problem) }
            }
        }
    }

    companion object {
        fun factory(ports: LibraryPorts): ViewModelProvider.Factory = viewModelFactory { initializer { LibraryViewModel(ports) } }
    }
}

/** [LibraryPorts] over `:core:data`; scheduling goes through [applySync]. */
class ShahLibraryPorts(
    private val data: ShahData,
    private val app: android.content.Context,
    private val applySync: () -> Unit,
    private val ongoing: suspend () -> List<String>,
) : LibraryPorts {
    override fun username() = data.account.observeUsername()
    override fun autoSync() = data.account.observeAutoSync()
    override fun timeClasses() = data.account.observeTimeClasses()
    override fun lastSync() = data.account.observeLastSync()
    override suspend fun syncNow(onProgress: (Int, Int) -> Unit): SyncReport =
        LibrarySync.run(app, data) { onProgress(it.monthsDone, it.monthsTotal) }
    override suspend fun setAutoSync(enabled: Boolean) { data.account.setAutoSync(enabled); applySync() }
    override suspend fun setTimeClasses(classes: Set<String>) = data.account.setTimeClasses(classes)
    override suspend fun disconnect(keepGames: Boolean): Int = data.account.disconnect(keepGames).also { applySync() }
    override suspend fun example(): String = ExampleGame.ensure(data.db)
    override suspend fun ongoingFens(): List<String> = ongoing()
}
