package app.podsbattery

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper

object Notifications {
    const val CHANNEL_STATUS = "status"
    const val CHANNEL_CASE_OPENED = "case_opened"
    const val ID_STATUS = 1
    const val ID_CASE_OPENED = 2
    private const val POPUP_TIMEOUT_MS = 8_000L

    fun createChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_STATUS, "AirPods battery", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Shows your AirPods' battery levels while they're connected"
                setShowBadge(false)
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_CASE_OPENED, "Case opened", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "A short pop-down alert with battery levels when your AirPods connect"
                setSound(null, null)
                enableVibration(false)
                setShowBadge(false)
            }
        )
    }

    fun summary(b: Aap.Battery): String {
        fun part(label: String, pod: Aap.Pod?) =
            "$label ${pod?.let { "${it.level}%" } ?: "–"}${if (pod?.charging == true) " ⚡" else ""}"
        return listOf(part("L", b.left), part("R", b.right), part("Case", b.case)).joinToString("  ·  ")
    }

    private fun title(state: PodsState) = state.name ?: "AirPods"

    fun status(context: Context, state: PodsState): Notification {
        val (title, text) = when {
            !state.bluetoothOn -> "AirPods battery" to "Paused: Bluetooth is off"
            !state.connected -> "AirPods battery" to "Waiting for AirPods"
            state.battery != null && state.link == Link.OPEN -> title(state) to summary(state.battery)
            state.link == Link.FAILED -> title(state) to "Couldn't read battery: ${state.error ?: "connection refused"}"
            else -> title(state) to "Connecting…"
        }
        return Notification.Builder(context, CHANNEL_STATUS)
            .setSmallIcon(R.drawable.ic_pods)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setContentIntent(openApp(context))
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    fun showCaseOpened(context: Context, state: PodsState) {
        val battery = state.battery ?: return
        val n = Notification.Builder(context, CHANNEL_CASE_OPENED)
            .setSmallIcon(R.drawable.ic_pods)
            .setContentTitle(title(state))
            .setContentText(summary(battery))
            .setCategory(Notification.CATEGORY_STATUS)
            .setTimeoutAfter(POPUP_TIMEOUT_MS)
            .setAutoCancel(true)
            .setContentIntent(openApp(context))
            .build()
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.notify(ID_CASE_OPENED, n)
        // One UI ignores setTimeoutAfter for this alert, so remove it ourselves too.
        Handler(Looper.getMainLooper()).postDelayed({ nm.cancel(ID_CASE_OPENED) }, POPUP_TIMEOUT_MS)
    }

    fun updateStatus(context: Context, state: PodsState) {
        context.getSystemService(NotificationManager::class.java).notify(ID_STATUS, status(context, state))
    }

    private fun openApp(context: Context): PendingIntent = PendingIntent.getActivity(
        context, 0,
        Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
}
