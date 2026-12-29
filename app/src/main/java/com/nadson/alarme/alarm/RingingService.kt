package com.nadson.alarme.alarm

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.media.ToneGenerator
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import com.nadson.alarme.R
import com.nadson.alarme.RustCore
import com.nadson.alarme.data.Db
import com.nadson.alarme.data.Prefs
import com.nadson.alarme.ui.RingingActivity

/**
 * Serviço em primeiro plano que toca o alarme.
 *
 * Confiabilidade: wake lock, som no canal de alarme em loop, vibração,
 * notificação de alta importância com full-screen intent (abre a tela de
 * toque mesmo com o celular bloqueado) e ações Soneca/Desligar. Se ninguém
 * atender no tempo máximo, vira "perdido" com aviso.
 */
class RingingService : Service() {

    companion object {
        const val ACTION_START = "com.nadson.alarme.START_RINGING"
        const val ACTION_SNOOZE = "com.nadson.alarme.SNOOZE"
        const val ACTION_DISMISS = "com.nadson.alarme.DISMISS"

        private const val NOTIFICATION_ID = 1001
        private const val CHANNEL_ID = "alarme_tocando"

        // Estado compartilhado com a tela de toque.
        @Volatile
        var ringingAlarm: RustCore.Alarm? = null

        @Volatile
        var ringingSnoozeCount: Int = 0

        @Volatile
        var ringingScheduledMs: Long = 0

        @Volatile
        var ringingIsTest: Boolean = false

        @Volatile
        var ringingStartedMs: Long = 0

        private val listeners = mutableSetOf<() -> Unit>()

        fun addListener(listener: () -> Unit) {
            synchronized(listeners) { listeners.add(listener) }
        }

        fun removeListener(listener: () -> Unit) {
            synchronized(listeners) { listeners.remove(listener) }
        }

        private fun notifyListeners() {
            val copy = synchronized(listeners) { listeners.toList() }
            for (l in copy) {
                try {
                    l()
                } catch (e: Exception) {
                    // ouvinte morto não derruba o alarme
                }
            }
        }

        val isRinging: Boolean get() = ringingAlarm != null
    }

