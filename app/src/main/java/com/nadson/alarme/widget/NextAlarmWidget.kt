package com.nadson.alarme.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.nadson.alarme.MainActivity
import com.nadson.alarme.R
import com.nadson.alarme.RustCore
import com.nadson.alarme.data.Prefs
import com.nadson.alarme.ui.formatTime
import java.util.Calendar

/** Widget da tela inicial: próximo alarme e contagem regressiva. */
class NextAlarmWidget : AppWidgetProvider() {

    override fun onUpdate(
        context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray
    ) {
        for (id in appWidgetIds) {
            appWidgetManager.updateAppWidget(id, buildViews(context))
        }
    }

    companion object {
        fun updateAll(context: Context) {
            try {
                val manager = AppWidgetManager.getInstance(context)
                val ids = manager.getAppWidgetIds(
                    ComponentName(context, NextAlarmWidget::class.java)
                )
                if (ids.isEmpty()) return
                val views = buildViews(context)
                for (id in ids) manager.updateAppWidget(id, views)
            } catch (e: Exception) {
                // widget é bônus; nunca derruba o agendamento
            }
        }

        private fun buildViews(context: Context): RemoteViews {
            val prefs = Prefs(context)
            val views = RemoteViews(context.packageName, R.layout.widget_next_alarm)
            val parts = prefs.nextAlarmWidget.split("|")
            val triggerMs = parts.getOrNull(0)?.toLongOrNull() ?: -1
            if (triggerMs > System.currentTimeMillis()) {
                val label = RustCore.decode(parts.getOrNull(1) ?: "")
                    .ifEmpty { "Alarme" }
                val hour = parts.getOrNull(2)?.toIntOrNull() ?: 0
                val minute = parts.getOrNull(3)?.toIntOrNull() ?: 0
                val cal = Calendar.getInstance().apply { timeInMillis = triggerMs }
                val weekday = cal.get(Calendar.DAY_OF_WEEK) - 1
                val weekdayNames = arrayOf("dom", "seg", "ter", "qua", "qui", "sex", "sáb")
                views.setTextViewText(
                    R.id.widget_time,
                    formatTime(hour, minute, prefs.use24h)
                )
                views.setTextViewText(
                    R.id.widget_detail,
                    "$label · ${weekdayNames[weekday]} ${cal.get(Calendar.DAY_OF_MONTH)} · " +
                        RustCore.countdown(triggerMs, System.currentTimeMillis())
                )
            } else {
                views.setTextViewText(R.id.widget_time, "--:--")
                views.setTextViewText(R.id.widget_detail, "Nenhum alarme marcado")
            }
            val open = PendingIntent.getActivity(
                context, 700008,
                Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_root, open)
            return views
        }
    }
}
