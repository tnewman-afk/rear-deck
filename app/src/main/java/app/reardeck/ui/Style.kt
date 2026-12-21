package app.reardeck.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.reardeck.core.Deck

/** HyperOS's palette on the rear: white on blurred wallpaper, one blue for actions. */
object Ink {
    val Primary = Color.White
    val Secondary = Color(0xB3FFFFFF)
    val Faint = Color(0x66FFFFFF)
    val Card = Color(0x24FFFFFF)
    val CardStrong = Color(0x3DFFFFFF)
    val Blue = Color(0xFF3482FF)
    val Red = Color(0xFFFA5151)
    val Scrim = Color(0xFF0A0C14)
    /** The bright top edge that Xiaomi's frosted rear cards have. */
    val Edge = Brush.verticalGradient(listOf(Color(0x59FFFFFF), Color(0x14FFFFFF), Color(0x0AFFFFFF)))
}

/** On the rear, 1.dp and 1.sp are one pixel of the 976-wide panel, whatever density the ROM reports. */
@Composable
fun RearUnits(unit: Float, content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalDensity provides Density(unit, 1f), content = content)

/** A continuous-curvature corner, the shape HyperOS uses for icons and cards. */
class Smooth(private val radius: Dp) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val w = size.width
        val h = size.height
        val r = with(density) { radius.toPx() }.coerceAtMost(minOf(w, h) / 2f / A)
        return Outline.Generic(Path().apply {
            moveTo(A * r, 0f)
            lineTo(w - A * r, 0f)
            cubicTo(w - B * r, 0f, w - C * r, 0f, w - D * r, E * r)
            cubicTo(w - F * r, G * r, w - G * r, F * r, w - E * r, D * r)
            cubicTo(w, C * r, w, B * r, w, A * r)
            lineTo(w, h - A * r)
            cubicTo(w, h - B * r, w, h - C * r, w - E * r, h - D * r)
            cubicTo(w - G * r, h - F * r, w - F * r, h - G * r, w - D * r, h - E * r)
            cubicTo(w - C * r, h, w - B * r, h, w - A * r, h)
            lineTo(A * r, h)
            cubicTo(B * r, h, C * r, h, D * r, h - E * r)
            cubicTo(F * r, h - G * r, G * r, h - F * r, E * r, h - D * r)
            cubicTo(0f, h - C * r, 0f, h - B * r, 0f, h - A * r)
            lineTo(0f, A * r)
            cubicTo(0f, B * r, 0f, C * r, E * r, D * r)
            cubicTo(G * r, F * r, F * r, G * r, D * r, E * r)
            cubicTo(C * r, 0f, B * r, 0f, A * r, 0f)
            close()
        })
    }

    private companion object {
        const val A = 1.5287f
        const val B = 1.0885f
        const val C = 0.8684f
        const val D = 0.6315f
        const val E = 0.0749f
        const val F = 0.3728f
        const val G = 0.1691f
    }
}

@Composable
fun Label(
    text: String,
    size: TextUnit,
    modifier: Modifier = Modifier,
    color: Color = Ink.Primary,
    weight: FontWeight = FontWeight.Normal,
    lines: Int = 1,
    align: TextAlign = TextAlign.Start,
    lineHeight: TextUnit = TextUnit.Unspecified,
) = BasicText(
    text, modifier,
    TextStyle(color = color, fontSize = size, fontWeight = weight, textAlign = align, lineHeight = lineHeight),
    maxLines = lines, overflow = TextOverflow.Ellipsis,
)

fun Modifier.frosted(radius: Dp, color: Color = Ink.Card) = this
    .clip(Smooth(radius))
    .background(color)
    .border(1.5.dp, Ink.Edge, Smooth(radius))

