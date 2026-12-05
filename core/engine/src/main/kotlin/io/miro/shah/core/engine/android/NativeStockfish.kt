package io.miro.shah.core.engine.android

/** JNI binding to libshah_stockfish.so. Only loaded inside the private `:stockfish` process. */
internal object NativeStockfish {
    init {
        System.loadLibrary("shah_stockfish")
    }

    /** Starts Stockfish's UCI loop on its own thread (once per process). */
    @JvmStatic external fun nativeStart(): Boolean

    /** Writes one command line to the engine's stdin. */
    @JvmStatic external fun nativeSend(command: String): Boolean

    /** Blocks until the engine prints a complete line; null when the engine output has closed. */
    @JvmStatic external fun nativeReadLine(): String?
}
