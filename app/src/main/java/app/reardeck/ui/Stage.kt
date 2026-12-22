package app.reardeck.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.os.SystemClock
import android.view.MotionEvent
import android.view.Surface
import android.view.TextureView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import app.reardeck.core.ChatDeck
import app.reardeck.core.Deck
import app.reardeck.core.PAGE_ALERTS
import app.reardeck.core.RearController
import app.reardeck.core.StageApp
import kotlin.math.roundToInt

/**
 * The running app, beside the cameras. It lives on its own virtual display that is exactly this big,
 * so it lays itself out for the space it really has instead of hiding buttons under the lenses.
 */
@Composable
fun StageHost(c: RearController) {
    val app = c.stage ?: return
    val tall = c.isTall(app.pkg)
    val chat = c.chatShown
    val viewWidth = if (tall && !chat) 460 else Panel.SAFE_WIDTH
    val u = LocalDensity.current.density
    // Tall gives phone-shaped apps a portrait display and shrinks the picture to fit.
    val bufferWidth = if (tall) 560 else (Panel.SAFE_WIDTH * u).roundToInt()
    val bufferHeight = if (tall) 726 else (Panel.HEIGHT * u).roundToInt()
    val dpi = if (tall) Deck.prefs.stageDpi * 5 / 6 else Deck.prefs.stageDpi
    // ChatGPT draws the replies in all of its windows at the density of whichever was set up last, so a
    // smaller one here shrinks the text on the front. Its stage has the front's density and as many
    // more pixels to match: the same layout, and the view shrinks the picture back to size.
    // The odd one makes ChatGPT rebuild its window whenever it changes screens. With no difference at
    // all it keeps the old screen's keyboard, and nothing can be typed on the new one.
    val sharper = if (c.onChatStage) c.frontDpi + 1 else null
    fun StageView.show(width: Int, height: Int, density: Int) {
        val by = (sharper ?: density) / density.toFloat()
        configure((width * by).roundToInt(), (height * by).roundToInt(), sharper ?: density)
    }

    Box(Modifier.fillMaxSize().drawBehind { drawRect(Color.Black, alpha = c.stageIn.value.coerceIn(0f, 1f)) }) {
        // The app's own background, carried on behind the cameras and into any space beside it.
        val edge = if (c.stageReady && c.gate(app.pkg) == RearController.Gate.Open && !chat) c.stageEdge else emptyList()
        if (edge.size > 1) Box(Modifier.fillMaxSize().drawBehind { drawRect(Brush.verticalGradient(edge), alpha = c.stageIn.value.coerceIn(0f, 1f)) })
        else if (!chat || !c.stageReady) LensGlow(Deck.catalog.tint(app.key)) { c.stageIn.value.coerceIn(0f, 1f) }
        if (chat) ListeningLight(c.chat.phase == ChatDeck.Phase.Recording)
        Box(
            Modifier.offset(x = (Panel.SAFE_LEFT + (Panel.SAFE_WIDTH - viewWidth) / 2).dp).size(viewWidth.dp, Panel.HEIGHT.dp).graphicsLayer {
                val p = c.stageIn.value
                val s = 0.62f + 0.38f * p
                scaleX = s; scaleY = s
                translationY = (1f - p) * size.height * 0.2f
                alpha = (p * 1.4f).coerceIn(0f, 1f)
                clip = true
                // Square once it has settled, so there is no seam where the background carries on.
                shape = if (p < 0.99f || !c.stageReady) Smooth(48.dp) else RectangleShape
            }.background(if (edge.size > 1) Color.Transparent else Color.Black),
        ) {
            // Each stage gets a surface of its own, so neither can draw into the other's.
            key(c.onChatStage) {
                if (chat) ChatScreen(c) { modifier, w, h, density -> AndroidView({ StageView(it, c) }, modifier) { it.show(w, h, density) } }
                else AndroidView({ StageView(it, c) }, Modifier.fillMaxSize()) { it.show(bufferWidth, bufferHeight, dpi) }
            }
            androidx.compose.animation.AnimatedVisibility(!c.stageReady, enter = fadeIn(tween(0)), exit = fadeOut(tween(260))) { LaunchScreen(app) }
            if (c.gate(app.pkg) != RearController.Gate.Open) LockedScreen(app)
        }

        // Only a hint: the swipes themselves, home from here and back from the right, are Xiaomi's.
        Box(Modifier.align(Alignment.BottomStart).offset(x = (Panel.SAFE_LEFT + Panel.SAFE_WIDTH / 2 - 60).dp, y = (-9).dp).size(120.dp, 6.dp).clip(CircleShape).background(Color(0x8CFFFFFF)))
        // Swipe down from the top: controls for this app.
        Box(
            Modifier.offset(x = (Panel.SAFE_LEFT + 60).dp).width((Panel.SAFE_WIDTH - 180).dp).height(26.dp).pointerInput(Unit) {
                var down = 0f
                awaitVertical(onDrag = { down += it; if (down > 26f && !c.panel) { c.tick(); c.panel = true } }, onEnd = { down = 0f })
            },
        )
    }
}

