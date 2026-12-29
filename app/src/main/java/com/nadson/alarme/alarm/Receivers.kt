package com.nadson.alarme.alarm

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import com.nadson.alarme.MainActivity
import com.nadson.alarme.R
import com.nadson.alarme.RustCore
import com.nadson.alarme.data.Db
import java.util.Calendar

/** Janela em que um alarme atrasado ainda toca ao religar (30 min). */
const val MISSED_WINDOW_MS = 30 * 60 * 1000L

/**
 * Recebe o disparo do AlarmManager e sobe o serviço em primeiro plano que
 * toca. Nunca tenta abrir tela direto daqui (Android 10+ bloqueia) — quem
 * abre a tela é o full-screen intent da notificação do serviço.
 */
class AlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val alarmId = intent.getLongExtra(Scheduler.EXTRA_ALARM_ID, -1)
        val scheduledMs = intent.getLongExtra(Scheduler.EXTRA_SCHEDULED_MS, 0)
        val snoozeCount = intent.getIntExtra(Scheduler.EXTRA_SNOOZE_COUNT, 0)
        val isTest = intent.getBooleanExtra(Scheduler.EXTRA_IS_TEST, false)
        val now = System.currentTimeMillis()

        if (!isTest) {
            val alarm = Db.get(context).alarmById(alarmId)
            if (alarm == null) {
                Scheduler.rescheduleAll(context)
                return
            }
            // Atrasado demais (celular desligado, etc.): vira "perdido".
            if (snoozeCount == 0 && now - scheduledMs > MISSED_WINDOW_MS) {
                AlarmOps.recordAndReschedule(
                    context, alarm, scheduledMs, RustCore.ACTION_MISSED, 0
                )
                notifyMissed(context, alarm)
                return
            }
        }

        val service = Intent(context, RingingService::class.java).apply {
            action = RingingService.ACTION_START
            putExtra(Scheduler.EXTRA_ALARM_ID, alarmId)
            putExtra(Scheduler.EXTRA_SCHEDULED_MS, scheduledMs)
            putExtra(Scheduler.EXTRA_SNOOZE_COUNT, snoozeCount)
            putExtra(Scheduler.EXTRA_IS_TEST, isTest)
        }
        if (Build.VERSION.SDK_INT >= 26) {
            context.startForegroundService(service)
        } else {
            context.startService(service)
        }
    }
}

/** Reagenda tudo depois de reiniciar, trocar hora/fuso ou atualizar o app. */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action == Intent.ACTION_BOOT_COMPLETED ||
            action == "android.intent.action.QUICKBOOT_POWERON"
        ) {
            Scheduler.restorePendingSnooze(context)
            handleMissedWhileOff(context)
        }
        Scheduler.rescheduleAll(context)
    }

    /**
     * Alarmes de data única que passaram com o celular desligado:
     * até 30 min de atraso toca agora; mais que isso vira "perdido".
     */
    private fun handleMissedWhileOff(context: Context) {
        val db = Db.get(context)
        val now = System.currentTimeMillis()
        for (alarm in db.allAlarms()) {
            if (!alarm.enabled || alarm.kind != RustCore.KIND_ONCE) continue
            val cal = Calendar.getInstance().apply {
                set(Calendar.YEAR, alarm.year)
                set(Calendar.MONTH, alarm.month - 1)
                set(Calendar.DAY_OF_MONTH, alarm.day)
                set(Calendar.HOUR_OF_DAY, alarm.hour)
                set(Calendar.MINUTE, alarm.minute)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            val trigger = cal.timeInMillis
            if (trigger >= now) continue
            if (now - trigger <= MISSED_WINDOW_MS) {
                val service = Intent(context, RingingService::class.java).apply {
                    this.action = RingingService.ACTION_START
                    putExtra(Scheduler.EXTRA_ALARM_ID, alarm.id)
                    putExtra(Scheduler.EXTRA_SCHEDULED_MS, trigger)
                    putExtra(Scheduler.EXTRA_SNOOZE_COUNT, 0)
                    putExtra(Scheduler.EXTRA_IS_TEST, false)
                }
                if (Build.VERSION.SDK_INT >= 26) {
                    context.startForegroundService(service)
                } else {
                    context.startService(service)
                }
            } else {
                AlarmOps.recordAndReschedule(
                    context, alarm, trigger, RustCore.ACTION_MISSED, 0
                )
                notifyMissed(context, alarm)
            }
        }
    }
}

fun notifyMissed(context: Context, alarm: RustCore.Alarm) {
    val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    if (Build.VERSION.SDK_INT >= 26) {
        val channel = NotificationChannel(
            "alarme_perdido", "Alarmes perdidos", NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Avisos de alarmes que não tocaram"
        }
        nm.createNotificationChannel(channel)
    }
    val open = PendingIntent.getActivity(
        context, 700002,
        Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        },
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )
    val label = alarm.label.ifEmpty { "Alarme" }
    val time = "%02d:%02d".format(alarm.hour, alarm.minute)
    val notification = Notification.Builder(context, "alarme_perdido")
        .setSmallIcon(R.drawable.ic_stat_bell)
        .setContentTitle("Alarme perdido")
        .setContentText("$label · $time")
        .setContentIntent(open)
        .setAutoCancel(true)
        .setCategory(Notification.CATEGORY_ALARM)
        .build()
    nm.notify(5000 + (alarm.id % 1000).toInt(), notification)
}
