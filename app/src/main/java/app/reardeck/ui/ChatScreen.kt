package app.reardeck.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.reardeck.core.ChatDeck
import app.reardeck.core.ChatDeck.Phase
import app.reardeck.core.RearController
import kotlinx.coroutines.delay
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * ChatGPT for the rear screen. The conversation in the middle is the real app's own drawing of it, so
 * pictures, diagrams, tables and code look right and can be scrolled and tapped. Its header, text box
 * and tabs are cropped off, and the controls around it are ours, big enough for the back of a phone.
 */
@Composable
fun ChatScreen(c: RearController, app: @Composable (Modifier, Int, Int, Int) -> Unit) {
    val chat = c.chat
    val u = LocalDensity.current.density
    val whole = chat.showsApp
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        Box(Modifier.offset(y = if (whole) 0.dp else TOP.dp).size(Panel.SAFE_WIDTH.dp, if (whole) Panel.HEIGHT.dp else READ.dp).clipToBounds(), Alignment.TopStart) {
            app(
                Modifier.requiredSize(Panel.SAFE_WIDTH.dp, APP_HEIGHT.dp).align(Alignment.TopStart).graphicsLayer {
                    transformOrigin = TransformOrigin(0f, 0f)
                    // requiredSize centres an oversized child; undo that, then crop or shrink.
                    val centred = (APP_HEIGHT - if (whole) Panel.HEIGHT else READ) / 2f * density
                    if (whole) {
                        val s = Panel.HEIGHT / APP_HEIGHT.toFloat()
                        scaleX = s; scaleY = s
                        translationX = (1 - s) * size.width / 2
                        translationY = centred
                    } else translationY = centred - APP_TOP * density
                },
                (Panel.SAFE_WIDTH * u).roundToInt(), (APP_HEIGHT * u).roundToInt(), DPI,
            )
        }
        if (whole) {
            if (chat.signedOut) SignIn(c)
            else if (chat.phase != Phase.Other) RoundCorner(Icons.Close, "Back to big controls", Modifier.align(Alignment.TopEnd).offset(x = (-14).dp, y = 96.dp)) { chat.showApp(false) }
            return@Box
        }
        TopBar(chat)
        if (!chat.messages && chat.phase == Phase.Ready && chat.draft.isEmpty()) Welcome()
        if (!chat.messages) BottomBar(chat, Modifier.align(Alignment.BottomStart))
        Layer(chat.phase == Phase.Recording || chat.phase == Phase.Transcribing) { Recording(chat) }
        Layer(chat.phase == Phase.Ready && chat.draft.isNotEmpty() && !chat.borrowing) { Draft(chat) }
        Layer(chat.choosing) { ModelSheet(chat) }
    }
}

private const val TOP = 84
private const val BOTTOM = 126
/** Nothing floats over the conversation; it runs down to the bar at the foot of the screen. */
private const val READ = Panel.HEIGHT - TOP - 34
/** ChatGPT's own header and its text box with tabs, in pixels at [DPI], which are what gets cropped. */
private const val APP_TOP = 134
private const val APP_BOTTOM = 252
private const val APP_HEIGHT = APP_TOP + READ + APP_BOTTOM
private const val DPI = 340
/** The same black as the camera side, so the whole rear reads as one screen. */
private val Panel0 = Color.Black

@Composable
private fun Layer(shown: Boolean, content: @Composable () -> Unit) =
    AnimatedVisibility(shown, enter = fadeIn(tween(160)), exit = fadeOut(tween(160))) {
        Box(Modifier.fillMaxSize().background(Panel0).pointerInput(Unit) { detectTapGestures { } }) { content() }
    }

