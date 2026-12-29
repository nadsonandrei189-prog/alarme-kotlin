package com.nadson.alarme.ui

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.nadson.alarme.RustCore
import com.nadson.alarme.alarm.RingingService
import com.nadson.alarme.data.Prefs
import java.util.Calendar
import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Tela do alarme tocando: abre sobre a tela bloqueada (full-screen intent),
 * mostra hora/rótulo e os botões Soneca/Desligar. Com tarefa para acordar
 * (agitar, conta ou passos), Desligar só libera depois da tarefa.
 */
class RingingActivity : Activity(), SensorEventListener {

    private lateinit var pal: Pal
    private lateinit var prefs: Prefs
    private val handler = Handler(Looper.getMainLooper())

    private var timeLabel: TextView? = null
    private var taskLabel: TextView? = null
    private var taskProgress: TextView? = null
    private var dismissButton: TextView? = null
    private var snoozeButton: TextView? = null
    private var keypadBox: LinearLayout? = null
    private var answerLabel: TextView? = null

    private var taskDone = false
    private var shakeCount = 0
    private var lastShakeMs = 0L
    private var lastAccel = 0f
    private var stepsStart = -1f
    private var stepsCount = 0
    private var mathAnswer = 0
    private var mathInput = ""

    private var sensorManager: SensorManager? = null
    private var usingStepSensor = false

    private val serviceListener: () -> Unit = {
        handler.post {
            if (!RingingService.isRinging) finish()
        }
    }

    private val clockTick = object : Runnable {
        override fun run() {
            updateClock()
            handler.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        pal = Theme.resolve(this, prefs)

        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }
        @Suppress("DEPRECATION")
        window.addFlags(
            WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
                WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD
        )
        val keyguard = getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        keyguard.requestDismissKeyguard(this, null)

        if (!RingingService.isRinging) {
            finish()
            return
        }
        buildUi()
        RingingService.addListener(serviceListener)
        handler.post(clockTick)
        setupTask()
    }

