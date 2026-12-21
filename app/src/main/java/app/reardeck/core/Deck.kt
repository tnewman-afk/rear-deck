package app.reardeck.core

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty

/** Everything the process shares. Created once, before any component runs. */
object Deck {
    lateinit var app: Application private set
    lateinit var prefs: Prefs private set
    lateinit var catalog: AppCatalog private set
    lateinit var link: ServerLink private set
    lateinit var pin: RearPin private set
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** Set while [RearDeckService] is alive. */
    var controller: RearController? = null

    fun init(application: Application) {
        app = application
        prefs = Prefs(application)
        catalog = AppCatalog(application)
        pin = RearPin(application)
        link = ServerLink(application)
        publishStateChanges()
    }

    /**
     * Compose only announces state changes once something is on screen. The service watches the same
     * state from boot, when nothing is, so announce them here as well.
     */
    private fun publishStateChanges() {
        val main = Handler(Looper.getMainLooper())
        val queued = AtomicBoolean()
        Snapshot.registerGlobalWriteObserver {
            if (queued.compareAndSet(false, true)) main.post { queued.set(false); Snapshot.sendApplyNotifications() }
        }
    }

    fun startService(context: Context) {
        ContextCompat.startForegroundService(context, Intent(context, RearDeckService::class.java))
    }
}

class RearDeckApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Deck.init(this)
    }
}

class StartReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (Deck.prefs.enabled) runCatching { Deck.startService(context) }
    }
}

enum class Shape { Auto, Wide, Phone }

enum class CoverAction { ToFront, Minimise, Nothing }

/** Settings backed by SharedPreferences and readable from Compose. */
class Prefs(context: Context) {
    private val sp: SharedPreferences = context.getSharedPreferences("deck", Context.MODE_PRIVATE)

    var enabled by bool(true)
    var swipeUpApps by bool(true)
    var swipeLeftAlerts by bool(true)
    var haptics by bool(true)

    var popups by bool(true)
    var popupsWhileFrontOn by bool(true)
    /** Off by default because Xiaomi's own rear notifications already cover the locked phone. */
    var popupsWhenLocked by bool(false)
    var popupSeconds by int(5)

    var coverAction by int(CoverAction.ToFront.ordinal)
    /** Lets an app you already opened stay usable on the back after the phone locks. */
    var keepWhenLocked by bool(true)
    /** With a Rear PIN set, the only apps that may be used while the phone is locked (packages). */
    var allowedLocked by set()
    /** Minutes without a touch before the Rear PIN is asked for again. */
    var pinMinutes by int(5)
    var stageDpi by int(300)
    /** Minutes without a touch before an open app lets the rear screen sleep. 0 is never. */
    var autoOffMinutes by int(4)
    /** [flipped] lists the apps flipped to the other shape by hand. */
    var shape by int(Shape.Auto.ordinal)

    var muted by set()
    var hidden by set()
    var pinned by set()
    var flipped by set()
    var opened by set()
    /** Rear Deck's own screen for ChatGPT, instead of the app's. */
    var chatScreen by bool(true)
    /** Last known, so the model is on screen from the first moment. */
    var chatModel by string("")

    fun countLaunch(component: String) {
        val counts = counts().toMutableMap()
        counts[component] = (counts[component] ?: 0) + 1
        opened = counts.entries.sortedByDescending { it.value }.take(60).map { "${it.value}|${it.key}" }.toSet()
    }

    fun counts(): Map<String, Int> = opened.mapNotNull {
        val cut = it.indexOf('|')
        if (cut <= 0) null else it.substring(cut + 1) to (it.substring(0, cut).toIntOrNull() ?: 0)
    }.toMap()

    private fun bool(default: Boolean) = Pref(default, { k, d -> sp.getBoolean(k, d) }, { k, v -> putBoolean(k, v) })
    private fun string(default: String) = Pref(default, { k, d -> sp.getString(k, d)!! }, { k, v -> putString(k, v) })
    private fun int(default: Int) = Pref(default, { k, d -> sp.getInt(k, d) }, { k, v -> putInt(k, v) })
    private fun set() = Pref(emptySet<String>(), { k, d -> sp.getStringSet(k, d)!!.toSet() }, { k, v -> putStringSet(k, v) })

    private inner class Pref<T>(
        private val default: T,
        private val read: (String, T) -> T,
        private val write: SharedPreferences.Editor.(String, T) -> Unit,
    ) : ReadWriteProperty<Any, T> {
        private var state: MutableState<T>? = null
        private fun state(name: String) = state ?: mutableStateOf(read(name, default)).also { state = it }
        override fun getValue(thisRef: Any, property: KProperty<*>): T = state(property.name).value
        override fun setValue(thisRef: Any, property: KProperty<*>, value: T) {
            state(property.name).value = value
            sp.edit().apply { write(property.name, value) }.apply()
        }
    }
}