@Composable
private fun LaunchScreen(app: StageApp) = Column(
    Modifier.fillMaxSize().background(Color(0xFF12141B)),
    Arrangement.spacedBy(22.dp, Alignment.CenterVertically), Alignment.CenterHorizontally,
) {
    AppIcon(app.key, 128.dp)
    Label(app.label, 26.sp, color = Ink.Secondary)
}

@Composable
private fun LockedScreen(app: StageApp) = Column(
    Modifier.fillMaxSize().background(Color(0xFF12141B)).pointerInput(Unit) { detectTapGestures { } },
    Arrangement.spacedBy(18.dp, Alignment.CenterVertically), Alignment.CenterHorizontally,
) {
    Glyph(Icons.Lock, 72.dp, Ink.Secondary)
    Label("Unlock to keep using ${app.label}", 26.sp, weight = FontWeight.Medium)
}

/** The strip that drops from the top while an app is open: send it to the front, reshape it, close it. */
@Composable
fun PanelHost(c: RearController) {
    var last by remember { mutableStateOf<StageApp?>(null) }
    val current = if (c.stageShown) c.stage else c.rearPackage?.takeIf { !c.rearIsHome }?.let {
        StageApp(Deck.catalog.byPackage(it)?.component ?: it, it, Deck.catalog.label(it))
    }
    current?.let { last = it }
    val app = last ?: return
    if (c.panel) Box(Modifier.fillMaxSize().background(Color(0x59000000)).pointerInput(Unit) { detectTapGestures { c.panel = false } })
    AnimatedVisibility(
        c.panel, Modifier.offset(x = (Panel.SAFE_LEFT + 14).dp, y = 14.dp),
        enter = slideInVertically(spring(0.78f, 420f)) { -it - 40 } + fadeIn(), exit = slideOutVertically(tween(200)) { -it - 40 } + fadeOut(),
    ) {
        Column(
            Modifier.width(630.dp).clip(Smooth(46.dp)).background(Color(0xF51E212B)).pointerInput(Unit) {
                var up = 0f
                awaitVertical(onDrag = { up += it }, onEnd = { if (up < -24f) c.panel = false; up = 0f })
            }.padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
                AppIcon(app.key, 72.dp)
                Column {
                    Label(app.label, 29.sp, weight = FontWeight.Medium)
                    Label("On the rear screen", 20.sp, color = Ink.Secondary)
                }
            }
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                MenuButton(Icons.Front, "Front screen", 134.dp, Ink.Blue, c::toFront)
                if (c.stageShown && !c.chatShown) {
                    val tall = c.isTall(app.pkg)
                    MenuButton(if (tall) Icons.Wide else Icons.Tall, if (tall) "Wide" else "Phone shape", 134.dp, onClick = c::flipShape)
                }
                MenuButton(Icons.Bell, "Alerts", 134.dp) { c.openDrawer(PAGE_ALERTS) }
                MenuButton(Icons.Close, "Close", 134.dp, onClick = c::closeApp)
            }
        }
    }
}

/** Shows the stage's pixels and hands every touch to it. */
@SuppressLint("ViewConstructor", "ClickableViewAccessibility")
private class StageView(context: Context, private val c: RearController) : TextureView(context), TextureView.SurfaceTextureListener {
    private var surface: Surface? = null
    private var bw = 0
    private var bh = 0
    private var dpi = 0
    private val toStage = Matrix()
    private val chat = c.onChatStage

    // Not opaque: where the app draws nothing, the black behind this shows instead of the wallpaper.
    init { surfaceTextureListener = this; isOpaque = false }

    fun configure(width: Int, height: Int, density: Int) {
        if (width == bw && height == bh && density == dpi) return
        bw = width; bh = height; dpi = density
        surfaceTexture?.setDefaultBufferSize(bw, bh)
        surface?.let { c.onStageSurface(it, bw, bh, dpi, chat) }
    }

    override fun onSurfaceTextureAvailable(st: SurfaceTexture, width: Int, height: Int) {
        st.setDefaultBufferSize(bw, bh)
        surface = Surface(st).also { c.onStageSurface(it, bw, bh, dpi, chat) }
    }

    // TextureView resets the buffer to its own size; the stage's size is what counts.
    override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, width: Int, height: Int) = st.setDefaultBufferSize(bw, bh)

    override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
        c.onStageSurfaceGone()
        surface?.release()
        surface = null
        return true
    }

    private val sample = Bitmap.createBitmap(24, 14, Bitmap.Config.ARGB_8888)
    private var sampledAt = 0L

    override fun onSurfaceTextureUpdated(st: SurfaceTexture) {
        c.onStageFrame()
        val now = SystemClock.uptimeMillis()
        if (now - sampledAt < 250) return
        sampledAt = now
        runCatching {
            getBitmap(sample)
            // Transparent means the app draws nothing there, which shows as black.
            val edge = List(sample.height) { y -> Color(sample.getPixel(0, y)).let { if (it.alpha < 0.5f) Color.Black else it.copy(alpha = 1f) } }
            if (edge != c.stageEdge) c.stageEdge = edge
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        parent?.requestDisallowInterceptTouchEvent(true)
        toStage.setScale(bw / width.toFloat(), bh / height.toFloat())
        val copy = MotionEvent.obtain(event).apply { transform(toStage) }
        c.touchStage(copy)
        copy.recycle()
        return true
    }
}
