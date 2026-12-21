package app.reardeck.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.reardeck.core.CoverAction
import app.reardeck.core.Deck
import app.reardeck.core.LinkState
import app.reardeck.core.NotificationHub
import app.reardeck.core.RearDeckService
import app.reardeck.core.RearPin
import app.reardeck.core.Shape

private data class Tone(val page: Color, val card: Color, val text: Color, val soft: Color, val track: Color)

private val Light = Tone(Color(0xFFF2F3F5), Color.White, Color(0xFF17181A), Color(0xFF8A8C91), Color(0xFFE4E6EA))
private val Dark = Tone(Color.Black, Color(0xFF1C1D20), Color(0xFFF0F1F3), Color(0xFF8E9096), Color(0xFF3A3C42))
private val LocalTone = compositionLocalOf { Light }

/** Setup and preferences, on the front screen, laid out like a HyperOS settings page. */
class SettingsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (Deck.prefs.enabled) Deck.startService(this)
        setContent {
            val tone = if (isSystemInDarkTheme()) Dark else Light
            CompositionLocalProvider(LocalTone provides tone) {
                var page by rememberSaveable { mutableStateOf("main") }
                BackHandler(page != "main") { page = "main" }
                Box(Modifier.fillMaxSize().background(tone.page)) {
                    AnimatedContent(page, label = "page") {
                        when (it) {
                            "popups" -> AppChoice("Pop-ups by app", "Turn off an app to keep it quiet on the rear screen. It still appears in Alerts.", { page = "main" },
                                isOn = { app -> app.pkg !in Deck.prefs.muted }, key = { app -> app.pkg },
                                set = { app, on -> Deck.prefs.muted = if (on) Deck.prefs.muted - app else Deck.prefs.muted + app })
                            "drawer" -> AppChoice("Apps in the drawer", "Turn off an app to hide it on the rear screen.", { page = "main" },
                                isOn = { app -> app.component !in Deck.prefs.hidden }, key = { app -> app.component },
                                set = { app, on -> Deck.prefs.hidden = if (on) Deck.prefs.hidden - app else Deck.prefs.hidden + app })
                            "locked" -> AppChoice("Apps allowed while locked", "Anyone who knows the Rear PIN can use these without unlocking your phone. Everything else stays shut.", { page = "main" },
                                isOn = { app -> app.pkg in Deck.prefs.allowedLocked }, key = { app -> app.pkg },
                                set = { app, on -> Deck.prefs.allowedLocked = if (on) Deck.prefs.allowedLocked + app else Deck.prefs.allowedLocked - app })
                            "pin" -> ChoosePin { page = if (it && Deck.prefs.allowedLocked.isEmpty()) "locked" else "main" }
                            else -> Main { target -> page = target }
                        }
                    }
                    // Keeps scrolled content from running under the clock.
                    Box(Modifier.fillMaxWidth().height(WindowInsets.safeDrawing.asPaddingValues().calculateTopPadding()).background(tone.page.copy(alpha = 0.94f)))
                }
            }
        }
    }
}

