package com.nadson.alarme.alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import com.nadson.alarme.MainActivity
import com.nadson.alarme.RustCore
import com.nadson.alarme.data.Db
import com.nadson.alarme.data.Prefs
import com.nadson.alarme.widget.NextAlarmWidget
import java.util.TimeZone

/**
 * Agendamento confiável: cada alarme vai para o AlarmManager com
 * setAlarmClock (o caminho mais confiável do Android — dispara mesmo em
 * Doze, mostra o ícone na barra de status e não depende da permissão de
 * alarmes exatos). Qualquer mudança cancela o plano velho e agenda o novo,
 * com as decisões vindas do núcleo Rust.
 */
object Scheduler {

    const val ACTION_FIRE = "com.nadson.alarme.FIRE"
    const val EXTRA_ALARM_ID = "alarm_id"
    const val EXTRA_SCHEDULED_MS = "scheduled_ms"
    const val EXTRA_SNOOZE_COUNT = "snooze_count"
    const val EXTRA_IS_TEST = "is_test"

    const val TEST_ALARM_ID = -1L

    fun offsetMs(nowMs: Long = System.currentTimeMillis()): Long =
        TimeZone.getDefault().getOffset(nowMs).toLong()

    private fun fireIntent(
        context: Context, alarmId: Long, scheduledMs: Long,
        snoozeCount: Int, isTest: Boolean
    ): PendingIntent {
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            action = ACTION_FIRE
            data = Uri.parse(
                when {
                    isTest && snoozeCount > 0 -> "alarme://test-snooze"
                    isTest -> "alarme://test"
                    snoozeCount > 0 -> "alarme://snooze/$alarmId"
                    else -> "alarme://fire/$alarmId"
                }
            )
            putExtra(EXTRA_ALARM_ID, alarmId)
            putExtra(EXTRA_SCHEDULED_MS, scheduledMs)
            putExtra(EXTRA_SNOOZE_COUNT, snoozeCount)
            putExtra(EXTRA_IS_TEST, isTest)
        }
        val requestCode = when {
            isTest && snoozeCount > 0 -> 900002
            isTest -> 900001
            snoozeCount > 0 -> 800000 + (alarmId % 100000).toInt()
            else -> 100000 + (alarmId % 100000).toInt()
        }
        return PendingIntent.getBroadcast(
            context, requestCode, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun showIntent(context: Context): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            context, 700001, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    /** Cancela tudo e reagenda a partir do plano do núcleo Rust. */
    fun rescheduleAll(context: Context) {
        val ctx = context.applicationContext
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val prefs = Prefs(ctx)

        // cancela o plano anterior (só disparos principais; soneca pendente
        // NUNCA é cancelada aqui — abrir o app não pode matar a soneca)
        for (id in prefs.scheduledIds) {
            am.cancel(fireIntent(ctx, id, 0, 0, false))
        }

        val alarms = Db.get(ctx).allAlarms()
        val now = System.currentTimeMillis()
        val plan = RustCore.plan(alarms, now, offsetMs(now))
        val byId = alarms.associateBy { it.id }
        val scheduled = mutableSetOf<Long>()
        for ((id, trigger) in plan.entries) {
            val pi = fireIntent(ctx, id, trigger, 0, false)
            am.setAlarmClock(AlarmManager.AlarmClockInfo(trigger, showIntent(ctx)), pi)
            scheduled.add(id)
        }
        prefs.scheduledIds = scheduled

        // próximo alarme para o widget (rótulo percent-encoded)
        val next = byId[plan.nextId]
        prefs.nextAlarmWidget = if (next != null && plan.nextTriggerMs > 0) {
            "${plan.nextTriggerMs}|${RustCore.encode(next.label)}|${next.hour}|${next.minute}"
        } else ""
        NextAlarmWidget.updateAll(ctx)
    }

    /** Agenda a soneca decidida pelo núcleo Rust (persistida p/ reboot). */
    fun scheduleSnooze(
        context: Context, alarmId: Long, triggerMs: Long,
        snoozeCount: Int, isTest: Boolean = false
    ) {
        val ctx = context.applicationContext
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = fireIntent(ctx, alarmId, triggerMs, snoozeCount, isTest)
        am.setAlarmClock(AlarmManager.AlarmClockInfo(triggerMs, showIntent(ctx)), pi)
        if (!isTest) {
            Prefs(ctx).pendingSnooze = "$alarmId|$triggerMs|$snoozeCount"
        }
    }

    fun cancelSnooze(context: Context, alarmId: Long) {
        val ctx = context.applicationContext
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        am.cancel(fireIntent(ctx, alarmId, 0, 1, false))
        val prefs = Prefs(ctx)
        if (prefs.pendingSnooze.startsWith("$alarmId|")) {
            prefs.pendingSnooze = ""
        }
    }

    /** Depois de reiniciar: reagenda a soneca pendente ou toca se atrasou pouco. */
    fun restorePendingSnooze(context: Context) {
        val ctx = context.applicationContext
        val prefs = Prefs(ctx)
        val raw = prefs.pendingSnooze
        if (raw.isEmpty()) return
        val parts = raw.split("|")
        val alarmId = parts.getOrNull(0)?.toLongOrNull() ?: return
        val triggerMs = parts.getOrNull(1)?.toLongOrNull() ?: return
        val count = parts.getOrNull(2)?.toIntOrNull() ?: 1
        val now = System.currentTimeMillis()
        when {
            triggerMs > now -> scheduleSnooze(ctx, alarmId, triggerMs, count)
            now - triggerMs <= MISSED_WINDOW_MS -> {
                // toca agora pelo caminho normal do receiver
                val intent = Intent(ctx, AlarmReceiver::class.java).apply {
                    action = ACTION_FIRE
                    putExtra(EXTRA_ALARM_ID, alarmId)
                    putExtra(EXTRA_SCHEDULED_MS, triggerMs)
                    putExtra(EXTRA_SNOOZE_COUNT, count)
                    putExtra(EXTRA_IS_TEST, false)
                }
                ctx.sendBroadcast(intent)
            }
            else -> {
                prefs.pendingSnooze = ""
                val alarm = Db.get(ctx).alarmById(alarmId)
                if (alarm != null) {
                    AlarmOps.recordAndReschedule(
                        ctx, alarm, triggerMs, RustCore.ACTION_MISSED, count
                    )
                    notifyMissed(ctx, alarm)
                }
            }
        }
    }

    /** Alarme de teste em ~10 segundos (ele trava a tela e confere). */
    fun scheduleTest(context: Context, delayMs: Long = 10_000) {
        val ctx = context.applicationContext
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val trigger = System.currentTimeMillis() + delayMs
        val pi = fireIntent(ctx, TEST_ALARM_ID, trigger, 0, true)
        am.setAlarmClock(AlarmManager.AlarmClockInfo(trigger, showIntent(ctx)), pi)
    }

    /** Pode agendar alarmes exatos? (setAlarmClock não precisa, mas conferimos.) */
    fun canScheduleExact(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < 31) return true
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        return am.canScheduleExactAlarms()
    }
}

/** Operações pós-disparo compartilhadas (histórico + desligar/reagendar). */
object AlarmOps {

    fun recordAndReschedule(
        context: Context,
        alarm: RustCore.Alarm,
        scheduledMs: Long,
        action: Int,
        snoozeCount: Int
    ) {
        val ctx = context.applicationContext
        val db = Db.get(ctx)
        db.addHistory(
            RustCore.HistoryEvent(
                alarmId = alarm.id,
                scheduledMs = scheduledMs,
                firedMs = System.currentTimeMillis(),
                action = action,
                snoozeCount = snoozeCount,
                label = alarm.label
            )
        )
        if (action != RustCore.ACTION_SNOOZED) {
            val decision = RustCore.afterFire(
                alarm, scheduledMs, Scheduler.offsetMs(scheduledMs)
            )
            if (decision.disable) {
                db.setEnabled(alarm.id, false)
            }
        }
        Scheduler.rescheduleAll(ctx)
    }
}
