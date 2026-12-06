package io.miro.shah.core.update

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

data class UpdateConfig(
    /** False for debug builds (their applicationId is `io.miro.shah.debug`, so a release APK would not replace them). */
    val enabled: Boolean,
    /** Release applicationId the manifest must name: `io.miro.shah`. */
    val applicationId: String,
    val installedVersionCode: Long,
    val installedVersionName: String,
    val deviceSdk: Int,
    /** SCREENS.md §9: the launch check runs at most every 24 h. */
    val autoCheckIntervalMillis: Long = 24 * HOUR,
    /** SCREENS.md §9: "Later" hides the sheet for this version for 3 days. */
    val dismissSnoozeMillis: Long = 3 * 24 * HOUR,
) {
    companion object {
        const val HOUR = 60 * 60 * 1000L
        const val GITHUB_MANIFEST_URL = "https://github.com/alidaram99/shah/releases/latest/download/update.json"
    }
}

/**
 * The updater's state machine. One instance per process (see `AppUpdates` in `:app`); a ViewModel can expose
 * [state] directly and forward button taps to the non-suspending methods. The `suspend` variants are the same
 * operations, awaited (used by tests and by callers that already run in a coroutine).
 *
 * Idle → Checking → UpToDate | Available | Failed
 * Available → Downloading → Verifying → ReadyToInstall(needsPermission?) → Installing → (process restarts)
 * Any working state → Failed(reason, update) → retry from the same sheet.
 */