@Composable
private fun Main(go: (String) -> Unit) {
    val prefs = Deck.prefs
    val context = LocalContext.current
    LifecycleResumeEffect(Unit) { Deck.link.connect(); Deck.link.checkBattery(); onPauseOrDispose { } }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = pagePadding(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item { Label("Rear Deck", 34.sp, Modifier.padding(start = 12.dp, top = 28.dp, bottom = 10.dp), LocalTone.current.text) }
        item { Guide() }

        val state = Deck.link.state
        if (state != LinkState.Ready || !NotificationHub.connected || !Deck.link.unrestricted) item {
            Group("Finish setting up") {
                if (state != LinkState.Ready) Step(
                    when (state) { LinkState.NoShizuku -> "Start Shizuku"; LinkState.NeedsPermission -> "Allow Shizuku access"; else -> "Connecting to Shizuku" },
                    "Everything on the rear screen runs through it. It has to be started again after the phone restarts.",
                    if (state == LinkState.NeedsPermission) "Allow" else "Open",
                ) { if (state == LinkState.NeedsPermission) Deck.link.requestPermission() else openShizuku(context) }
                if (!Deck.link.unrestricted) Step("Battery saver", "Open Power and choose \"No restrictions\". Otherwise HyperOS pauses Rear Deck and the swipes stop working.", "Open") { openBattery(context) }
                if (!NotificationHub.connected) Step("Notification access", "Used for pop-ups and Alerts. Nothing leaves your phone.", "Allow") {
                    context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                }
            }
        }

        item {
            Group {
                Toggle("Rear Deck", "Runs on top of Xiaomi's rear screen", prefs.enabled) {
                    prefs.enabled = it
                    if (it) Deck.startService(context) else context.stopService(Intent(context, RearDeckService::class.java))
                }
            }
        }
        item {
            Group("Gestures on the rear home") {
                Toggle("Swipe up for apps", null, prefs.swipeUpApps) { prefs.swipeUpApps = it }
                Toggle("Swipe left for alerts", "Start at the right edge", prefs.swipeLeftAlerts) { prefs.swipeLeftAlerts = it }
                Toggle("Vibrate on touch", null, prefs.haptics) { prefs.haptics = it }
            }
        }
        item {
            Group("Pop-ups") {
                Toggle("Show new notifications", "Wakes the rear screen briefly, unless it is covered", prefs.popups) { prefs.popups = it }
                if (prefs.popups) {
                    Choice("Stay for", listOf("3 s" to 3, "5 s" to 5, "8 s" to 8), prefs.popupSeconds) { prefs.popupSeconds = it }
                    Toggle("While using the front screen", null, prefs.popupsWhileFrontOn) { prefs.popupsWhileFrontOn = it }
                    Toggle("While the phone is locked", "Xiaomi's own rear notifications already cover this", prefs.popupsWhenLocked) { prefs.popupsWhenLocked = it }
                    Link("Choose apps") { go("popups") }
                }
            }
        }
        item {
            Group("Apps on the rear screen") {
                Choice("When the rear is covered", listOf("To front" to CoverAction.ToFront.ordinal, "Go home" to CoverAction.Minimise.ordinal, "Nothing" to CoverAction.Nothing.ordinal), prefs.coverAction) { prefs.coverAction = it }
                Choice("Turn the rear off if untouched for", listOf("2 min" to 2, "4 min" to 4, "10 min" to 10, "Never" to 0), prefs.autoOffMinutes) { prefs.autoOffMinutes = it }
                Choice("Shape of apps", listOf("Auto" to Shape.Auto.ordinal, "Wide" to Shape.Wide.ordinal, "Phone" to Shape.Phone.ordinal), prefs.shape) { prefs.shape = it; prefs.flipped = emptySet() }
                Choice("Size of apps", listOf("Small" to 260, "Medium" to 300, "Large" to 350), prefs.stageDpi) { prefs.stageDpi = it }
                Toggle("Big ChatGPT controls", "Your ChatGPT app keeps running underneath, unchanged", prefs.chatScreen) { prefs.chatScreen = it }
                Link("Choose apps in the drawer") { go("drawer") }
            }
        }
        item {
            Group("While the phone is locked") {
                Toggle("Rear PIN", "Use apps you choose on the rear screen by entering a code there, without unlocking the phone", Deck.pin.isSet) {
                    if (it) go("pin") else Deck.pin.clear()
                }
                if (Deck.pin.isSet) {
                    val count = prefs.allowedLocked.size
                    Link(if (count == 0) "Choose allowed apps (none yet)" else "Allowed apps: $count") { go("locked") }
                    Link("Change PIN") { go("pin") }
                    Choice("Ask for it again after", listOf("1 min" to 1, "5 min" to 5, "15 min" to 15), prefs.pinMinutes) { prefs.pinMinutes = it }
                } else Toggle("Keep the open app usable", "Anyone holding the phone could use that one app until you close it. Nothing else opens.", prefs.keepWhenLocked) { prefs.keepWhenLocked = it }
            }
        }
    }
}

private fun openBattery(context: Context) {
    context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.fromParts("package", context.packageName, null)))
}

private fun openShizuku(context: Context) {
    context.packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api")?.let(context::startActivity)
}

