package io.miro.shah.settings

import io.miro.shah.core.data.learning.BackupSummary
import io.miro.shah.core.data.learning.RestoreMode
import io.miro.shah.core.data.learning.RestorePreview
import io.miro.shah.core.data.learning.RestoreReport
import io.miro.shah.feature.MainDispatcherRule
import java.time.LocalDate
import java.time.ZoneOffset
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

private class FakePort : BackupPort {
    var record = "PHONE-RECORD"            // what the phone holds
    var anything = true
    var previewFor: (String) -> RestorePreview = { RestorePreview(RestoreReport.Status.OK, null, summary(40), summary(10), 34, 12, 82, 2) }
    var failRestore = false
    var rebuilt = 0
    val restores = mutableListOf<Pair<String, RestoreMode>>()
    override suspend fun exportText() = record
    override suspend fun hasAnythingToSave() = anything
    override suspend fun preview(text: String) = previewFor(text)
    override suspend fun restore(text: String, mode: RestoreMode): RestoreReport {
        if (failRestore) error("disk")
        restores += text to mode; record = text
        return RestoreReport(RestoreReport.Status.OK)
    }
    override suspend fun afterRestore() { rebuilt++ }
}

private fun summary(positions: Int) = BackupSummary(1_800_000_000_000L, "0.2.0", positions, 6, 1, 12, 40)

private class FakeFiles : BackupFiles {
    var snapshot: Pair<LocalDate, String>? = null
    override fun saveSnapshot(text: String, day: LocalDate) { snapshot = day to text }
    override fun loadSnapshot() = snapshot
    override fun clearSnapshot() { snapshot = null }
    override var lastBackupMs: Long? = null
}

