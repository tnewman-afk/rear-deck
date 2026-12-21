package app.reardeck.ui

import android.text.format.DateUtils
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.awaitVerticalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.gestures.verticalDrag
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.reardeck.core.NotificationHub
import app.reardeck.core.RearAction
import app.reardeck.core.RearController
import app.reardeck.core.RearNotif
import kotlinx.coroutines.launch

@Composable
fun AlertsPage(c: RearController) {
    val items = NotificationHub.items
    if (items.isEmpty()) return EmptyAlerts()
    LazyColumn(
        Modifier.fillMaxSize().fadingEdge(18.dp, 70.dp),
        contentPadding = PaddingValues(start = 20.dp, end = 30.dp, top = 12.dp, bottom = 78.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        items(items, { it.key }) { item ->
            Box(Modifier.animateItem()) {
                Dismissable(item.clearable, { NotificationHub.dismiss(item) }) { AlertCard(c, item) }
            }
        }
        if (items.any { it.clearable }) item("clear") {
            Row(Modifier.fillMaxWidth(), Arrangement.Center) {
                Row(
                    Modifier.press("Clear all") { NotificationHub.dismissAll(); c.tick() }.height(62.dp).frosted(31.dp).padding(horizontal = 28.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
                ) {
                    Glyph(Icons.Clear, 28.dp)
                    Label("Clear all", 23.sp, weight = FontWeight.Medium)
                }
            }
        }
    }
}

@Composable
private fun EmptyAlerts() = Column(
    Modifier.fillMaxSize().padding(bottom = 70.dp),
    Arrangement.spacedBy(16.dp, Alignment.CenterVertically), Alignment.CenterHorizontally,
) {
    Box(Modifier.size(108.dp).frosted(54.dp), Alignment.Center) { Glyph(Icons.Bell, 50.dp, Ink.Secondary) }
    Label(if (NotificationHub.connected) "You're all caught up" else "Notification access is off", 27.sp, weight = FontWeight.Medium)
    if (!NotificationHub.connected) Label("Open Rear Deck on the front screen to turn it on", 21.sp, color = Ink.Secondary)
}

/** First tap opens the card up, the second opens the app here on the back. */
@Composable
private fun AlertCard(c: RearController, item: RearNotif) {
    val open = c.expanded == item.key
    val hidden = c.hides(item)
    var replying by remember(open) { mutableStateOf<RearAction?>(null) }
    Column(
        Modifier.press { if (open) c.openNotification(item) else { c.expanded = item.key; c.tick() } }
            .fillMaxWidth().frosted(36.dp, if (open) Color(0x33FFFFFF) else Ink.Card)
            .animateContentSize(spring(0.85f, 500f)).padding(20.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            Avatar(item, hidden)
            Column(Modifier.weight(1f)) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Label(if (hidden) item.app else item.title, 27.sp, Modifier.weight(1f), weight = FontWeight.Medium)
                    Label(ago(item.time), 19.sp, color = Ink.Faint)
                }
                Label(
                    if (hidden) "New notification" else if (open) item.long else item.text, 23.sp, Modifier.padding(top = 4.dp),
                    color = Ink.Secondary, lines = if (open) 9 else 2, lineHeight = 30.sp,
                )
            }
        }
        AnimatedVisibility(open, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
            Row(
                Modifier.padding(top = 18.dp).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                val answers = replying
                if (answers == null) {
                    Chip("Open here", Ink.Blue) { c.openNotification(item) }
                    Chip("Front screen") { c.openOnFront(item) }
                    if (c.gate(item.pkg) == RearController.Gate.Open) for (a in item.actions) Chip(a.title) {
                        if (a.replies != null) replying = a
                        else { runCatching { a.intent.send() }.onFailure { c.say("That didn't work") }; c.tick() }
                    }
                } else {
                    Chip("Back") { replying = null }
                    for (text in answers.replies.orEmpty()) Chip(text, Ink.Blue) {
                        c.say(if (NotificationHub.reply(answers, text)) "Sent \"$text\"" else "Couldn't send that")
                        replying = null
                    }
                }
            }
        }
    }
}

@Composable
private fun Avatar(item: RearNotif, hidden: Boolean) {
    val picture = item.picture.takeIf { !hidden }
    Box(Modifier.size(70.dp)) {
        if (picture == null) AppIcon(item.pkg, 66.dp) else {
            Image(picture, null, Modifier.size(64.dp).clip(CircleShape))
            AppIcon(item.pkg, 30.dp, Modifier.align(Alignment.BottomEnd))
        }
    }
}

