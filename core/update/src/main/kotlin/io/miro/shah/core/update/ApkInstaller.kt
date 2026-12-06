package io.miro.shah.core.update

import java.io.File

/** Platform side of installing. Android implementation: [io.miro.shah.core.update.android.PackageInstallerApkInstaller]. */
interface ApkInstaller {
    /** `PackageManager.canRequestPackageInstalls()` — the per-app "Install unknown apps" switch. */
    fun canInstallPackages(): Boolean

    /**
     * Checks the downloaded archive before we offer to install it: same package, the expected versionCode, and
     * signed by the same certificate as the installed app (signature continuity; Android would refuse an update
     * signed by another key anyway, but we want a clear message instead of a system error).
     */
    suspend fun verifyArchive(apk: File, expectedVersionCode: Long, expectedSignerSha256: String?): ArchiveCheck

    /** Installs [apk]. Suspends until the system reports a result (success usually kills our process first). */
    suspend fun install(apk: File): InstallOutcome
}

sealed interface ArchiveCheck {
    data object Ok : ArchiveCheck
    data class Rejected(val detail: String) : ArchiveCheck
}

sealed interface InstallOutcome {
    data object Success : InstallOutcome
    data object Cancelled : InstallOutcome
    /** `PackageInstaller.STATUS_FAILURE_INCOMPATIBLE` / `INSTALL_FAILED_UPDATE_INCOMPATIBLE`: different signer. */
    data class Incompatible(val message: String?) : InstallOutcome
    data class Failed(val status: Int, val message: String?) : InstallOutcome
    /** Fallback path: handed to the system Package Installer via ACTION_VIEW; no result comes back. */
    data object HandedOff : InstallOutcome
    /** The "install unknown apps" switch is off. */
    data object NeedsPermission : InstallOutcome
}

/** Small persistent state. Android implementation: [io.miro.shah.core.update.android.SharedPrefsUpdateStore]. */
interface UpdateStore {
    var autoCheckEnabled: Boolean
    var lastAutoCheckAtMillis: Long
    var rateLimitedUntilMillis: Long
    var dismissedVersionCode: Long
    var dismissedAtMillis: Long

    /** Notes of the version we handed to the installer, shown once on Today after the update ("What's new in…"). */
    var pendingWhatsNew: PendingWhatsNew?
}

data class PendingWhatsNew(val versionCode: Long, val versionName: String, val notesAr: List<String>, val notesEn: List<String>)

class InMemoryUpdateStore : UpdateStore {
    override var autoCheckEnabled = true
    override var lastAutoCheckAtMillis = 0L
    override var rateLimitedUntilMillis = 0L
    override var dismissedVersionCode = 0L
    override var dismissedAtMillis = 0L
    override var pendingWhatsNew: PendingWhatsNew? = null
}