class UpdateController(
    private val config: UpdateConfig,
    private val manifestClient: ManifestClient,
    private val downloader: ApkDownloader,
    private val installer: ApkInstaller,
    private val store: UpdateStore,
    private val scope: CoroutineScope,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val _state = MutableStateFlow<UpdateState>(if (config.enabled) UpdateState.Idle else UpdateState.Disabled)
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    private val _whatsNew = MutableStateFlow<PendingWhatsNew?>(null)
    /** Non-null once after an update was installed: Today's "What's new in X" card. Clear with [acknowledgeWhatsNew]. */
    val whatsNew: StateFlow<PendingWhatsNew?> = _whatsNew.asStateFlow()

    private var job: Job? = null
    private var readyFile: File? = null
    private var installRequested = false

    val installedVersionName: String get() = config.installedVersionName

    var autoCheckEnabled: Boolean
        get() = store.autoCheckEnabled
        set(value) { store.autoCheckEnabled = value }

    // ---------------------------------------------------------------- non-suspending API (ViewModel / UI)

    /** Call once per process start (e.g. from MainActivity.onCreate). Cleans old APKs, surfaces "what's new", auto-checks if due. */
    fun onAppStart() {
        if (!config.enabled) return
        prepareOnStart()
        if (isAutoCheckDue()) launchExclusive { check(userInitiated = false) }
    }

    /** Settings › Check for updates. */
    fun checkNow() = launchExclusive { check(userInitiated = true) }

    /** U1 "Update now" / "Try again" after a download failure. */
    fun startDownload() = launchExclusive { downloadAndVerify() }

    /** U1 "Install". */
    fun install() = launchExclusive { installNow() }

    /** U1 "Cancel" while downloading. The partial file is kept so the next attempt resumes. */
    fun cancelDownload() {
        val s = _state.value
        if (s is UpdateState.Downloading) {
            job?.cancel()
            _state.value = UpdateState.Available(s.update, shouldPrompt = true)
        }
    }

    /** U1 "Later". Ignored for required updates. */
    fun later() {
        val s = _state.value as? UpdateState.Available ?: return
        if (s.update.required) return
        store.dismissedVersionCode = s.update.versionCode
        store.dismissedAtMillis = clock()
        _state.value = s.copy(shouldPrompt = false)
    }

    /** Call from the Activity's onResume: picks up a permission granted in system settings and continues. */
    fun onResume() {
        val s = _state.value as? UpdateState.ReadyToInstall ?: return
        if (!s.needsInstallPermission) return
        if (installer.canInstallPackages()) {
            _state.value = s.copy(needsInstallPermission = false)
            if (installRequested) install()
        }
    }

    fun acknowledgeWhatsNew() {
        store.pendingWhatsNew = null
        _whatsNew.value = null
    }

    // ---------------------------------------------------------------- suspend API

    internal fun prepareOnStart() {
        downloader.cleanup(keepAboveVersionCode = config.installedVersionCode)
        val pending = store.pendingWhatsNew
        when {
            pending == null -> Unit
            pending.versionCode == config.installedVersionCode -> _whatsNew.value = pending
            pending.versionCode < config.installedVersionCode -> store.pendingWhatsNew = null
            else -> Unit // install did not happen (yet)
        }
    }

    fun isAutoCheckDue(now: Long = clock()): Boolean =
        config.enabled && store.autoCheckEnabled &&
            now >= store.rateLimitedUntilMillis &&
            now - store.lastAutoCheckAtMillis >= config.autoCheckIntervalMillis

    suspend fun check(userInitiated: Boolean): UpdateState {
        if (!config.enabled) return set(UpdateState.Disabled)
        when (_state.value) {
            is UpdateState.Downloading, is UpdateState.Verifying,
            is UpdateState.ReadyToInstall, is UpdateState.Installing -> return _state.value
            else -> Unit
        }
        set(UpdateState.Checking)
        val now = clock()
        return when (val r = manifestClient.fetch()) {
            is ManifestResult.NoRelease -> {
                if (!userInitiated) store.lastAutoCheckAtMillis = now
                set(UpdateState.UpToDate(now))
            }
            is ManifestResult.Error -> {
                (r.failure as? UpdateFailure.RateLimited)?.let { store.rateLimitedUntilMillis = it.retryAtMillis }
                set(UpdateState.Failed(r.failure, null, userInitiated))
            }
            is ManifestResult.Found -> {
                if (!userInitiated) store.lastAutoCheckAtMillis = now
                val m = r.manifest
                when {
                    !VersionPolicy.isNewer(m.versionCode, config.installedVersionCode) -> set(UpdateState.UpToDate(now))
                    m.minSdk > config.deviceSdk ->
                        set(UpdateState.Failed(UpdateFailure.IncompatibleDevice(m.minSdk), null, userInitiated))
                    else -> {
                        val info = UpdateInfo.from(m, config.installedVersionCode)
                        set(UpdateState.Available(info, shouldPrompt = shouldPrompt(info, now)))
                    }
                }
            }
        }
    }

    suspend fun downloadAndVerify(): UpdateState {
        val info = currentUpdate() ?: return _state.value
        when (_state.value) {
            is UpdateState.Available, is UpdateState.Failed -> Unit
            else -> return _state.value
        }
        installRequested = false
        set(UpdateState.Downloading(info, 0, info.sizeBytes))
        val result = downloader.download(info) { done, total ->
            // Only while still downloading: a late progress tick must not undo cancelDownload().
            _state.update { if (it is UpdateState.Downloading) UpdateState.Downloading(info, done, total) else it }
        }
        val file = when (result) {
            is DownloadResult.Failed -> return set(UpdateState.Failed(result.failure, info, userInitiated = true))
            is DownloadResult.Success -> result.file
        }
        set(UpdateState.Verifying(info))
        when (val check = installer.verifyArchive(file, info.versionCode, info.signerSha256)) {
            is ArchiveCheck.Rejected -> {
                file.delete()
                return set(UpdateState.Failed(UpdateFailure.SignatureMismatch(check.detail), info, userInitiated = true))
            }
            ArchiveCheck.Ok -> Unit
        }
        readyFile = file
        return set(UpdateState.ReadyToInstall(info, needsInstallPermission = !installer.canInstallPackages()))
    }

    suspend fun installNow(): UpdateState {
        val s = _state.value as? UpdateState.ReadyToInstall ?: return _state.value
        val file = readyFile?.takeIf { it.isFile }
            ?: return set(UpdateState.Available(s.update, shouldPrompt = true)) // cache was cleared: download again
        installRequested = true
        if (!installer.canInstallPackages()) return set(s.copy(needsInstallPermission = true))
        set(UpdateState.Installing(s.update))
        store.pendingWhatsNew = PendingWhatsNew(s.update.versionCode, s.update.versionName, s.update.notesAr, s.update.notesEn)
        val outcome = installer.install(file)
        if (outcome !is InstallOutcome.Success && outcome !is InstallOutcome.HandedOff) store.pendingWhatsNew = null
        return when (outcome) {
            // On a real device the process is replaced before we get here; keep "Installing" until it is.
            InstallOutcome.Success -> _state.value
            // ACTION_VIEW fallback: if it succeeds the app restarts; if not, the user can tap Install again.
            InstallOutcome.HandedOff -> {
                installRequested = false
                set(UpdateState.ReadyToInstall(s.update, needsInstallPermission = false))
            }
            InstallOutcome.Cancelled -> {
                installRequested = false
                set(UpdateState.ReadyToInstall(s.update, needsInstallPermission = false))
            }
            InstallOutcome.NeedsPermission -> set(UpdateState.ReadyToInstall(s.update, needsInstallPermission = true))
            is InstallOutcome.Incompatible -> {
                file.delete(); readyFile = null; installRequested = false
                set(UpdateState.Failed(UpdateFailure.SignatureMismatch(outcome.message ?: "incompatible"), s.update, true))
            }
            is InstallOutcome.Failed -> {
                installRequested = false
                set(UpdateState.Failed(UpdateFailure.InstallFailed(outcome.status, outcome.message), s.update, true))
            }
        }
    }

    // ---------------------------------------------------------------- internals

    private fun shouldPrompt(info: UpdateInfo, now: Long): Boolean =
        info.required || store.dismissedVersionCode != info.versionCode ||
            now - store.dismissedAtMillis >= config.dismissSnoozeMillis

    private fun currentUpdate(): UpdateInfo? = when (val s = _state.value) {
        is UpdateState.Available -> s.update
        is UpdateState.Failed -> s.update
        is UpdateState.Downloading -> s.update
        is UpdateState.Verifying -> s.update
        is UpdateState.ReadyToInstall -> s.update
        is UpdateState.Installing -> s.update
        else -> null
    }

    private fun set(s: UpdateState): UpdateState { _state.value = s; return s }

    private fun launchExclusive(block: suspend () -> Unit) {
        if (job?.isActive == true) return
        job = scope.launch { block() }
    }
}
