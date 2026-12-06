package io.miro.shah.core.update

/** What the UI needs about an available release. Built from a validated [UpdateManifest]. */
data class UpdateInfo(
    val versionName: String,
    val versionCode: Long,
    val sizeBytes: Long,
    val notesAr: List<String>,
    val notesEn: List<String>,
    val publishedAt: String?,
    /** U1 "Required update": no "Later", not dismissible. */
    val required: Boolean,
    internal val apkUrl: String,
    internal val sha256: String,
    internal val signerSha256: String?,
) {
    /** Notes for a language tag (`ar…` → Arabic, else English), falling back to the other language, max 5 bullets. */
    fun notesFor(languageTag: String): List<String> {
        val ar = languageTag.lowercase().startsWith("ar")
        val primary = if (ar) notesAr else notesEn
        return primary.ifEmpty { if (ar) notesEn else notesAr }.take(5)
    }

    companion object {
        fun from(m: UpdateManifest, installedVersionCode: Long) = UpdateInfo(
            versionName = m.versionName,
            versionCode = m.versionCode,
            sizeBytes = m.apk.size,
            notesAr = m.notes.ar,
            notesEn = m.notes.en,
            publishedAt = m.publishedAt,
            required = VersionPolicy.isRequired(m, installedVersionCode),
            apkUrl = m.apk.url,
            sha256 = m.apk.sha256,
            signerSha256 = m.apk.signerSha256,
        )
    }
}

/** States of SCREENS.md §9 (U1 sheet / U2 settings row). Exposed as a `StateFlow` by [UpdateController]. */
sealed interface UpdateState {
    /** Nothing checked yet in this process (U2: "Version 0.1.0"). */
    data object Idle : UpdateState

    /** Updater switched off for this build (debug builds have a different applicationId). */
    data object Disabled : UpdateState

    data object Checking : UpdateState

    data class UpToDate(val checkedAtMillis: Long) : UpdateState

    /**
     * @param shouldPrompt show the U1 sheet now (false if the user said "Later" for this version < 3 days ago;
     *   the Settings row still shows the dot). Always true for required updates.
     */
    data class Available(val update: UpdateInfo, val shouldPrompt: Boolean) : UpdateState

    data class Downloading(val update: UpdateInfo, val bytesDownloaded: Long, val totalBytes: Long) : UpdateState {
        val progress: Float get() = if (totalBytes <= 0) 0f else (bytesDownloaded.toFloat() / totalBytes).coerceIn(0f, 1f)
    }

    /** SHA-256 + signer check ("Checking the file…"). */
    data class Verifying(val update: UpdateInfo) : UpdateState

    /**
     * Verified APK on disk.
     * @param needsInstallPermission show the "Allow Shah to install updates" explainer + "Open settings"
     *   ([io.miro.shah.core.update.android.InstallPermission.settingsIntent]); call [UpdateController.onResume]
     *   when the user comes back — it continues automatically if the user had tapped Install.
     */
    data class ReadyToInstall(val update: UpdateInfo, val needsInstallPermission: Boolean) : UpdateState

    /** Handed to the system installer. On success Android restarts the app with the new version. */
    data class Installing(val update: UpdateInfo) : UpdateState

    /**
     * @param update the release involved, if any (so the UI can offer retry on the same sheet).
     * @param userInitiated false for the silent launch check: the UI should not show these.
     */
    data class Failed(val reason: UpdateFailure, val update: UpdateInfo?, val userInitiated: Boolean) : UpdateState
}

/** Why something failed. [kind] picks the copy in SCREENS.md §9. */
sealed interface UpdateFailure {
    val kind: Kind

    enum class Kind {
        /** "Download stopped. Check your internet." / "Couldn't check for updates" + Try again. */
        NETWORK,
        /** "The file didn't pass our safety check, so we won't install it." + Try later. */
        SAFETY,
        /** "Not enough space. Free 30 MB and try again." */
        STORAGE,
        /** Generic "Something went wrong." */
        OTHER,
    }

    data object Offline : UpdateFailure { override val kind = Kind.NETWORK }

    /** HTTP 403/429 from GitHub. Auto checks are skipped until [retryAtMillis]. */
    data class RateLimited(val retryAtMillis: Long) : UpdateFailure { override val kind = Kind.NETWORK }

    data class Http(val code: Int) : UpdateFailure { override val kind = Kind.NETWORK }

    data class InvalidManifest(val detail: String) : UpdateFailure { override val kind = Kind.OTHER }

    /** The release needs a newer Android than this phone. */
    data class IncompatibleDevice(val minSdk: Int) : UpdateFailure { override val kind = Kind.OTHER }

    data class ChecksumMismatch(val expected: String, val actual: String) : UpdateFailure { override val kind = Kind.SAFETY }

    data class SizeMismatch(val expected: Long, val actual: Long) : UpdateFailure { override val kind = Kind.SAFETY }

    /** Downloaded APK is not signed by the same key as the installed app (or is another package/version). */
    data class SignatureMismatch(val detail: String) : UpdateFailure { override val kind = Kind.SAFETY }

    data class NotEnoughStorage(val neededBytes: Long) : UpdateFailure { override val kind = Kind.STORAGE }

    data class InstallFailed(val status: Int, val message: String?) : UpdateFailure { override val kind = Kind.OTHER }

    /** The user backed out of the system install dialog. */
    data object InstallCancelled : UpdateFailure { override val kind = Kind.OTHER }
}
