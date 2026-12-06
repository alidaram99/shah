package io.miro.shah.core.update

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * `update.json`, uploaded as an asset of every GitHub release next to `shah.apk` and fetched from the
 * stable URL `https://github.com/alidaram99/shah/releases/latest/download/update.json`.
 * Written by `tools/release/publish.ps1`. Schema documented in `docs/RELEASE.md`.
 */
@Serializable
data class UpdateManifest(
    val schema: Int = 1,
    val applicationId: String,
    val versionName: String,
    val versionCode: Long,
    /** Builds with a lower versionCode must update (U1 "Required update"). 0 = nothing is required. */
    val minSupportedVersionCode: Long = 0,
    val minSdk: Int = 26,
    /** ISO-8601 UTC, e.g. `2026-12-06T10:00:00Z`. */
    val publishedAt: String? = null,
    val apk: Apk,
    val notes: Notes = Notes(),
    /** GPL: where the corresponding source of this build lives. */
    val source: String? = null,
) {
    @Serializable
    data class Apk(
        val url: String,
        val size: Long,
        val sha256: String,
        /** SHA-256 of the signing certificate (lowercase hex). Optional; the device also checks its own signer. */
        val signerSha256: String? = null,
    )

    @Serializable
    data class Notes(
        val ar: List<String> = emptyList(),
        val en: List<String> = emptyList(),
    )

    companion object {
        const val SCHEMA_VERSION = 1
    }
}

/** Raised for any manifest that cannot be trusted; mapped to [UpdateFailure.InvalidManifest]. */
class InvalidManifestException(message: String) : Exception(message)

object UpdateManifestParser {
    private val json = Json {
        ignoreUnknownKeys = true // newer publishers may add fields
        isLenient = false
        explicitNulls = false
    }

    private val SHA256 = Regex("^[0-9a-f]{64}$")

    /**
     * Parses and validates. Never returns a manifest we would refuse to act on.
     * @param expectedApplicationId the release applicationId (`io.miro.shah`).
     * @param requireHttps false only in tests (MockWebServer speaks plain HTTP).
     */
    fun parse(text: String, expectedApplicationId: String, requireHttps: Boolean = true): UpdateManifest {
        val m = try {
            json.decodeFromString(UpdateManifest.serializer(), text)
        } catch (e: Exception) {
            throw InvalidManifestException("not a valid update.json: ${e.message?.take(200)}")
        }
        if (m.schema > UpdateManifest.SCHEMA_VERSION) {
            // A future schema may change semantics; ignore rather than misread.
            throw InvalidManifestException("unsupported schema ${m.schema}")
        }
        if (m.applicationId != expectedApplicationId) {
            throw InvalidManifestException("applicationId ${m.applicationId} != $expectedApplicationId")
        }
        if (m.versionCode <= 0) throw InvalidManifestException("versionCode must be > 0")
        if (VersionName.parse(m.versionName) == null) throw InvalidManifestException("bad versionName ${m.versionName}")
        if (m.minSupportedVersionCode < 0 || m.minSupportedVersionCode > m.versionCode) {
            throw InvalidManifestException("minSupportedVersionCode out of range")
        }
        if (requireHttps && !m.apk.url.startsWith("https://")) throw InvalidManifestException("apk.url must be https")
        if (m.apk.size <= 0) throw InvalidManifestException("apk.size must be > 0")
        if (!SHA256.matches(m.apk.sha256)) throw InvalidManifestException("apk.sha256 must be 64 lowercase hex chars")
        m.apk.signerSha256?.let {
            if (!SHA256.matches(it)) throw InvalidManifestException("apk.signerSha256 must be 64 lowercase hex chars")
        }
        return m
    }

    private val prettyJson = Json { prettyPrint = true; encodeDefaults = true }

    fun toJson(manifest: UpdateManifest): String = prettyJson.encodeToString(UpdateManifest.serializer(), manifest)
}

/** `MAJOR.MINOR.PATCH` with an optional `-suffix` (ignored for ordering). Used for display/sanity only; versionCode decides. */
data class VersionName(val major: Int, val minor: Int, val patch: Int) : Comparable<VersionName> {
    override fun compareTo(other: VersionName): Int =
        compareValuesBy(this, other, { it.major }, { it.minor }, { it.patch })

    override fun toString() = "$major.$minor.$patch"

    companion object {
        private val RE = Regex("""^(\d{1,4})\.(\d{1,4})\.(\d{1,4})(?:-[0-9A-Za-z.\-]+)?$""")
        fun parse(s: String): VersionName? = RE.matchEntire(s.trim())?.destructured?.let { (a, b, c) ->
            VersionName(a.toInt(), b.toInt(), c.toInt())
        }
    }
}

object VersionPolicy {
    /** Android only accepts an update with a strictly higher versionCode. */
    fun isNewer(remoteVersionCode: Long, installedVersionCode: Long): Boolean = remoteVersionCode > installedVersionCode

    fun isRequired(manifest: UpdateManifest, installedVersionCode: Long): Boolean =
        isNewer(manifest.versionCode, installedVersionCode) && manifest.minSupportedVersionCode > installedVersionCode
}