@Composable
private fun TopBar(chat: ChatDeck) = Row(
    Modifier.fillMaxWidth().height(TOP.dp).background(Color.Black).padding(start = 16.dp, end = 46.dp, top = 10.dp, bottom = 6.dp),
    horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
) {
    Row(
        Modifier.press("Change model, now ${chat.model}", onClick = chat::openModels).widthIn(max = if (chat.messages) 290.dp else 420.dp).fillMaxHeight().frosted(34.dp).padding(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(13.dp).background(if (chat.phase == Phase.Answering) Green else Ink.Blue, CircleShape))
        Label(if (chat.switching) "Switching" else chat.model.ifEmpty { "Model" }, 29.sp, Modifier.weight(1f, fill = false), weight = FontWeight.Medium)
        Glyph(ChatIcons.Down, 24.dp, Ink.Secondary)
    }
    Box(Modifier.weight(1f))
    // Once there is a conversation to read, the big button moves up here out of its way.
    if (chat.messages) when (chat.phase) {
        Phase.Answering -> Pill(ChatIcons.Stop, "Stop", Color(0xFF3A3D47)) { chat.act("stop") }
        Phase.Ready -> Pill(ChatIcons.Mic, "Speak", Ink.Blue) { chat.act("dictate") }
        else -> Unit
    }
    RoundButton(ChatIcons.New, "New chat", 68.dp, Ink.Card, chat::newChat)
    RoundButton(ChatIcons.Full, "Show the ChatGPT app", 68.dp, Ink.Card) { chat.showApp(true) }
}

@Composable
private fun Welcome() = Column(
    Modifier.offset(y = TOP.dp).fillMaxWidth().height((Panel.HEIGHT - TOP - BOTTOM).dp).background(Color.Black).pointerInput(Unit) { detectTapGestures { } },
    Arrangement.spacedBy(12.dp, Alignment.CenterVertically), Alignment.CenterHorizontally,
) {
    Label("Ask anything", 46.sp, weight = FontWeight.Medium)
    Label("Tap the microphone and talk", 27.sp, color = Ink.Secondary)
}

@Composable
private fun BottomBar(chat: ChatDeck, modifier: Modifier) = Box(
    modifier.fillMaxWidth().height(BOTTOM.dp).background(Color.Black).padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 26.dp), Alignment.Center,
) {
    when (chat.phase) {
        Phase.Answering -> Wide(ChatIcons.Stop, "Stop", Ink.CardStrong) { chat.act("stop") }
        Phase.Ready -> Wide(ChatIcons.Mic, "Speak", Ink.Blue) { chat.act("dictate") }
        else -> Label("Opening ChatGPT", 26.sp, color = Ink.Secondary)
    }
}

@Composable
private fun Pill(icon: ImageVector, name: String, fill: Color, onClick: () -> Unit) =
    Box(Modifier.press(name, onClick = onClick).size(136.dp, 68.dp).clip(CircleShape).background(fill), Alignment.Center) { Glyph(icon, 44.dp) }

@Composable
private fun Wide(icon: ImageVector, name: String, fill: Color, onClick: () -> Unit) = Row(
    Modifier.press(name, onClick = onClick).widthIn(min = 400.dp).fillMaxHeight().clip(CircleShape).background(fill).padding(horizontal = 40.dp),
    Arrangement.spacedBy(18.dp, Alignment.CenterHorizontally), Alignment.CenterVertically,
) { Glyph(icon, 48.dp); Label(name, 34.sp, weight = FontWeight.Medium) }

@Composable
private fun Recording(chat: ChatDeck) {
    val writing = chat.phase == Phase.Transcribing
    Column(Modifier.fillMaxSize().padding(bottom = 40.dp), Arrangement.SpaceEvenly, Alignment.CenterHorizontally) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(20.dp)) {
            Label(if (writing) "Writing it down" else "Listening", 44.sp, weight = FontWeight.Medium)
            Wave(!writing)
            if (!writing) Label(elapsed(chat.recordingSince), 30.sp, color = Ink.Secondary)
        }
        if (!writing) Row(horizontalArrangement = Arrangement.spacedBy(38.dp), verticalAlignment = Alignment.CenterVertically) {
            Big(Icons.Close, "Cancel", 116.dp, Ink.CardStrong) { chat.act("cancel") }
            Big(ChatIcons.Tick, "Done", 164.dp, Color.White, Color.Black) { chat.act("tick") }
            Big(ChatIcons.Send, "Send", 116.dp, Ink.Blue) { chat.act("sendRecording") }
        }
    }
}

