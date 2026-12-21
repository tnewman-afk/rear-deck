package app.reardeck.core

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Binder
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.reardeck.BuildConfig
import app.reardeck.server.IRearListener
import app.reardeck.server.IRearServer
import app.reardeck.server.RearServer
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Job
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku
import java.util.concurrent.Executors

enum class LinkState { NoShizuku, NeedsPermission, Connecting, Ready }

/** Owns the connection to [RearServer] and reconnects whenever Shizuku comes back. */
class ServerLink(context: Context) {
    private val owner = Binder()
    private val main = Handler(Looper.getMainLooper())
    private var waiting: Job? = null
    /** Binder calls can block, so they share one background thread and keep their order. */
    private val worker: CoroutineDispatcher =
        Executors.newSingleThreadExecutor { Thread(it, "rear-server-calls") }.asCoroutineDispatcher()

    var state by mutableStateOf(LinkState.NoShizuku)
        private set

    /** False means HyperOS will freeze Rear Deck after a while, and the gestures with it. */
    var unrestricted by mutableStateOf(true)
        private set

    fun checkBattery() { Deck.scope.launch { call { it.batteryUnrestricted() }?.let { unrestricted = it } } }

    @Volatile var server: IRearServer? = null
        private set

    val taskChanges = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val connected = MutableSharedFlow<Unit>(replay = 1, extraBufferCapacity = 1)

    private val args = Shizuku.UserServiceArgs(ComponentName(context.packageName, RearServer::class.java.name))
        .daemon(false)
        .processNameSuffix("rear")
        .debuggable(BuildConfig.DEBUG)
        .version(BuildConfig.VERSION_CODE)
        .tag("rear")

    private val listener = object : IRearListener.Stub() {
        override fun onTasksChanged() { taskChanges.tryEmit(Unit) }
        override fun onChat(state: android.os.Bundle) { main.post { Deck.controller?.chat?.onState(state) } }
        // Posted one by one, so moves arrive in the order the finger made them.
        override fun onTouch(edge: Int, action: Int, x: Float, y: Float, time: Long) {
            main.post { Deck.controller?.gestures?.onTouch(edge, action, x, y, time) }
        }
    }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            val s = IRearServer.Stub.asInterface(binder)
            Deck.scope.launch {
                val ok = withContext(worker) { runCatching { s.setListener(listener, owner); s.setUp() }.isSuccess }
                if (!ok) return@launch
                server = s
                state = LinkState.Ready
                connected.tryEmit(Unit)
                checkBattery()
                Log.i(TAG, "rear server connected")
            }
        }

        override fun onServiceDisconnected(name: ComponentName) {
            server = null
            Deck.controller?.onServerLost()
            state = if (Shizuku.pingBinder()) LinkState.Connecting else LinkState.NoShizuku
        }
    }

    init {
        Shizuku.addBinderReceivedListenerSticky { connect() }
        Shizuku.addBinderDeadListener { server = null; Deck.controller?.onServerLost(); state = LinkState.NoShizuku }
        Shizuku.addRequestPermissionResultListener { _, _ -> connect() }
    }

    fun connect() {
        if (server != null) return
        if (!Shizuku.pingBinder()) { state = LinkState.NoShizuku; return }
        if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) { state = LinkState.NeedsPermission; return }
        state = LinkState.Connecting
        if (waiting?.isActive == true) return
        waiting = Deck.scope.launch {
            // HyperOS freezes Shizuku's own app in the background, which can swallow a request.
            var wait = 6_000L
            while (server == null && Shizuku.pingBinder()) {
                runCatching { Shizuku.bindUserService(args, connection) }.onFailure { Log.w(TAG, "bind failed", it) }
                delay(wait)
                wait = (wait * 2).coerceAtMost(120_000L)
            }
        }
    }

    fun requestPermission() { runCatching { Shizuku.requestPermission(1) } }

    /** Runs [block] against the server off the main thread; null when it is not available. */
    suspend fun <T> call(block: (IRearServer) -> T): T? {
        val s = server ?: return null
        return withContext(worker) {
            runCatching { block(s) }.onFailure { Log.w(TAG, "server call failed", it) }.getOrNull()
        }
    }

    fun holdAwake(rear: Boolean, stage: Boolean) {
        Deck.scope.launch { call { it.holdAwake(rear, stage, owner) } }
    }

    private companion object { const val TAG = "RearDeck" }
}
