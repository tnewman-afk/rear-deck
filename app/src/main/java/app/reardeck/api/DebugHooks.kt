package app.reardeck.api

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import androidx.core.os.bundleOf
import app.reardeck.core.Deck
import app.reardeck.core.EdgeGestures
import app.reardeck.core.RearNotif
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking

/**
 * Debug builds only, and only for adb. Injected touches never reach the raw panel, so this replays an
 * edge swipe through the same code a finger drives:
 * `adb shell content call --uri content://app.reardeck.contract --method swipe --arg bottom`
 */
internal object DebugHooks {
    fun run(method: String, arg: String?): Bundle = runBlocking(Dispatchers.Main) {
        val c = Deck.controller ?: return@runBlocking bundleOf("error" to "service not running")
        when (method) {
            "swipe" -> {
                val g = c.gestures ?: return@runBlocking bundleOf("error" to "no rear display")
                val (edge, from, to) = when (arg) {
                    "bottom" -> Triple(EdgeGestures.BOTTOM, 636f to 590f, 636f to 200f)
                    "right" -> Triple(EdgeGestures.RIGHT, 970f to 300f, 480f to 300f)
                    else -> Triple(EdgeGestures.TOP, 636f to 4f, 636f to 200f)
                }
                for (i in 0..14) {
                    val f = i / 14f
                    val action = if (i == 0) 0 else 2
                    g.onTouch(edge, action, from.first + (to.first - from.first) * f, from.second + (to.second - from.second) * f, SystemClock.uptimeMillis())
                    delay(16)
                }
                g.onTouch(edge, 1, to.first, to.second, SystemClock.uptimeMillis())
            }
            // Posts a pretend notification whose tap opens the given component.
            "notify" -> {
                val target = ComponentName.unflattenFromString(arg!!)!!
                val open = PendingIntent.getActivity(Deck.app, arg.hashCode(), Intent(Intent.ACTION_MAIN).setComponent(target).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE)
                val label = Deck.catalog.label(target.packageName)
                c.debugArrival(RearNotif("debug:$arg", target.packageName, label, "$label test", "Checking that this opens the right app", "Checking that this opens the right app", System.currentTimeMillis(), true, open, emptyList(), null, 0))
            }
            "open" -> Deck.catalog.apps.first { it.component == arg || it.pkg == arg }.let(c::openApp)
            "front" -> c.toFront()
            "close" -> c.closeApp()
            "popup" -> c.popup?.let(c::openNotification)
            "lock" -> c.pretendLocked = arg == "on"
            "setPin" -> Deck.pin.set(arg!!)
            "clearPin" -> Deck.pin.clear()
            "allow" -> Deck.prefs.allowedLocked = arg!!.split(",").filter { it.contains('.') }.toSet()
            "chat" -> { val p = arg!!.split("=", limit = 2); when (p[0]) { "new" -> c.chat.newChat(); "models" -> c.chat.openModels(); "closeModels" -> c.chat.closeModels(); "pick" -> c.chat.pickModel(p[1]); "effort" -> c.chat.pickEffort(p[1].toInt()); "app" -> c.chat.showApp(p[1] == "on"); else -> c.chat.act(p[0], p.getOrNull(1)?.replace('_', ' ')) } }
            "autoOff" -> c.autoOffOverrideMs = arg!!.toLong() * 1000
            "state" -> Unit
            "ignoreCover" -> c.ignoreCover = arg == "on"
            "cover" -> c.onCover(arg == "on")
            else -> return@runBlocking bundleOf("error" to "unknown")
        }
        bundleOf(
            "window" to c.windowState, "keepOn" to c.keepOn, "chatPhase" to c.chat.phase.name, "chatModel" to c.chat.model, "chatModels" to c.chat.models.joinToString("/"), "chatEffort" to "${c.chat.effort} of ${c.chat.effortRange}", "chatMessages" to c.chat.messages, "chatDraft" to c.chat.draft.length, "drawer" to c.drawer.value, "page" to c.page, "stage" to c.stage?.pkg, "stageShown" to c.stageShown, "stageReady" to c.stageReady,
            "panel" to c.panel, "popup" to c.popup?.pkg, "locked" to c.locked, "pinAsked" to (c.pinPrompt != null), "pinSet" to Deck.pin.isSet, "covered" to c.covered, "rearOn" to c.rearOn,
            "rearPackage" to c.rearPackage, "home" to c.rearIsHome, "assistant" to c.assistantOpen, "link" to Deck.link.state.name,
        )
    }
}
