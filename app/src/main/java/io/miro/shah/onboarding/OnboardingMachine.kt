package io.miro.shah.onboarding

import io.miro.shah.settings.AppLanguage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** O1 → O2 → O3 (SCREENS §1). Every step but O1 can be skipped. */
enum class OnboardingStep { WELCOME, USERNAME, IMPORT }

/** Which Chess.com rating the "found" card shows: Rapid, else the best available time control. */
enum class RatingKind { RAPID, BLITZ, BULLET, DAILY }

/** O2 verification states. */
sealed interface UsernameStatus {
    data object Idle : UsernameStatus
    /** [slow] = still checking after 5 s ("Checking Chess.com…" caption). */
    data class Checking(val slow: Boolean = false) : UsernameStatus
    /** [country] (two letters) and [games] (all his Chess.com games, from the stats record) feed the "Is this you?" card. */
    data class Found(
        val username: String, val rating: Int?, val kind: RatingKind?,
        val country: String? = null, val games: Int? = null,
    ) : UsernameStatus
    data object NotFound : UsernameStatus
    data object Invalid : UsernameStatus
    /** Network/rate limit: Continue stays enabled and saves the name unverified. */
    data class Unreachable(val username: String) : UsernameStatus
}

/** Result of `link()` as the machine needs it (mapped from `:core:data` LinkResult). */
sealed interface LinkOutcome {
    data class Found(
        val username: String, val rating: Int?, val kind: RatingKind?,
        val country: String? = null, val games: Int? = null,
    ) : LinkOutcome
    data object NotFound : LinkOutcome
    data object Invalid : LinkOutcome
    data object Unreachable : LinkOutcome
}

/** A chesskey bundle import, counts copied from `ImportReport` (nothing invented). */
data class FileOutcome(
    val status: Status,
    val imported: Int = 0,
    val updated: Int = 0,
    val skipped: Int = 0,
    val failed: Int = 0,
    val withAnalysis: Int = 0,
    val pendingPgn: Int = 0,
    val rejectedAnalyses: Int = 0,
    val formatVersion: Int? = null,
    val batchId: Long? = null,
    val detail: String? = null,
) {
    enum class Status { OK, NOT_A_BUNDLE, UNSUPPORTED_VERSION, INCONSISTENT, ERROR }
    val ok get() = status == Status.OK
    val gamesInShah get() = imported + updated + skipped
}

/** The first Chess.com sync, counts copied from `SyncReport`. */
data class SyncOutcome(
    val status: Status,
    val newGames: Int = 0,
    val updatedGames: Int = 0,
    val joinedImports: Int = 0,
    val failedMonths: Int = 0,
) {
    enum class Status { OK, NO_USERNAME, NOT_FOUND, RATE_LIMITED, FAILED, PAUSED }
}

/** O3 phases: choose sources → read the file → sync Chess.com → result. */
sealed interface ImportPhase {
    data object Choose : ImportPhase
    data class ReadingFile(val done: Int, val total: Int?) : ImportPhase
    data class Syncing(val monthsDone: Int, val monthsTotal: Int, val newGames: Int) : ImportPhase
    data class Finished(val file: FileOutcome?, val sync: SyncOutcome?, val backgroundAnalysis: Boolean) : ImportPhase
}

data class PickedFile(val uri: String, val name: String?)

data class OnboardingState(
    val step: OnboardingStep = OnboardingStep.WELCOME,
    val language: AppLanguage = AppLanguage.SYSTEM,
    val usernameInput: String = "",
    val usernameStatus: UsernameStatus = UsernameStatus.Idle,
    /** Saved username (verified or not); enables the Chess.com source in O3. */
    val linkedUsername: String? = null,
    val file: PickedFile? = null,
    val syncSelected: Boolean = false,
    val backgroundAnalysis: Boolean = true,
    val phase: ImportPhase = ImportPhase.Choose,
    /** A file that failed (not a bundle, unknown version…): shown on the Choose screen with "Choose another file". */
    val fileError: FileOutcome? = null,
    /** True once the user left onboarding (finished or skipped). The host navigates away. */
    val completed: Boolean = false,
) {
    val canContinueUsername: Boolean
        get() = usernameInput.isNotBlank() && usernameStatus !is UsernameStatus.Checking && usernameStatus !is UsernameStatus.Found
    val canImport: Boolean get() = phase == ImportPhase.Choose && (file != null || syncSelected)
    val running: Boolean get() = phase is ImportPhase.ReadingFile || phase is ImportPhase.Syncing
}

