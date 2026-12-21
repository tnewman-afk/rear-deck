package app.reardeck.ui

import android.text.format.DateFormat
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.reardeck.core.Deck
import app.reardeck.core.NotificationHub
import app.reardeck.core.Origin
import app.reardeck.core.PAGE_ALERTS
import app.reardeck.core.PAGE_APPS
import app.reardeck.core.RearController
import kotlinx.coroutines.delay
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** Everything in the full-screen rear window, back to front. */
@Composable
fun RearRoot(c: RearController, unit: Float) = RearUnits(unit) {
    Box(Modifier.fillMaxSize()) {
        if (c.stageShown) StageHost(c)
        if (c.drawerVisible) Drawer(c)
        PanelHost(c)
        RearPinPad(c)
        PopupLayer(c)
        LensRing(c)
        Message(c)
    }
}

@Composable
private fun Drawer(c: RearController) {
    val pager = rememberPagerState(c.page) { 2 }
    LaunchedEffect(c.page) { if (pager.currentPage != c.page) pager.animateScrollToPage(c.page) }
    LaunchedEffect(pager) { snapshotFlow { pager.settledPage }.collect { c.page = it } }

    // Keep pulling a list down past its top and the whole drawer follows, then closes.
    val pull = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput || available.y >= 0 || c.drawer.value >= 1f) return Offset.Zero
                c.pullTo(c.drawer.value - available.y / TRAVEL)
                return Offset(0f, available.y)
            }
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput || available.y <= 0) return Offset.Zero
                c.pullTo(c.drawer.value - available.y / TRAVEL)
                return Offset(0f, available.y)
            }
            override suspend fun onPreFling(available: Velocity): Velocity {
                if (c.drawer.value >= 0.999f) return Velocity.Zero
                c.settle(-available.y / TRAVEL)
                return available
            }
        }
    }

    Box(
        Modifier.fillMaxSize().drawBehind {
            // Over a running app there is no wallpaper to blur, so the backdrop has to be solid.
            drawRect(Ink.Scrim, alpha = c.drawer.value * if (c.stageShown) 0.94f else 0.5f)
        },
    ) {
        Box(
            Modifier.fillMaxSize().nestedScroll(pull).graphicsLayer {
                val p = c.drawer.value
                alpha = (p * 1.25f).coerceAtMost(1f)
                if (c.origin == Origin.Bottom) translationY = (1 - p) * size.height * 0.42f
                else translationX = (1 - p) * size.width * 0.3f
            },
        ) {
            Column(Modifier.offset(x = Panel.SAFE_LEFT.dp).width(Panel.SAFE_WIDTH.dp).fillMaxHeight()) {
                Header(c, pager.targetPage)
                HorizontalPager(pager, Modifier.fillMaxSize(), beyondViewportPageCount = 1) { page ->
                    if (page == PAGE_APPS) AppsPage(c) else AlertsPage(c)
                }
            }
            HomePill(Modifier.align(Alignment.BottomStart).offset(x = Panel.SAFE_LEFT.dp), c::closeDrawer)
        }
    }
}

private const val TRAVEL = 430f

@Composable
private fun Header(c: RearController, page: Int) {
    val now by clock()
    val context = LocalContext.current
    val time = if (DateFormat.is24HourFormat(context)) TIME_24 else TIME_12
    Row(
        Modifier.fillMaxWidth().height(100.dp).padding(start = 24.dp, top = 22.dp, end = 54.dp)
            .pointerInput(Unit) { detectTapGestures { } },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Tabs(page, NotificationHub.items.size) { c.page = it; c.tick() }
        Box(Modifier.weight(1f))
        Column(horizontalAlignment = Alignment.End) {
            Label(now.format(time), 38.sp, weight = FontWeight.Medium)
            Label(now.format(DATE), 19.sp, color = Ink.Secondary)
        }
    }
}

