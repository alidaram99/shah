package io.miro.shah.onboarding

import io.miro.shah.settings.AppLanguage
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class OnboardingMachineTest {
    @Test fun verifiedOnboardingImportsAndSyncsWithConsent() = runTest {
        val deps = FakeDeps()
        val machine = OnboardingMachine(deps, this)
        assertEquals(OnboardingStep.WELCOME, machine.state.value.step)
        machine.selectLanguage(AppLanguage.ARABIC)
        assertEquals(AppLanguage.ARABIC, deps.selectedLanguage)
        machine.startFromWelcome()
        assertEquals(OnboardingStep.USERNAME, machine.state.value.step)
        machine.onUsernameChange(" TestPlayer ")
        machine.submitUsername()
        assertTrue(machine.state.value.usernameStatus is UsernameStatus.Checking)
        runCurrent()
        assertTrue(machine.state.value.usernameStatus is UsernameStatus.Found)
        advanceUntilIdle()
        assertEquals(OnboardingStep.IMPORT, machine.state.value.step)
        assertEquals("testplayer", machine.state.value.linkedUsername)
        machine.fileChosen("content://fixture", "fixture")
        machine.setBackgroundAnalysis(false)
        machine.startImport()
        advanceUntilIdle()
        val result = machine.state.value.phase as ImportPhase.Finished
        assertEquals(2, result.file?.imported)
        assertEquals(1, result.file?.skipped)
        assertEquals(3, result.sync?.newGames)
        machine.finish()
        assertEquals(false to true, deps.completed)
    }

    @Test fun notFoundInvalidAndOfflineCanRecover() = runTest {
        val deps = FakeDeps()
        val machine = OnboardingMachine(deps, this, start = OnboardingStep.USERNAME)
        for ((outcome, state) in listOf(LinkOutcome.NotFound to UsernameStatus.NotFound,
            LinkOutcome.Invalid to UsernameStatus.Invalid, LinkOutcome.Unreachable to UsernameStatus.Unreachable("example"))) {
            deps.resolution = outcome
            machine.onUsernameChange("example")
            machine.submitUsername()
            advanceUntilIdle()
            assertEquals(state, machine.state.value.usernameStatus)
        }
        machine.submitUsername()
        advanceUntilIdle()
        assertEquals("example", deps.unverified)
        assertEquals(OnboardingStep.IMPORT, machine.state.value.step)
    }

    @Test fun usernameSkipAndInvalidBundleLeaveRetryAvailable() = runTest {
        val deps = FakeDeps()
        val machine = OnboardingMachine(deps, this)
        machine.startFromWelcome()
        machine.skipUsername()
        assertFalse(machine.state.value.syncSelected)
        deps.file = FileOutcome(FileOutcome.Status.NOT_A_BUNDLE)
        machine.fileChosen("content://fixture", null)
        machine.startImport()
        advanceUntilIdle()
        assertEquals(ImportPhase.Choose, machine.state.value.phase)
        assertEquals(FileOutcome.Status.NOT_A_BUNDLE, machine.state.value.fileError?.status)
        machine.finish()
        assertEquals(true to false, deps.completed)
    }

    @Test fun leavingWhileImportRunsPersistsGateAndStillQueuesAnalysis() = runTest {
        val deps = FakeDeps()
        val machine = OnboardingMachine(deps, this, start = OnboardingStep.IMPORT)
        machine.fileChosen("content://fixture", null)
        machine.startImport()
        machine.startImport()
        machine.finish()
        assertEquals(true to false, deps.completed)
        advanceUntilIdle()
        assertEquals(true to true, deps.completed)
        assertEquals(1, deps.imports)
    }

    @Test fun firstOpenWaitsForYesThenSyncsWithoutAChooser() = runTest {
        val deps = FakeDeps()
        deps.resolution = LinkOutcome.Found("testplayer", 712, RatingKind.RAPID, country = "IQ", games = 312)
        val machine = OnboardingMachine(deps, this, firstRun = true)
        machine.startFromWelcome()
        machine.onUsernameChange("TestPlayer")
        machine.submitUsername()
        advanceUntilIdle()
        // Found, but the screen stays: «Is this you?» is answered by the user, not by a timer.
        val found = machine.state.value.usernameStatus as UsernameStatus.Found
        assertEquals("IQ", found.country)
        assertEquals(312, found.games)
        assertEquals(OnboardingStep.USERNAME, machine.state.value.step)
        machine.confirmIdentity()
        assertEquals(OnboardingStep.IMPORT, machine.state.value.step)
        advanceUntilIdle()
        val result = machine.state.value.phase as ImportPhase.Finished
        assertNull(result.file)
        assertEquals(3, result.sync?.newGames)
        assertEquals(0, deps.imports)
    }

    @Test fun firstOpenNoForgetsTheNameAndAllowsAnotherTry() = runTest {
        val deps = FakeDeps()
        val machine = OnboardingMachine(deps, this, firstRun = true)
        machine.startFromWelcome()
        machine.onUsernameChange("someone")
        machine.submitUsername()
        advanceUntilIdle()
        machine.rejectIdentity()
        advanceUntilIdle()
        assertEquals(1, deps.unlinks)
        assertEquals(UsernameStatus.Idle, machine.state.value.usernameStatus)
        assertNull(machine.state.value.linkedUsername)
        assertEquals("", machine.state.value.usernameInput)
        assertEquals(OnboardingStep.USERNAME, machine.state.value.step)
        machine.onUsernameChange("other")
        machine.submitUsername()
        advanceUntilIdle()
        assertTrue(machine.state.value.usernameStatus is UsernameStatus.Found)
    }

    @Test fun firstOpenBrowseWithoutAnAccountLeavesOnboarding() = runTest {
        val deps = FakeDeps()
        val machine = OnboardingMachine(deps, this, firstRun = true)
        machine.startFromWelcome()
        machine.skipUsername()
        assertTrue(machine.state.value.completed)
        assertEquals(true to false, deps.completed)
    }

    private class FakeDeps : OnboardingDeps {
        var resolution: LinkOutcome = LinkOutcome.Found("testplayer", 900, RatingKind.RAPID)
        var file = FileOutcome(FileOutcome.Status.OK, imported = 2, skipped = 1)
        var selectedLanguage: AppLanguage? = null
        var completed: Pair<Boolean, Boolean>? = null
        var unverified: String? = null
        var imports = 0
        var unlinks = 0

        override suspend fun link(username: String) = resolution
        override suspend fun saveUnverified(username: String) { unverified = username }
        override suspend fun unlink() { unlinks++ }
        override suspend fun importFile(uri: String, onProgress: (Int, Int?) -> Unit): FileOutcome {
            imports++
            onProgress(1, 3)
            delay(10)
            return file
        }
        override suspend fun sync(onProgress: (Int, Int, Int) -> Unit): SyncOutcome {
            onProgress(1, 1, 3)
            return SyncOutcome(SyncOutcome.Status.OK, newGames = 3)
        }
        override fun setLanguage(language: AppLanguage) { selectedLanguage = language }
        override fun complete(backgroundAnalysis: Boolean, gamesAdded: Boolean) { completed = backgroundAnalysis to gamesAdded }
    }
}
