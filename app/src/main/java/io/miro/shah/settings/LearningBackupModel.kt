package io.miro.shah.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.miro.shah.BuildConfig
import io.miro.shah.core.data.ShahData
import io.miro.shah.core.data.learning.RestoreMode
import io.miro.shah.core.data.learning.RestorePreview
import io.miro.shah.core.data.learning.RestoreReport
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/*
 * B1 Learning backup (07-BACKUP-RESTORE): export to a file the player chooses, restore with a preview, merge or
 * replace, a snapshot before every restore and "Undo restore". The state machine is here (pure, tested); the file
 * pickers and the screen are in `LearningBackupUi`.
 */

/** What the backup screen needs from `:core:data` and from the phone's files; fakes in tests. */
interface BackupPort {
    /** The learning record as the backup file's text. */
    suspend fun exportText(): String
    /** At least one position or pattern exists (old v0.2 session rows count too, as history). */
    suspend fun hasAnythingToSave(): Boolean
    suspend fun preview(text: String): RestorePreview
    suspend fun restore(text: String, mode: RestoreMode): RestoreReport
    /** Recompute counts/trends from the local games after the record changed (B3c: never from the file). */
    suspend fun afterRestore()
}

/** The automatic pre-restore snapshot (one only) and the "last backup" date. */
interface BackupFiles {
    fun saveSnapshot(text: String, day: LocalDate)
    fun loadSnapshot(): Pair<LocalDate, String>?
    fun clearSnapshot()
    var lastBackupMs: Long?
}

class ShahBackupPort(private val data: ShahData) : BackupPort {
    override suspend fun exportText(): String = data.learningBackup.exportJson(BuildConfig.VERSION_NAME)
    override suspend fun hasAnythingToSave(): Boolean {
        val file = data.learningBackup.export()
        return file.cards.isNotEmpty() || file.patterns.isNotEmpty() || file.sessions.any { it.completedAt != null } ||
            file.lessons.isNotEmpty() || file.repertoire.isNotEmpty()
    }
    override suspend fun preview(text: String) = data.learningBackup.preview(text)
    override suspend fun restore(text: String, mode: RestoreMode) = data.learningBackup.restore(text, mode)
    override suspend fun afterRestore() { data.playerModel.rebuild() }
}

class FileBackupFiles(private val dir: File, private val store: ReminderStore) : BackupFiles {
    private val file get() = File(dir, "learning-snapshot.json")
    override fun saveSnapshot(text: String, day: LocalDate) {
        dir.mkdirs()
        val tmp = File(dir, "learning-snapshot.tmp")
        tmp.writeText("$day\n$text", Charsets.UTF_8)
        if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
    }
    override fun loadSnapshot(): Pair<LocalDate, String>? = runCatching {
        if (!file.isFile) return null
        val all = file.readText(Charsets.UTF_8)
        LocalDate.parse(all.substringBefore('\n')) to all.substringAfter('\n')
    }.getOrNull()
    override fun clearSnapshot() { file.delete() }
    override var lastBackupMs: Long?
        get() = store.lastBackupMs
        set(v) { store.lastBackupMs = v }
}

enum class RestoreError { NOT_A_BACKUP, NEWER, DAMAGED, EMPTY, SAME, WRITE_FAILED }

sealed interface ExportState {
    data object Idle : ExportState
    data object Saving : ExportState
    data class Saved(val fileName: String, val bytes: Int) : ExportState
    data object Failed : ExportState
}

data class RestoreResult(
    val mode: RestoreMode,
    val newPositions: Int,
    val updatedPositions: Int,
    val pendingLinks: Int,
    /** "Undo restore" is offered for the rest of the day. */
    val canUndo: Boolean,
    val lessonChanges: Int = 0,
    val repertoireChanges: Int = 0,
)

sealed interface RestoreFlow {
    data object Idle : RestoreFlow
    data object Reading : RestoreFlow
    data class Preview(
        val preview: RestorePreview,
        val mode: RestoreMode = RestoreMode.MERGE,
        /** Replace asked for: the confirmation dialog is open. */
        val confirmingReplace: Boolean = false,
        val working: Boolean = false,
    ) : RestoreFlow
    data class Failed(val error: RestoreError, val detail: String? = null) : RestoreFlow
    data class Done(val result: RestoreResult) : RestoreFlow
    /** "Undo restore" finished. */
    data object Undone : RestoreFlow
}

data class BackupUi(
    val lastBackupMs: Long?,
    /** Null until known. */
    val nothingToSave: Boolean?,
    val export: ExportState,
    val restore: RestoreFlow,
)

