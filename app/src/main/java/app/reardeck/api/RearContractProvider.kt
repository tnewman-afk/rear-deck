package app.reardeck.api

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.Process
import androidx.core.os.bundleOf
import app.reardeck.BuildConfig
import app.reardeck.core.Deck
import app.reardeck.core.PAGE_ALERTS
import app.reardeck.core.PAGE_APPS
import app.reardeck.ui.Panel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking

/**
 * What a rear-ready or patched APK can ask of Rear Deck, documented in docs/REAR-API.md.
 *
 * Facts about the screen are open to anyone. Actions only work for the app the rear is showing at
 * that moment, and Android itself vouches for the caller's package name.
 */
class RearContractProvider : ContentProvider() {
    override fun onCreate() = true

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, args: Array<out String>?, sort: String?): Cursor? {
        if (uri.lastPathSegment != "display") return null
        val state = state()
        return MatrixCursor(state.keySet().toTypedArray()).apply { addRow(state.keySet().map { state.get(it).let { v -> if (v is Boolean) if (v) 1 else 0 else v } }) }
    }

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        if (method == "display") return state()
        // Only edits the settings it is handed, so it is as open as "display".
        if (method == "keepDoubleTaps" && extras != null) return runBlocking(Dispatchers.Main) { Deck.link.call { it.keepDoubleTaps(extras) } } ?: Bundle.EMPTY
        if (BuildConfig.DEBUG && Binder.getCallingUid() == Process.SHELL_UID) return DebugHooks.run(method, arg)
        val caller = callingPackage
        return runBlocking(Dispatchers.Main) {
            val c = Deck.controller
            if (c == null || caller == null || caller != c.currentPackage) return@runBlocking bundleOf("ok" to false, "error" to "not on the rear screen")
            when (method) {
                "toFront" -> c.toFront()
                "close" -> c.closeApp()
                "openApps" -> c.openDrawer(PAGE_APPS)
                "openAlerts" -> c.openDrawer(PAGE_ALERTS)
                else -> return@runBlocking bundleOf("ok" to false, "error" to "unknown method")
            }
            bundleOf("ok" to true)
        }
    }

    private fun state(): Bundle = runBlocking(Dispatchers.Main) {
        val c = Deck.controller
        bundleOf(
            "api" to 1,
            "width" to Panel.WIDTH, "height" to Panel.HEIGHT,
            "safe_left" to Panel.SAFE_LEFT, "safe_top" to 0, "safe_right" to 0, "safe_bottom" to 0,
            "corner_radius" to Panel.CORNER,
            "lens_x" to Panel.LENS_X, "lens_top_y" to Panel.LENS_TOP_Y, "lens_bottom_y" to Panel.LENS_BOTTOM_Y, "lens_radius" to Panel.LENS_R,
            "covered" to (c?.covered ?: false),
            "on_rear" to (c != null && callingPackage != null && callingPackage == c.currentPackage),
            // On the stage the window is already clear of the cameras, so the insets above do not apply.
            "on_stage" to (c != null && c.stageShown && callingPackage == c.stage?.pkg),
        )
    }

    override fun getType(uri: Uri) = "vnd.android.cursor.item/vnd.app.reardeck.display"
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?) = 0
    override fun delete(uri: Uri, selection: String?, args: Array<out String>?) = 0
}