/** Tap target that sinks slightly while pressed, as HyperOS controls do. */
@Composable
fun Modifier.press(name: String? = null, onLongClick: (() -> Unit)? = null, onClick: () -> Unit): Modifier {
    var down by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (down) 0.93f else 1f, spring(0.6f, 900f), label = "press")
    val click by rememberUpdatedState(onClick)
    val hold by rememberUpdatedState(onLongClick)
    return this
        .graphicsLayer { scaleX = scale; scaleY = scale }
        .semantics(mergeDescendants = true) {
            role = Role.Button
            if (name != null) contentDescription = name
            onClick { click(); true }
        }
        .pointerInput(onLongClick != null) {
            detectTapGestures(
                onPress = { down = true; tryAwaitRelease(); down = false },
                onLongPress = if (onLongClick == null) null else { _ -> hold?.invoke() },
                onTap = { click() },
            )
        }
}

@Composable
fun AppIcon(key: String, size: Dp, modifier: Modifier = Modifier) {
    val icon = Deck.catalog.icon(key)
    Box(modifier.size(size).clip(Smooth(size * 0.26f)).background(if (icon == null) Ink.Card else Color.Transparent)) {
        if (icon != null) Image(icon, null, Modifier.size(size), filterQuality = FilterQuality.High)
    }
}

@Composable
fun Glyph(icon: ImageVector, size: Dp, color: Color = Ink.Primary, modifier: Modifier = Modifier) =
    Image(rememberVectorPainter(icon), null, modifier.size(size), colorFilter = ColorFilter.tint(color))

@Composable
fun RoundButton(icon: ImageVector, name: String, size: Dp = 64.dp, fill: Color = Ink.CardStrong, onClick: () -> Unit) =
    Box(Modifier.press(name, onClick = onClick).size(size).frosted(size / 2, fill), Alignment.Center) { Glyph(icon, size * 0.46f) }

/** Line icons drawn on a 24-unit grid. */
object Icons {
    val Apps = line("M5 5h5v5h-5z M14 5h5v5h-5z M5 14h5v5h-5z M14 14h5v5h-5z")
    val Bell = line("M6.5 16.5V11a5.5 5.5 0 0 1 11 0v5.5l1.5 1.5h-14z M10 20.5h4")
    /** A phone with an arrow into it: move to the front screen. */
    val Front = line("M10 3.5h6.5a2 2 0 0 1 2 2v13a2 2 0 0 1 -2 2h-6.5a2 2 0 0 1 -2 -2v-2 M8 7.5v-2a2 2 0 0 1 2 -2 M3 12h9.5 M9.5 9l3 3l-3 3")
    val Close = line("M6.5 6.5l11 11 M17.5 6.5l-11 11")
    val Tall = line("M8 4h8a1.5 1.5 0 0 1 1.5 1.5v13a1.5 1.5 0 0 1 -1.5 1.5h-8a1.5 1.5 0 0 1 -1.5 -1.5v-13a1.5 1.5 0 0 1 1.5 -1.5z")
    val Wide = line("M4.5 6h15a1.5 1.5 0 0 1 1.5 1.5v9a1.5 1.5 0 0 1 -1.5 1.5h-15a1.5 1.5 0 0 1 -1.5 -1.5v-9a1.5 1.5 0 0 1 1.5 -1.5z")
    val Back = line("M14.5 6l-6 6l6 6")
    val Pin = line("M12 14.5v6 M8 3.5h8 M9.5 3.5v6l-3 4.5h11l-3 -4.5v-6")
    val Hide = line("M4 4l16 16 M9.5 6a9.5 9.5 0 0 1 11 6a10.5 10.5 0 0 1 -2.6 3.7 M6 8a10.5 10.5 0 0 0 -2.5 4a9.5 9.5 0 0 0 11.5 5.8 M10 10a2.8 2.8 0 0 0 4 4")
    val Lock = line("M7 11h10a1.5 1.5 0 0 1 1.5 1.5v6a1.5 1.5 0 0 1 -1.5 1.5h-10a1.5 1.5 0 0 1 -1.5 -1.5v-6a1.5 1.5 0 0 1 1.5 -1.5z M8.5 11v-3a3.5 3.5 0 0 1 7 0v3")
    val Clear = line("M4 7h16 M7 12h13 M10 17h10")

    fun line(path: String) = ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
        .addPath(addPathNodes(path), stroke = SolidColor(Color.White), strokeLineWidth = 1.9f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round)
        .build()
}
