// SPDX-License-Identifier: GPL-3.0-only
package org.kitchenconfidential.app

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import org.kitchenconfidential.core.Kitchen
import org.kitchenconfidential.core.Settings

/**
 * One notification a day with what to use soon and what's running low, and one a week for the
 * review. Android delivers them within some minutes of the time; that's close enough here.
 */
object Alerts {
    private const val CHANNEL = "summary"
    const val DAILY = "org.kitchenconfidential.DAILY"
    const val REVIEW = "org.kitchenconfidential.REVIEW"

    fun allowed(app: Context): Boolean = NotificationManagerCompat.from(app).areNotificationsEnabled()

    /** Sets both alarms again. Alarms are lost when the phone restarts, so AlarmReceiver calls this too. */
    fun set(app: Context, s: Settings) {
        val now = LocalDateTime.now()
        val daily = at(LocalDate.now(), s.alertAt).let { if (it > now) it else at(LocalDate.now().plusDays(1), s.alertAt) }
        var day = LocalDate.now()
        while (day.dayOfWeek.value != s.reviewDay || at(day, s.reviewAt) <= now) day = day.plusDays(1)
        alarm(app, DAILY, 1, if (s.alerts) daily else null)
        alarm(app, REVIEW, 2, if (s.alerts) at(day, s.reviewAt) else null)
    }

    private fun at(d: LocalDate, minutes: Int): LocalDateTime = d.atStartOfDay().plusMinutes(minutes.toLong())

    private fun alarm(app: Context, action: String, code: Int, at: LocalDateTime?) {
        val m = app.getSystemService(AlarmManager::class.java) ?: return
        val i = PendingIntent.getBroadcast(app, code, Intent(app, AlarmReceiver::class.java).setAction(action), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        if (at == null) m.cancel(i) else m.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(), i)
    }

    fun daily(store: Store, again: Boolean = false) {
        val k = store.kitchen.value
        val (title, text) = store.actions().summary(k) ?: return
        // The same thing two days running isn't news.
        val p = store.app.getSharedPreferences("app", Context.MODE_PRIVATE)
        if (!again && p.getString("said", "") == text) return
        p.edit().putString("said", text).apply()
        show(store.app, 1, title, text, "kitchen")
    }

    fun review(store: Store) {
        val k = store.kitchen.value
        if (k.packs.isEmpty() && k.snaps.isEmpty()) return
        show(store.app, 2, "Weekly review", reviewText(store, k), "review")
    }

    fun reviewText(store: Store, k: Kitchen): String {
        val n = store.actions().review(k).size
        val p = k.snaps.size
        val parts = listOfNotNull(if (p > 0) "$p ${if (p == 1) "photo" else "photos"} to go through" else null, if (n > 0) "$n ${if (n == 1) "item" else "items"} to check" else null)
        return if (parts.isEmpty()) "Set how much is left of what you've been using." else parts.joinToString(", ").replaceFirstChar { it.uppercase() } + "."
    }

    private fun show(app: Context, id: Int, title: String, text: String, open: String) {
        if (!allowed(app)) return
        val m = NotificationManagerCompat.from(app)
        if (Build.VERSION.SDK_INT >= 26) m.createNotificationChannel(NotificationChannel(CHANNEL, "Daily summary and weekly review", NotificationManager.IMPORTANCE_DEFAULT))
        val i = PendingIntent.getActivity(app, 10 + id, Intent(app, MainActivity::class.java).putExtra("open", open).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(app, CHANNEL).setSmallIcon(R.drawable.ic_note).setColor(0xFF0F5B46.toInt()).setContentTitle(title).setContentText(text.substringBefore('\n'))
            .setStyle(NotificationCompat.BigTextStyle().bigText(text)).setContentIntent(i).setAutoCancel(true).setCategory(NotificationCompat.CATEGORY_REMINDER).build()
        try { m.notify(id, n) } catch (e: SecurityException) { Logs.add("error", "Notifications aren't allowed: $e") }
    }
}

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val store = (c.applicationContext as App).store
        try {
            when (i.action) {
                Alerts.DAILY -> Alerts.daily(store)
                Alerts.REVIEW -> Alerts.review(store)
            }
            Alerts.set(store.app, store.kitchen.value.settings)
        } catch (e: Exception) {
            Logs.error("a notification", e)
        }
    }
}
