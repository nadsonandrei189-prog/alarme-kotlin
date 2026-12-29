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
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import com.nadson.alarme.MainActivity
import com.nadson.alarme.R
import kotlin.math.max
import kotlin.random.Random

/**
 * Timer para dormir: toca som relaxante (ruído marrom/rosa/branco gerado
 * no aparelho, ou arquivo de áudio dele) com fade-out no fim e para sozinho.
 * Serviço em primeiro plano para continuar com a tela apagada.
 */
class SleepTimerService : Service() {

    companion object {
        const val ACTION_START = "com.nadson.alarme.SLEEP_START"
        const val ACTION_STOP = "com.nadson.alarme.SLEEP_STOP"
        const val EXTRA_MINUTES = "minutes"
        const val EXTRA_SOUND = "sound"

        private const val NOTIFICATION_ID = 1002
        private const val CHANNEL_ID = "timer_dormir"

        @Volatile
        var endsAtMs: Long = 0
            private set

        @Volatile
        var currentSound: String = ""
            private set

        val isRunning: Boolean get() = endsAtMs > System.currentTimeMillis()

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
                    // ignora
                }
            }
        }
    }

    private val handler = Handler(Looper.getMainLooper())
    private var noiseThread: Thread? = null
    @Volatile
    private var noiseRunning = false
    private var player: MediaPlayer? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var tick: Runnable? = null
    private var totalMs: Long = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopEverything()
                stopSelf()
            }
            else -> {
                val minutes = intent?.getIntExtra(EXTRA_MINUTES, 30) ?: 30
                val sound = intent?.getStringExtra(EXTRA_SOUND) ?: "brown"
                startTimer(minutes, sound)
            }
        }
        return START_STICKY
    }

    private fun startTimer(minutes: Int, sound: String) {
        stopPlayback()
        totalMs = minutes.coerceIn(1, 12 * 60) * 60_000L
        endsAtMs = System.currentTimeMillis() + totalMs
        currentSound = sound

        createChannel()
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(
                NOTIFICATION_ID, notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "alarme:dormir").apply {
            setReferenceCounted(false)
            acquire(totalMs + 60_000)
        }

        if (sound == "brown" || sound == "pink" || sound == "white") {
            startNoise(sound)
        } else {
            startFile(sound)
        }

        tick = object : Runnable {
            override fun run() {
                val remaining = endsAtMs - System.currentTimeMillis()
                if (remaining <= 0) {
                    stopEverything()
                    stopSelf()
                    return
                }
                // atualiza a notificação com o tempo restante
                val nm = getSystemService(NotificationManager::class.java)
                nm.notify(NOTIFICATION_ID, buildNotification())
                notifyListeners()
                handler.postDelayed(this, 15_000)
            }
        }
        handler.postDelayed(tick!!, 15_000)
        notifyListeners()
    }

    private fun remainingText(): String {
        val remaining = max(0, endsAtMs - System.currentTimeMillis())
        val min = (remaining + 59_999) / 60_000
        return if (min >= 60) {
            val h = min / 60
            val m = min % 60
            if (m > 0) "para em ${h}h ${m}min" else "para em ${h}h"
        } else {
            "para em $min min"
        }
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_ID, "Timer para dormir", NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Som relaxante até o timer acabar"
            setSound(null, null)
            enableVibration(false)
        }
        nm.createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification {
        val open = PendingIntent.getActivity(
            this, 700006,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stop = PendingIntent.getService(
            this, 700007,
            Intent(this, SleepTimerService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_bell)
            .setContentTitle("Timer para dormir")
            .setContentText(remainingText())
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(
                Notification.Action.Builder(
                    android.graphics.drawable.Icon.createWithResource(
                        this, R.drawable.ic_stat_bell
                    ),
                    "Parar", stop
                ).build()
            )
            .build()
    }

    /** Volume atual 0..1 com fade-out nos últimos 30 segundos. */
    private fun currentVolume(): Float {
        val remaining = endsAtMs - System.currentTimeMillis()
        if (remaining >= 30_000) return 0.7f
        if (remaining <= 0) return 0f
        return 0.7f * (remaining / 30_000f)
    }

    private fun startNoise(kind: String) {
        noiseRunning = true
        noiseThread = Thread {
            val sampleRate = 44_100
            val minBuffer = AudioTrack.getMinBufferSize(
                sampleRate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT
            )
            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .build()
                )
                .setBufferSizeInBytes(max(minBuffer, sampleRate))
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
            val random = Random(System.nanoTime())
            val buffer = ShortArray(4096)
            // estado dos filtros
            var brown = 0.0
            var pink0 = 0.0
            var pink1 = 0.0
            var pink2 = 0.0
            try {
                track.play()
                while (noiseRunning) {
                    val volume = currentVolume()
                    for (i in buffer.indices) {
                        val white = random.nextDouble() * 2.0 - 1.0
                        val sample = when (kind) {
                            "white" -> white * 0.35
                            "pink" -> {
                                // filtro de Paul Kellet
                                pink0 = 0.99765 * pink0 + white * 0.0990460
                                pink1 = 0.96300 * pink1 + white * 0.2965164
                                pink2 = 0.57000 * pink2 + white * 1.0526913
                                (pink0 + pink1 + pink2 + white * 0.1848) * 0.22
                            }
                            else -> { // brown: chuva/vento grave
                                brown = (brown + 0.02 * white) / 1.02
                                brown * 3.2
                            }
                        }
                        val v = (sample * volume).coerceIn(-1.0, 1.0)
                        buffer[i] = (v * Short.MAX_VALUE).toInt().toShort()
                    }
                    track.write(buffer, 0, buffer.size)
                }
            } catch (e: Exception) {
                // encerra a thread
            } finally {
                try {
                    track.stop()
                } catch (e: Exception) {
                    // já parado
                }
                track.release()
            }
        }.apply {
            isDaemon = true
            start()
        }
    }

    private fun startFile(uriText: String) {
        try {
            player = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                setDataSource(this@SleepTimerService, Uri.parse(uriText))
                isLooping = true
                setVolume(0.7f, 0.7f)
                prepare()
                start()
            }
            // fade-out do arquivo via handler
            val fade = object : Runnable {
                override fun run() {
                    val p = player ?: return
                    val v = currentVolume()
                    try {
                        p.setVolume(v, v)
                    } catch (e: Exception) {
                        return
                    }
                    if (endsAtMs > System.currentTimeMillis()) {
                        handler.postDelayed(this, 1000)
                    }
                }
            }
            handler.postDelayed(fade, 1000)
        } catch (e: Exception) {
            // arquivo inválido: cai para ruído marrom
            startNoise("brown")
        }
    }

    private fun stopPlayback() {
        noiseRunning = false
        noiseThread?.interrupt()
        noiseThread = null
        try {
            player?.stop()
        } catch (e: Exception) {
            // já parado
        }
        player?.release()
        player = null
    }

    private fun stopEverything() {
        tick?.let { handler.removeCallbacks(it) }
        tick = null
        stopPlayback()
        wakeLock?.let {
            if (it.isHeld) it.release()
        }
        wakeLock = null
        endsAtMs = 0
        currentSound = ""
        stopForeground(STOP_FOREGROUND_REMOVE)
        notifyListeners()
    }

    override fun onDestroy() {
        stopEverything()
        super.onDestroy()
    }
}
