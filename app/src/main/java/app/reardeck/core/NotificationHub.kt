package app.reardeck.core

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Icon
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.flow.MutableSharedFlow

data class RearAction(val title: String, val intent: PendingIntent, val replies: List<String>?, val inputs: Array<RemoteInput>?) {
    override fun equals(other: Any?) = other is RearAction && title == other.title && intent == other.intent
    override fun hashCode() = title.hashCode() * 31 + intent.hashCode()
}

data class RearNotif(
    val key: String,
    val pkg: String,
    val app: String,
    val title: String,
    val text: String,
    val long: String,
    val time: Long,
    val clearable: Boolean,
    val open: PendingIntent?,
    val actions: List<RearAction>,
    val picture: ImageBitmap?,
    /** One of Notification.VISIBILITY_*, which decides what a locked phone may show. */
    val visibility: Int,
)

/** Mirrors the notification shade for the rear screen. Everything stays in memory. */
class NotificationHub : NotificationListenerService() {

    override fun onListenerConnected() {
        instance = this
        connected = true
        items.clear()
        runCatching { activeNotifications }.getOrNull().orEmpty()
            .mapNotNull { convert(it) }.sortedByDescending { it.time }.let(items::addAll)
    }

    override fun onListenerDisconnected() {
        instance = null
        connected = false
        items.clear()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification, map: RankingMap) {
        val index = items.indexOfFirst { it.key == sbn.key }
        val item = convert(sbn)
        val before = items.getOrNull(index)
        if (index >= 0) items.removeAt(index)
        if (item == null) return
        val at = items.indexOfFirst { it.time <= item.time }.let { if (it < 0) items.size else it }
        items.add(at, item)

        val ranking = Ranking().also { map.getRanking(sbn.key, it) }
        val quietUpdate = before != null &&
            (sbn.notification.flags and Notification.FLAG_ONLY_ALERT_ONCE != 0 || (before.title == item.title && before.text == item.text))
        if (!quietUpdate && ranking.importance >= NotificationManager.IMPORTANCE_DEFAULT && ranking.matchesInterruptionFilter()) {
            arrivals.tryEmit(item)
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        items.removeAll { it.key == sbn.key }
        removals.tryEmit(sbn.key)
    }

    private fun convert(sbn: StatusBarNotification): RearNotif? {
        val n = sbn.notification
        if (sbn.packageName == packageName) return null
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return null
        // Calls, playback, downloads and the like are status, not messages; Xiaomi shows those itself.
        if (sbn.isOngoing || n.flags and Notification.FLAG_FOREGROUND_SERVICE != 0) return null
        if (n.category == Notification.CATEGORY_TRANSPORT || n.category == Notification.CATEGORY_SERVICE) return null

        val x = n.extras
        val title = x.text(Notification.EXTRA_CONVERSATION_TITLE) ?: x.text(Notification.EXTRA_TITLE) ?: x.text(Notification.EXTRA_TITLE_BIG)
        val messages = Notification.MessagingStyle.Message.getMessagesFromBundleArray(x.getParcelableArray(Notification.EXTRA_MESSAGES))
        val conversation = messages.takeLast(6).joinToString("\n") { m ->
            val who = m.senderPerson?.name?.toString()
            if (who != null && who != title) "$who: ${m.text}" else m.text?.toString().orEmpty()
        }
        val lines = x.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.joinToString("\n")
        val text = messages.lastOrNull()?.let { conversation.lineSequence().last() }?.ifBlank { null }
            ?: x.text(Notification.EXTRA_TEXT) ?: lines?.lineSequence()?.lastOrNull() ?: x.text(Notification.EXTRA_SUB_TEXT)
        if (title == null && text == null) return null

        val ranking = Ranking().also { currentRanking?.getRanking(sbn.key, it) }
        val app = Deck.catalog.label(sbn.packageName)
        return RearNotif(
            key = sbn.key,
            pkg = sbn.packageName,
            app = app,
            title = title ?: app,
            text = text.orEmpty(),
            long = conversation.ifBlank { null } ?: x.text(Notification.EXTRA_BIG_TEXT) ?: lines ?: text.orEmpty(),
            time = if (n.`when` > 0) n.`when` else sbn.postTime,
            clearable = sbn.isClearable,
            open = n.contentIntent,
            actions = n.actions.orEmpty().filter { it.actionIntent != null && !it.title.isNullOrBlank() }.take(3).map { a ->
                val input = a.remoteInputs?.firstOrNull { it.allowFreeFormInput || !it.choices.isNullOrEmpty() }
                val offered = (input?.choices.orEmpty().toList() + ranking.smartReplies.orEmpty()).map { it.toString() }
                RearAction(
                    title = a.title.toString(),
                    intent = a.actionIntent,
                    replies = if (input == null) null else (offered + if (input.allowFreeFormInput) QUICK_REPLIES else emptyList()).distinct().take(6),
                    inputs = a.remoteInputs,
                )
            },
            picture = (n.getLargeIcon() ?: messages.lastOrNull()?.senderPerson?.icon)?.let(::draw),
            visibility = n.visibility,
        )
    }

    private fun draw(icon: Icon): ImageBitmap? = runCatching {
        val d = icon.loadDrawable(this) ?: return null
        val bitmap = Bitmap.createBitmap(112, 112, Bitmap.Config.ARGB_8888)
        d.setBounds(0, 0, 112, 112)
        d.draw(Canvas(bitmap))
        bitmap.asImageBitmap()
    }.getOrNull()

    private fun Bundle.text(key: String) = getCharSequence(key)?.toString()?.trim()?.ifEmpty { null }

    companion object {
        private val QUICK_REPLIES = listOf("OK", "Yes", "No", "On my way", "Call you later", "Can't talk now")

        private var instance: NotificationHub? = null
        var connected by mutableStateOf(false)
            private set

        val items = mutableStateListOf<RearNotif>()
        val arrivals = MutableSharedFlow<RearNotif>(extraBufferCapacity = 16)
        val removals = MutableSharedFlow<String>(extraBufferCapacity = 16)

        fun dismiss(item: RearNotif) {
            items.removeAll { it.key == item.key }
            runCatching { instance?.cancelNotification(item.key) }
        }

        fun dismissAll() = items.filter { it.clearable }.forEach(::dismiss)

        fun reply(action: RearAction, text: String): Boolean = runCatching {
            val inputs = action.inputs ?: return false
            val results = Bundle().apply { inputs.forEach { putCharSequence(it.resultKey, text) } }
            val fill = Intent().addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
            RemoteInput.addResultsToIntent(inputs, fill, results)
            action.intent.send(Deck.app, 0, fill)
        }.isSuccess
    }
}
