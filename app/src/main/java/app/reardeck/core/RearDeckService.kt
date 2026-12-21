package app.reardeck.core

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.compose.runtime.snapshotFlow
import app.reardeck.R
import app.reardeck.ui.SettingsActivity
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Keeps the rear overlay alive. All behaviour lives in [RearController]. */
class RearDeckService : Service() {
    private var watch: Job? = null

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Rear Deck is running", NotificationManager.IMPORTANCE_MIN).apply { setShowBadge(false) },
        )
        startForeground(1, status(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        // Before connecting, so it is there to receive the rear windows.
        Deck.controller = RearController(this).also { it.start() }
        Deck.link.connect()
        watch = Deck.scope.launch {
            snapshotFlow { Deck.link.state to Deck.link.unrestricted }.collect {
                getSystemService(NotificationManager::class.java).notify(1, status())
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int) = START_STICKY

    override fun onDestroy() {
        watch?.cancel()
        Deck.controller?.stop()
        Deck.controller = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun status(): Notification = Notification.Builder(this, CHANNEL)
        .setSmallIcon(R.drawable.ic_fg)
        .setContentTitle(
            when (Deck.link.state) {
                LinkState.Ready -> if (Deck.link.unrestricted) "Rear Deck is on" else "Battery saver will pause Rear Deck. Tap to fix"
                LinkState.Connecting -> "Rear Deck is connecting"
                LinkState.NeedsPermission -> "Rear Deck needs Shizuku access"
                LinkState.NoShizuku -> "Start Shizuku to open apps on the back"
            },
        )
        .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, SettingsActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
        .setOngoing(true)
        .build()

    private companion object { const val CHANNEL = "status" }
}