@Composable
private fun Tabs(page: Int, alerts: Int, select: (Int) -> Unit) {
    Row(Modifier.height(64.dp).frosted(32.dp).padding(6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        for (i in PAGE_APPS..PAGE_ALERTS) {
            val on = i == page
            Row(
                Modifier.press(if (i == PAGE_APPS) "Apps" else "Notifications") { select(i) }
                    .fillMaxHeight().clip(Smooth(26.dp)).background(if (on) Ink.CardStrong else Color.Transparent)
                    .padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.CenterVertically,
            ) {
                Glyph(if (i == PAGE_APPS) Icons.Apps else Icons.Bell, 29.dp, if (on) Ink.Primary else Ink.Secondary)
                Label(
                    if (i == PAGE_APPS) "Apps" else if (alerts == 0) "Alerts" else "$alerts",
                    24.sp, color = if (on) Ink.Primary else Ink.Secondary, weight = FontWeight.Medium,
                )
            }
        }
    }
}

/** The bar Xiaomi draws at the foot of its own rear panels, and it closes ours the same way. */
@Composable
fun HomePill(modifier: Modifier, onSwipe: () -> Unit) {
    var up by remember { mutableFloatStateOf(0f) }
    Box(
        modifier.width(Panel.SAFE_WIDTH.dp).height(38.dp).pointerInput(Unit) {
            awaitVertical(onDrag = { up -= it }, onEnd = { if (up > 40f) onSwipe(); up = 0f })
        }.pointerInput(Unit) { detectTapGestures { onSwipe() } },
        Alignment.BottomCenter,
    ) {
        Box(Modifier.padding(bottom = 13.dp).size(68.dp, 6.dp).clip(Smooth(3.dp)).background(Color(0x99FFFFFF)))
    }
}

/** Light running round the upper camera while a pop-up is on screen, in the colour of its app. */
@Composable
private fun LensRing(c: RearController) {
    val item = c.popup
    var tint by remember { mutableStateOf(Ink.Blue) }
    val turn = remember { Animatable(0f) }
    val glow = remember { Animatable(0f) }
    LaunchedEffect(item?.key, item?.time) {
        if (item == null) { glow.animateTo(0f, tween(420)); c.onPopupGone(); return@LaunchedEffect }
        tint = Deck.catalog.tint(item.pkg)
        turn.snapTo(0f)
        glow.animateTo(1f, tween(280))
        turn.animateTo(1f, tween(2100, easing = FastOutSlowInEasing))
        glow.animateTo(0.3f, tween(700))
    }
    if (glow.value <= 0.01f) return
    Box(
        Modifier.fillMaxSize().drawBehind {
            val u = size.width / Panel.WIDTH
            val center = Offset(Panel.LENS_X * u, Panel.LENS_TOP_Y * u)
            val r = (Panel.LENS_R + 5f) * u
            val box = Size(r * 2, r * 2)
            val corner = Offset(center.x - r, center.y - r)
            val sweep = 360f * (turn.value * 1.6f).coerceAtMost(1f)
            val start = -90f + 360f * turn.value
            for ((width, strength) in listOf(16f to 0.22f, 9f to 0.4f, 4.5f to 1f)) {
                drawArc(tint, start, sweep, false, corner, box, alpha = glow.value * strength, style = Stroke(width * u, cap = StrokeCap.Round))
            }
        },
    )
}

/** Soft light behind both lenses, so the camera side belongs to the app that is open beside it. */
@Composable
fun LensGlow(tint: Color, strength: () -> Float) = Box(
    Modifier.fillMaxSize().drawBehind {
        val u = size.width / Panel.WIDTH
        drawRect(
            Brush.radialGradient(
                listOf(tint.copy(alpha = 0.55f), tint.copy(alpha = 0.16f), Color.Transparent),
                Offset(Panel.LENS_X * u, size.height / 2), 420f * u,
            ),
            alpha = strength(),
        )
    },
)

@Composable
private fun Message(c: RearController) {
    var last by remember { mutableStateOf("") }
    c.message?.let { last = it }
    Box(
        Modifier.fillMaxSize().padding(start = Panel.SAFE_LEFT.dp, bottom = 58.dp),
        Alignment.BottomCenter,
    ) {
        AnimatedVisibility(
            c.message != null,
            enter = fadeIn() + slideInVertically { it / 2 } + scaleIn(initialScale = 0.9f),
            exit = fadeOut() + slideOutVertically { it / 2 } + scaleOut(targetScale = 0.9f),
        ) {
            Box(Modifier.clip(Smooth(32.dp)).background(Color(0xEB23262F)).padding(horizontal = 30.dp, vertical = 17.dp)) {
                Label(last, 24.sp, weight = FontWeight.Medium)
            }
        }
    }
}

@Composable
fun clock() = produceState(LocalDateTime.now()) {
    while (true) {
        value = LocalDateTime.now()
        delay((60 - value.second) * 1000L + 50)
    }
}

private val TIME_24 = DateTimeFormatter.ofPattern("HH:mm")
private val TIME_12 = DateTimeFormatter.ofPattern("h:mm")
private val DATE = DateTimeFormatter.ofPattern("EEE d MMM")
