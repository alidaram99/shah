package io.miro.shah.update

import android.content.Context
import androidx.core.content.FileProvider
import io.miro.shah.BuildConfig
import io.miro.shah.core.update.UpdateController
import io.miro.shah.core.update.android.AndroidUpdates
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * Process-wide updater. UI (wave 2: U1 sheet, Settings › Check for updates) reads [UpdateController.state] and calls
 * `checkNow / startDownload / install / later / cancelDownload`; for the permission step it launches
 * `InstallPermission.settingsIntent(context)`. MainActivity calls `onAppStart()` and `onResume()`.
 */
object AppUpdates {
    @Volatile private var instance: UpdateController? = null

    fun controller(context: Context): UpdateController =
        instance ?: synchronized(this) {
            instance ?: create(context.applicationContext).also { instance = it }
        }

    private fun create(app: Context): UpdateController = AndroidUpdates.create(
        context = app,
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
        releaseApplicationId = BuildConfig.RELEASE_APPLICATION_ID,
        installedVersionCode = BuildConfig.VERSION_CODE.toLong(),
        installedVersionName = BuildConfig.VERSION_NAME,
        // Debug builds are io.miro.shah.debug: a release APK would install beside them, not update them.
        enabled = app.packageName == BuildConfig.RELEASE_APPLICATION_ID,
        manifestUrl = BuildConfig.UPDATE_MANIFEST_URL,
        contentUriFor = { file -> FileProvider.getUriForFile(app, "${app.packageName}.updates", file) },
    )
}
