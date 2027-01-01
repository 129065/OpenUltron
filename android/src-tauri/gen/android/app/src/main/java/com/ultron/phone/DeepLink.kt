package com.ultron.phone

import android.content.Context
import android.content.Intent

/**
 * Commands sent to Ultron from another app on this phone, as a link:
 * ultron://command?text=open%20Clock&id=req-1 (or ultron://command/open%20Clock).
 * &mode=pilot hands the words to Pilot; &mode=session&action=start|stop|pause|resume|status
 * (&app=<name or package>&minutes=480) runs a bounded Dash control session;
 * &mode=step&text=click%20%22Search%22 is one step inside that session.
 * With an id, Ultron reports received/running/done/error/blocked/needs_user
 * back as a notification Dash can read (DashReport.kt).
 *
 * The words go through the same path as typing them: instant commands, chat,
 * and Pilot with its usual ask-before-sending/buying/deleting prompts.
 * Nothing here skips those prompts. The link is NOT authenticated yet: any
 * app or web page that can open it could send words. A pairing token is the
 * planned fix; until then Pilot's prompts and blocked-app rules are the guard.
 */
object DeepLink {
    data class Command(val text: String, val pilot: Boolean, val id: String, val mode: String, val action: String, val app: String, val minutes: Int)

    @Volatile
    private var pending: Command? = null

    /** Keep the command a link carried, if it carried one. The newest link wins. */
    fun offer(intent: Intent?, context: Context? = null) {
        val uri = intent?.data ?: return
        if (uri.scheme != "ultron" || uri.host != "command") return
        val mode = uri.getQueryParameter("mode")?.lowercase()?.takeIf { it in setOf("pilot", "session", "step") } ?: ""
        val text = (uri.getQueryParameter("text") ?: uri.path?.removePrefix("/"))
            ?.trim()?.take(500).orEmpty()
        if (text.isEmpty() && mode != "session") return
        val cmd = Command(
            text, mode == "pilot", DashReport.cleanId(uri.getQueryParameter("id")), mode,
            uri.getQueryParameter("action")?.lowercase()?.take(20).orEmpty(),
            uri.getQueryParameter("app")?.trim()?.take(120).orEmpty(),
            uri.getQueryParameter("minutes")?.toIntOrNull()?.coerceIn(1, 480) ?: 60,
        )
        pending = cmd
        if (context != null && cmd.id.isNotEmpty())
            DashReport.post(context, cmd.id, "received", if (mode.isEmpty()) text else "$mode ${cmd.action} $text".trim())
    }

    /** The waiting command, once: taking it clears it, so it never runs twice. */
    fun take(): Command? = pending.also { pending = null }
}