    override fun onDestroy() {
        RingingService.removeListener(serviceListener)
        handler.removeCallbacks(clockTick)
        sensorManager?.unregisterListener(this)
        super.onDestroy()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        // tocando: voltar não desliga nem soneca
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) {
            snooze()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun buildUi() {
        val alarm = RingingService.ringingAlarm ?: return
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)

        val root = FrameLayout(this)
        root.addView(
            SkyView(this, pal, hour),
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        val content = vbox().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), dp(48), dp(24), dp(32))
        }
        root.addView(
            content,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        // sino pulsante
        val bell = IconView(this, "bell", pal.accent, 1.6f)
        content.addView(
            bell,
            LinearLayout.LayoutParams(dp(72), dp(72)).apply { gravity = Gravity.CENTER_HORIZONTAL }
        )
        bell.animate().scaleX(1.12f).scaleY(1.12f).setDuration(450)
            .withEndAction {
                bell.animate().scaleX(1f).scaleY(1f).setDuration(450)
                    .withEndAction { pulseBell(bell) }
                    .start()
            }.start()

        val alarmLabel = alarm.label.ifEmpty { "Alarme" }
        content.addView(
            label(alarmLabel, 20f, pal.muted, medium = true, gravity = Gravity.CENTER).apply {
                setPadding(0, dp(18), 0, 0)
            }
        )

        timeLabel = label("", 84f, pal.text, light = true, gravity = Gravity.CENTER)
        content.addView(timeLabel)

        val cal = Calendar.getInstance()
        val dateText = "${WEEKDAYS_FULL[cal.get(Calendar.DAY_OF_WEEK) - 1]}, " +
            "${cal.get(Calendar.DAY_OF_MONTH)} de ${MONTHS[cal.get(Calendar.MONTH)]}"
        content.addView(
            label(dateText, 16f, pal.muted, gravity = Gravity.CENTER)
        )

        if (RingingService.ringingSnoozeCount > 0) {
            content.addView(
                label(
                    "Soneca ${RingingService.ringingSnoozeCount} de ${alarm.maxSnoozes}",
                    14f, pal.faint, gravity = Gravity.CENTER
                ).apply { setPadding(0, dp(8), 0, 0) }
            )
        }

        // área da tarefa
        taskLabel = label("", 18f, pal.text, medium = true, gravity = Gravity.CENTER)
            .apply { setPadding(0, dp(28), 0, 0) }
        content.addView(taskLabel)
        taskProgress = label("", 30f, pal.accent, bold = true, gravity = Gravity.CENTER)
        content.addView(taskProgress)
        answerLabel = label("", 30f, pal.text, medium = true, gravity = Gravity.CENTER)
        content.addView(answerLabel)
        keypadBox = vbox().apply { gravity = Gravity.CENTER_HORIZONTAL }
        content.addView(keypadBox)

        // espaço flexível
        content.addView(
            View(this),
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        )

        // botões
        val buttons = hbox().apply { gravity = Gravity.CENTER }
        val decision = RustCore.snooze(
            alarm, RingingService.ringingSnoozeCount, System.currentTimeMillis()
        )
        if (decision.can) {
            snoozeButton = label(
                "Soneca ${alarm.snoozeMinutes} min", 17f, pal.text,
                medium = true, gravity = Gravity.CENTER
            ).apply {
                background = rounded(pal.card, dpF(28f), pal.cardBorder, dp(1))
                setPadding(dp(26), dp(18), dp(26), dp(18))
                isClickable = true
                setOnClickListener { snooze() }
            }
            buttons.addView(snoozeButton)
            buttons.addView(View(this), LinearLayout.LayoutParams(dp(14), 1))
        }

        taskDone = alarm.task == RustCore.TASK_NONE
        dismissButton = label(
            "Desligar", 19f, pal.onAccent, bold = true, gravity = Gravity.CENTER
        ).apply {
            setPadding(dp(40), dp(18), dp(40), dp(18))
            isClickable = true
            setOnClickListener { if (taskDone) dismiss() }
        }
        buttons.addView(dismissButton)
        content.addView(buttons)
        refreshDismissButton()
        updateClock()

        setContentView(root)
        applyInsets(root)
    }

    private fun pulseBell(bell: IconView) {
        if (!RingingService.isRinging || isFinishing) return
        bell.animate().scaleX(1.12f).scaleY(1.12f).setDuration(450)
            .withEndAction {
                bell.animate().scaleX(1f).scaleY(1f).setDuration(450)
                    .withEndAction { pulseBell(bell) }
                    .start()
            }.start()
    }

    private fun applyInsets(root: View) {
        root.setOnApplyWindowInsetsListener { v, insets ->
            val top: Int
            val bottom: Int
            if (Build.VERSION.SDK_INT >= 30) {
                val bars = insets.getInsets(
                    android.view.WindowInsets.Type.systemBars()
                )
                top = bars.top
                bottom = bars.bottom
            } else {
                @Suppress("DEPRECATION")
                top = insets.systemWindowInsetTop
                @Suppress("DEPRECATION")
                bottom = insets.systemWindowInsetBottom
            }
            v.setPadding(0, top, 0, bottom)
            insets
        }
    }

    private fun updateClock() {
        val cal = Calendar.getInstance()
        timeLabel?.text = formatTime(
            cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE), prefs.use24h
        )
    }

    private fun refreshDismissButton() {
        val btn = dismissButton ?: return
        if (taskDone) {
            btn.background = rounded(pal.accent, dpF(28f))
            btn.setTextColor(pal.onAccent)
            btn.alpha = 1f
        } else {
            btn.background = rounded(pal.card, dpF(28f), pal.cardBorder, dp(1))
            btn.setTextColor(pal.faint)
            btn.alpha = 0.75f
        }
    }

    private fun completeTask() {
        if (taskDone) return
        taskDone = true
        taskLabel?.text = "Pronto! Pode desligar."
        taskProgress?.text = ""
        answerLabel?.text = ""
        keypadBox?.removeAllViews()
        sensorManager?.unregisterListener(this)
        refreshDismissButton()
    }

    // ------------------------------------------------------------------
    // Tarefas para acordar
    // ------------------------------------------------------------------

    private fun setupTask() {
        val alarm = RingingService.ringingAlarm ?: return
        when (alarm.task) {
            RustCore.TASK_SHAKE -> {
                taskLabel?.text = "Agite o celular para desligar"
                taskProgress?.text = "0 / 15"
                registerSensor(Sensor.TYPE_ACCELEROMETER)
            }
            RustCore.TASK_MATH -> {
                taskLabel?.text = "Resolva a conta para desligar"
                newMathProblem()
                buildKeypad()
            }
            RustCore.TASK_STEPS -> {
                // sem permissão de atividade, o sensor de passos não entrega
                // nada: nunca prende o usuário no alarme tocando
                if (Build.VERSION.SDK_INT >= 29 &&
                    checkSelfPermission(
                        android.Manifest.permission.ACTIVITY_RECOGNITION
                    ) != android.content.pm.PackageManager.PERMISSION_GRANTED
                ) {
                    taskLabel?.text = "Permissão de passos não liberada"
                    completeTask()
                    return
                }
                taskLabel?.text = "Caminhe 20 passos para desligar"
                taskProgress?.text = "0 / 20"
                sensorManager = getSystemService(Context.SENSOR_SERVICE) as SensorManager
                val stepSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_STEP_COUNTER)
                if (stepSensor != null) {
                    usingStepSensor = true
                    sensorManager?.registerListener(
                        this, stepSensor, SensorManager.SENSOR_DELAY_NORMAL
                    )
                } else {
                    // sem sensor de passos: estima pelo acelerômetro
                    registerSensor(Sensor.TYPE_ACCELEROMETER)
                }
            }
            else -> {
                taskLabel?.text = ""
                taskProgress?.text = ""
            }
        }
    }

    private fun registerSensor(type: Int) {
        sensorManager = getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val sensor = sensorManager?.getDefaultSensor(type)
        if (sensor == null) {
            // sem sensor, nunca prende o usuário: libera desligar
            completeTask()
            return
        }
        sensorManager?.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME)
    }

    override fun onSensorChanged(event: SensorEvent) {
        val alarm = RingingService.ringingAlarm ?: return
        if (taskDone) return
        when (event.sensor.type) {
            Sensor.TYPE_STEP_COUNTER -> {
                val total = event.values[0]
                if (stepsStart < 0) stepsStart = total
                stepsCount = (total - stepsStart).toInt()
                taskProgress?.text = "$stepsCount / 20"
                if (stepsCount >= 20) completeTask()
            }
            Sensor.TYPE_ACCELEROMETER -> {
                val x = event.values[0]
                val y = event.values[1]
                val z = event.values[2]
                val magnitude = sqrt(x * x + y * y + z * z)
                val delta = abs(magnitude - lastAccel)
                lastAccel = magnitude
                val now = System.currentTimeMillis()
                if (alarm.task == RustCore.TASK_SHAKE) {
                    if (delta > 12f && now - lastShakeMs > 180) {
                        lastShakeMs = now
                        shakeCount++
                        taskProgress?.text = "$shakeCount / 15"
                        if (shakeCount >= 15) completeTask()
                    }
                } else if (alarm.task == RustCore.TASK_STEPS && !usingStepSensor) {
                    // pico de impacto do passo
                    if (magnitude > 13.5f && now - lastShakeMs > 350) {
                        lastShakeMs = now
                        stepsCount++
                        taskProgress?.text = "$stepsCount / 20"
                        if (stepsCount >= 20) completeTask()
                    }
                }
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    private fun newMathProblem() {
        val random = Random(System.nanoTime())
        val (text, answer) = when (random.nextInt(3)) {
            0 -> {
                val a = random.nextInt(23, 89)
                val b = random.nextInt(17, 79)
                "$a + $b = ?" to (a + b)
            }
            1 -> {
                val a = random.nextInt(45, 99)
                val b = random.nextInt(12, 44)
                "$a − $b = ?" to (a - b)
            }
            else -> {
                val a = random.nextInt(6, 13)
                val b = random.nextInt(6, 13)
                "$a × $b = ?" to (a * b)
            }
        }
        mathAnswer = answer
        mathInput = ""
        taskProgress?.text = text
        answerLabel?.text = "—"
    }

    private fun buildKeypad() {
        val box = keypadBox ?: return
        box.removeAllViews()
        val rows = listOf(
            listOf("1", "2", "3"),
            listOf("4", "5", "6"),
            listOf("7", "8", "9"),
            listOf("Apagar", "0", "OK")
        )
        for (row in rows) {
            val line = hbox().apply { gravity = Gravity.CENTER }
            for (key in row) {
                val btn = label(
                    key, if (key == "Apagar") 15f else 22f, pal.text,
                    medium = true, gravity = Gravity.CENTER
                )
                    .apply {
                        background = rounded(pal.card, dpF(18f), pal.cardBorder, dp(1))
                        isClickable = true
                        setOnClickListener { onMathKey(key) }
                    }
                line.addView(
                    btn,
                    LinearLayout.LayoutParams(dp(76), dp(58)).apply {
                        setMargins(dp(5), dp(5), dp(5), dp(5))
                    }
                )
            }
            box.addView(line)
        }
    }

    private fun onMathKey(key: String) {
        when (key) {
            "Apagar" -> {
                if (mathInput.isNotEmpty()) mathInput = mathInput.dropLast(1)
            }
            "OK" -> {
                if (mathInput.toIntOrNull() == mathAnswer) {
                    completeTask()
                    return
                } else {
                    taskLabel?.text = "Não foi dessa vez. Tenta outra:"
                    newMathProblem()
                    return
                }
            }
            else -> {
                if (mathInput.length < 4) mathInput += key
            }
        }
        answerLabel?.text = if (mathInput.isEmpty()) "—" else mathInput
    }

    // ------------------------------------------------------------------

    private fun snooze() {
        startService(
            Intent(this, RingingService::class.java).setAction(RingingService.ACTION_SNOOZE)
        )
    }

    private fun dismiss() {
        startService(
            Intent(this, RingingService::class.java).setAction(RingingService.ACTION_DISMISS)
        )
    }
}
