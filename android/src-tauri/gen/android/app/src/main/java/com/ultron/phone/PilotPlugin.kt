package com.ultron.phone

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import app.tauri.annotation.Command
import app.tauri.annotation.InvokeArg
import app.tauri.annotation.TauriPlugin
import app.tauri.plugin.Invoke
import app.tauri.plugin.JSObject
import app.tauri.plugin.Plugin
import java.util.concurrent.Executors
import org.json.JSONArray
import org.json.JSONObject

@InvokeArg
class RouteArgs {
    var url: String = ""
    var key: String = ""
    var body: String = ""
}

@InvokeArg
class FlyArgs {
    var request: String = ""
    var routes: Array<RouteArgs> = emptyArray()
}

@InvokeArg
class SessionArgs {
    var id: String = ""
    var action: String = ""
    var app: String = ""
    var minutes: Int = 60
    var text: String = ""
}

@InvokeArg
class LessonArgs {
    var name: String = ""
}

/** Hands the app's requests to PilotService, which Android runs once the user allows it. */
@TauriPlugin
class PilotPlugin(private val activity: Activity) : Plugin(activity) {
    private val work = Executors.newSingleThreadExecutor()
    private val lessons = LessonStore(activity)

    @Command
    fun state(invoke: Invoke) = invoke.resolve(JSObject().apply {
        put("state", if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) "old" else if (PilotService.on == null) "off" else "ready")
    })

    /** Android's own Accessibility page: only the user can switch Pilot on there. */
    @Command
    fun allow(invoke: Invoke) {
        activity.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        invoke.resolve()
    }

    @Command
    fun fly(invoke: Invoke) {
        val args = invoke.parseArgs(FlyArgs::class.java)
        val service = PilotService.on ?: return invoke.reject("off")
        val routes = args.routes.filter { val u = Uri.parse(it.url); u.scheme == "https" && u.authority in CLOUDS && u.path?.endsWith("/chat/completions") == true }
            .map { PilotRoute(it.url, it.key, JSONObject(it.body)) }
        if (routes.isEmpty() || args.request.isBlank()) return invoke.reject("no AI")
        work.execute {
            val r = service.fly(args.request, routes)
            invoke.resolve(JSObject().apply { put("said", r.said); put("pkg", r.pkg); put("screen", r.screen); put("status", r.status) })
        }
    }

    /** Dash eyes-and-hands session: start/stop/pause/resume/status on one app (PilotService). */
    @Command
    fun session(invoke: Invoke) {
        val args = invoke.parseArgs(SessionArgs::class.java)
        val service = PilotService.on ?: return invoke.reject("off")
        work.execute {
            val r = if (args.action == "start") service.sessionStart(args.id, args.app, args.minutes) else service.sessionControl(args.action)
            invoke.resolve(JSObject().apply { put("said", r.said); put("pkg", r.pkg); put("screen", r.screen); put("status", r.status) })
        }
    }

    /** One Dash step inside the session; answers with the result and the new screen. */
    @Command
    fun step(invoke: Invoke) {
        val args = invoke.parseArgs(SessionArgs::class.java)
        val service = PilotService.on ?: return invoke.reject("off")
        work.execute {
            val r = service.sessionStep(args.text)
            invoke.resolve(JSObject().apply { put("said", r.said); put("pkg", r.pkg); put("screen", r.screen); put("status", r.status) })
        }
    }

    /** Watches you do a task once and keeps it under [LessonArgs.name]. No AI sees any of it. */
    @Command
    fun learn(invoke: Invoke) {
        val name = invoke.parseArgs(LessonArgs::class.java).name.trim().take(60)
        val service = PilotService.on ?: return invoke.reject("off")
        if (name.isEmpty()) return invoke.reject("no name")
        work.execute {
            val (steps, said) = service.learn(name)
            val saved = steps.isEmpty() || try { lessons.put(name, steps); true } catch (_: Exception) { false }
            invoke.resolve(JSObject().apply { put("said", if (saved) said else "I couldn't save that. Is the phone's storage full?") })
        }
    }

    /** Does a task you taught again, step by step, without an AI. */
    @Command
    fun replay(invoke: Invoke) {
        val name = invoke.parseArgs(LessonArgs::class.java).name
        val service = PilotService.on ?: return invoke.reject("off")
        val steps = lessons.all()[name] ?: return invoke.reject("not taught")
        work.execute { invoke.resolve(JSObject().apply { put("said", service.replay(name, steps)) }) }
    }

    @Command
    fun lessons(invoke: Invoke) = invoke.resolve(JSObject().apply {
        put("lessons", JSONArray().apply {
            for ((name, steps) in lessons.all()) put(JSONObject().put("name", name).put("steps", JSONArray(steps.map { Lessons.say(it, appName(it.pkg)) })))
        })
    })

    @Command
    fun unlearn(invoke: Invoke) {
        lessons.remove(invoke.parseArgs(LessonArgs::class.java).name)
        invoke.resolve()
    }

    private fun appName(pkg: String) = try { activity.packageManager.run { getApplicationLabel(getApplicationInfo(pkg, 0)).toString() } } catch (_: Exception) { pkg }

    @Command
    fun halt(invoke: Invoke) {
        PilotService.on?.halt("You stopped me.")
        invoke.resolve()
    }

    private companion object {
        val CLOUDS = setOf("integrate.api.nvidia.com", "openrouter.ai", "generativelanguage.googleapis.com", "api.anthropic.com", "api.openai.com", "api.z.ai")
    }
}
