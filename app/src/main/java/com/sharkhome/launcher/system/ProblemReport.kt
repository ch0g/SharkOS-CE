package com.sharkhome.launcher.system

import android.content.Context
import android.os.Build
import android.util.Log
import com.sharkhome.launcher.BuildConfig
import com.sharkhome.launcher.container
import java.io.File
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Reports a problem as an issue on GitHub. The app only fills in GitHub's own new-issue page: the person signs in, reads it
 * over and posts it themselves, so there is no account or key in the app.
 */
object ProblemReport {
    private const val PAGE = "https://github.com/xopticghostx/SharkOS-CE/issues/new"
    /** A QR code with more than this is hard to scan from a car's screen. */
    private const val SCAN = 1_400

    /** The new-issue page with [text] filled in. The end of the details is dropped when the link would be too long. */
    fun link(text: String, facts: String, max: Int = SCAN): String {
        val said = text.trim()
        val title = said.lineSequence().firstOrNull().orEmpty().trim().let { if (it.length > 80) it.take(79).trimEnd() + "…" else it }.ifEmpty { "Problem with SharkOS-CE" }
        fun build(body: String, details: String) = "$PAGE?title=${enc(title)}&body=${enc("$body\n\n**Details**\n```\n$details\n```")}"
        var details = facts.trim(); var body = said.ifEmpty { "What happened?\n\n\nWhat did you expect?\n" }
        while (build(body, details).length > max && details.lines().size > 2) details = details.lines().dropLast(1).joinToString("\n")
        while (build(body, details).length > max && body.length > 40) body = body.dropLast(20).trimEnd() + "…"
        return build(body, details)
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    /** Asked of Android, because a version compiled in can be an old one after a partial build. */
    fun version(ctx: Context): String = runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: BuildConfig.VERSION_NAME

    /** What a developer needs to know about this install. Nothing about the owner, the car's identity or where it has been. */
    fun facts(ctx: Context): String {
        val c = ctx.container
        val off = c.prefs.disabledTabs.map { it.id }
        return listOfNotNull(
            "SharkOS-CE ${version(ctx)} (${c.updater.currentVersionCode()})",
            "${Build.MODEL}, Android ${Build.VERSION.RELEASE}, ${Build.DISPLAY.take(60)}",
            "USB debugging " + if (c.adb.state.value == LocalAdb.State.CONNECTED) "connected" else "not connected",
            "Tabs off: " + off.joinToString(", ").ifEmpty { "none" },
            if (c.adasWatcher.logPresent()) "ADAS watch log: ${com.sharkhome.launcher.car.AdasWatchLog.PUBLIC_PATH}" else null,
            lastCrash(ctx),
        ).joinToString("\n")
    }

    private fun note(ctx: Context) = File(ctx.filesDir, "last-crash.txt")

    private fun lastCrash(ctx: Context): String? = runCatching { note(ctx).takeIf { it.isFile }?.readText()?.trim()?.ifEmpty { null } }.getOrNull()

    /** Where an error happened, in names of code only: an error's own message can hold addresses and other private things. */
    fun outline(t: Throwable, frames: Int = 6): String = generateSequence(t) { it.cause }.take(3).joinToString("\n") { e ->
        val all = e.stackTrace
        val ours = all.firstOrNull { it.className.startsWith("com.sharkhome") }
        (listOf(e.javaClass.name) + (all.take(frames) + listOfNotNull(ours)).distinct().map { "  ${it.className.substringAfterLast('.')}.${it.methodName}:${it.lineNumber}" }).joinToString("\n")
    }

    private fun keep(ctx: Context, t: Throwable) {
        try { note(ctx).writeText("Last crash ${SimpleDateFormat("d MMM yyyy HH:mm", Locale.US).format(Date())} in ${version(ctx)}\n${outline(t)}\n") }
        catch (e: java.io.IOException) { Log.e("SharkCrash", "couldn't note the crash: $e") }
    }

    /** Notes a crash for the next report, then lets Android deal with it as before. */
    fun watch(ctx: Context) {
        val before = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, t -> try { keep(ctx, t) } finally { before?.uncaughtException(thread, t) } }
    }
}
