package io.miro.shah.core.engine.android

import android.content.Context
import android.util.Log
import io.miro.shah.core.engine.Engine
import io.miro.shah.core.engine.EngineProfile
import io.miro.shah.core.engine.UciEngine
import io.miro.shah.core.engine.uci.EngineConfig
import io.miro.shah.core.engine.uci.EvalSetup
import io.miro.shah.core.engine.uci.EvalSetupProvider
import io.miro.shah.core.engine.uci.UciSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The app-wide Stockfish. There is exactly one `:stockfish` process, so there is exactly one [Engine];
 * all features share it and its session serialises them.
 *
 * ```
 * val engine = Stockfish.engine(context)
 * val eval = engine.analyse(fen, SearchLimit.Depth(18, maxTimeMs = 5_000), multiPv = 3)
 * ```
 */
object Stockfish {
    private const val TAG = "ShahEngine"

    /** Default: 2 threads, 64 MB hash. For reproducible node-limited analysis pass `EngineConfig(threads = 1)`. */
    val DEFAULT_CONFIG = EngineConfig(threads = 2, hashMb = 64)

    @Volatile private var instance: Engine? = null

    /** The shared engine. [config] is used only by the first call in the process. */
    fun engine(context: Context, config: EngineConfig = DEFAULT_CONFIG): Engine =
        instance ?: synchronized(this) {
            instance ?: create(context.applicationContext, config).also { instance = it }
        }

    private fun create(app: Context, config: EngineConfig): Engine {
        val evalSetup = EvalSetupProvider { allowNnue ->
            if (!allowNnue) {
                Log.w(TAG, "NNUE disabled after repeated engine failures; using classical evaluation")
                return@EvalSetupProvider EvalSetup.CLASSICAL
            }
            withContext(Dispatchers.IO) {
                if (!NnueNetwork.packaged(app)) {
                    Log.w(TAG, "APK has no ${EngineProfile.NETWORK_ASSET}; using classical evaluation")
                    EvalSetup.CLASSICAL
                } else {
                    val file = NnueNetwork.install(app)
                    EvalSetup(
                        commands = listOf(
                            "setoption name EvalFile value ${file.absolutePath}",
                            "setoption name Use NNUE value true",
                        ),
                        evaluation = EngineProfile.NNUE_EVALUATION,
                        usesNnue = true,
                    )
                }
            }
        }
        val session = UciSession(
            connector = RemoteUciConnector(app),
            config = config,
            evalSetup = evalSetup,
            pumpContext = Dispatchers.IO,
            log = { Log.w(TAG, it) },
        )
        return UciEngine(session)
    }
}