/** Pick a code, then type it again. Only reachable with the phone unlocked, so the old one is not needed. */
@Composable
private fun ChoosePin(done: (Boolean) -> Unit) {
    val tone = LocalTone.current
    var first by rememberSaveable { mutableStateOf<String?>(null) }
    var typed by rememberSaveable { mutableStateOf("") }
    var mismatch by rememberSaveable { mutableStateOf(false) }

    fun press(d: Char) {
        mismatch = false
        typed += d
        if (typed.length < RearPin.LENGTH) return
        when (first) {
            null -> first = typed
            typed -> { Deck.pin.set(typed); return done(true) }
            else -> { first = null; mismatch = true }
        }
        typed = ""
    }

    Column(Modifier.fillMaxSize().padding(pagePadding()), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth().padding(top = 18.dp)) {
            Box(Modifier.press("Back") { done(false) }.size(48.dp), Alignment.Center) { Glyph(Icons.Back, 26.dp, tone.text) }
        }
        Box(Modifier.weight(1f))
        Label(if (first == null) "Choose a Rear PIN" else "Enter it again", 26.sp, color = tone.text)
        Label(
            if (mismatch) "Those didn't match. Start again." else "Four digits, separate from your phone's own lock",
            15.sp, Modifier.padding(top = 8.dp, bottom = 28.dp), if (mismatch) Ink.Red else tone.soft,
        )
        Dots(typed.length, 16.dp, tone.text)
        Box(Modifier.weight(1f))
        for (row in listOf("123", "456", "789", " 0<")) Row(Modifier.padding(vertical = 7.dp), Arrangement.spacedBy(22.dp)) {
            for (k in row) when (k) {
                ' ' -> Box(Modifier.size(78.dp))
                '<' -> Box(Modifier.press("Delete") { typed = typed.dropLast(1) }.size(78.dp), Alignment.Center) { Label("⌫", 26.sp, color = tone.text) }
                else -> Box(Modifier.press("$k") { press(k) }.size(78.dp).clip(CircleShape).background(tone.card), Alignment.Center) { Label("$k", 30.sp, color = tone.text) }
            }
        }
        Box(Modifier.weight(0.5f))
    }
}

/** The rear panel in miniature, with an arrow for each swipe and what it opens. */
@Composable
private fun Guide() {
    val tone = LocalTone.current
    Column(Modifier.fillMaxWidth().clip(Smooth(22.dp)).background(tone.card).padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(976f / 596f).clip(Smooth(30.dp)).background(Color(0xFF20243A))) {
            Canvas(Modifier.fillMaxSize()) {
                val u = size.width / 976f
                for (y in listOf(Panel.LENS_TOP_Y, Panel.LENS_BOTTOM_Y)) {
                    drawCircle(Color(0xFF0B0C10), Panel.LENS_R * u, Offset(Panel.LENS_X * u, y * u))
                    drawCircle(Color(0xFF2C3040), Panel.LENS_R * 0.55f * u, Offset(Panel.LENS_X * u, y * u))
                }
                arrow(Offset(636f, 560f), Offset(636f, 440f), Ink.Blue, u)
                arrow(Offset(940f, 298f), Offset(820f, 298f), Ink.Blue, u)
                arrow(Offset(636f, 36f), Offset(636f, 156f), Color(0xFF7D8296), u)
                arrow(Offset(332f, 298f), Offset(452f, 298f), Color(0xFF7D8296), u)
            }
            Box(Modifier.fillMaxSize().padding(start = 96.dp), Alignment.Center) { Label("Rear home", 13.sp, color = Color(0xFF9BA0B4)) }
        }
        GuideLine("Swipe up", "Apps", true)
        GuideLine("Swipe left from the edge", "Alerts", true)
        GuideLine("Swipe right", "Xiaomi's camera", false)
        GuideLine("Swipe down", "Xiaomi's Assistant", false)
        Label("With an app open: swipe down for Front screen and Close, left from the edge to go back, up to go home.", 13.sp, color = tone.soft, lines = 3, lineHeight = 18.sp)
    }
}

private fun DrawScope.arrow(from: Offset, to: Offset, color: Color, u: Float) {
    val d = (to - from) / (to - from).getDistance()
    val side = Offset(-d.y, d.x)
    drawLine(color, from * u, to * u, 9f * u, StrokeCap.Round)
    for (s in listOf(1f, -1f)) drawLine(color, to * u, (to - d * 30f + side * (26f * s)) * u, 9f * u, StrokeCap.Round)
}

@Composable
private fun GuideLine(gesture: String, result: String, ours: Boolean) = Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
    Label(gesture, 15.sp, color = LocalTone.current.text)
    Label(result, 15.sp, color = if (ours) Ink.Blue else LocalTone.current.soft, weight = FontWeight.Medium)
}

