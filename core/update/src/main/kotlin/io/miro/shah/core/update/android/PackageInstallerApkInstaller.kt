package io.miro.shah.core.update.android

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import io.miro.shah.core.update.ApkInstaller
import io.miro.shah.core.update.ArchiveCheck
import io.miro.shah.core.update.InstallOutcome
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume

/** "Install unknown apps" for Shah (API 26+ per-app switch). */
object InstallPermission {
    fun isGranted(context: Context): Boolean = context.packageManager.canRequestPackageInstalls()

    /** Opens Settings › Install unknown apps › Shah. Show the U1 explainer first; call `UpdateController.onResume()` on return. */
    fun settingsIntent(context: Context): Intent =
        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
}

/**
 * Installs via a [PackageInstaller] session (no file URI is exposed to another app). Session status comes back
 * through [InstallStatusReceiver], a manifest-declared, **non-exported** receiver: only our own PendingIntent
 * (sent by the system with our identity) can reach it, so other apps cannot fake a status or inject an intent.
 *
 * If the session cannot be created/written (rare OEM quirks), falls back to `ACTION_VIEW` with a content URI from
 * [contentUriFor] (the app passes `FileProvider.getUriForFile`, authority `${applicationId}.updates`, path
 * `cache/updates/`; FileProvider lives in `:app` so this module needs no androidx dependency).
 */