@Composable
private fun Chip(text: String, fill: Color = Ink.CardStrong, onClick: () -> Unit) =
    Box(Modifier.press(text, onClick = onClick).height(60.dp).frosted(30.dp, fill).padding(horizontal = 24.dp), Alignment.Center) {
        Label(text, 22.sp, weight = FontWeight.Medium)
    }

private fun ago(time: Long): String {
    val now = System.currentTimeMillis()
    return if (now - time < DateUtils.MINUTE_IN_MILLIS) "now"
    else DateUtils.getRelativeTimeSpanString(time, now, DateUtils.MINUTE_IN_MILLIS, DateUtils.FORMAT_ABBREV_ALL).toString()
}

/** Swipe left to clear. Rightwards is left alone because that pages back to the apps. */
@Composable
private fun Dismissable(enabled: Boolean, onDismiss: () -> Unit, content: @Composable () -> Unit) {
    val x = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    Box(
        Modifier.pointerInput(enabled) {
            if (!enabled) return@pointerInput
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val start = awaitHorizontalTouchSlopOrCancellation(down.id) { change, over -> if (over < 0) change.consume() } ?: return@awaitEachGesture
                val ended = horizontalDrag(start.id) { change ->
                    val dx = change.positionChange().x
                    change.consume()
                    scope.launch { x.snapTo((x.value + dx).coerceAtMost(0f)) }
                }
                scope.launch {
                    if (ended && x.value < -size.width * 0.3f) { x.animateTo(-size.width * 1.2f, tween(170)); onDismiss() }
                    else x.animateTo(0f, spring(0.75f, 500f))
                }
            }
        }.graphicsLayer { translationX = x.value; alpha = 1f + x.value / (size.width * 1.1f) },
    ) { content() }
}

/** The brief card that drops in when something arrives. */
@Composable
fun PopupLayer(c: RearController) {
    var item by remember { mutableStateOf<RearNotif?>(null) }
    val slide = remember { Animatable(0f) }
    LaunchedEffect(c.popup) {
        val next = c.popup
        if (next != null) {
            item = next
            slide.animateTo(1f, spring(0.72f, 420f))
        } else {
            slide.animateTo(0f, tween(240))
            item = null
        }
    }
    val shown = item ?: return
    val hidden = c.hides(shown)
    if (!c.interactive) Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { c.hidePopup() } })
    Box(
        Modifier.offset(x = Panel.SAFE_LEFT.dp).size(Panel.SAFE_WIDTH.dp, 210.dp).pointerInput(shown.key) {
            var moved = 0f
            awaitVertical(onDrag = { moved += it }, onEnd = {
                if (moved < -24f) c.hidePopup() else if (moved > 40f) c.popupToDrawer(shown)
                moved = 0f
            })
        }.graphicsLayer {
            translationY = (slide.value - 1f) * size.height
            val s = 0.86f + 0.14f * slide.value.coerceAtMost(1f)
            scaleX = s; scaleY = s
        },
    ) {
        Row(
            Modifier.offset(x = 16.dp, y = 20.dp).padding(end = 62.dp).press("Notification from ${shown.app}") { c.popupToDrawer(shown) }
                .fillMaxWidth().height(142.dp).clip(Smooth(44.dp)).background(Color(0xF01B1E27)).padding(horizontal = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            Avatar(shown, hidden)
            Column(Modifier.weight(1f).padding(vertical = 14.dp).fillMaxHeight(), Arrangement.Center) {
                Label(if (hidden) shown.app else shown.title, 28.sp, weight = FontWeight.Medium)
                Label(
                    if (hidden) "New notification" else shown.text.ifEmpty { shown.app }, 23.sp, Modifier.padding(top = 3.dp),
                    color = Ink.Secondary, lines = 2, lineHeight = 29.sp, align = TextAlign.Start,
                )
            }
        }
    }
}

/** Vertical drags only, leaving taps and horizontal drags for whatever else wants them. */
suspend fun PointerInputScope.awaitVertical(onDrag: (Float) -> Unit, onEnd: () -> Unit) = awaitEachGesture {
    val down = awaitFirstDown(requireUnconsumed = false)
    val start = awaitVerticalTouchSlopOrCancellation(down.id) { change, over -> change.consume(); onDrag(over) } ?: return@awaitEachGesture
    verticalDrag(start.id) { onDrag(it.positionChange().y); it.consume() }
    onEnd()
}
