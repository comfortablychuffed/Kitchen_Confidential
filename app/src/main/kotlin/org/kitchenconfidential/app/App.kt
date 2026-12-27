// SPDX-License-Identifier: GPL-3.0-only
package org.kitchenconfidential.app

import android.app.Activity
import android.app.ActivityManager
import android.app.Application
import android.app.ApplicationExitInfo
import android.os.Build
import android.os.Bundle
import java.io.File
import org.kitchenconfidential.core.LogBook

class App : Application() {
    lateinit var store: Store
        private set

    override fun onCreate() {
        super.onCreate()
        Logs.start(File(filesDir, "log.tsv"))
        val before = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            Logs.add("crash", "in ${t.name}: ${Logs.trace(e)}")
            before?.uncaughtException(t, e)
        }
        Logs.add("start", "Kitchen Confidential ${BuildConfig.VERSION_NAME}, Android ${Build.VERSION.RELEASE}, ${Build.MANUFACTURER} ${Build.MODEL}")
        whyItStopped()
        store = Store(this)
        Alerts.set(this, store.kitchen.value.settings)
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            // Leaving the app is when it saves its backup.
            override fun onActivityStopped(a: Activity) = store.leaving()
            override fun onActivityCreated(a: Activity, s: Bundle?) {}
            override fun onActivityStarted(a: Activity) {}
            override fun onActivityResumed(a: Activity) {}
            override fun onActivityPaused(a: Activity) {}
            override fun onActivitySaveInstanceState(a: Activity, s: Bundle) {}
            override fun onActivityDestroyed(a: Activity) {}
        })
    }

    /** Android keeps the reason an app was stopped (froze, ran out of memory): into the log. */
    private fun whyItStopped() {
        if (Build.VERSION.SDK_INT < 30) return
        val seen = getSharedPreferences("app", MODE_PRIVATE)
        val last = seen.getLong("exit", 0)
        try {
            val all = getSystemService(ActivityManager::class.java).getHistoricalProcessExitReasons(packageName, 0, 8).filter { it.timestamp > last }
            for (x in all.asReversed()) {
                val why = when (x.reason) {
                    ApplicationExitInfo.REASON_CRASH -> "crashed"
                    ApplicationExitInfo.REASON_CRASH_NATIVE -> "crashed in a library"
                    ApplicationExitInfo.REASON_ANR -> "stopped answering"
                    ApplicationExitInfo.REASON_LOW_MEMORY -> "closed for lack of memory"
                    ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "closed for using too much"
                    ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "didn't start"
                    else -> continue
                }
                val more = if (x.reason == ApplicationExitInfo.REASON_ANR) x.traceInputStream?.bufferedReader()?.use { r -> r.readText().substringAfter("\"main\"", "").take(1800) }.orEmpty() else ""
                Logs.add("stopped", "The app $why. ${x.description.orEmpty()} $more", x.timestamp)
            }
            all.maxOfOrNull { it.timestamp }?.let { seen.edit().putLong("exit", it).apply() }
        } catch (e: Exception) {
            Logs.add("error", "exit reasons: $e")
        }
    }
}

/** The error log: what went wrong, plus barcodes and recipe pages that couldn't be read. */
object Logs {
    private var book: LogBook? = null

    fun start(file: File) { book = LogBook(file) }
    fun add(kind: String, text: String, time: Long = System.currentTimeMillis()) { book?.add(kind, text, time) }
    fun error(where: String, e: Throwable) = add("error", "$where: ${trace(e)}")
    fun all(): List<LogBook.Line> = book?.all().orEmpty()
    fun clear() { book?.clear() }

    fun trace(e: Throwable): String {
        val b = StringBuilder()
        var x: Throwable? = e
        var n = 0
        while (x != null && n < 4) {
            if (n > 0) b.append(" / because of ")
            b.append(x.toString())
            for (s in x.stackTrace.take(12)) b.append(" < ").append(s.className.substringAfterLast('.')).append('.').append(s.methodName).append(':').append(s.lineNumber)
            x = x.cause
            n++
        }
        return b.toString()
    }
}