/** Side effects, implemented over `:core:data` by [OnboardingViewModel]; fakes in tests. */
interface OnboardingDeps {
    suspend fun link(username: String): LinkOutcome
    /** O2 network error + Continue: keep the name without verification (sync will verify later). */
    suspend fun saveUnverified(username: String)
    suspend fun importFile(uri: String, onProgress: (done: Int, total: Int?) -> Unit): FileOutcome
    suspend fun sync(onProgress: (monthsDone: Int, monthsTotal: Int, newGames: Int) -> Unit): SyncOutcome
    fun setLanguage(language: AppLanguage)
    /** "Is this you?" answered No: forget the name that `link()` saved. */
    suspend fun unlink() {}
    /** Leaving onboarding: store "done", apply the background-analysis consent, queue analysis if games came in. */
    fun complete(backgroundAnalysis: Boolean, gamesAdded: Boolean)
}

/**
 * The onboarding state machine. Work (verification, import, sync) runs in [scope] — the app scope in production —
 * so "Continue to Today" can leave while an import keeps going (SCREENS O3).
 */
class OnboardingMachine(
    private val deps: OnboardingDeps,
    private val scope: CoroutineScope,
    start: OnboardingStep = OnboardingStep.WELCOME,
    initial: OnboardingState = OnboardingState(),
    private val slowAfterMs: Long = 5_000,
    private val foundAdvanceMs: Long = 600,
    /**
     * First open (design F2): a found account waits for «Yes, that's me» instead of moving on by itself, the first
     * Chess.com sync starts right after it (no source chooser), and "browse without an account" leaves onboarding.
     */
    private val firstRun: Boolean = false,
) {
    private val _state = MutableStateFlow(
        initial.copy(step = start, syncSelected = initial.syncSelected || initial.linkedUsername != null,
            usernameInput = initial.usernameInput.ifEmpty { initial.linkedUsername.orEmpty() }),
    )
    val state: StateFlow<OnboardingState> = _state.asStateFlow()
    private var checkJob: Job? = null
    private var unlinkJob: Job? = null

    // ---- O1 ---------------------------------------------------------------------------------------------------
    fun selectLanguage(language: AppLanguage) {
        _state.update { it.copy(language = language) }
        deps.setLanguage(language)
    }

    fun startFromWelcome() = _state.update { it.copy(step = OnboardingStep.USERNAME) }

    // ---- O2 ---------------------------------------------------------------------------------------------------
    fun onUsernameChange(text: String) {
        val clean = text.replace("\n", "").take(50)
        _state.update { s ->
            val resetStatus = s.usernameStatus !is UsernameStatus.Checking
            s.copy(usernameInput = clean, usernameStatus = if (resetStatus) UsernameStatus.Idle else s.usernameStatus)
        }
    }

    /** Continue: verify; on network failure a second Continue saves the name unverified. */
    fun submitUsername() {
        val s = _state.value
        val name = s.usernameInput.trim().lowercase()
        if (name.isEmpty() || s.usernameStatus is UsernameStatus.Checking) return
        val unreachable = s.usernameStatus as? UsernameStatus.Unreachable
        if (unreachable != null && unreachable.username == name) {
            checkJob = scope.launch {
                deps.saveUnverified(name)
                _state.update { it.copy(linkedUsername = name, syncSelected = true, step = OnboardingStep.IMPORT) }
                if (firstRun) startImport()
            }
            return
        }
        _state.update { it.copy(usernameInput = name, usernameStatus = UsernameStatus.Checking()) }
        checkJob?.cancel()
        checkJob = scope.launch {
            val slowTimer = launch {
                delay(slowAfterMs)
                _state.update { st -> if (st.usernameStatus is UsernameStatus.Checking) st.copy(usernameStatus = UsernameStatus.Checking(slow = true)) else st }
            }
            unlinkJob?.join()
            val outcome = deps.link(name)
            slowTimer.cancel()
            when (outcome) {
                is LinkOutcome.Found -> {
                    _state.update {
                        it.copy(usernameStatus = UsernameStatus.Found(outcome.username, outcome.rating, outcome.kind, outcome.country, outcome.games),
                            linkedUsername = outcome.username, syncSelected = true)
                    }
                    if (!firstRun) {
                        delay(foundAdvanceMs)
                        _state.update { if (it.step == OnboardingStep.USERNAME) it.copy(step = OnboardingStep.IMPORT) else it }
                    }
                }
                LinkOutcome.NotFound -> _state.update { it.copy(usernameStatus = UsernameStatus.NotFound) }
                LinkOutcome.Invalid -> _state.update { it.copy(usernameStatus = UsernameStatus.Invalid) }
                LinkOutcome.Unreachable -> _state.update { it.copy(usernameStatus = UsernameStatus.Unreachable(name)) }
            }
        }
    }

    /** «Yes, that's me»: on to the first game, whose sync starts at once. */
    fun confirmIdentity() {
        if (_state.value.usernameStatus !is UsernameStatus.Found || _state.value.step != OnboardingStep.USERNAME) return
        _state.update { it.copy(step = OnboardingStep.IMPORT) }
        if (firstRun) startImport()
    }

    /** «No»: the name is forgotten (it was saved to start the sync) and the field is free again. */
    fun rejectIdentity() {
        checkJob?.cancel()
        unlinkJob = scope.launch { deps.unlink() }
        _state.update { it.copy(usernameStatus = UsernameStatus.Idle, linkedUsername = null, syncSelected = false, usernameInput = "") }
    }

    fun skipUsername() {
        checkJob?.cancel()
        if (firstRun) { finish(); return }
        _state.update {
            it.copy(step = OnboardingStep.IMPORT,
                usernameStatus = if (it.usernameStatus is UsernameStatus.Checking) UsernameStatus.Idle else it.usernameStatus)
        }
    }

    /** A username already linked (Settings re-entry): enables the Chess.com source in O3. */
    fun knownUsername(name: String) = _state.update {
        it.copy(linkedUsername = it.linkedUsername ?: name, syncSelected = it.syncSelected || it.linkedUsername == null,
            usernameInput = it.usernameInput.ifEmpty { name })
    }

    // ---- O3 ---------------------------------------------------------------------------------------------------
    fun fileChosen(uri: String, name: String?) = _state.update { it.copy(file = PickedFile(uri, name), fileError = null) }
    fun clearFile() = _state.update { it.copy(file = null) }
    fun setSync(selected: Boolean) = _state.update { if (it.linkedUsername != null) it.copy(syncSelected = selected) else it }
    fun setBackgroundAnalysis(enabled: Boolean) = _state.update { it.copy(backgroundAnalysis = enabled) }

    fun startImport() {
        val s = _state.value
        if (!s.canImport) return
        _state.update {
            it.copy(phase = if (s.file != null) ImportPhase.ReadingFile(0, null) else ImportPhase.Syncing(0, 0, 0),
                fileError = null)
        }
        scope.launch {
            var file: FileOutcome? = null
            if (s.file != null) {
                file = deps.importFile(s.file.uri) { done, total ->
                    _state.update { st -> if (st.phase is ImportPhase.ReadingFile) st.copy(phase = ImportPhase.ReadingFile(done, total)) else st }
                }
                if (!file.ok) {
                    _state.update { it.copy(phase = ImportPhase.Choose, fileError = file, file = null) }
                    if (_state.value.completed) deps.complete(_state.value.backgroundAnalysis, gamesAdded = false)
                    return@launch
                }
            }
            var sync: SyncOutcome? = null
            if (s.syncSelected && s.linkedUsername != null) {
                _state.update { it.copy(phase = ImportPhase.Syncing(0, 0, 0)) }
                sync = deps.sync { done, total, new ->
                    _state.update { st -> if (st.phase is ImportPhase.Syncing) st.copy(phase = ImportPhase.Syncing(done, total, new)) else st }
                }
            }
            val bg = _state.value.backgroundAnalysis
            _state.update { it.copy(phase = ImportPhase.Finished(file, sync, bg)) }
            if (_state.value.completed) deps.complete(bg, gamesAdded(file, sync)) // user left early: finish the job
        }
    }

    /** "Skip — I'll analyse here", "Go to Today", or "Continue to Today" while the import keeps running. */
    fun finish() {
        val s = _state.value
        if (s.completed) return
        _state.update { it.copy(completed = true) }
        val done = s.phase as? ImportPhase.Finished
        deps.complete(s.backgroundAnalysis, done?.let { gamesAdded(it.file, it.sync) } ?: false)
        // A running import applies its final game count when it ends.
    }

    /** Back inside onboarding. Returns false when the host should handle it (O1, or an import in progress). */
    fun back(): Boolean {
        val s = _state.value
        return when {
            s.running -> false
            s.step == OnboardingStep.IMPORT && s.phase is ImportPhase.Finished -> { finish(); true }
            s.step == OnboardingStep.IMPORT -> { _state.update { it.copy(step = OnboardingStep.USERNAME, usernameStatus = UsernameStatus.Idle) }; true }
            s.step == OnboardingStep.USERNAME -> { checkJob?.cancel(); _state.update { it.copy(step = OnboardingStep.WELCOME, usernameStatus = UsernameStatus.Idle) }; true }
            else -> false
        }
    }

    private fun gamesAdded(file: FileOutcome?, sync: SyncOutcome?) =
        (file?.let { it.imported + it.updated } ?: 0) + (sync?.let { it.newGames + it.updatedGames } ?: 0) > 0
}