    private val handler = Handler(Looper.getMainLooper())
    private var player: MediaPlayer? = null
    private var toneGenerator: ToneGenerator? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var audioFocusRequest: AudioFocusRequest? = null
    private var previousAlarmVolume: Int = -1
    private var volumeRamp: Runnable? = null
    private var autoSilence: Runnable? = null
    private var toneLoop: Runnable? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_SNOOZE -> handleSnooze()
            ACTION_DISMISS -> handleDismiss()
            else -> startRinging(intent)
        }
        return START_STICKY
    }

    private fun startRinging(intent: Intent?) {
        val alarmId = intent?.getLongExtra(Scheduler.EXTRA_ALARM_ID, -1) ?: -1
        val scheduledMs = intent?.getLongExtra(Scheduler.EXTRA_SCHEDULED_MS, 0) ?: 0
        val snoozeCount = intent?.getIntExtra(Scheduler.EXTRA_SNOOZE_COUNT, 0) ?: 0
        val isTest = intent?.getBooleanExtra(Scheduler.EXTRA_IS_TEST, false) ?: false

        // Primeiro plano IMEDIATO: quem chamou usou startForegroundService e
        // o sistema exige startForeground rápido, mesmo se algo der errado.
        createChannel()
        startForegroundWith(buildGenericNotification())

        // já tocando este alarme: ignora disparo duplicado
        if (ringingAlarm != null && ringingAlarm?.id == alarmId && ringingIsTest == isTest) {
            updateNotification()
            return
        }
        // outro alarme tocando: encerra o anterior como perdido e toca o novo
        if (ringingAlarm != null) {
            finishRinging(recordAction = RustCore.ACTION_MISSED, keepForeground = true)
        }

        val prefs = Prefs(this)
        val alarm = if (isTest) {
            RustCore.Alarm(
                id = Scheduler.TEST_ALARM_ID, kind = RustCore.KIND_ONCE,
                hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY),
                minute = java.util.Calendar.getInstance().get(java.util.Calendar.MINUTE),
                label = "Teste de alarme",
                sound = prefs.defaultSound,
                vibrate = prefs.defaultVibrate, vibPattern = 1,
                gradual = prefs.defaultGradual,
                snoozeMinutes = prefs.defaultSnoozeMinutes,
                maxSnoozes = prefs.defaultMaxSnoozes,
                task = RustCore.TASK_NONE
            )
        } else {
            Db.get(this).alarmById(alarmId) ?: run {
                Scheduler.rescheduleAll(this)
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return
            }
        }

        ringingAlarm = alarm
        ringingSnoozeCount = snoozeCount
        ringingScheduledMs = scheduledMs
        ringingIsTest = isTest
        ringingStartedMs = System.currentTimeMillis()

        // a soneca que disparou não está mais pendente
        if (snoozeCount > 0 && !isTest) {
            val p = Prefs(this)
            if (p.pendingSnooze.startsWith("$alarmId|")) p.pendingSnooze = ""
        }

        updateNotification()

        acquireWakeLock(prefs.maxRingMinutes)
        requestAudioFocus()
        raiseAlarmVolumeIfNeeded()
        startSound(alarm)
        if (alarm.vibrate) startVibration(alarm.vibPattern)

        val maxMs = prefs.maxRingMinutes.coerceIn(1, 60) * 60_000L
        autoSilence = Runnable { handleMissed() }
        handler.postDelayed(autoSilence!!, maxMs)

        notifyListeners()
    }

    private fun startForegroundWith(notification: Notification) {
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(
                NOTIFICATION_ID, notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun buildGenericNotification(): Notification {
        val fullScreen = PendingIntent.getActivity(
            this, 700003,
            Intent(this, RingingActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_bell)
            .setContentTitle("Alarme")
            .setCategory(Notification.CATEGORY_ALARM)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setFullScreenIntent(fullScreen, true)
            .setContentIntent(fullScreen)
            .build()
    }

    private fun updateNotification() {
        val alarm = ringingAlarm ?: return
        val nm = getSystemService(NotificationManager::class.java)
        nm.notify(
            NOTIFICATION_ID,
            buildNotification(alarm, ringingSnoozeCount, ringingIsTest)
        )
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_ID, "Alarme tocando", NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Tela e aviso do alarme quando ele toca"
            setSound(null, null) // o som quem toca é o serviço
            enableVibration(false) // a vibração quem controla é o serviço
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            setBypassDnd(true)
        }
        nm.createNotificationChannel(channel)
    }

    private fun buildNotification(
        alarm: RustCore.Alarm, snoozeCount: Int, isTest: Boolean
    ): Notification {
        val label = alarm.label.ifEmpty { "Alarme" }
        val time = "%02d:%02d".format(alarm.hour, alarm.minute)

        val fullScreen = PendingIntent.getActivity(
            this, 700003,
            Intent(this, RingingActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_bell)
            .setContentTitle(label)
            .setContentText(time)
            .setCategory(Notification.CATEGORY_ALARM)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            .setFullScreenIntent(fullScreen, true)
            .setContentIntent(fullScreen)

        val snoozeDecision = RustCore.snooze(alarm, snoozeCount, System.currentTimeMillis())
        if (snoozeDecision.can) {
            val snoozeIntent = PendingIntent.getService(
                this, 700004,
                Intent(this, RingingService::class.java).setAction(ACTION_SNOOZE),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(
                Notification.Action.Builder(
                    android.graphics.drawable.Icon.createWithResource(
                        this, R.drawable.ic_stat_bell
                    ),
                    "Soneca", snoozeIntent
                ).build()
            )
        }
        // Com tarefa para acordar, desligar só pela tela (depois da tarefa).
        if (alarm.task == RustCore.TASK_NONE) {
            val dismissIntent = PendingIntent.getService(
                this, 700005,
                Intent(this, RingingService::class.java).setAction(ACTION_DISMISS),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(
                Notification.Action.Builder(
                    android.graphics.drawable.Icon.createWithResource(
                        this, R.drawable.ic_stat_bell
                    ),
                    "Desligar", dismissIntent
                ).build()
            )
        }
        return builder.build()
    }

    private fun acquireWakeLock(maxRingMinutes: Int) {
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "alarme:tocando").apply {
            setReferenceCounted(false)
            acquire((maxRingMinutes.coerceIn(1, 60) + 2) * 60_000L)
        }
    }

    private fun requestAudioFocus() {
        val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        audioFocusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(attrs)
            .setOnAudioFocusChangeListener { /* alarme não cede */ }
            .build()
        am.requestAudioFocus(audioFocusRequest!!)
    }

    /**
     * Se o volume de alarme estiver zerado/baixo demais, sobe para audível
     * durante o toque e restaura depois. Alarme que não se ouve não acorda.
     */
    private fun raiseAlarmVolumeIfNeeded() {
        val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val max = am.getStreamMaxVolume(AudioManager.STREAM_ALARM)
        val current = am.getStreamVolume(AudioManager.STREAM_ALARM)
        val minimum = (max * 0.6f).toInt().coerceAtLeast(1)
        if (current < minimum) {
            previousAlarmVolume = current
            try {
                am.setStreamVolume(AudioManager.STREAM_ALARM, minimum, 0)
            } catch (e: Exception) {
                previousAlarmVolume = -1
            }
        }
    }

    private fun restoreAlarmVolume() {
        if (previousAlarmVolume < 0) return
        val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        try {
            am.setStreamVolume(AudioManager.STREAM_ALARM, previousAlarmVolume, 0)
        } catch (e: Exception) {
            // sem drama
        }
        previousAlarmVolume = -1
    }

    private fun startSound(alarm: RustCore.Alarm) {
        val builtin = Sounds.builtinOf(alarm.sound)
        val uri: Uri? = when {
            builtin != null -> null
            alarm.sound.isNotEmpty() && !alarm.sound.startsWith(Sounds.PREFIX) -> try {
                Uri.parse(alarm.sound)
            } catch (e: Exception) {
                null
            }
            else -> RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
        }
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        try {
            if (builtin == null && uri == null) throw IllegalStateException("sem toque")
            player = MediaPlayer().apply {
                setAudioAttributes(attrs)
                if (builtin != null) {
                    // som próprio do app, embutido (res/raw), em loop
                    val afd = resources.openRawResourceFd(builtin.resId)
                    setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
                    afd.close()
                } else {
                    setDataSource(this@RingingService, uri!!)
                }
                isLooping = true
                setWakeMode(applicationContext, PowerManager.PARTIAL_WAKE_LOCK)
                prepare()
                if (alarm.gradual) {
                    setVolume(0.05f, 0.05f)
                } else {
                    setVolume(1f, 1f)
                }
                start()
            }
            if (alarm.gradual) startVolumeRamp()
        } catch (e: Exception) {
            // Último recurso: bipe gerado no canal de alarme.
            startToneFallback()
        }
    }

    private fun startVolumeRamp() {
        var step = 0
        val totalSteps = 30 // ~30 segundos até o volume cheio
        volumeRamp = object : Runnable {
            override fun run() {
                val p = player ?: return
                step++
                val v = (0.05f + 0.95f * step / totalSteps).coerceAtMost(1f)
                try {
                    p.setVolume(v, v)
                } catch (e: Exception) {
                    return
                }
                if (step < totalSteps) handler.postDelayed(this, 1000)
            }
        }
        handler.postDelayed(volumeRamp!!, 1000)
    }

    private fun startToneFallback() {
        try {
            toneGenerator = ToneGenerator(AudioManager.STREAM_ALARM, 100)
            toneLoop = object : Runnable {
                override fun run() {
                    toneGenerator?.startTone(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 900)
                    handler.postDelayed(this, 1200)
                }
            }
            handler.post(toneLoop!!)
        } catch (e: Exception) {
            // vibração + tela ainda acordam
        }
    }

    private fun startVibration(pattern: Int) {
        val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= 31) {
            (getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        }
        val timings: LongArray
        val amplitudes: IntArray
        when (pattern) {
            0 -> { // curta
                timings = longArrayOf(0, 300, 700)
                amplitudes = intArrayOf(0, 180, 0)
            }
            2 -> { // pulsos
                timings = longArrayOf(0, 150, 150, 150, 150, 600)
                amplitudes = intArrayOf(0, 255, 0, 255, 0, 0)
            }
            else -> { // forte
                timings = longArrayOf(0, 800, 400, 800, 400)
                amplitudes = intArrayOf(0, 255, 0, 255, 0)
            }
        }
        vibrator?.vibrate(VibrationEffect.createWaveform(timings, amplitudes, 0))
    }

    private fun stopVibration() {
        val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= 31) {
            (getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        }
        vibrator?.cancel()
    }

    private fun handleSnooze() {
        val alarm = ringingAlarm ?: run { stopSelf(); return }
        val decision = RustCore.snooze(alarm, ringingSnoozeCount, System.currentTimeMillis())
        if (!decision.can) return
        val scheduled = ringingScheduledMs
        val used = ringingSnoozeCount
        val isTest = ringingIsTest
        finishRinging(recordAction = null)
        if (!isTest) {
            AlarmOps.recordAndReschedule(
                this, alarm, scheduled, RustCore.ACTION_SNOOZED, used + 1
            )
        }
        Scheduler.scheduleSnooze(this, alarm.id, decision.triggerMs, used + 1, isTest)
        stopSelf()
    }

    private fun handleDismiss() {
        val alarm = ringingAlarm ?: run { stopSelf(); return }
        val scheduled = ringingScheduledMs
        val used = ringingSnoozeCount
        val isTest = ringingIsTest
        finishRinging(recordAction = null)
        if (!isTest) {
            AlarmOps.recordAndReschedule(
                this, alarm, scheduled, RustCore.ACTION_DISMISSED, used
            )
        }
        stopSelf()
    }

    private fun handleMissed() {
        val alarm = ringingAlarm ?: return
        val scheduled = ringingScheduledMs
        val used = ringingSnoozeCount
        val isTest = ringingIsTest
        finishRinging(recordAction = null)
        if (!isTest) {
            AlarmOps.recordAndReschedule(
                this, alarm, scheduled, RustCore.ACTION_MISSED, used
            )
            notifyMissed(this, alarm)
        }
        stopSelf()
    }

    /** Para som/vibração/wake lock e limpa o estado. Não registra histórico. */
    private fun finishRinging(recordAction: Int?, keepForeground: Boolean = false) {
        val alarm = ringingAlarm
        if (recordAction != null && alarm != null && !ringingIsTest) {
            AlarmOps.recordAndReschedule(
                this, alarm, ringingScheduledMs, recordAction, ringingSnoozeCount
            )
            if (recordAction == RustCore.ACTION_MISSED) notifyMissed(this, alarm)
        }
        autoSilence?.let { handler.removeCallbacks(it) }
        volumeRamp?.let { handler.removeCallbacks(it) }
        toneLoop?.let { handler.removeCallbacks(it) }
        autoSilence = null
        volumeRamp = null
        toneLoop = null
        try {
            player?.stop()
        } catch (e: Exception) {
            // já parado
        }
        player?.release()
        player = null
        toneGenerator?.release()
        toneGenerator = null
        stopVibration()
        restoreAlarmVolume()
        audioFocusRequest?.let {
            val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            am.abandonAudioFocusRequest(it)
        }
        audioFocusRequest = null
        wakeLock?.let {
            if (it.isHeld) it.release()
        }
        wakeLock = null
        ringingAlarm = null
        ringingSnoozeCount = 0
        ringingScheduledMs = 0
        ringingIsTest = false
        if (!keepForeground) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        }
        notifyListeners()
    }

    override fun onDestroy() {
        if (ringingAlarm != null) {
            // Sistema matou o serviço tocando: registra como perdido.
            finishRinging(recordAction = RustCore.ACTION_MISSED)
        }
        super.onDestroy()
    }
}
