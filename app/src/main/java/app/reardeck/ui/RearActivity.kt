package app.reardeck.ui

import android.os.Bundle
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager.LayoutParams
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.snapshotFlow
import androidx.core.os.bundleOf
import androidx.core.view.WindowCompat
import androidx.lifecycle.lifecycleScope
import app.reardeck.core.Deck
import app.reardeck.core.RearController
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * The one window Rear Deck has on the rear display. It is see-through, so Xiaomi's rear home stays
 * visible (and blurred) behind it, and it steps to the back as soon as it has nothing to show.
 */
class RearActivity : ComponentActivity() {
    private var controller: RearController? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val c = Deck.controller
        // Never on the front screen, for instance if the rear display went away while launching.
        if (c == null || display?.displayId != RearController.REAR) return finish()
        controller = c
        setShowWhenLocked(true)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.attributes = window.attributes.apply { layoutInDisplayCutoutMode = LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS }

        val bounds = windowManager.currentWindowMetrics.bounds
        setContent { RearRoot(c, bounds.width() / Panel.WIDTH.toFloat()) }

        lifecycleScope.launch {
            // Stepped, because each change is a trip to the window manager.
            snapshotFlow { ((c.drawer.value * 12).roundToInt() * MAX_BLUR / 12).coerceIn(0, MAX_BLUR) }.collect { blur ->
                window.attributes = window.attributes.apply {
                    flags = if (blur > 0) flags or LayoutParams.FLAG_BLUR_BEHIND else flags and LayoutParams.FLAG_BLUR_BEHIND.inv()
                    blurBehindRadius = blur
                }
            }
        }
        lifecycleScope.launch { snapshotFlow { c.keepOn }.collect { flag(LayoutParams.FLAG_KEEP_SCREEN_ON, it) } }
        // A pop-up must not take the keyboard away from whatever is being typed on the front.
        lifecycleScope.launch { snapshotFlow { c.interactive }.collect { flag(LayoutParams.FLAG_NOT_FOCUSABLE, !it) } }
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        controller?.touched()
        return super.dispatchTouchEvent(event)
    }

    /** Xiaomi's back swipe on the rear arrives as this key. */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode != KeyEvent.KEYCODE_BACK) return super.dispatchKeyEvent(event)
        if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) controller?.onBack()
        return true
    }

    private var tapsKept = false

    /**
     * Two quick taps on one key would otherwise count as Xiaomi's double tap to turn the rear off.
     * HyperOS looks at this only when a window gains focus, so it has to be in place before that.
     */
    private fun keepDoubleTaps() {
        if (tapsKept) return
        val answer = runCatching { Deck.link.server?.keepDoubleTaps(bundleOf("params" to window.attributes)) }.getOrNull()
        window.attributes = answer?.getParcelable("params", LayoutParams::class.java) ?: return
        tapsKept = true
    }

    /** Whether there are really pixels on the screen, whatever the system says about being in front. */
    fun isShowing(): Boolean = window.decorView.let { it.isAttachedToWindow && it.windowVisibility == View.VISIBLE }

    private fun flag(flag: Int, on: Boolean) = if (on) window.addFlags(flag) else window.clearFlags(flag)

    override fun onStart() { super.onStart(); keepDoubleTaps(); controller?.onWindowShown(this) }
    override fun onStop() { super.onStop(); controller?.onWindowHidden(this) }
    override fun onDestroy() { super.onDestroy(); controller?.onWindowGone(this) }

    fun hide() { moveTaskToBack(true) }

    private companion object { const val MAX_BLUR = 120 }
}

/** The rear panel of the Xiaomi 17 Pro Max, in pixels. */
object Panel {
    const val WIDTH = 976
    const val HEIGHT = 596
    /** Everything left of this is behind the camera lenses. */
    const val SAFE_LEFT = 296
    const val SAFE_WIDTH = WIDTH - SAFE_LEFT
    const val CORNER = 101
    /** Lens centres and radius, for light that wraps around the cameras. */
    const val LENS_X = 148f
    const val LENS_TOP_Y = 149f
    const val LENS_BOTTOM_Y = 447f
    const val LENS_R = 140.5f
}
