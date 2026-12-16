package com.example.screentime

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews

class WidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        for (id in ids) manager.updateAppWidget(id, build(context))
    }

    companion object {
        fun build(c: Context): RemoteViews {
            val v = RemoteViews(c.packageName, R.layout.widget)
            if (!hasAccess(c)) {
                v.setTextViewText(R.id.w_total, "Нет доступа")
                v.setTextViewText(R.id.w_apps, "Откройте приложение")
            } else {
                val s = scan(c, dayStart(0), System.currentTimeMillis())
                val top = s.perApp.entries.sortedByDescending { it.value }.take(3)
                v.setTextViewText(R.id.w_total, fmt(s.perApp.values.sum()))
                v.setTextViewText(
                    R.id.w_apps,
                    if (top.isEmpty()) "Пока пусто"
                    else top.joinToString("\n") { "${label(c, it.key)} · ${fmt(it.value)}" }
                )
            }
            val pi = PendingIntent.getActivity(
                c, 0, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
            )
            v.setOnClickPendingIntent(R.id.w_root, pi)
            return v
        }

        fun refreshAll(c: Context) {
            val m = AppWidgetManager.getInstance(c)
            val ids = m.getAppWidgetIds(ComponentName(c, WidgetProvider::class.java))
            for (id in ids) m.updateAppWidget(id, build(c))
        }
    }
}
