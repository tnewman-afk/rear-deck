package app.reardeck.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.keyframes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.reardeck.core.Deck
import app.reardeck.core.RearController
import app.reardeck.core.RearPin
import kotlinx.coroutines.delay

/**
 * The Rear PIN screen. Dots beside the cameras and keys on the right, all of it above the strip at
 * the foot of the panel that belongs to Xiaomi's home gesture.
 */
@Composable
fun RearPinPad(c: RearController) {
    val prompt = c.pinPrompt ?: return
    var typed by remember(prompt) { mutableStateOf("") }
    var note by remember(prompt) { mutableStateOf<String?>(null) }
    var misses by remember(prompt) { mutableIntStateOf(0) }
    val shake = remember { Animatable(0f) }

    LaunchedEffect(prompt) {
        // Keeps a wait counting down, and shows it straight away when one is already running.
        while (true) {
            when (val r = Deck.pin.refusal()) {
                is RearPin.Result.Wait -> note = "Try again in ${r.seconds} s"
                RearPin.Result.Blocked -> note = "Unlock your phone to try again"
                else -> if (note?.startsWith("Try again in") == true) note = null
            }
            delay(500)
        }
    }
    LaunchedEffect(misses) {
        if (misses > 0) shake.animateTo(0f, keyframes { durationMillis = 380; -22f at 50; 20f at 120; -14f at 200; 8f at 280 })
    }

    fun press(digit: Char) {
        if (typed.length >= RearPin.LENGTH || Deck.pin.refusal() != null) return
        c.tick()
        typed += digit
        if (note?.startsWith("Wrong") == true) note = null
        if (typed.length < RearPin.LENGTH) return
        when (val r = c.enterPin(typed)) {
            RearPin.Result.Right -> Unit
            is RearPin.Result.Wrong -> { note = if (r.left == 1) "Wrong PIN, 1 try left" else "Wrong PIN"; misses++ }
            is RearPin.Result.Wait -> { note = "Try again in ${r.seconds} s"; misses++ }
            RearPin.Result.Blocked -> { note = "Unlock your phone to try again"; misses++ }
        }
        typed = ""
    }

    Box(Modifier.fillMaxSize().background(Color(0xFF0D0F16)).pointerInput(Unit) { detectTapGestures { } }) {
        LensGlow(Deck.catalog.tint(prompt.icon)) { 0.8f }
        Column(
            Modifier.offset(x = 306.dp, y = 84.dp).width(252.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            AppIcon(prompt.icon, 96.dp)
            Label("Rear PIN", 32.sp, weight = FontWeight.Medium)
            Dots(typed.length, 20.dp, Ink.Primary, Modifier.graphicsLayer { translationX = shake.value * density })
            Label(note ?: "To use ${prompt.label}", 21.sp, color = if (note == null) Ink.Secondary else Color(0xFFFF8A80), lines = 2, align = TextAlign.Center, lineHeight = 27.sp)
        }
        Column(Modifier.offset(x = 584.dp, y = 38.dp), Arrangement.spacedBy(12.dp)) {
            for (row in listOf("123", "456", "789")) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                for (d in row) Key("$d", "$d") { press(d) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Key(null, "Cancel") { c.cancelPin() }
                Key("0", "0") { press('0') }
                Key("⌫", "Delete") { c.tick(); typed = typed.dropLast(1) }
            }
        }
    }
}

@Composable
private fun Key(text: String?, name: String, onClick: () -> Unit) = Box(
    Modifier.press(name, onClick = onClick).size(102.dp).clip(CircleShape)
        .background(if (text?.singleOrNull()?.isDigit() == true) Ink.Card else Color.Transparent), Alignment.Center,
) {
    if (text == null) Glyph(Icons.Close, 34.dp, Ink.Secondary) else Label(text, if (text == "⌫") 34.sp else 42.sp, weight = FontWeight.Medium)
}

@Composable
fun Dots(filled: Int, size: Dp, color: Color, modifier: Modifier = Modifier) = Row(
    modifier.padding(vertical = size / 3).semantics { contentDescription = "$filled of ${RearPin.LENGTH} digits entered" },
    Arrangement.spacedBy(size),
) {
    repeat(RearPin.LENGTH) { i ->
        Box(Modifier.size(size).clip(CircleShape).background(if (i < filled) color else Color.Transparent).border(size / 9, color.copy(alpha = if (i < filled) 1f else 0.5f), CircleShape))
    }
}
