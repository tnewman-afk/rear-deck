package app.reardeck.core

import android.view.MotionEvent
import android.view.VelocityTracker

/** Turns touches that begin at an edge of the rear panel into the drawer following a finger. */
class EdgeGestures(private val c: RearController, private val width: Int, private val height: Int) {
    private val unit = width / 976f
    private val velocity = VelocityTracker.obtain()
    private var startX = 0f
    private var startY = 0f
    private var startTime = 0L
    private var pulling = false

    fun onTouch(edge: Int, action: Int, x: Float, y: Float, time: Long) {
        val origin = when (edge) {
            BOTTOM -> Origin.Bottom
            RIGHT -> Origin.Right
            TOP -> null
            else -> return c.onTouchElsewhere()
        }
        when (action) {
            MotionEvent.ACTION_DOWN -> {
                startX = x; startY = y; startTime = time; pulling = false
                velocity.clear()
                track(action, x, y, time)
            }
            MotionEvent.ACTION_MOVE -> {
                track(action, x, y, time)
                val along = when (origin) { Origin.Bottom -> startY - y; Origin.Right -> startX - x; null -> y - startY }
                val across = kotlin.math.abs(if (origin == Origin.Right) y - startY else x - startX)
                if (!pulling && along > SLOP * unit && along > across && !c.covered) {
                    pulling = true
                    if (origin != null) c.beginPull(origin) else c.openPanel()
                }
                if (pulling && origin != null) c.pullTo((along - SLOP * unit) / (span(origin) * 0.72f))
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (pulling && origin != null) {
                    velocity.computeCurrentVelocity(1000)
                    c.settle(-(if (origin == Origin.Bottom) velocity.yVelocity else velocity.xVelocity) / span(origin))
                }
                pulling = false
            }
        }
    }

    private fun track(action: Int, x: Float, y: Float, time: Long) {
        val e = MotionEvent.obtain(startTime, time, action, x, y, 0)
        velocity.addMovement(e)
        e.recycle()
    }

    private fun span(origin: Origin) = if (origin == Origin.Right) width - 296 * unit else height.toFloat()

    companion object {
        // Must match RawTouch.
        const val BOTTOM = 0
        const val RIGHT = 1
        const val TOP = 2
        private const val SLOP = 14f
    }
}
