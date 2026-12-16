package com.example.screentime

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import java.util.Calendar
import java.util.concurrent.TimeUnit

class ReportWorker(ctx: Context, params: WorkerParameters) : Worker(ctx, params) {
    override fun doWork(): Result {
        val c = applicationContext
        val test = inputData.getBoolean("test", false)
        if (!hasAccess(c)) return Result.success()
        if (!test && !Prefs.reportOn(c)) return Result.success()

        val s = scan(c, dayStart(0), System.currentTimeMillis())
        val total = s.perApp.values.sum()
        val top = s.perApp.entries
            .sortedByDescending { it.value }
            .take(3)
            .joinToString(", ") { "${label(c, it.key)} ${fmt(it.value)}" }
        val goal = Prefs.goal(c)

        var text = "Сегодня: ${fmt(total)}. Разблокировок: ${s.unlocks}."
        if (top.isNotEmpty()) text += "\nТоп: $top"
        if (goal > 0) {
            val g = goal * 60_000L
            text += if (total <= g) "\nЦель выполнена" else "\nЦель превышена на ${fmt(total - g)}"
        }
        send(c, text)
        return Result.success()
    }

    private fun send(c: Context, text: String) {
        val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel("report", "Вечерний отчёт", NotificationManager.IMPORTANCE_DEFAULT)
        )
        val open = PendingIntent.getActivity(
            c, 0, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val n = Notification.Builder(c, "report")
            .setSmallIcon(android.R.drawable.ic_menu_recent_history)
            .setContentTitle("Итоги дня")
            .setContentText(text.lines().first())
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        nm.notify(1, n)
    }
}

object Reports {
    fun schedule(c: Context) {
        val wm = WorkManager.getInstance(c)
        if (!Prefs.reportOn(c)) {
            wm.cancelUniqueWork("report")
            return
        }
        val cal = Calendar.getInstance()
        cal.set(Calendar.HOUR_OF_DAY, Prefs.reportHour(c))
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        if (cal.timeInMillis <= System.currentTimeMillis()) cal.add(Calendar.DAY_OF_YEAR, 1)
        val delay = cal.timeInMillis - System.currentTimeMillis()
        val req = PeriodicWorkRequestBuilder<ReportWorker>(24, TimeUnit.HOURS)
            .setInitialDelay(delay, TimeUnit.MILLISECONDS)
            .build()
        wm.enqueueUniquePeriodicWork("report", ExistingPeriodicWorkPolicy.UPDATE, req)
    }

    fun sendTest(c: Context) {
        val req = OneTimeWorkRequestBuilder<ReportWorker>()
            .setInputData(workDataOf("test" to true))
            .build()
        WorkManager.getInstance(c).enqueue(req)
    }
}
