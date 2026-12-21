package app.reardeck.core

import android.content.ComponentName
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.os.Process
import android.os.UserHandle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.Collator
import java.text.Normalizer

data class AppEntry(
    val component: String,
    val pkg: String,
    val label: String,
    /** A–Z, or # for anything else. Drives the index beside the cameras. */
    val letter: Char,
    /** Declares miui.rear.policy, so HyperOS lets it run on the real rear display. */
    val rearReady: Boolean,
    /** Made only for landscape, mostly games. Everything else reads better phone-shaped. */
    val landscapeOnly: Boolean,
)

/** How a rear-ready app asks to be shown; see docs/REAR-API.md. */
object RearMeta {
    const val POLICY = "miui.rear.policy"
    const val WINDOW = "reardeck.window"
    const val WINDOW_SAFE = "safe"
}

/** Every launchable app, sorted for the drawer, with icons drawn once and kept. */
class AppCatalog(private val context: Context) {
    private val pm = context.packageManager
    private val launcher = context.getSystemService(LauncherApps::class.java)
    private val icons = mutableStateMapOf<String, ImageBitmap>()
    private val tints = HashMap<String, Color>()
    private val loading = HashSet<String>()
    private var reload: Job? = null

    var apps by mutableStateOf<List<AppEntry>>(emptyList())
        private set

    init {
        launcher.registerCallback(object : LauncherApps.Callback() {
            override fun onPackageRemoved(pkg: String, user: UserHandle) = refresh()
            override fun onPackageAdded(pkg: String, user: UserHandle) = refresh()
            override fun onPackageChanged(pkg: String, user: UserHandle) {
                icons.keys.filter { it == pkg || it.startsWith("$pkg/") }.forEach(icons::remove)
                refresh()
            }
            override fun onPackagesAvailable(pkgs: Array<out String>, user: UserHandle, replacing: Boolean) = refresh()
            override fun onPackagesUnavailable(pkgs: Array<out String>, user: UserHandle, replacing: Boolean) = refresh()
        })
        refresh()
    }

    fun refresh() {
        reload?.cancel()
        reload = Deck.scope.launch {
            delay(150) // Package events arrive in bursts.
            apps = withContext(Dispatchers.Default) { read() }
        }
    }

    private fun read(): List<AppEntry> {
        val collator = Collator.getInstance().apply { strength = Collator.PRIMARY }
        return launcher.getActivityList(null, Process.myUserHandle())
            .filter { it.componentName.packageName != context.packageName }
            .map { info ->
                val label = info.label.toString().trim().ifEmpty { info.componentName.packageName }
                AppEntry(info.componentName.flattenToString(), info.componentName.packageName, label, letterOf(label), rearReady(info), landscapeOnly(info))
            }
            .sortedWith { a, b ->
                val group = (if (a.letter == '#') 1 else 0) - (if (b.letter == '#') 1 else 0)
                if (group != 0) group else collator.compare(a.label, b.label)
            }
    }

    private fun letterOf(label: String): Char {
        val c = Normalizer.normalize(label.take(1), Normalizer.Form.NFD).firstOrNull()?.uppercaseChar() ?: '#'
        return if (c in 'A'..'Z') c else '#'
    }

    private fun rearReady(info: LauncherActivityInfo): Boolean {
        val activity = runCatching { pm.getActivityInfo(info.componentName, PackageManager.GET_META_DATA).metaData }.getOrNull()
        // Same order as HyperOS: the activity's own answer wins, then the app's.
        activity?.takeIf { it.containsKey(RearMeta.POLICY) }?.let { return it.getInt(RearMeta.POLICY) == 1 }
        return meta(info.componentName.packageName)?.getInt(RearMeta.POLICY) == 1
    }

    private fun landscapeOnly(info: LauncherActivityInfo) = when (info.activityInfo.screenOrientation) {
        ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE, ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE,
        ActivityInfo.SCREEN_ORIENTATION_USER_LANDSCAPE, ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE -> true
        else -> false
    }

    private fun meta(pkg: String): Bundle? =
        runCatching { pm.getApplicationInfo(pkg, PackageManager.GET_META_DATA).metaData }.getOrNull()

