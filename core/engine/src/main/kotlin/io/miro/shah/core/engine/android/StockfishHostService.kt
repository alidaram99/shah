package io.miro.shah.core.engine.android

import android.app.Service
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Message
import android.os.Messenger
import android.os.Process
import android.os.RemoteException
import android.util.Log

/**
 * Non-exported service in the private `:stockfish` process. It is a dumb line relay: UCI commands in, UCI
 * output lines out; all protocol logic stays in the app process ([io.miro.shah.core.engine.uci.UciSession]).
 * A native crash (or Stockfish calling exit()) ends this process only. When the last client unbinds the
 * process ends too, so every connection starts from a fresh engine and its memory is returned.
 */
class StockfishHostService : Service() {
    private lateinit var messenger: Messenger

    override fun onCreate() {
        super.onCreate()
        messenger = Messenger(object : Handler(worker.looper) {
            override fun handleMessage(msg: Message) {
                when (msg.what) {
                    StockfishProtocol.MSG_HELLO -> hello(msg.replyTo)
                    StockfishProtocol.MSG_SEND -> {
                        val line = msg.data.getString(StockfishProtocol.K_LINE) ?: return
                        if (!NativeStockfish.nativeSend(line)) Log.w(TAG, "write to engine failed")
                    }
                }
            }
        })
    }

    override fun onBind(intent: Intent?): IBinder = messenger.binder

    override fun onUnbind(intent: Intent?): Boolean {
        Log.i(TAG, "last client left; ending :stockfish process")
        Process.killProcess(Process.myPid())
        return false
    }

    private fun hello(replyTo: Messenger?) {
        client = replyTo ?: return
        if (!started) {
            if (!NativeStockfish.nativeStart()) {
                send(StockfishProtocol.MSG_EOF, null)
                return
            }
            started = true
            Thread({ readLoop() }, "stockfish-reader").apply { isDaemon = true }.start()
        }
    }

    private companion object {
        const val TAG = "ShahStockfish"
        val worker = HandlerThread("stockfish-host").also { it.start() }
        @Volatile var client: Messenger? = null
        @Volatile var started = false

        fun readLoop() {
            while (true) {
                val line = NativeStockfish.nativeReadLine() ?: break
                send(StockfishProtocol.MSG_LINE, line)
            }
            Log.w(TAG, "engine output closed")
            send(StockfishProtocol.MSG_EOF, null)
        }

        fun send(what: Int, line: String?) {
            val to = client ?: return
            val msg = Message.obtain(null, what)
            if (line != null) msg.data = Bundle().apply { putString(StockfishProtocol.K_LINE, line) }
            try {
                to.send(msg)
            } catch (_: RemoteException) {
                // The app process went away; nothing to deliver.
            }
        }
    }
}

internal object StockfishProtocol {
    const val MSG_HELLO = 1
    const val MSG_SEND = 2
    const val MSG_LINE = 10
    const val MSG_EOF = 11
    const val K_LINE = "line"
}