/** What was heard, to check before it goes. */
@Composable
private fun Draft(chat: ChatDeck) = Column(Modifier.fillMaxSize().padding(start = 34.dp, end = 34.dp, top = 30.dp, bottom = 34.dp)) {
    Label("You said", 24.sp, color = Ink.Secondary)
    Box(Modifier.weight(1f).fillMaxWidth().padding(vertical = 12.dp).verticalScroll(rememberScrollState())) {
        Label(chat.draft, 38.sp, lines = 40, lineHeight = 50.sp)
    }
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(34.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
        Big(Icons.Close, "Clear", 104.dp, Ink.CardStrong) { chat.act("clear") }
        Big(ChatIcons.Send, "Send", 136.dp, Ink.Blue) { chat.act("send") }
        Big(ChatIcons.Mic, "Add more", 104.dp, Ink.CardStrong) { chat.act("dictate") }
    }
}

@Composable
private fun ModelSheet(chat: ChatDeck) = Column(Modifier.fillMaxSize().padding(start = 28.dp, end = 28.dp, top = 24.dp)) {
    Row(Modifier.fillMaxWidth().padding(end = 40.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Column {
            Label("Model", 24.sp, color = Ink.Secondary)
            Label(if (chat.switching) "Switching" else chat.model, 36.sp, weight = FontWeight.Medium)
        }
        RoundButton(Icons.Close, "Close", 72.dp, Ink.CardStrong, chat::closeModels)
    }
    if (chat.models.isEmpty()) {
        Box(Modifier.fillMaxSize().padding(bottom = 80.dp), Alignment.Center) { Label(if (chat.loading) "Getting your models" else "Couldn't read the models. Try the full app.", 27.sp, color = Ink.Secondary) }
        return@Column
    }
    if (chat.effortRange.last > chat.effortRange.first) {
        Label("Thinking", 24.sp, Modifier.padding(top = 18.dp, bottom = 10.dp), Ink.Secondary)
        Row(Modifier.fillMaxWidth().height(72.dp).frosted(36.dp).padding(8.dp), Arrangement.spacedBy(8.dp)) {
            for (step in chat.effortRange) {
                val on = step <= chat.effort
                Box(Modifier.weight(1f).press("Thinking level ${step - chat.effortRange.first + 1}") { chat.pickEffort(step) }.fillMaxHeight().clip(CircleShape).background(if (on) Ink.Blue else Ink.Card))
            }
        }
    }
    Column(Modifier.fillMaxWidth().padding(top = 18.dp).weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 90.dp), Arrangement.spacedBy(12.dp)) {
        for (pair in chat.models.chunked(2)) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
            for (name in pair) {
                val on = chat.model.startsWith(name)
                Box(Modifier.weight(1f).press(name) { chat.pickModel(name) }.height(92.dp).frosted(34.dp, if (on) Ink.Blue else Ink.Card), Alignment.Center) { Label(name, 30.sp, weight = FontWeight.Medium) }
            }
            if (pair.size == 1) Box(Modifier.weight(1f))
        }
    }
}

@Composable
private fun SignIn(c: RearController) = Column(
    Modifier.fillMaxSize().background(Panel0).pointerInput(Unit) { detectTapGestures { } }.padding(bottom = 30.dp),
    Arrangement.spacedBy(22.dp, Alignment.CenterVertically), Alignment.CenterHorizontally,
) {
    Label("Log in to ChatGPT first", 40.sp, weight = FontWeight.Medium)
    Label("Do it once on the front screen, then come back here", 25.sp, color = Ink.Secondary)
    Box(Modifier.height(110.dp).padding(top = 14.dp)) { Wide(Icons.Front, "Open on the front", Ink.Blue, c::toFront) }
}

