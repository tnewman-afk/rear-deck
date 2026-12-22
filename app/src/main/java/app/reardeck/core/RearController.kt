package app.reardeck.core

import android.app.KeyguardManager
import android.app.Notification
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.display.DisplayManager
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.Settings
import android.util.DisplayMetrics
import android.util.Log
import android.view.Display
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.Surface
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.AndroidUiDispatcher
import app.reardeck.server.IRearServer
import app.reardeck.server.RearServer
import app.reardeck.ui.RearActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/** An app running on the stage. [key] identifies its icon. */
data class StageApp(val key: String, val pkg: String, val label: String)

/** Which edge the drawer was pulled from; it animates in from there. */
enum class Origin { Bottom, Right }

const val PAGE_APPS = 0
const val PAGE_ALERTS = 1

/** The rear screen's state and everything that changes it. Main thread only. */
class RearController(private val context: Context) : SensorEventListener {
    /** Includes the display's frame clock, which the drawer and stage animations run on. */
    private val scope = CoroutineScope(SupervisorJob() + AndroidUiDispatcher.Main)
    private val prefs get() = Deck.prefs
    private val link get() = Deck.link
    private val displays = context.getSystemService(DisplayManager::class.java)
    private val keyguard = context.getSystemService(KeyguardManager::class.java)
    private val sensors = context.getSystemService(SensorManager::class.java)
    private val vibrator = context.getSystemService(Vibrator::class.java)
    private var window: RearActivity? = null
    private var windowUp = false
    var gestures: EdgeGestures? = null
        private set

    // Drawer
    val drawer = Animatable(0f)
    var origin by mutableStateOf(Origin.Bottom)
        private set
    var page by mutableIntStateOf(PAGE_APPS)
    var expanded by mutableStateOf<String?>(null)

    // Stage
    var stage by mutableStateOf<StageApp?>(null)
        private set
    var stageShown by mutableStateOf(false)
        private set
    /** False until the app has drawn, which is when its launch screen gives way. */
    var stageReady by mutableStateOf(false)
        private set
    /** ChatGPT has a stage of its own; so does whatever is opened from inside it. See [StageHost]. */
    var onChatStage by mutableStateOf(false)
        private set
    val stageIn = Animatable(0f)
    /** Colours down the app's left edge, top to bottom, which carry on behind the cameras. */
    var stageEdge by mutableStateOf<List<Color>>(emptyList())
    var panel by mutableStateOf(false)
    private var pending: ((IRearServer) -> Int)? = null
    private var pendingFallback: String? = null
    private var surfaceReady = false
    private var emptyChecks = 0
    private var launchedAt = 0L

    /** Drives ChatGPT's rear screen while that is the app on the stage. */
    val chat = ChatDeck(this)
    val chatShown get() = stageShown && stage?.pkg == ChatDeck.PACKAGE && prefs.chatScreen

    // Rear screen
    var popup by mutableStateOf<RearNotif?>(null)
        private set
    var message by mutableStateOf<String?>(null)
        private set
    var locked by mutableStateOf(false)
        private set
    var covered by mutableStateOf(false)
        private set
    var rearOn by mutableStateOf(false)
        private set
    var rearPackage by mutableStateOf<String?>(null)
        private set
    var rearIsHome by mutableStateOf(true)
        private set
    var assistantOpen by mutableStateOf(false)
        private set
    /** The front screen's density, which follows the "Display size" setting. */
    var frontDpi by mutableIntStateOf(DisplayMetrics.DENSITY_XXHIGH)
        private set

    /** From a pop-up's arrival until its light has faded. */
    private var popupShowing by mutableStateOf(false)
    val interactive get() = drawerVisible || stageShown || panel || pinPrompt != null
    private val wantsWindow get() = interactive || popupShowing || message != null