class LearningBackupViewModel(
    private val port: BackupPort,
    private val files: BackupFiles,
    private val clock: () -> Long = System::currentTimeMillis,
    private val zone: () -> ZoneId = { ZoneId.systemDefault() },
) : ViewModel() {
    private val _state = MutableStateFlow(BackupUi(files.lastBackupMs, null, ExportState.Idle, RestoreFlow.Idle))
    val state: StateFlow<BackupUi> = _state.asStateFlow()
    /** Text of the file being previewed (kept out of the UI state). */
    private var pickedText: String? = null

    init { refresh() }

    fun refresh() {
        viewModelScope.launch {
            val empty = runCatching { !port.hasAnythingToSave() }.getOrNull()
            _state.update { it.copy(nothingToSave = empty, lastBackupMs = files.lastBackupMs) }
        }
    }

    fun defaultFileName(): String = "shah-learning-${today()}.json"

    private fun today(): LocalDate = Instant.ofEpochMilli(clock()).atZone(zone()).toLocalDate()

    // ------------------------------------------------------------------------------------------------- export (B2)

    /** [write] puts the bytes where the person chose (SAF stream); any exception = "couldn't save the file". */
    fun export(fileName: String, write: suspend (ByteArray) -> Unit) {
        if (_state.value.export is ExportState.Saving) return
        _state.update { it.copy(export = ExportState.Saving) }
        viewModelScope.launch {
            try {
                val bytes = port.exportText().toByteArray(Charsets.UTF_8)
                write(bytes)
                files.lastBackupMs = clock()
                _state.update { it.copy(export = ExportState.Saved(fileName, bytes.size), lastBackupMs = files.lastBackupMs) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _state.update { it.copy(export = ExportState.Failed) }
            }
        }
    }

    fun dismissExportMessage() = _state.update { it.copy(export = ExportState.Idle) }

    // ------------------------------------------------------------------------------------------------- restore (B3)

    /** The picker returned: read the file ([read] may throw), check it and show the preview or the matching error. */
    fun onRestoreFilePicked(read: suspend () -> String) {
        _state.update { it.copy(restore = RestoreFlow.Reading) }
        viewModelScope.launch {
            val text = try {
                read()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                return@launch fail(RestoreError.DAMAGED, "unreadable")
            }
            val preview = try {
                port.preview(text)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                return@launch fail(RestoreError.DAMAGED, e.message?.take(200))
            }
            pickedText = text
            _state.update {
                it.copy(restore = when {
                    preview.status == RestoreReport.Status.NOT_A_BACKUP -> RestoreFlow.Failed(RestoreError.NOT_A_BACKUP, preview.message)
                    preview.status == RestoreReport.Status.UNSUPPORTED_VERSION -> RestoreFlow.Failed(RestoreError.NEWER, preview.message)
                    preview.status == RestoreReport.Status.INVALID -> RestoreFlow.Failed(RestoreError.DAMAGED, preview.message)
                    preview.emptyFile -> RestoreFlow.Failed(RestoreError.EMPTY)
                    preview.nothingToMerge && preview.phone?.positions == preview.file?.positions -> RestoreFlow.Failed(RestoreError.SAME)
                    else -> RestoreFlow.Preview(preview)
                })
            }
        }
    }

    private fun fail(error: RestoreError, detail: String?) = _state.update { it.copy(restore = RestoreFlow.Failed(error, detail)) }

    fun chooseMode(mode: RestoreMode) = updatePreview { it.copy(mode = mode) }

    /** The primary "Restore": Merge goes straight through; Replace first asks (destructive dialog). */
    fun confirm() {
        val p = _state.value.restore as? RestoreFlow.Preview ?: return
        if (p.working) return
        if (p.mode == RestoreMode.REPLACE && !p.confirmingReplace) updatePreview { it.copy(confirmingReplace = true) } else runRestore(p)
    }

    fun cancelReplaceDialog() = updatePreview { it.copy(confirmingReplace = false) }

    /** The replace dialog's destructive button. */
    fun confirmReplace() {
        val p = _state.value.restore as? RestoreFlow.Preview ?: return
        runRestore(p.copy(confirmingReplace = false))
    }

    private fun runRestore(p: RestoreFlow.Preview) {
        val text = pickedText ?: return
        _state.update { it.copy(restore = p.copy(working = true, confirmingReplace = false)) }
        viewModelScope.launch {
            try {
                // One snapshot of the current record before any restore, kept on the phone ("Undo restore", rest of the day).
                files.saveSnapshot(port.exportText(), today())
                val report = port.restore(text, p.mode)
                if (report.status != RestoreReport.Status.OK) {
                    files.clearSnapshot()
                    return@launch fail(RestoreError.DAMAGED, report.message)
                }
                runCatching { port.afterRestore() }
                val pv = p.preview
                val result = RestoreResult(
                    mode = p.mode,
                    newPositions = if (p.mode == RestoreMode.MERGE) pv.newPositions else pv.file?.positions ?: 0,
                    updatedPositions = if (p.mode == RestoreMode.MERGE) pv.updatedPositions else 0,
                    pendingLinks = pv.pendingLinks, canUndo = files.loadSnapshot() != null,
                    lessonChanges = report.lessons.added + report.lessons.replaced,
                    repertoireChanges = report.repertoire.added + report.repertoire.replaced,
                )
                _state.update { it.copy(restore = RestoreFlow.Done(result)) }
                refresh()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                files.clearSnapshot() // the restore is one transaction: nothing changed, nothing to undo
                fail(RestoreError.WRITE_FAILED, null)
            }
        }
    }

    /** True while an "Undo restore" is still possible (same local day as the snapshot). */
    fun canUndo(): Boolean = files.loadSnapshot()?.first == today()

    fun undo() {
        val snapshot = files.loadSnapshot()?.takeIf { it.first == today() } ?: return
        viewModelScope.launch {
            try {
                val report = port.restore(snapshot.second, RestoreMode.REPLACE)
                if (report.status != RestoreReport.Status.OK) return@launch fail(RestoreError.WRITE_FAILED, report.message)
                runCatching { port.afterRestore() }
                files.clearSnapshot()
                _state.update { it.copy(restore = RestoreFlow.Undone) }
                refresh()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                fail(RestoreError.WRITE_FAILED, null)
            }
        }
    }

    fun closeRestore() { pickedText = null; _state.update { it.copy(restore = RestoreFlow.Idle) } }

    private fun updatePreview(block: (RestoreFlow.Preview) -> RestoreFlow.Preview) = _state.update {
        val r = it.restore
        if (r is RestoreFlow.Preview) it.copy(restore = block(r)) else it
    }

    companion object {
        fun factory(data: ShahData, filesDir: File, store: ReminderStore): ViewModelProvider.Factory = viewModelFactory {
            initializer { LearningBackupViewModel(ShahBackupPort(data), FileBackupFiles(filesDir, store)) }
        }
    }
}
