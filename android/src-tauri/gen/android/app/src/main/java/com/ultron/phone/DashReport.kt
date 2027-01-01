package com.ultron.phone

import android.Manifest
import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build

/**
 * Results for commands another app (Dash/Muse) handed Ultron as a
 * ultron://command?id=… link, posted as Android notifications so Dash can read
 * them back from the paired phone. Title and body carry a stable marker:
 *   ULTRON_DASH_RESULT id=<request id> status=<status>
 * Statuses: received, running, done, error, blocked, needs_user.
 * One notification per request id, updated in place; terminal ones stay until
 * dismissed. Details are redacted (PilotRules.redact) and capped here too,
 * whatever the frontend sent. Typed/voice requests never report.
 */
object DashReport {
    private const val CHANNEL = "dash-results-v2"
    private val STATUSES = setOf("received", "running", "done", "error", "blocked", "needs_user")
    @Volatile private var askedPermission = false

    fun cleanId(id: String?): String = (id ?: "").replace(Regex("[^A-Za-z0-9._-]"), "").take(64)

    fun marker(id: String, status: String) = "ULTRON_DASH_RESULT id=${cleanId(id)} status=$status"

    /** No card numbers, codes or keys leave the phone in a result; capped. */
    fun detail(text: String): String {
        var t = text.replace(Regex("\\s+"), " ").trim()
        t = t.replace(Regex("\\b(?:sk-[A-Za-z0-9_-]{8,}|nvapi-\\S+|AIza\\S+|AQ\\.\\S+|Bearer\\s+\\S+)"), "[hidden]")
        return PilotRules.redact(t).take(1800) // a screen summary must fit; still capped
    }

    fun permitted(context: Context): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    /**
     * Posts (or updates) the result notification. Returns posted to permission.
     * When permission is missing and [activity] is in front (a Dash link just
     * opened Ultron), Android is asked once per run; the frontend also shows
     * a line in Ultron saying results need notifications allowed.
     */
    fun post(context: Context, id: String, status: String, text: String, activity: Activity? = null): Pair<Boolean, Boolean> {
        val clean = cleanId(id)
        if (clean.isEmpty() || status !in STATUSES) return false to permitted(context)
        if (!permitted(context)) {
            if (activity != null && Build.VERSION.SDK_INT >= 33 && !askedPermission) {
                askedPermission = true
                try { activity.requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 4101) } catch (_: Exception) {}
            }
            return false to false
        }
        val manager = context.getSystemService(NotificationManager::class.java) ?: return false to true
        if (Build.VERSION.SDK_INT >= 26) manager.deleteNotificationChannel("dash-results")
        if (Build.VERSION.SDK_INT >= 26 && manager.getNotificationChannel(CHANNEL) == null) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL, "Results for Dash", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "How commands Dash sent Ultron turned out"
                    setShowBadge(true)
                },
            )
        }
        val body = "${marker(clean, status)} ${detail(text)}".trim()
        val open = android.app.PendingIntent.getActivity(
            context, clean.hashCode(),
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE,
        )
        @Suppress("DEPRECATION") // the channel constructor needs Android 8; minSdk is 24
        val builder = Notification.Builder(context)
        if (Build.VERSION.SDK_INT >= 26) builder.setChannelId(CHANNEL)
        val note = builder
            .setSmallIcon(android.R.drawable.stat_notify_chat)
            .setContentTitle(marker(clean, status))
            .setContentText(body)
            .setStyle(Notification.BigTextStyle().bigText(body))
            .setContentIntent(open)
            .setAutoCancel(false)
            .setOnlyAlertOnce(true)
            .setPriority(Notification.PRIORITY_DEFAULT)
            .setOngoing(status == "received" || status == "running")
            .setCategory(Notification.CATEGORY_MESSAGE)
            .build()
        return try {
            manager.notify("dash:$clean", 4100, note)
            true to true
        } catch (_: SecurityException) {
            false to false
        }
    }
}
