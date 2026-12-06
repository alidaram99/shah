package io.miro.shah.core.update

import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockWebServer
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.random.Random

internal const val APP_ID = "io.miro.shah"

internal fun sha256(bytes: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

internal fun fakeApk(size: Int = 300_000, seed: Int = 7): ByteArray = Random(seed).nextBytes(size)

internal fun manifestJson(
    versionCode: Long = 2,
    versionName: String = "0.2.0",
    url: String = "https://github.com/alidaram99/shah/releases/download/v0.2.0/shah.apk",
    size: Long = 1000,
    sha: String = "a".repeat(64),
    applicationId: String = APP_ID,
    minSupported: Long = 0,
    minSdk: Int = 26,
    schema: Int = 1,
    extra: String = "",
): String = """
    {
      "schema": $schema,
      "applicationId": "$applicationId",
      "versionName": "$versionName",
      "versionCode": $versionCode,
      "minSupportedVersionCode": $minSupported,
      "minSdk": $minSdk,
      "publishedAt": "2026-12-12T10:00:00Z",
      "apk": { "url": "$url", "size": $size, "sha256": "$sha" },
      "notes": { "ar": ["المدرّب يتذكّر أخطاءك"], "en": ["The coach remembers your mistakes"] }
      $extra
    }
""".trimIndent()

internal fun testHttp(): OkHttpClient = OkHttpClient.Builder()
    .connectTimeout(5, TimeUnit.SECONDS)
    .readTimeout(5, TimeUnit.SECONDS)
    .build()

internal fun MockWebServer.urlOf(path: String) = url(path).toString()

internal fun infoFor(bytes: ByteArray, url: String, versionCode: Long = 2, sha: String = sha256(bytes)) = UpdateInfo(
    versionName = "0.2.0", versionCode = versionCode, sizeBytes = bytes.size.toLong(),
    notesAr = emptyList(), notesEn = emptyList(), publishedAt = null, required = false,
    apkUrl = url, sha256 = sha, signerSha256 = null,
)

internal class FakeInstaller : ApkInstaller {
    var canInstall = true
    var archiveCheck: ArchiveCheck = ArchiveCheck.Ok
    var outcome: InstallOutcome = InstallOutcome.Success
    val installed = mutableListOf<File>()

    override fun canInstallPackages() = canInstall
    override suspend fun verifyArchive(apk: File, expectedVersionCode: Long, expectedSignerSha256: String?) = archiveCheck
    override suspend fun install(apk: File): InstallOutcome {
        installed += apk
        return outcome
    }
}