    fun byPackage(pkg: String?) = pkg?.let { p -> apps.firstOrNull { it.pkg == p } }

    /** A patched app can be rear-ready yet still prefer the area beside the cameras. */
    fun prefersStage(entry: AppEntry) =
        !entry.rearReady || meta(entry.pkg)?.getString(RearMeta.WINDOW) == RearMeta.WINDOW_SAFE

    fun isRearReady(pkg: String) = byPackage(pkg)?.rearReady ?: (meta(pkg)?.getInt(RearMeta.POLICY) == 1)

    fun label(pkg: String): String = byPackage(pkg)?.label
        ?: runCatching { pm.getApplicationInfo(pkg, 0).loadLabel(pm).toString() }.getOrDefault(pkg)

    fun isSystem(pkg: String) = runCatching {
        pm.getApplicationInfo(pkg, 0).flags and ApplicationInfo.FLAG_SYSTEM != 0
    }.getOrDefault(false)

    /**
     * Icon for a component ("pkg/activity") or a package, or null while it is being drawn.
     * One package can hold several apps (Phone and Contacts do), hence both. Safe in composition.
     */
    fun icon(key: String): ImageBitmap? {
        icons[key]?.let { return it }
        if (loading.add(key)) Deck.scope.launch {
            val bitmap = withContext(Dispatchers.IO) { runCatching { draw(loadIcon(key)) }.getOrNull() }
            loading.remove(key)
            if (bitmap != null) icons[key] = bitmap
        }
        return null
    }

    private fun loadIcon(key: String): Drawable {
        val component = ComponentName.unflattenFromString(key)
        return component?.let { runCatching { pm.getActivityIcon(it) }.getOrNull() }
            ?: pm.getApplicationIcon(component?.packageName ?: key)
    }

    private fun draw(icon: Drawable): ImageBitmap {
        val bitmap = Bitmap.createBitmap(ICON_PX, ICON_PX, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        if (icon is AdaptiveIconDrawable) {
            // The visible part of an adaptive icon is the middle 72 of its 108 units.
            val bleed = ICON_PX / 4
            for (layer in listOfNotNull(icon.background, icon.foreground)) {
                layer.setBounds(-bleed, -bleed, ICON_PX + bleed, ICON_PX + bleed)
                layer.draw(canvas)
            }
        } else {
            icon.setBounds(0, 0, ICON_PX, ICON_PX)
            icon.draw(canvas)
        }
        return bitmap.asImageBitmap()
    }

    /** The icon's most colourful tone, for light around the cameras. Blue until the icon is known. */
    fun tint(key: String): Color {
        tints[key]?.let { return it }
        val bitmap = icon(key)?.asAndroidBitmap() ?: return FALLBACK
        val hsv = FloatArray(3)
        var r = 0f; var g = 0f; var b = 0f; var total = 0f
        for (y in 0 until bitmap.height step 8) for (x in 0 until bitmap.width step 8) {
            val c = bitmap.getPixel(x, y)
            if (android.graphics.Color.alpha(c) < 128) continue
            android.graphics.Color.colorToHSV(c, hsv)
            val weight = hsv[1] * hsv[1] * hsv[2] + 0.002f
            r += android.graphics.Color.red(c) * weight; g += android.graphics.Color.green(c) * weight; b += android.graphics.Color.blue(c) * weight
            total += weight
        }
        if (total == 0f) return FALLBACK
        android.graphics.Color.RGBToHSV((r / total).toInt(), (g / total).toInt(), (b / total).toInt(), hsv)
        // Black-and-white icons would give grey light; let those keep a neutral cool white.
        if (hsv[1] < 0.12f) hsv[2] = 0.85f else { hsv[1] = hsv[1].coerceIn(0.45f, 0.9f); hsv[2] = 1f }
        return Color(android.graphics.Color.HSVToColor(hsv)).also { tints[key] = it }
    }

    private companion object {
        const val ICON_PX = 144
        val FALLBACK = Color(0xFF3482FF)
    }
}