@Composable
private fun AppChoice(title: String, about: String, back: () -> Unit, isOn: (app.reardeck.core.AppEntry) -> Boolean, key: (app.reardeck.core.AppEntry) -> String, set: (String, Boolean) -> Unit) {
    val tone = LocalTone.current
    val apps = Deck.catalog.apps.distinctBy(key)
    LazyColumn(Modifier.fillMaxSize(), contentPadding = pagePadding()) {
        item {
            Row(Modifier.padding(top = 18.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.press("Back", onClick = back).size(48.dp), Alignment.Center) { Glyph(Icons.Back, 26.dp, tone.text) }
                Label(title, 24.sp, color = tone.text)
            }
            Label(about, 14.sp, Modifier.padding(start = 12.dp, end = 12.dp, bottom = 16.dp), tone.soft, lines = 3, lineHeight = 20.sp)
        }
        items(apps, key) { app ->
            Row(
                Modifier.fillMaxWidth().toggle(isOn(app)) { set(key(app), !isOn(app)) }.padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically,
            ) {
                AppIcon(app.component, 44.dp)
                Label(app.label, 16.sp, Modifier.weight(1f), tone.text)
                Switch(isOn(app))
            }
        }
    }
}

@Composable
private fun pagePadding(): PaddingValues {
    val bars = WindowInsets.safeDrawing.asPaddingValues()
    return PaddingValues(start = 14.dp, end = 14.dp, top = bars.calculateTopPadding(), bottom = bars.calculateBottomPadding() + 28.dp)
}

@Composable
private fun Group(title: String? = null, content: @Composable ColumnScope.() -> Unit) = Column {
    if (title != null) Label(title, 13.sp, Modifier.padding(start = 14.dp, top = 8.dp, bottom = 9.dp), LocalTone.current.soft)
    Column(Modifier.fillMaxWidth().clip(Smooth(22.dp)).background(LocalTone.current.card).padding(vertical = 6.dp), content = content)
}

@Composable
private fun Toggle(title: String, about: String?, on: Boolean, set: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().toggle(on) { set(!on) }.padding(horizontal = 18.dp, vertical = 14.dp),
    horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically,
) {
    Texts(title, about, Modifier.weight(1f))
    Switch(on)
}

@Composable
private fun Modifier.toggle(on: Boolean, flip: () -> Unit) =
    press(onClick = flip).semantics { role = Role.Switch; toggleableState = ToggleableState(on) }

@Composable
private fun Step(title: String, about: String, action: String, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp),
    horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically,
) {
    Texts(title, about, Modifier.weight(1f))
    Box(Modifier.press("$action: $title", onClick = onClick).clip(Smooth(18.dp)).background(Ink.Blue).padding(horizontal = 18.dp, vertical = 10.dp)) {
        Label(action, 15.sp, weight = FontWeight.Medium)
    }
}

@Composable
private fun Link(title: String, onClick: () -> Unit) = Row(
    Modifier.press(title, onClick = onClick).fillMaxWidth().padding(horizontal = 18.dp, vertical = 16.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Label(title, 17.sp, Modifier.weight(1f), LocalTone.current.text)
    Label("›", 20.sp, color = LocalTone.current.soft)
}

@Composable
private fun <T> Choice(title: String, options: List<Pair<String, T>>, value: T, set: (T) -> Unit) = Column(
    Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
) {
    val tone = LocalTone.current
    Label(title, 17.sp, color = tone.text)
    Row(Modifier.fillMaxWidth().clip(Smooth(14.dp)).background(tone.track).padding(3.dp)) {
        for ((name, option) in options) {
            val on = option == value
            Box(
                Modifier.weight(1f).press(name) { set(option) }.height(38.dp).clip(Smooth(12.dp)).background(if (on) Ink.Blue else Color.Transparent),
                Alignment.Center,
            ) { Label(name, 14.sp, color = if (on) Color.White else tone.text, weight = FontWeight.Medium) }
        }
    }
}

@Composable
private fun Texts(title: String, about: String?, modifier: Modifier) = Column(modifier, Arrangement.spacedBy(3.dp)) {
    Label(title, 17.sp, color = LocalTone.current.text, lines = 2)
    if (about != null) Label(about, 13.sp, color = LocalTone.current.soft, lines = 3, lineHeight = 18.sp)
}

@Composable
private fun Switch(on: Boolean) {
    val track by animateColorAsState(if (on) Ink.Blue else LocalTone.current.track, label = "track")
    val x by animateDpAsState(if (on) 22.dp else 4.dp, spring(0.7f, 700f), label = "thumb")
    Box(Modifier.size(48.dp, 30.dp).clip(CircleShape).background(track)) {
        Box(Modifier.offset(x = x, y = 4.dp).size(22.dp).clip(CircleShape).background(Color.White))
    }
}