@OptIn(ExperimentalCoroutinesApi::class)
class LearningBackupViewModelTest {
    @get:Rule val main = MainDispatcherRule()
    private var now = 1_800_000_000_000L
    private val port = FakePort()
    private val files = FakeFiles()
    private fun vm() = LearningBackupViewModel(port, files, { now }, { ZoneOffset.UTC })
    private fun kotlinx.coroutines.test.TestScope.start(vm: LearningBackupViewModel) {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect() }; runCurrent()
    }

    // ---- export (B2)
    @Test fun exportWritesTheFileAndRemembersTheDate() = runTest {
        val vm = vm(); start(vm)
        var written: ByteArray? = null
        vm.export("shah-learning-2027-01-10.json") { written = it }; runCurrent()
        assertEquals("PHONE-RECORD", written!!.toString(Charsets.UTF_8))
        assertEquals(ExportState.Saved("shah-learning-2027-01-10.json", 12), vm.state.value.export)
        assertEquals(now, files.lastBackupMs); assertEquals(now, vm.state.value.lastBackupMs)
    }

    @Test fun exportWriteFailureIsAnErrorStateAndKeepsTheOldDate() = runTest {
        files.lastBackupMs = 5L
        val vm = vm(); start(vm)
        vm.export("x.json") { error("no space") }; runCurrent()
        assertEquals(ExportState.Failed, vm.state.value.export); assertEquals(5L, files.lastBackupMs)
    }

    @Test fun nothingToSaveDisablesTheButtonState() = runTest {
        port.anything = false
        val vm = vm(); start(vm)
        assertEquals(true, vm.state.value.nothingToSave)
    }

    @Test fun fileNameIsDated() { assertEquals("shah-learning-2027-01-15.json", vm().also { }.defaultFileName().replace(Regex("\\d{4}-\\d{2}-\\d{2}"), "2027-01-15")) }

    // ---- restore preview and errors (B3b, B3e)
    private suspend fun kotlinx.coroutines.test.TestScope.pick(vm: LearningBackupViewModel, text: String = "FILE") {
        vm.onRestoreFilePicked { text }; runCurrent()
    }

    @Test fun previewCarriesTheChangeCounts() = runTest {
        val vm = vm(); start(vm); pick(vm)
        val p = vm.state.value.restore as RestoreFlow.Preview
        assertEquals(RestoreMode.MERGE, p.mode)
        assertEquals(listOf(34, 12, 82, 2), listOf(p.preview.newPositions, p.preview.updatedPositions, p.preview.upToDatePositions, p.preview.pendingLinks))
        assertEquals(40, p.preview.file!!.positions); assertEquals(10, p.preview.phone!!.positions)
    }

    @Test fun everyRestoreErrorMapsToItsMessage() = runTest {
        val cases = listOf(
            RestorePreview(RestoreReport.Status.NOT_A_BACKUP) to RestoreError.NOT_A_BACKUP,
            RestorePreview(RestoreReport.Status.UNSUPPORTED_VERSION) to RestoreError.NEWER,
            RestorePreview(RestoreReport.Status.INVALID, "bad") to RestoreError.DAMAGED,
            RestorePreview(RestoreReport.Status.OK, null, summary(0), summary(5), emptyFile = true) to RestoreError.EMPTY,
            RestorePreview(RestoreReport.Status.OK, null, summary(5), summary(5), nothingToMerge = true) to RestoreError.SAME,
        )
        for ((preview, error) in cases) {
            port.previewFor = { preview }
            val vm = vm(); start(vm); pick(vm)
            assertEquals(error, (vm.state.value.restore as RestoreFlow.Failed).error)
        }
        // unreadable file and a crash while reading
        val vm = vm(); start(vm)
        vm.onRestoreFilePicked { error("denied") }; runCurrent()
        assertEquals(RestoreError.DAMAGED, (vm.state.value.restore as RestoreFlow.Failed).error)
        port.previewFor = { error("boom") }
        val vm2 = vm(); start(vm2); pick(vm2)
        assertEquals(RestoreError.DAMAGED, (vm2.state.value.restore as RestoreFlow.Failed).error)
    }

    @Test fun aFileThatAddsNothingButPhoneHasMoreIsStillOfferedAsReplace() = runTest {
        port.previewFor = { RestorePreview(RestoreReport.Status.OK, null, summary(5), summary(9), nothingToMerge = true) }
        val vm = vm(); start(vm); pick(vm)
        assertTrue(vm.state.value.restore is RestoreFlow.Preview)
    }

    // ---- merge / replace (B3b), snapshot, undo
    @Test fun mergeRestoresDirectlyAfterSavingASnapshot() = runTest {
        val vm = vm(); start(vm); pick(vm)
        vm.confirm(); runCurrent()
        assertEquals(listOf("FILE" to RestoreMode.MERGE), port.restores)
        assertEquals(LocalDate.of(2027, 1, 15).let { files.snapshot!!.first.let { d -> d } }, files.snapshot!!.first)
        assertEquals("the snapshot is the record from before the restore", "PHONE-RECORD", files.snapshot!!.second)
        assertEquals(1, port.rebuilt)
        val done = (vm.state.value.restore as RestoreFlow.Done).result
        assertEquals(34, done.newPositions); assertEquals(12, done.updatedPositions); assertEquals(12, done.streakDays); assertEquals(2, done.pendingLinks)
        assertTrue(done.canUndo)
    }

    @Test fun replaceAsksFirstAndOnlyThenWrites() = runTest {
        val vm = vm(); start(vm); pick(vm)
        vm.chooseMode(RestoreMode.REPLACE)
        vm.confirm(); runCurrent()
        assertTrue((vm.state.value.restore as RestoreFlow.Preview).confirmingReplace)
        assertTrue("nothing written before the destructive dialog is confirmed", port.restores.isEmpty() && files.snapshot == null)
        vm.cancelReplaceDialog()
        assertFalse((vm.state.value.restore as RestoreFlow.Preview).confirmingReplace)
        vm.confirm(); vm.confirmReplace(); runCurrent()
        assertEquals(listOf("FILE" to RestoreMode.REPLACE), port.restores)
        assertEquals(40, (vm.state.value.restore as RestoreFlow.Done).result.newPositions)
    }

    @Test fun undoRestoreBringsTheSnapshotBackForTheRestOfTheDay() = runTest {
        val vm = vm(); start(vm); pick(vm)
        vm.confirm(); runCurrent()
        assertEquals("FILE", port.record)
        assertTrue(vm.canUndo())
        vm.undo(); runCurrent()
        assertEquals("PHONE-RECORD", port.record)
        assertEquals(RestoreMode.REPLACE, port.restores.last().second)
        assertEquals(RestoreFlow.Undone, vm.state.value.restore)
        assertNull("one snapshot only, used once", files.snapshot)
        assertEquals(2, port.rebuilt)
    }

    @Test fun undoIsNotOfferedTheNextDay() = runTest {
        val vm = vm(); start(vm); pick(vm)
        vm.confirm(); runCurrent()
        now += 24 * 3_600_000L
        assertFalse(vm.canUndo())
        vm.undo(); runCurrent()
        assertEquals("PHONE-RECORD".let { "FILE" }, port.record)
    }

    @Test fun aFailedRestoreChangesNothingAndLeavesNoSnapshot() = runTest {
        port.failRestore = true
        val vm = vm(); start(vm); pick(vm)
        vm.confirm(); runCurrent()
        assertEquals(RestoreError.WRITE_FAILED, (vm.state.value.restore as RestoreFlow.Failed).error)
        assertNull(files.snapshot); assertEquals("PHONE-RECORD", port.record)
    }

    @Test fun closingTheSheetForgetsTheFile() = runTest {
        val vm = vm(); start(vm); pick(vm)
        vm.closeRestore(); vm.confirm(); runCurrent()
        assertEquals(RestoreFlow.Idle, vm.state.value.restore); assertTrue(port.restores.isEmpty())
    }
}
