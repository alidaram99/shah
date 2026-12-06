package io.miro.shah.core.update.android

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.os.Build
import io.miro.shah.core.update.ApkDownloader
import io.miro.shah.core.update.ManifestClient
import io.miro.shah.core.update.PendingWhatsNew
import io.miro.shah.core.update.UpdateConfig
import io.miro.shah.core.update.UpdateController
import io.miro.shah.core.update.UpdateStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit

/** Builds the process-wide [UpdateController]. Call once (e.g. from a lazy holder in `:app`). */
object AndroidUpdates {
    /** Directory for downloaded APKs; must match the FileProvider `<cache-path path="updates/">` in `:app`. */
    fun downloadDir(context: Context) = File(context.applicationContext.cacheDir, "updates")

    fun create(
        context: Context,
        scope: CoroutineScope,
        releaseApplicationId: String,
        installedVersionCode: Long,
        installedVersionName: String,
        enabled: Boolean,
        manifestUrl: String = UpdateConfig.GITHUB_MANIFEST_URL,
        /** `FileProvider.getUriForFile(ctx, "${applicationId}.updates", it)` for the ACTION_VIEW fallback. */
        contentUriFor: ((File) -> Uri)? = null,
        http: OkHttpClient = defaultHttp(),
    ): UpdateController {
        val app = context.applicationContext
        val userAgent = "Shah/$installedVersionName (io.miro.shah; updater)"
        val config = UpdateConfig(
            enabled = enabled,
            applicationId = releaseApplicationId,
            installedVersionCode = installedVersionCode,
            installedVersionName = installedVersionName,
            deviceSdk = Build.VERSION.SDK_INT,
        )
        return UpdateController(
            config = config,
            manifestClient = ManifestClient(http, manifestUrl, releaseApplicationId, userAgent),
            downloader = ApkDownloader(http, downloadDir(app), userAgent),
            installer = PackageInstallerApkInstaller(app, contentUriFor),
            store = SharedPrefsUpdateStore(app.getSharedPreferences("shah_updates", Context.MODE_PRIVATE)),
            scope = scope,
        )
    }

    fun defaultHttp(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true) // github.com → release-assets CDN
        .followSslRedirects(false)
        .build()
}

class SharedPrefsUpdateStore(private val prefs: SharedPreferences) : UpdateStore {
    override var autoCheckEnabled: Boolean
        get() = prefs.getBoolean("auto_check", true)
        set(v) = prefs.edit().putBoolean("auto_check", v).apply()
    override var lastAutoCheckAtMillis: Long
        get() = prefs.getLong("last_auto_check", 0)
        set(v) = prefs.edit().putLong("last_auto_check", v).apply()
    override var rateLimitedUntilMillis: Long
        get() = prefs.getLong("rate_limited_until", 0)
        set(v) = prefs.edit().putLong("rate_limited_until", v).apply()
    override var dismissedVersionCode: Long
        get() = prefs.getLong("dismissed_code", 0)
        set(v) = prefs.edit().putLong("dismissed_code", v).apply()
    override var dismissedAtMillis: Long
        get() = prefs.getLong("dismissed_at", 0)
        set(v) = prefs.edit().putLong("dismissed_at", v).apply()
    override var pendingWhatsNew: PendingWhatsNew?
        get() = prefs.getString("pending_whats_new", null)?.let { s ->
            runCatching { json.decodeFromString(Stored.serializer(), s) }.getOrNull()
                ?.let { PendingWhatsNew(it.versionCode, it.versionName, it.ar, it.en) }
        }
        set(v) {
            val e = prefs.edit()
            if (v == null) e.remove("pending_whats_new")
            else e.putString(
                "pending_whats_new",
                json.encodeToString(Stored.serializer(), Stored(v.versionCode, v.versionName, v.notesAr, v.notesEn)),
            )
            e.commit() // synchronous: the process may be replaced right after
        }

    @Serializable
    private data class Stored(val versionCode: Long, val versionName: String, val ar: List<String>, val en: List<String>)

    private companion object {
        val json = Json { ignoreUnknownKeys = true }
    }
}
