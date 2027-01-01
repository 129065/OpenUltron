package com.ultron.phone

import android.content.Intent

/**
 * Commands sent to Ultron from another app on this phone, as a link:
 * ultron://command?text=open%20Clock (or ultron://command/open%20Clock).
 * Add &mode=pilot to hand the words to Pilot instead of the chat.
 *
 * The words wait here until the HUD asks for them (CommandPlugin.deeplink),
 * then they go through the same path as typing them: instant commands, chat,
 * and Pilot with its usual ask-before-sending/buying/deleting prompts.
 * Nothing here skips those prompts.
 */
object DeepLink {
    data class Command(val text: String, val pilot: Boolean)

    @Volatile
    private var pending: Command? = null

    /** Keep the command a link carried, if it carried one. The newest link wins. */
    fun offer(intent: Intent?) {
        val uri = intent?.data ?: return
        if (uri.scheme != "ultron" || uri.host != "command") return
        val text = (uri.getQueryParameter("text") ?: uri.path?.removePrefix("/"))
            ?.trim()?.take(500).orEmpty()
        if (text.isEmpty()) return
        pending = Command(text, uri.getQueryParameter("mode") == "pilot")
    }

    /** The waiting command, once: taking it clears it, so it never runs twice. */
    fun take(): Command? = pending.also { pending = null }
}
