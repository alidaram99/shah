package io.miro.shah.core.engine

/** Pinned engine build. Any change here is a different engine identity (and cache key). */
object EngineProfile {
    /** Stockfish release tag and source commit vendored in `core/engine/src/main/cpp/stockfish`. */
    const val STOCKFISH_RELEASE = "sf_15.1"
    const val STOCKFISH_COMMIT = "758f9c9350abee36a5865ec701560db8ea62004d"

    /** Official Stockfish 15.1 network. Its name is the first 12 hex digits of its SHA-256. */
    const val NETWORK = "nn-ad9b42354671.nnue"
    const val NETWORK_SHA256 = "ad9b423546714137916bd38978af6fd68d7b8951bef25ff76bf43da72d6cb786"
    const val NETWORK_BYTES = 47_001_499L
    /** Path of the network inside the APK assets (see `prepareNnueAsset` in core/engine/build.gradle.kts). */
    const val NETWORK_ASSET = "nnue/$NETWORK"
    const val NNUE_EVALUATION = "nnue:nn-ad9b42354671"
}
