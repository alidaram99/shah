package io.miro.shah.core.engine.android

import android.content.Context
import io.miro.shah.core.engine.EngineProfile
import java.io.File
import java.io.FileNotFoundException
import java.security.MessageDigest

/**
 * Installs the packaged NNUE network (asset `nnue/nn-ad9b42354671.nnue`) into app-private storage once and
 * checks its SHA-256, because Stockfish needs a file path. The file is data read by the engine, never code.
 */
object NnueNetwork {
    fun file(context: Context): File = File(File(context.filesDir, "nnue"), EngineProfile.NETWORK)

    /** True when the APK carries the network asset (false in builds made without it). */
    fun packaged(context: Context): Boolean = try {
        context.assets.open(EngineProfile.NETWORK_ASSET).close(); true
    } catch (_: FileNotFoundException) {
        false
    }

    /** Copies and verifies the network if needed; returns the installed file. Blocking I/O (~47 MB once). */
    fun install(context: Context): File {
        val target = file(context)
        val marker = File(target.parentFile, "${EngineProfile.NETWORK}.sha256")
        if (target.exists() && target.length() == EngineProfile.NETWORK_BYTES &&
            marker.exists() && marker.readText() == EngineProfile.NETWORK_SHA256
        ) return target
        target.parentFile!!.mkdirs()
        val tmp = File(target.parentFile, "${EngineProfile.NETWORK}.tmp")
        val digest = MessageDigest.getInstance("SHA-256")
        context.assets.open(EngineProfile.NETWORK_ASSET).use { input ->
            tmp.outputStream().use { out ->
                val buf = ByteArray(1 shl 16)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    digest.update(buf, 0, n)
                    out.write(buf, 0, n)
                }
            }
        }
        val hex = digest.digest().joinToString("") { "%02x".format(it) }
        if (hex != EngineProfile.NETWORK_SHA256 || tmp.length() != EngineProfile.NETWORK_BYTES) {
            tmp.delete()
            error("network digest mismatch: $hex")
        }
        marker.delete()
        if (!tmp.renameTo(target)) {
            target.delete()
            if (!tmp.renameTo(target)) error("could not install network")
        }
        marker.writeText(hex)
        return target
    }
}
