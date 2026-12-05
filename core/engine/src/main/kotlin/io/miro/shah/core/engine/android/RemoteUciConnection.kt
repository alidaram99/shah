package io.miro.shah.core.engine.android

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Message
import android.os.Messenger
import android.os.RemoteException
import io.miro.shah.core.engine.EngineException
import io.miro.shah.core.engine.uci.UciConnection
import io.miro.shah.core.engine.uci.UciConnector
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout

/** Connects to [StockfishHostService] in the private `:stockfish` process. */
internal class RemoteUciConnector(context: Context, private val bindTimeoutMs: Long = 10_000) : UciConnector {
    private val app = context.applicationContext

    override suspend fun connect(): UciConnection = withTimeout(bindTimeoutMs) {
        val connection = RemoteUciConnection(app)
        try {
            connection.bind()
            connection
        } catch (e: Throwable) {
            connection.close()
            throw e
        }
    }
}

private class RemoteUciConnection(private val app: Context) : UciConnection {
    private val lines = Channel<String>(Channel.UNLIMITED)
    private val closed = AtomicBoolean(false)
    @Volatile private var service: Messenger? = null
    private var onConnected: ((Messenger?) -> Unit)? = null

    private val incoming = Messenger(object : Handler(clientThread.looper) {
        override fun handleMessage(msg: Message) {
            when (msg.what) {
                StockfishProtocol.MSG_LINE -> msg.data.getString(StockfishProtocol.K_LINE)?.let { lines.trySend(it) }
                StockfishProtocol.MSG_EOF -> lines.close()
            }
        }
    })

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            val m = binder?.let(::Messenger)
            service = m
            binder?.runCatching { linkToDeath({ lines.close() }, 0) }
            onConnected?.invoke(m)
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            // The :stockfish process died (crash or exit()). The session sees end-of-output and restarts.
            service = null
            lines.close()
        }

        override fun onBindingDied(name: ComponentName?) {
            service = null
            lines.close()
        }

        override fun onNullBinding(name: ComponentName?) {
            onConnected?.invoke(null)
        }
    }

    suspend fun bind() {
        val messenger = suspendCancellableCoroutine<Messenger?> { cont ->
            onConnected = { m -> if (cont.isActive) cont.resume(m) }
            val ok = app.bindService(Intent(app, StockfishHostService::class.java), serviceConnection, Context.BIND_AUTO_CREATE)
            if (!ok) cont.resume(null)
        } ?: throw EngineException("could not bind the engine service")
        try {
            messenger.send(Message.obtain(null, StockfishProtocol.MSG_HELLO).apply { replyTo = incoming })
        } catch (e: RemoteException) {
            throw EngineException("engine service died during start", e)
        }
    }

    override suspend fun send(command: String) {
        val m = service ?: throw EngineException("engine is not connected")
        val msg = Message.obtain(null, StockfishProtocol.MSG_SEND).apply {
            data = Bundle().apply { putString(StockfishProtocol.K_LINE, command) }
        }
        try {
            m.send(msg)
        } catch (e: RemoteException) {
            lines.close()
            throw EngineException("engine process is gone", e)
        }
    }

    override suspend fun readLine(): String? = lines.receiveCatching().getOrNull()

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        service = null
        lines.close()
        // Unbinding the last client ends the :stockfish process (see StockfishHostService.onUnbind).
        runCatching { app.unbindService(serviceConnection) }
    }

    private companion object {
        val clientThread = HandlerThread("stockfish-client").also { it.start() }
    }
}
