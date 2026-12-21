package app.reardeck.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.reardeck.core.AppEntry
import app.reardeck.core.Deck
import app.reardeck.core.RearController
import kotlinx.coroutines.launch

private const val COLUMNS = 4

@Composable
fun AppsPage(c: RearController) {
    val prefs = Deck.prefs
    val all = Deck.catalog.apps
    val apps = remember(all, prefs.hidden) { all.filter { it.component !in prefs.hidden } }
    val top = remember(apps, prefs.pinned, prefs.opened) { suggested(apps) }
    val waiting = c.stage.takeIf { !c.stageShown }
    // Items above the A–Z list, which the letter index has to skip.
    val lead = (if (waiting != null) 1 else 0) + (if (top.isEmpty()) 0 else top.size + 1)

    val grid = rememberLazyGridState()
    val scope = rememberCoroutineScope()
    var menu by remember { mutableStateOf<AppEntry?>(null) }
    var letter by remember { mutableStateOf<Char?>(null) }
    var letterY by remember { mutableFloatStateOf(0f) }
    val here by remember(apps, lead) {
        derivedStateOf { apps.getOrNull((grid.firstVisibleItemIndex - lead).coerceAtLeast(0))?.letter }
    }

    Box(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxSize()) {
            LetterIndex(
                letters = remember(apps) { apps.map { it.letter }.distinct() },
                current = letter ?: here,
                onPick = { l, y ->
                    letterY = y
                    if (l != letter) {
                        letter = l
                        c.tick()
                        val index = apps.indexOfFirst { it.letter == l }
                        if (index >= 0) scope.launch { grid.scrollToItem(index + lead) }
                    }
                },
                onDone = { letter = null },
            )
            LazyVerticalGrid(
                GridCells.Fixed(COLUMNS),
                Modifier.fillMaxSize().fadingEdge(18.dp, 70.dp),
                grid,
                contentPadding = PaddingValues(start = 2.dp, end = 26.dp, top = 12.dp, bottom = 74.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                if (waiting != null) item("waiting", { GridItemSpan(maxLineSpan) }) { WaitingCard(c, waiting.key, waiting.label) }
                if (top.isNotEmpty()) {
                    items(top, { "top:${it.component}" }) { AppCell(c, it) { menu = it } }
                    item("rule", { GridItemSpan(maxLineSpan) }) {
                        Box(Modifier.fillMaxWidth().padding(horizontal = 20.dp).height(2.dp).background(Color(0x1FFFFFFF)))
                    }
                }
                items(apps, { it.component }) { AppCell(c, it) { menu = it } }
            }
        }
        LetterBubble(letter, letterY)
        AppMenu(c, menu) { menu = null }
    }
}

/** Pinned apps first, then the ones opened here most, then a sensible start for a new install. */
private fun suggested(apps: List<AppEntry>): List<AppEntry> {
    val byComponent = apps.associateBy { it.component }
    val pinned = apps.filter { it.component in Deck.prefs.pinned }
    val used = Deck.prefs.counts().entries.sortedByDescending { it.value }.mapNotNull { byComponent[it.key] }
    val start = STARTERS.mapNotNull { pkg -> apps.firstOrNull { it.pkg == pkg } }
    return (pinned + used + start).distinct().take(maxOf(COLUMNS, (pinned.size + COLUMNS - 1) / COLUMNS * COLUMNS))
}

private val STARTERS = listOf(
    "com.android.camera", "com.whatsapp", "com.spotify.music", "com.google.android.youtube", "com.miui.gallery",
    "com.android.deskclock", "com.miui.calculator", "com.google.android.apps.messaging", "com.miui.player", "com.miui.weather2",
)

@Composable
private fun AppCell(c: RearController, app: AppEntry, onMenu: () -> Unit) {
    Column(
        Modifier.press(app.label, onLongClick = { c.tick(); onMenu() }) { c.openApp(app) }.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box {
            AppIcon(app.component, 98.dp)
            // Runs on the real rear display rather than beside the cameras.
            if (app.rearReady) Box(Modifier.align(Alignment.TopEnd).offset(x = 3.dp, y = (-3).dp).size(20.dp).background(Color(0xFF1B2030), CircleShape).padding(3.dp).background(Ink.Blue, CircleShape))
        }
        Spacer(Modifier.height(9.dp))
        Label(app.label, 21.sp, Modifier.width(138.dp), align = TextAlign.Center)
    }
}

