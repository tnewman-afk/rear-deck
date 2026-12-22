package app.reardeck.core

import android.os.Bundle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import android.os.SystemClock
import kotlinx.coroutines.launch

/** State of ChatGPT's rear screen. The app does the work; ChatBridge reads it and presses its buttons. */
class ChatDeck(private val c: RearController) {
    enum class Phase { Opening, Ready, Recording, Transcribing, Answering, Other }

    var phase by mutableStateOf(Phase.Opening)
        private set
    var draft by mutableStateOf("")
        private set
    /** The conversation has something in it to read. */
    var messages by mutableStateOf(false)
        private set
    /** The user asked for the app itself, for typing, attachments or its menus. */
    var fullApp by mutableStateOf(false)
        private set
    var signedOut by mutableStateOf(false)
        private set
    /** The bridge has typed a letter to bring up the model button. Not something the user said. */
    val borrowing get() = draft == "x"
    val showsApp get() = fullApp || (phase == Phase.Other && !choosing)

    // Model sheet
    var choosing by mutableStateOf(false)
        private set
    var loading by mutableStateOf(false)
        private set
    var models by mutableStateOf<List<String>>(emptyList())
        private set
    var effort by mutableIntStateOf(0)
        private set
    var effortRange by mutableStateOf(0..0)
        private set
    val model get() = Deck.prefs.chatModel

    var recordingSince by mutableLongStateOf(0L)
        private set
    private var asked = false

    fun onShown(shown: Boolean) {
        if (shown) { phase = Phase.Opening; asked = false; call { it.chatOpen(true) }; keyboard() }
        else { choosing = false; fullApp = false; call { it.chatOpen(false); it.stageKeyboard(true) } }
    }

    fun onState(b: Bundle) {
        b.getString("model")?.takeIf { it.isNotEmpty() }?.let { Deck.prefs.chatModel = it }
        val name = b.getString("phase")
        if (name == "models") {
            loading = false
            b.getStringArrayList("models")?.let { models = it }
            effort = b.getInt("effort")
            effortRange = b.getInt("effortMin")..b.getInt("effortMax")
            return
        }
        switching = false
        val next = when (name) {
            "ready" -> Phase.Ready
            "recording" -> Phase.Recording
            "transcribing" -> Phase.Transcribing
            "answering" -> Phase.Answering
            "other" -> Phase.Other
            else -> Phase.Opening
        }
        if (next == Phase.Recording && phase != Phase.Recording) recordingSince = SystemClock.uptimeMillis()
        phase = next
        draft = b.getString("draft").orEmpty()
        messages = b.getBoolean("messages")
        signedOut = b.getBoolean("signIn")
        if (next == Phase.Ready) loading = false
        // Once per opening, so a model picked on the front screen shows up here too.
        if (next == Phase.Ready && !asked && draft.isEmpty()) { asked = true; act("readModel") }
    }

    fun act(action: String, arg: String? = null) { c.tick(); call { it.chatAct(action, arg) } }

    fun newChat() { c.tick(); messages = false; phase = Phase.Opening; call { it.chatNew(); it.chatAct("refresh", null) } }

    fun openModels() { choosing = true; loading = true; act("models") }
    fun closeModels() { choosing = false }
    /** A change takes ChatGPT's own menus a few seconds; say so rather than show the old name. */
    var switching by mutableStateOf(false)
        private set
    fun pickModel(name: String) { choosing = false; switching = true; act("model", name) }
    fun pickEffort(step: Int) { effort = step; switching = true; act("effort", "$step") }

    /**
     * The text box starts out unfocused either way: going in, so that tapping it brings up a keyboard,
     * and coming back, so that no keyboard is left over the conversation.
     */
    fun showApp(on: Boolean) { fullApp = on; c.tick(); keyboard(); call { it.chatAct("leaveText", null) } }

    /** True if it was used up here rather than by ChatGPT. */
    fun onBack(): Boolean = when {
        choosing -> { closeModels(); true }
        fullApp && phase != Phase.Other -> { showApp(false); true }
        phase == Phase.Recording -> { act("cancel"); true }
        else -> false
    }

    /** Our buttons open ChatGPT's text box only to use it, which must not raise a keyboard. */
    private fun keyboard() { val on = fullApp; call { it.stageKeyboard(on) } }

    private fun call(block: (app.reardeck.server.IRearServer) -> Unit) { Deck.scope.launch { Deck.link.call(block) } }

    companion object { const val PACKAGE = "com.openai.chatgpt" }
}