    val drawerVisible get() = drawer.value > 0.001f
    /** Our own gestures only listen on Xiaomi's rear home; anywhere else the edges belong to the app. */
    val edgesActive get() = rearOn && rearIsHome && !assistantOpen && !interactive
    val topEdgeActive get() = rearOn && !rearIsHome && rearPackage != CAMERA && !interactive

    private var popupJob: Job? = null
    private var messageJob: Job? = null
    private var coverJob: Job? = null
    private var checkJob: Job? = null

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(id: Int) = Unit
        override fun onDisplayRemoved(id: Int) = Unit
        override fun onDisplayChanged(id: Int) { if (id == REAR) readDisplay() else if (id == Display.DEFAULT_DISPLAY) readFront() }
    }

    private val screen = object : BroadcastReceiver() {
        override fun onReceive(c: Context, intent: Intent) {
            readLock()
            // The lock screen can arrive a moment after the front screen goes off.
            if (intent.action == Intent.ACTION_SCREEN_OFF) scope.launch { delay(600); readLock(); delay(4500); readLock() }
        }
    }

    fun start() {
        displays.getDisplay(REAR)?.let { rear ->
            val m = DisplayMetrics().also { @Suppress("DEPRECATION") rear.getRealMetrics(it) }
            gestures = EdgeGestures(this, maxOf(m.widthPixels, m.heightPixels), minOf(m.widthPixels, m.heightPixels))
        }
        readDisplay()
        readFront()
        displays.registerDisplayListener(displayListener, null)
        context.registerReceiver(screen, IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON); addAction(Intent.ACTION_SCREEN_OFF); addAction(Intent.ACTION_USER_PRESENT)
        })
        rearProximity()?.let { sensors.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL) }
            ?: Log.w(TAG, "no rear proximity sensor; cover detection is off")
        readLock()
        scope.launch { snapshotFlow { chatShown && stageReady && inUse }.collect(chat::onShown) }
        // Nothing runs on a timer unless someone is using the rear.
        scope.launch { snapshotFlow { rearOn && (interactive || rearUnlocked || attended) }.collectLatest { if (it) guardOpenApp() } }
        scope.launch {
            snapshotFlow { keepOn }.collect { on ->
                link.holdAwake(rear = on, stage = on && stageShown)
                // The app's own display slept along with the rear, and a wake lock alone does not wake it.
                if (on && stageShown) runCatching { link.server?.injectKey(KeyEvent.KEYCODE_WAKEUP, true) }
            }
        }
        scope.launch { link.taskChanges.collect { refresh(assistant = false) } }
        scope.launch {
            // Runs once now and again whenever Shizuku comes back, so a new server learns both.
            link.connected.collectLatest {
                refresh(assistant = true)
                launch { snapshotFlow { Triple(edgesActive && prefs.swipeUpApps, edgesActive && prefs.swipeLeftAlerts, topEdgeActive) }
                    .collect { (bottom, right, top) -> runCatching { link.server?.setEdges(bottom, right, top) } } }
                snapshotFlow { wantsWindow }.collectLatest { if (it) keepWindowShown() else window?.hide() }
            }
        }
        scope.launch { NotificationHub.arrivals.collect(::onArrival) }
        scope.launch { NotificationHub.removals.collect { if (popup?.key == it) hidePopup() } }
    }

    fun stop() {
        sensors.unregisterListener(this)
        runCatching { context.unregisterReceiver(screen) }
        displays.unregisterDisplayListener(displayListener)
        window?.finish()
        window = null
        link.holdAwake(rear = false, stage = false)
        Deck.scope.launch { link.call { it.setEdges(false, false, false); it.closeStage() } }
        scope.cancel()
    }

    // ---- the rear window ------------------------------------------------------------------------

    /**
     * Raises the window and keeps an eye on it for as long as it is wanted.
     *
     * If it is raised while Xiaomi's go-home animation is finishing, HyperOS can leave it in front but
     * never displayed. It would then swallow every touch, and the rear would seem frozen. So a window
     * that is not truly visible is thrown away and made afresh, and if even that fails the rear screen
     * is handed back.
     */
    private suspend fun keepWindowShown() {
        link.call { it.showRear() }
        delay(700)
        var misses = 0
        while (true) {
            val shown = window?.isShowing() == true
            when {
                !rearOn || shown -> misses = 0
                ++misses > 3 -> {
                    Log.w(TAG, "giving the rear screen back")
                    window?.finishAndRemoveTask()
                    window = null
                    windowUp = false
                    return reset()
                }
                windowUp -> {
                    Log.w(TAG, "the rear window is in front but not displayed; replacing it")
                    val stuck = window
                    window = null
                    windowUp = false
                    stuck?.finishAndRemoveTask()
                    delay(120)
                    link.call { it.showRear() }
                }
                // Hidden rather than stuck. If that was on purpose, onWindowHidden is about to end this.
                misses > 1 -> return reset()
            }
            delay(600)
        }
    }

    /** For tests: wanted, and really on screen. */
    val windowState get() = "$wantsWindow/${window?.isShowing() == true}"

    fun onWindowShown(activity: RearActivity) {
        window = activity
        windowUp = true
        if (!wantsWindow) activity.hide() // Whatever it was raised for is already over.
    }

    /** Something took its place: Xiaomi's home gesture, or an app on the real rear display. */
    fun onWindowHidden(activity: RearActivity) {
        if (window !== activity) return // One that was replaced; its successor is what counts.
        windowUp = false
        // Going to sleep hides the window too, slightly before the display reports being off. In that
        // case leave everything alone, so an open app is still there on waking.
        scope.launch { delay(400); readDisplay(); resetIfReplaced() }
    }

    private fun resetIfReplaced() { if (!windowUp && rearOn) reset() }

    private fun reset() {
        pinPrompt = null
        popupJob?.cancel()
        popup = null
        popupShowing = false
        message = null
        panel = false
        scope.launch { drawer.snapTo(0f) }
        if (stageShown) {
            stageShown = false
            link.holdAwake(rear = false, stage = false)
            scope.launch { stageIn.snapTo(0f) }
        }
    }

    fun onWindowGone(activity: RearActivity) { if (window === activity) window = null }

    fun onBack() {
        when {
            pinPrompt != null -> cancelPin()
            panel -> panel = false
            drawerVisible -> closeDrawer()
            chatShown && chat.onBack() -> Unit
            stageShown -> back()
            else -> hidePopup()
        }
    }

    /** For checking notifications without waiting for, or opening, a real one. */
    fun debugArrival(item: RearNotif) { NotificationHub.items.add(0, item); showPopup(item) }

    fun openPanel() { touched(); tick(); panel = true }

    /** Shizuku stopped and took the stage with it. Start clean when it returns. */
    fun onServerLost() {
        stage = null
        stageShown = false
        stageReady = false
        onChatStage = false
        surfaceReady = false
        pending = null
        panel = false
        hidePopup()
        scope.launch { drawer.snapTo(0f); stageIn.snapTo(0f) }
    }

    private fun readDisplay() {
        val on = displays.getDisplay(REAR)?.state == Display.STATE_ON
        if (on == rearOn) return
        rearOn = on
        if (on) {
            touched()
            checkAssistantSoon()
            // Xiaomi may have put its home, or its own lock-screen content, on top meanwhile.
            scope.launch { delay(1200); resetIfReplaced() }
        } else {
            lockRear()
            hidePopup()
            panel = false
            scope.launch { drawer.snapTo(0f) }
        }
    }

    /** Asked of the display itself: this app's own resources follow whichever screen it drew on last. */
    private fun readFront() {
        val m = DisplayMetrics()
        @Suppress("DEPRECATION") displays.getDisplay(Display.DEFAULT_DISPLAY)?.getRealMetrics(m)
        if (m.densityDpi > 0) frontDpi = m.densityDpi
    }

    /** Debug builds can act as if the phone were locked, to test this without locking it. */
    var pretendLocked = false
        set(value) { field = value; readLock() }

    private fun readLock() {
        locked = pretendLocked || keyguard.isKeyguardLocked
        if (!locked) { rearUnlocked = false; pinPrompt = null; Deck.pin.phoneUnlocked() }
    }

    // ---- using apps while the phone is locked ---------------------------------------------------

    enum class Gate { Open, Pin, Refused }
    data class PinPrompt(val icon: String, val label: String, val then: () -> Unit)

    /** The Rear PIN has been entered. Lasts until the rear sleeps, is covered or is left alone. */
    private var rearUnlocked by mutableStateOf(false)
    var pinPrompt by mutableStateOf<PinPrompt?>(null)
        private set
    private var lastTouch = 0L

    /** The one place that decides whether an app may be used right now. */
    fun gate(pkg: String): Gate = when {
        !locked || pkg == CAMERA -> Gate.Open
        Deck.pin.isSet -> if (pkg !in prefs.allowedLocked) Gate.Refused else if (rearUnlocked) Gate.Open else Gate.Pin
        prefs.keepWhenLocked && pkg == stage?.pkg -> Gate.Open
        else -> Gate.Refused
    }

    /** An app is on the rear and may be touched. */
    val inUse get() = stageShown && stage?.let { gate(it.pkg) } == Gate.Open

    /** Touched within the last [ATTENTION_MS]. */
    private var attended by mutableStateOf(false)

    /**
     * Xiaomi's rear display sleeps after about ten seconds. An open app holds it on; the drawer and
     * the PIN pad do too, but only while someone is actually touching them.
     */
    val keepOn get() = (inUse && !leftAlone) || (interactive && attended)

    /** An app is open but nobody has touched the rear for [Prefs.autoOffMinutes]. */
    private var leftAlone by mutableStateOf(false)
    /** Debug builds shorten the wait, to test it without sitting through it. */
    var autoOffOverrideMs = 0L

    private fun checkLeftAlone() {
        // Talking to ChatGPT, or waiting for its answer, is not being idle.
        if (chatShown && (chat.phase == ChatDeck.Phase.Recording || chat.phase == ChatDeck.Phase.Answering)) lastTouch = SystemClock.uptimeMillis()
        val limit = if (autoOffOverrideMs > 0) autoOffOverrideMs else prefs.autoOffMinutes * 60_000L
        leftAlone = limit > 0 && SystemClock.uptimeMillis() - lastTouch > limit
    }

    fun touched() { lastTouch = SystemClock.uptimeMillis(); attended = true; leftAlone = false }

    /** Runs [action] if [pkg] may be used, after asking for the PIN if that is what it takes. */
    private fun guarded(pkg: String, icon: String, label: String, action: () -> Unit) {
        readLock() // Asked afresh: the broadcast about it can be a moment late.
        when (gate(pkg)) {
            Gate.Open -> action()
            Gate.Pin -> { touched(); pinPrompt = PinPrompt(icon, label, action) }
            Gate.Refused -> say(if (Deck.pin.isSet) "$label isn't allowed while locked" else "Unlock your phone to open apps")
        }
    }

    fun enterPin(pin: String): RearPin.Result = Deck.pin.check(pin).also {
        if (it != RearPin.Result.Right) return@also
        touched()
        rearUnlocked = true
        val next = pinPrompt?.then
        pinPrompt = null
        next?.invoke()
    }

    fun cancelPin() {
        pinPrompt = null
        if (stageShown && stage?.let { gate(it.pkg) } != Gate.Open) minimise()
    }

    private fun lockRear() { rearUnlocked = false; pinPrompt = null }

    /** Watches for the phone locking under an open app, and for a rear left unattended. */
    private suspend fun guardOpenApp() {
        while (true) {
            delay(1000)
            if (attended && SystemClock.uptimeMillis() - lastTouch > ATTENTION_MS) attended = false
            readLock()
            checkLeftAlone()
            if (rearUnlocked && SystemClock.uptimeMillis() - lastTouch > prefs.pinMinutes * 60_000L) lockRear()
            val open = stage ?: continue
            if (stageShown && pinPrompt == null && gate(open.pkg) == Gate.Pin) pinPrompt = PinPrompt(open.key, open.label) { }
        }
    }

    // ---- what Xiaomi's side is doing ------------------------------------------------------------

    /** It may have opened or closed Xiaomi's Assistant, which changes what the bottom edge is for. */
    fun onTouchElsewhere() { touched(); if (rearIsHome && !interactive) checkAssistantSoon() }

    private fun checkAssistantSoon() {
        checkJob?.cancel()
        checkJob = scope.launch { delay(380); refresh(true); delay(900); refresh(true) }
    }

    private suspend fun refresh(assistant: Boolean) {
        val s = link.call { it.state(assistant) } ?: return
        rearPackage = s.getString("rearPackage")
        rearIsHome = s.getBoolean("rearIsHome", true)
        if (assistant) assistantOpen = s.getBoolean("assistant")
        if (!rearIsHome) assistantOpen = false
        val apps = s.getString("stagePackage")
        val chat = s.getString("chatStagePackage")
        if (onChatStage) followStage(chat, apps) else followStage(apps, chat)
    }

    /** [top] is in front on the stage in use, and [waiting] is on the other one. */
    private fun followStage(top: String?, waiting: String?) {
        val current = stage
        if (current == null) {
            // Several apps can be open here at once. When the top one leaves, offer the next.
            if (!stageShown) if (top != null) follow(top, onChatStage) else if (waiting != null) follow(waiting, !onChatStage)
            return
        }
        if (top == null) {
            // Gone while waiting, for instance because it was opened on the front instead.
            if (!stageShown) { stage = null; if (waiting != null) follow(waiting, !onChatStage); return }
            // The app finished itself. Two readings, because a launch passes through empty too.
            if (stageShown && stageReady && pending == null && ++emptyChecks >= 2) {
                emptyChecks = 0
                if (waiting == null || waiting == current.pkg) dropStage() else { stageReady = false; follow(waiting, !onChatStage) }
            }
            else if (stageShown && stageReady) scope.launch { delay(350); refresh(false) }
            return
        }
        emptyChecks = 0
        if (top != current.pkg) follow(top, onChatStage)
    }

    private fun follow(pkg: String, chatStage: Boolean) {
        stage = StageApp(Deck.catalog.byPackage(pkg)?.component ?: pkg, pkg, Deck.catalog.label(pkg))
        onChatStage = chatStage || pkg == ChatDeck.PACKAGE
    }

    // ---- drawer ---------------------------------------------------------------------------------

    fun beginPull(from: Origin) {
        touched()
        origin = from
        page = if (from == Origin.Right) PAGE_ALERTS else PAGE_APPS
        expanded = null
        hidePopup()
        tick()
    }

    fun pullTo(progress: Float) { scope.launch { drawer.snapTo(progress.coerceIn(0f, 1f)) } }

    /** [velocity] is in screens per second, positive while opening. */
    fun settle(velocity: Float = 0f) {
        val open = if (kotlin.math.abs(velocity) > 0.9f) velocity > 0 else drawer.value > 0.42f
        scope.launch { drawer.animateTo(if (open) 1f else 0f, SETTLE, velocity) }
    }

    fun openDrawer(target: Int) {
        if (!drawerVisible) origin = Origin.Bottom
        page = target
        panel = false
        hidePopup()
        scope.launch { drawer.animateTo(1f, SETTLE) }
    }

    fun closeDrawer() { expanded = null; scope.launch { drawer.animateTo(0f, SETTLE) } }

    // ---- opening things -------------------------------------------------------------------------

    fun openApp(entry: AppEntry) {
        if (!ready()) return
        guarded(entry.pkg, entry.component, entry.label) {
            prefs.countLaunch(entry.component)
            val allowLocked = locked
            val onStage = { openOnStage(StageApp(entry.component, entry.pkg, entry.label), null) { it.launchOnStage(entry.component, allowLocked) } }
            if (runsNatively(entry)) openNative(entry.pkg, { it.launchNative(entry.component) }, onStage) else onStage()
        }
    }

    /** While locked, HyperOS keeps the real rear display to itself, so rear-ready apps use the stage too. */
    private fun runsNatively(entry: AppEntry) = !Deck.catalog.prefersStage(entry) && (!locked || entry.pkg == CAMERA)

    fun openNotification(item: RearNotif) {
        if (!ready()) return
        hidePopup()
        val app = Deck.catalog.byPackage(item.pkg)
        val open = item.open ?: return app?.let(::openApp) ?: say("Nothing to open")
        guarded(item.pkg, app?.component ?: item.pkg, item.app) {
            if (item.clearable) NotificationHub.dismiss(item)
            val target = StageApp(app?.component ?: item.pkg, item.pkg, item.app)
            val allowLocked = locked
            val onStage = { openOnStage(target, app?.component) { it.sendOnStage(open, allowLocked) } }
            if (app != null && runsNatively(app)) openNative(item.pkg, { it.sendNative(open) }, onStage) else onStage()
        }
    }

    fun openOnFront(entry: AppEntry) = front { it.launchOnFront(entry.component) }

    fun openOnFront(item: RearNotif) {
        val open: PendingIntent = item.open ?: return Deck.catalog.byPackage(item.pkg)?.let { openOnFront(it) } ?: Unit
        if (item.clearable) NotificationHub.dismiss(item)
        front { it.sendOnFront(open) }
    }

    private fun front(block: (IRearServer) -> Int) {
        if (!ready()) return
        hidePopup()
        closeDrawer()
        scope.launch { say(if (link.call(block) == RearServer.OK) "Opened on the front screen" else "Couldn't open that") }
    }

    private fun openNative(pkg: String, block: (IRearServer) -> Int, otherwise: () -> Unit) {
        scope.launch {
            if (link.call(block) == RearServer.OK) {
                panel = false
                stageIn.snapTo(0f)
                stageShown = false
                drawer.animateTo(0f, SETTLE)
                refresh(false)
            } else if (pkg != CAMERA) otherwise() else say("Couldn't open the camera")
        }
    }

    private fun openOnStage(app: StageApp, fallback: String?, launch: (IRearServer) -> Int) {
        touched()
        val sameStage = onChatStage == (app.pkg == ChatDeck.PACKAGE)
        stage = app
        onChatStage = app.pkg == ChatDeck.PACKAGE
        stageReady = false
        stageEdge = emptyList()
        launchedAt = 0L
        emptyChecks = 0
        pending = launch
        pendingFallback = fallback
        panel = false
        val already = stageShown && surfaceReady && sameStage
        stageShown = true
        link.holdAwake(rear = true, stage = true)
        scope.launch { stageIn.animateTo(1f, SETTLE) }
        scope.launch { drawer.animateTo(0f, tween(260)) }
        if (already) scope.launch { runPending() }
    }

    private suspend fun runPending() {
        val launch = pending ?: return
        pending = null
        val fallback = pendingFallback
        when (link.call(launch)) {
            RearServer.OK -> Unit
            RearServer.ERR_LOCKED -> { say("Unlock your phone to open apps"); return dropStage() }
            else -> { say("Couldn't open ${stage?.label ?: "that"}"); return dropStage() }
        }
        link.holdAwake(rear = true, stage = true)
        val target = stage ?: return
        val there = link.call { it.arrived(target.pkg, if (fallback == null) 4000 else 1600) } == true ||
            // Some notifications only poke a background service. Open the app itself instead.
            fallback != null && link.call { it.launchOnStage(fallback, locked && gate(target.pkg) == Gate.Open); it.arrived(target.pkg, 4000) } == true
        if (stage?.key != target.key) return // Something else was opened meanwhile.
        if (!there) { say("${target.label} wouldn't open here"); return dropStage() }
        launchedAt = SystemClock.uptimeMillis()
        delay(1000)
        stageReady = true // Never leave the launch screen up if the app draws nothing new.
        refresh(false)
    }

    // ---- stage ----------------------------------------------------------------------------------

    fun onStageSurface(surface: Surface, width: Int, height: Int, dpi: Int, chat: Boolean) {
        scope.launch {
            val id = link.call { it.openStage(surface, width, height, dpi, prefs.keepWhenLocked || Deck.pin.isSet, chat) } ?: -1
            if (id < 0) { say("Couldn't start the rear app window"); return@launch dropStage() }
            surfaceReady = true
            link.holdAwake(rear = true, stage = true)
            if (pending != null) runPending() else stageReady = true
        }
    }

    fun onStageSurfaceGone() {
        surfaceReady = false
        scope.launch { link.call { it.setStageSurface(null) } }
    }

    /** Frames from before the launch, or just after it, are the empty display and not the app. */
    fun onStageFrame() {
        if (!stageReady && launchedAt != 0L && SystemClock.uptimeMillis() - launchedAt > 380) stageReady = true
    }

    fun touchStage(event: MotionEvent) {
        if (gate(stage?.pkg ?: return) != Gate.Open) return
        runCatching { link.server?.injectTouch(event) }
    }

    fun back() { if (gate(stage?.pkg ?: return) != Gate.Open) return minimise(); tick(); runCatching { link.server?.injectKey(KeyEvent.KEYCODE_BACK, true) } }

    /** Back to Xiaomi's rear home. The app waits, paused, and the drawer offers it again. */
    fun minimise() {
        panel = false
        scope.launch {
            stageIn.animateTo(0f, SETTLE)
            stageShown = false
            link.holdAwake(rear = false, stage = false)
        }
    }

    fun resumeStage() { stage?.let { guarded(it.pkg, it.key, it.label, ::showStage) } }

    private fun showStage() {
        touched()
        stageReady = false
        stageShown = true
        link.holdAwake(rear = true, stage = true)
        scope.launch { stageIn.animateTo(1f, SETTLE) }
        closeDrawer()
    }

    fun toFront() {
        panel = false
        scope.launch {
            val ok = link.call { if (stageShown || rearIsHome) it.stageToFront() else it.rearToFront() } == RearServer.OK
            if (!ok) return@launch say("Couldn't move it to the front")
            tick()
            if (stage != null && (stageShown || rearIsHome)) dropStage()
        }
    }

    fun closeApp() {
        panel = false
        if (!stageShown && !rearIsHome) { scope.launch { link.call { it.goRearHome() } }; return }
        scope.launch { link.call { it.closeStageApp() }; dropStage() }
    }

    fun isTall(pkg: String): Boolean {
        val usual = when (Shape.entries[prefs.shape]) {
            Shape.Auto -> Deck.catalog.byPackage(pkg)?.landscapeOnly != true
            Shape.Wide -> false
            Shape.Phone -> true
        }
        return usual != (pkg in prefs.flipped)
    }

    fun flipShape() {
        val pkg = stage?.pkg ?: return
        prefs.flipped = if (pkg in prefs.flipped) prefs.flipped - pkg else prefs.flipped + pkg
        panel = false
    }

    private fun dropStage() {
        pending = null
        scope.launch {
            stageIn.animateTo(0f, SETTLE)
            stageShown = false
            stage = null
            stageReady = false
            link.holdAwake(rear = false, stage = false)
            refresh(false)
        }
    }

    // ---- pop-ups --------------------------------------------------------------------------------

    private fun onArrival(item: RearNotif) {
        if (!prefs.popups || item.pkg in prefs.muted || covered) return
        if (locked && !prefs.popupsWhenLocked) return
        val frontOn = displays.getDisplay(Display.DEFAULT_DISPLAY)?.state == Display.STATE_ON
        if (frontOn && !locked && !prefs.popupsWhileFrontOn) return
        if (drawerVisible && page == PAGE_ALERTS) return
        if (stageShown && stage?.pkg == item.pkg) return
        showPopup(item)
    }

    fun showPopup(item: RearNotif) {
        popupJob?.cancel()
        popupJob = scope.launch {
            if (!rearOn) { link.call { it.wake(REAR) }; delay(260) }
            popup = item
            popupShowing = true
            tick()
            delay(prefs.popupSeconds * 1000L)
            popup = null
        }
    }

    fun hidePopup() { popupJob?.cancel(); popup = null }

    /** The card and its light have finished leaving. */
    fun onPopupGone() { if (popup == null) popupShowing = false }

    fun popupToDrawer(item: RearNotif) {
        openDrawer(PAGE_ALERTS)
        expanded = item.key
    }

    /** While locked, the rear shows exactly as much as the phone's own lock screen is set to. */
    fun hides(item: RearNotif): Boolean {
        if (!locked || gate(item.pkg) == Gate.Open || item.visibility == Notification.VISIBILITY_PUBLIC) return false
        val allowed = Settings.Secure.getInt(context.contentResolver, "lock_screen_allow_private_notifications", 0) == 1
        return item.visibility == Notification.VISIBILITY_SECRET || !allowed
    }

    fun say(text: String) {
        messageJob?.cancel()
        message = text
        messageJob = scope.launch { delay(2200); message = null }
    }

    /** The app the rear is showing, on the stage or on the real display. Used to vet API callers. */
    val currentPackage get() = if (stageShown) stage?.pkg else rearPackage.takeIf { !rearIsHome }

    private fun ready(): Boolean {
        if (link.server != null) return true
        link.connect()
        say("Start Shizuku on your phone first")
        return false
    }

    fun tick() {
        if (prefs.haptics) runCatching { vibrator.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK)) }
    }

    // ---- cover detection ------------------------------------------------------------------------

    private fun rearProximity(): Sensor? = sensors.getSensorList(Sensor.TYPE_ALL)
        .filter { val n = it.name.lowercase(); "proximity" in n && ("back" in n || "rear" in n) && it.reportingMode == Sensor.REPORTING_MODE_ON_CHANGE }
        .maxByOrNull { if (it.isWakeUpSensor) 1 else 0 }

    /** Debug builds can pretend the rear is clear, to test with the phone lying on it. */
    var ignoreCover = false
        set(value) { field = value; if (value) { coverJob?.cancel(); covered = false } }

    override fun onSensorChanged(event: SensorEvent) {
        if (ignoreCover) return
        event.values.firstOrNull()?.let { onCover(it >= 0 && it < event.sensor.maximumRange * 0.2f) }
    }

    fun onCover(near: Boolean) {
        if (near == covered) return
        coverJob?.cancel()
        covered = near
        Log.i(TAG, "rear ${if (near) "covered" else "uncovered"}")
        if (near) coverJob = scope.launch {
            hidePopup()
            delay(1300) // Long enough that a passing hand does not count.
            lockRear()
            if (drawerVisible) closeDrawer()
            if (stageShown) when (CoverAction.entries[prefs.coverAction]) {
                CoverAction.ToFront -> if (locked) minimise() else toFront()
                CoverAction.Minimise -> minimise()
                CoverAction.Nothing -> Unit
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit

    companion object {
        const val TAG = "RearDeck"
        const val REAR = 1
        const val CAMERA = "com.android.camera"
        private const val ATTENTION_MS = 20_000L
        private val SETTLE = spring<Float>(dampingRatio = 0.86f, stiffness = 380f)
    }
}