@Composable
private fun WaitingCard(c: RearController, key: String, label: String) {
    Row(
        Modifier.padding(horizontal = 10.dp).press("Return to $label", onClick = c::resumeStage).fillMaxWidth().height(104.dp).frosted(34.dp).padding(horizontal = 18.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        AppIcon(key, 68.dp)
        Column(Modifier.weight(1f)) {
            Label(label, 26.sp, weight = FontWeight.Medium)
            Label("Tap to return", 20.sp, color = Ink.Secondary)
        }
        RoundButton(Icons.Front, "Send to front screen", 60.dp) { c.closeDrawer(); c.toFront() }
        RoundButton(Icons.Close, "Close app", 60.dp, onClick = c::closeApp)
    }
}

/** A–Z beside the lenses, where the panel's edge is straight and a thumb naturally rests. */
@Composable
private fun LetterIndex(letters: List<Char>, current: Char?, onPick: (Char, Float) -> Unit, onDone: () -> Unit) {
    val pick by rememberUpdatedState(onPick)
    Column(
        Modifier.width(48.dp).fillMaxHeight().padding(top = 8.dp, bottom = 44.dp)
            .clearAndSetSemantics { }
            .pointerInput(letters) {
                awaitEachGesture {
                    fun at(y: Float) {
                        if (letters.isEmpty()) return
                        pick(letters[(y / size.height * letters.size).toInt().coerceIn(letters.indices)], y)
                    }
                    val down = awaitFirstDown()
                    down.consume()
                    at(down.position.y)
                    while (true) {
                        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        change.consume()
                        if (!change.pressed) break
                        at(change.position.y)
                    }
                    onDone()
                }
            },
        verticalArrangement = Arrangement.SpaceEvenly, horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        for (l in letters) {
            val on = l == current
            Label("$l", if (on) 18.sp else 14.sp, color = if (on) Ink.Primary else Ink.Faint, weight = if (on) FontWeight.Bold else FontWeight.Medium, lineHeight = 15.sp)
        }
    }
}

@Composable
private fun LetterBubble(letter: Char?, y: Float) {
    var last by remember { mutableStateOf('A') }
    letter?.let { last = it }
    AnimatedVisibility(
        letter != null,
        Modifier.offset(x = 62.dp, y = 0.dp).graphicsLayer { translationY = (y - 40 * density).coerceIn(0f, 330 * density) },
        enter = fadeIn() + scaleIn(spring(0.6f, 700f), 0.6f), exit = fadeOut() + scaleOut(targetScale = 0.6f),
    ) {
        Box(Modifier.size(104.dp).clip(CircleShape).background(Ink.Blue), Alignment.Center) { Label("$last", 56.sp, weight = FontWeight.SemiBold) }
    }
}

@Composable
private fun AppMenu(c: RearController, app: AppEntry?, close: () -> Unit) {
    var last by remember { mutableStateOf<AppEntry?>(null) }
    app?.let { last = it }
    val shown = last ?: return
    val prefs = Deck.prefs
    AnimatedVisibility(app != null, enter = fadeIn(), exit = fadeOut()) {
        Box(Modifier.fillMaxSize().background(Color(0x99080A10)).pointerInput(Unit) { detectTapGestures { close() } }, Alignment.Center) {
            Column(
                Modifier.padding(bottom = 40.dp).width(560.dp).clip(Smooth(40.dp)).background(Color(0xF2262A35))
                    .pointerInput(Unit) { detectTapGestures { } }.padding(26.dp),
                verticalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
                    AppIcon(shown.component, 78.dp)
                    Column {
                        Label(shown.label, 29.sp, weight = FontWeight.Medium)
                        Label(if (shown.rearReady) "Made for the rear screen" else "Runs beside the cameras", 20.sp, color = Ink.Secondary)
                    }
                }
                val pinned = shown.component in prefs.pinned
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                    MenuButton(Icons.Front, "Front screen") { close(); c.openOnFront(shown) }
                    MenuButton(Icons.Pin, if (pinned) "Unpin" else "Pin to top") {
                        prefs.pinned = if (pinned) prefs.pinned - shown.component else prefs.pinned + shown.component; close()
                    }
                    MenuButton(Icons.Bell, if (shown.pkg in prefs.muted) "Allow pop-ups" else "No pop-ups") {
                        prefs.muted = if (shown.pkg in prefs.muted) prefs.muted - shown.pkg else prefs.muted + shown.pkg; close()
                    }
                    MenuButton(Icons.Hide, "Hide") { prefs.hidden = prefs.hidden + shown.component; close(); c.say("Hidden. Undo in Rear Deck settings") }
                }
            }
        }
    }
}

@Composable
fun MenuButton(icon: ImageVector, label: String, width: Dp = 122.dp, fill: Color = Ink.CardStrong, onClick: () -> Unit) =
    Column(
        Modifier.press(label, onClick = onClick).width(width),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(Modifier.size(76.dp).frosted(38.dp, fill), Alignment.Center) { Glyph(icon, 34.dp) }
        Label(label, 19.sp, color = Ink.Secondary, align = TextAlign.Center)
    }

/** Content dissolves into the wallpaper at the top and bottom instead of being cut off. */
fun Modifier.fadingEdge(top: Dp, bottom: Dp) = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        drawRect(Brush.verticalGradient(0f to Color.Transparent, top.toPx() / size.height to Color.Black), blendMode = BlendMode.DstIn)
        drawRect(Brush.verticalGradient(1f - bottom.toPx() / size.height to Color.Black, 1f to Color.Transparent), blendMode = BlendMode.DstIn)
    }