class PackageInstallerApkInstaller(
    context: Context,
    private val contentUriFor: ((File) -> Uri)?,
) : ApkInstaller {
    private val app = context.applicationContext

    override fun canInstallPackages(): Boolean = InstallPermission.isGranted(app)

    override suspend fun verifyArchive(apk: File, expectedVersionCode: Long, expectedSignerSha256: String?): ArchiveCheck =
        withContext(Dispatchers.IO) {
            val pm = app.packageManager
            val archive = pm.getPackageArchiveInfo(apk.path, signerFlags())
                ?: return@withContext ArchiveCheck.Rejected("not a readable APK")
            if (archive.packageName != app.packageName) {
                return@withContext ArchiveCheck.Rejected("package ${archive.packageName} != ${app.packageName}")
            }
            val code = longVersionCode(archive)
            if (code != expectedVersionCode) {
                return@withContext ArchiveCheck.Rejected("versionCode $code != $expectedVersionCode")
            }
            val installed = pm.getPackageInfo(app.packageName, signerFlags())
            val archiveSigners = signerDigests(archive)
            val installedSigners = signerDigests(installed)
            if (archiveSigners.isEmpty()) {
                // Some platform versions cannot read signers from an uninstalled archive. Android itself still
                // refuses an update signed by another key (mapped to InstallOutcome.Incompatible).
                return@withContext ArchiveCheck.Ok
            }
            if (archiveSigners != installedSigners) {
                return@withContext ArchiveCheck.Rejected("signing certificate differs from the installed app")
            }
            if (expectedSignerSha256 != null && expectedSignerSha256 !in archiveSigners) {
                return@withContext ArchiveCheck.Rejected("signing certificate differs from the manifest")
            }
            ArchiveCheck.Ok
        }

    override suspend fun install(apk: File): InstallOutcome {
        if (!canInstallPackages()) return InstallOutcome.NeedsPermission
        val sessionId = try {
            withContext(Dispatchers.IO) { createAndWriteSession(apk) }
        } catch (e: Exception) {
            return viewIntentFallback(apk)
        }
        return commitAndAwait(sessionId)
    }

    private fun createAndWriteSession(apk: File): Int {
        val installer = app.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(app.packageName)
            setSize(apk.length())
            setInstallReason(PackageManager.INSTALL_REASON_USER)
            if (Build.VERSION.SDK_INT >= 31) {
                // Once Shah is the installer of record (after its first self-update), Android 12+ may update
                // without the extra confirmation dialog. Otherwise the system still asks; nothing breaks.
                setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
        }
        val id = installer.createSession(params)
        try {
            installer.openSession(id).use { session ->
                session.openWrite("shah.apk", 0, apk.length()).use { out ->
                    apk.inputStream().use { it.copyTo(out, 256 * 1024) }
                    session.fsync(out)
                }
            }
        } catch (e: Exception) {
            runCatching { installer.abandonSession(id) }
            throw e
        }
        return id
    }

    private suspend fun commitAndAwait(sessionId: Int): InstallOutcome = suspendCancellableCoroutine { cont ->
        InstallStatusReceiver.waiters[sessionId] = cont
        cont.invokeOnCancellation { InstallStatusReceiver.waiters.remove(sessionId) }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or
            (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0) // the installer fills in extras
        val intent = Intent(app, InstallStatusReceiver::class.java).setAction(InstallStatusReceiver.ACTION)
        val pending = PendingIntent.getBroadcast(app, sessionId, intent, flags)
        try {
            app.packageManager.packageInstaller.openSession(sessionId).use { it.commit(pending.intentSender) }
        } catch (e: Exception) {
            InstallStatusReceiver.waiters.remove(sessionId)
            runCatching { app.packageManager.packageInstaller.abandonSession(sessionId) }
            if (cont.isActive) cont.resume(InstallOutcome.Failed(PackageInstaller.STATUS_FAILURE, e.message))
        }
    }

    /** Hands the APK to the system Package Installer; we get no result (success restarts the app). */
    private fun viewIntentFallback(apk: File): InstallOutcome {
        val uriFor = contentUriFor
            ?: return InstallOutcome.Failed(PackageInstaller.STATUS_FAILURE, "session failed; no FileProvider")
        return try {
            val intent = Intent(Intent.ACTION_VIEW)
                .setDataAndType(uriFor(apk), "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            app.startActivity(intent)
            InstallOutcome.HandedOff
        } catch (e: Exception) {
            InstallOutcome.Failed(PackageInstaller.STATUS_FAILURE, e.message)
        }
    }

    @Suppress("DEPRECATION")
    private fun signerFlags(): Int =
        if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES

    @Suppress("DEPRECATION")
    private fun longVersionCode(info: PackageInfo): Long =
        if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()

    @Suppress("DEPRECATION")
    private fun signerDigests(info: PackageInfo): Set<String> {
        val sigs = if (Build.VERSION.SDK_INT >= 28) info.signingInfo?.apkContentsSigners else info.signatures
        return sigs?.map { sha256(it.toByteArray()) }?.toSet() ?: emptySet()
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}

/** Receives [PackageInstaller] session status. Declared `exported="false"` in this module's manifest. */
class InstallStatusReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION) return
        val sessionId = intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1)
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
        val outcome = when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm = confirmationIntent(intent)
                if (confirm == null) {
                    InstallOutcome.Failed(status, "no confirmation intent")
                } else {
                    confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    runCatching { context.startActivity(confirm) }.exceptionOrNull()
                        ?.let { InstallOutcome.Failed(status, it.message) }
                }
                // null → keep waiting for the final status
            }
            PackageInstaller.STATUS_SUCCESS -> InstallOutcome.Success
            PackageInstaller.STATUS_FAILURE_ABORTED -> InstallOutcome.Cancelled
            PackageInstaller.STATUS_FAILURE_CONFLICT,
            PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> InstallOutcome.Incompatible(message)
            else -> InstallOutcome.Failed(status, message)
        } ?: return
        waiters.remove(sessionId)?.let { if (it.isActive) it.resume(outcome) }
    }

    @Suppress("DEPRECATION")
    private fun confirmationIntent(intent: Intent): Intent? =
        if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
        else intent.getParcelableExtra(Intent.EXTRA_INTENT)

    companion object {
        const val ACTION = "io.miro.shah.core.update.INSTALL_STATUS"
        internal val waiters = ConcurrentHashMap<Int, CancellableContinuation<InstallOutcome>>()
    }
}