@Composable
private fun Big(icon: ImageVector, name: String, size: Dp, fill: Color, ink: Color = Color.White, onClick: () -> Unit) = Column(
    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp),
) {
    Box(Modifier.press(name, onClick = onClick).size(size).clip(CircleShape).background(fill), Alignment.Center) { Glyph(icon, size * 0.46f, ink) }
    Label(name, 24.sp, color = Ink.Secondary, align = TextAlign.Center)
}

@Composable
private fun RoundCorner(icon: ImageVector, name: String, modifier: Modifier, onClick: () -> Unit) =
    Box(modifier) { RoundButton(icon, name, 72.dp, Color(0xE6303440), onClick) }

@Composable
private fun Wave(moving: Boolean) {
    val t by rememberInfiniteTransition(label = "wave").animateFloat(0f, 6.2832f, infiniteRepeatable(tween(1300, easing = LinearEasing), RepeatMode.Restart), label = "t")
    Box(Modifier.size(420.dp, 96.dp).drawBehind {
        val n = 25
        val step = size.width / n
        for (i in 0 until n) {
            val shape = sin(Math.PI * (i + 0.5) / n).toFloat()
            val h = if (moving) size.height * (0.14f + 0.8f * shape * (0.5f + 0.5f * sin(t * 2 + i * 0.75f)) * (0.6f + 0.4f * sin(t + i * 1.9f))) else size.height * 0.12f
            drawRoundRect(Ink.Blue, Offset(i * step + step * 0.25f, (size.height - h) / 2), Size(step * 0.5f, h), CornerRadius(step))
        }
    })
}

/** Rings breathing round both lenses while ChatGPT listens. */
@Composable
fun ListeningLight(on: Boolean) = AnimatedVisibility(on, enter = fadeIn(tween(300)), exit = fadeOut(tween(300))) {
    val t by rememberInfiniteTransition(label = "listen").animateFloat(0f, 1f, infiniteRepeatable(tween(1100), RepeatMode.Reverse), label = "t")
    Box(Modifier.fillMaxSize().drawBehind {
        val u = size.width / Panel.WIDTH
        for (y in listOf(Panel.LENS_TOP_Y, Panel.LENS_BOTTOM_Y)) for ((width, strength) in listOf(16f to 0.25f, 6f to 0.9f)) {
            drawCircle(Ink.Blue, (Panel.LENS_R + 5f) * u, Offset(Panel.LENS_X * u, y * u), alpha = strength * (0.35f + 0.65f * t), style = Stroke(width * u))
        }
    })
}

@Composable
private fun elapsed(since: Long): String {
    var now by remember { mutableLongStateOf(android.os.SystemClock.uptimeMillis()) }
    LaunchedEffect(since) { while (true) { now = android.os.SystemClock.uptimeMillis(); delay(250) } }
    val s = ((now - since) / 1000).coerceAtLeast(0)
    return "%d:%02d".format(s / 60, s % 60)
}

private val Green = Color(0xFF2BC48A)

private object ChatIcons {
    val Mic = Icons.line("M12 3.5a3 3 0 0 1 3 3v5a3 3 0 0 1 -6 0v-5a3 3 0 0 1 3 -3z M6 11.5a6 6 0 0 0 12 0 M12 17.5v3")
    val Tick = Icons.line("M5 12.5l4.5 4.5l9.5 -10")
    val Send = Icons.line("M12 19.5v-15 M5.5 11l6.5 -6.5l6.5 6.5")
    val Stop = Icons.line("M8 7h8a1 1 0 0 1 1 1v8a1 1 0 0 1 -1 1h-8a1 1 0 0 1 -1 -1v-8a1 1 0 0 1 1 -1z")
    val New = Icons.line("M12 5v14 M5 12h14")
    val Down = Icons.line("M6 9.5l6 6l6 -6")
    val Full = Icons.line("M4.5 9.5v-5h5 M14.5 4.5h5v5 M19.5 14.5v5h-5 M9.5 19.5h-5v-5")
}
