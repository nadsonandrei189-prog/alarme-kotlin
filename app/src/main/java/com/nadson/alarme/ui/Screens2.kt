package com.nadson.alarme.ui

import android.app.Dialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import com.nadson.alarme.RustCore
import com.nadson.alarme.alarm.Scheduler
import com.nadson.alarme.alarm.SleepTimerService
import java.util.Calendar

// ---------------------------------------------------------------------------
// Estatísticas
// ---------------------------------------------------------------------------

fun buildStatsScreen(context: Context, host: ScreenHost): View {
    val pal = host.pal
    val now = System.currentTimeMillis()
    val events = host.history()
    val stats = RustCore.stats(events, now, Scheduler.offsetMs(now))

    val scroll = ScrollView(context).apply {
        isVerticalScrollBarEnabled = false
        isFillViewport = true
        setBackgroundColor(android.graphics.Color.TRANSPARENT)
    }
    val root = context.vbox().apply {
        setPadding(context.dp(16), context.dp(18), context.dp(16), context.dp(16))
    }
    scroll.addView(
        root,
        android.widget.FrameLayout.LayoutParams(
            android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
            android.widget.FrameLayout.LayoutParams.MATCH_PARENT
        )
    )

    root.addView(context.label("Estatísticas", 24f, pal.text, bold = true))

    // Sem espaçador vazio entre blocos: quem cresce com peso é o
    // próprio card, com o conteúdo centrado dentro dele. A tela fica
    // preenchida em qualquer altura, sem vão morto entre os blocos
    // (defeito dos prints dele em 2026-12-31).
    fun numberCard(value: Int, labelText: String, color: Int): LinearLayout {
        val card = Sheets.card(context, pal)
        card.gravity = Gravity.CENTER
        card.setPadding(context.dp(14), context.dp(14), context.dp(14), context.dp(14))
        card.addView(
            context.label(
                value.toString(), 34f, color, bold = true, gravity = Gravity.CENTER
            )
        )
        card.addView(
            context.label(labelText, 13f, pal.muted, gravity = Gravity.CENTER)
                .apply { setPadding(0, context.dp(4), 0, 0) }
        )
        return card
    }

    // sequência
    val streakCard = Sheets.card(context, pal)
    streakCard.gravity = Gravity.CENTER_VERTICAL
    streakCard.minimumHeight = context.dp(72)
    streakCard.setPadding(context.dp(18), context.dp(16), context.dp(18), context.dp(16))
    val streakRow = context.hbox()
    streakRow.addView(
        IconView(context, "check", pal.accent),
        LinearLayout.LayoutParams(context.dp(34), context.dp(34)).apply {
            rightMargin = context.dp(14)
        }
    )
    val streakTexts = context.vbox()
    streakTexts.addView(
        context.label(
            when (stats.streak) {
                0 -> "Nenhuma sequência ainda"
                1 -> "1 dia acordando sem soneca"
                else -> "${stats.streak} dias acordando sem soneca"
            },
            18f, pal.text, bold = true
        )
    )
    streakRow.addView(
        streakTexts,
        LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
    )
    streakCard.addView(streakRow)
    root.addView(
        streakCard,
        LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1.05f
        ).apply { topMargin = context.dp(14) }
    )

    // números
    val numbersRow = context.hbox()
    numbersRow.minimumHeight = context.dp(92)
    numbersRow.addView(
        numberCard(stats.dismissed, "desligados", pal.green),
        LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
            .apply { rightMargin = context.dp(7) }
    )
    numbersRow.addView(
        numberCard(stats.snoozed, "sonecas", pal.snooze),
        LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
            .apply { leftMargin = context.dp(7); rightMargin = context.dp(7) }
    )
    numbersRow.addView(
        numberCard(stats.missed, "perdidos", pal.danger),
        LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
            .apply { leftMargin = context.dp(7) }
    )
    root.addView(
        numbersRow,
        LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1.35f
        ).apply { topMargin = context.dp(14) }
    )

    // gráfico 14 dias
    root.addView(Sheets.sectionTitle(context, pal, "ÚLTIMOS 14 DIAS"))
    val chartCard = Sheets.card(context, pal)
    chartCard.minimumHeight = context.dp(140)
    chartCard.setPadding(context.dp(14), context.dp(14), context.dp(14), context.dp(10))
    chartCard.addView(
        StatsDotsView(context, pal, stats.last14),
        LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
        )
    )
    val legend = context.hbox().apply {
        gravity = Gravity.CENTER
        setPadding(0, context.dp(8), 0, context.dp(4))
    }
    fun legendItem(color: Int, text: String) {
        legend.addView(
            View(context).apply { background = circle(color) },
            LinearLayout.LayoutParams(context.dp(8), context.dp(8)).apply {
                rightMargin = context.dp(5)
                leftMargin = context.dp(10)
            }
        )
        legend.addView(context.label(text, 12.5f, pal.muted))
    }
    legendItem(pal.green, "desligou")
    legendItem(pal.snooze, "soneca")
    legendItem(pal.danger, "perdeu")
    chartCard.addView(legend)
    root.addView(
        chartCard,
        LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1.45f
        )
    )

    // Resumo do mês: plantão é dia marcado OU já ocorrido. Alarme
    // único desliga depois de tocar, então os dias passados vêm do
    // histórico (e do alarme único passado, mesmo desligado) — contar
    // só alarme ligado zerava o mês (defeito do print dele).
    // A lista de alarmes já tocados continua fora da tela, a pedido
    // dele; os dados seguem no banco e alimentam esta contagem.
    val todayCal = Calendar.getInstance()
    val monthYear = todayCal.get(Calendar.YEAR)
    val month = todayCal.get(Calendar.MONTH) + 1
    val todayDay = todayCal.get(Calendar.DAY_OF_MONTH)
    val daysInMonth = todayCal.getActualMaximum(Calendar.DAY_OF_MONTH)
    val firstWeekday = Calendar.getInstance().apply {
        set(Calendar.YEAR, monthYear)
        set(Calendar.MONTH, month - 1)
        set(Calendar.DAY_OF_MONTH, 1)
    }.get(Calendar.DAY_OF_WEEK) - 1
    val markedDays = mutableSetOf<Int>()
    for (event in events) {
        val whenMs = if (event.scheduledMs > 0) event.scheduledMs else event.firedMs
        if (whenMs <= 0) continue
        val cal = Calendar.getInstance().apply { timeInMillis = whenMs }
        if (cal.get(Calendar.YEAR) == monthYear &&
            cal.get(Calendar.MONTH) + 1 == month
        ) {
            markedDays.add(cal.get(Calendar.DAY_OF_MONTH))
        }
    }
    val weeklyMasks = mutableListOf<Int>()
    for (alarm in host.alarms()) {
        if (alarm.kind == RustCore.KIND_ONCE) {
            if (alarm.year == monthYear && alarm.month == month &&
                (alarm.enabled || alarm.day <= todayDay)
            ) {
                markedDays.add(alarm.day)
            }
        } else if (alarm.enabled) {
            weeklyMasks.add(alarm.mask)
        }
    }
    val shiftDays = countMonthShiftDays(
        daysInMonth, markedDays, weeklyMasks, firstWeekday
    )
    root.addView(
        Sheets.sectionTitle(
            context, pal, "RESUMO DE ${MONTHS[month - 1].uppercase()}"
        )
    )
    val summaryRow = context.hbox()
    summaryRow.minimumHeight = context.dp(92)
    summaryRow.addView(
        numberCard(shiftDays, "plantões", pal.green),
        LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
            .apply { rightMargin = context.dp(7) }
    )
    summaryRow.addView(
        numberCard(daysInMonth - shiftDays, "folgas", pal.muted),
        LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
            .apply { leftMargin = context.dp(7) }
    )
    root.addView(
        summaryRow,
        LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1.35f
        )
    )

    return scroll
}

/**
 * Últimos 14 dias como ponto por dia: verde desligou, sálvia soneca,
 * vermelho perdeu, vazio sem alarme. (As barras antigas tinham todas a
 * mesma altura e não informavam nada.)
 */
class StatsDotsView(
    context: Context,
    private val pal: Pal,
    private val series: List<Triple<Int, Int, Int>>
) : View(context) {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
    }

    override fun onDraw(canvas: Canvas) {
        if (series.isEmpty()) return
        val w = width.toFloat()
        val h = height.toFloat()
        val labelH = context.dpF(20f)
        val dotsH = h - labelH
        val slotW = w / series.size
        val todayWeekday = Calendar.getInstance().get(Calendar.DAY_OF_WEEK) - 1

        for ((i, day) in series.withIndex()) {
            val cx = slotW * i + slotW / 2f
            val colors = mutableListOf<Int>()
            repeat(day.first) { colors.add(pal.green) }
            repeat(day.second) { colors.add(pal.snooze) }
            repeat(day.third) { colors.add(pal.danger) }
            if (colors.isEmpty()) {
                paint.color = pal.cardBorder
                canvas.drawCircle(cx, dotsH / 2f, context.dpF(3f), paint)
            } else {
                val shown = colors.take(3)
                val gap = context.dpF(15f)
                val startY = dotsH / 2f - gap * (shown.size - 1) / 2f
                shown.forEachIndexed { j, color ->
                    paint.color = color
                    canvas.drawCircle(cx, startY + gap * j, context.dpF(5.5f), paint)
                }
            }
            val weekday = ((todayWeekday - (series.size - 1 - i)) % 7 + 7) % 7
            textPaint.color = if (i == series.size - 1) pal.accent else pal.faint
            textPaint.textSize = context.dpF(11f)
            canvas.drawText(WEEKDAY_LETTERS[weekday], cx, h - context.dpF(4f), textPaint)
        }
    }
}

// ---------------------------------------------------------------------------
// Configurações
// ---------------------------------------------------------------------------

fun buildSettingsScreen(context: Context, host: ScreenHost): View {
    val pal = host.pal
    val prefs = host.prefs

    val scroll = ScrollView(context).apply {
        isVerticalScrollBarEnabled = false
        isFillViewport = true
        setBackgroundColor(android.graphics.Color.TRANSPARENT)
    }
    val root = context.vbox().apply {
        setPadding(context.dp(16), context.dp(18), context.dp(16), context.dp(24))
    }
    scroll.addView(root)

    root.addView(context.label("Configurações", 24f, pal.text, bold = true))

    // tema
    root.addView(Sheets.sectionTitle(context, pal, "APARÊNCIA"))
    val themeCard = Sheets.card(context, pal)
    themeCard.setPadding(context.dp(14), context.dp(14), context.dp(14), context.dp(14))
    themeCard.addView(
        segmentedRow(
            context, pal,
            listOf("Automático", "Claro", "Escuro"), prefs.themeMode
        ) { index ->
            prefs.themeMode = index
            host.onThemeChanged()
        }
    )
    val use24hSwitch = SwitchView(context, pal, prefs.use24h)
    use24hSwitch.onToggle = { v ->
        prefs.use24h = v
        host.refresh()
    }
    themeCard.addView(
        Sheets.settingRow(context, pal, "clock", "Formato 24 horas", null, use24hSwitch)
    )
    root.addView(themeCard)

    // padrões
    root.addView(Sheets.sectionTitle(context, pal, "PADRÕES DOS NOVOS ALARMES"))
    val defaultsCard = Sheets.card(context, pal)
    defaultsCard.addView(
        Sheets.settingRow(
            context, pal, "clock", "Horário padrão", null,
            Sheets.valueChevron(
                context, pal,
                formatTime(prefs.defaultHour, prefs.defaultMinute, prefs.use24h)
            )
        ) { pickDefaultTime(context, host) }
    )
    defaultsCard.addView(Sheets.divider(context, pal))
    defaultsCard.addView(
        Sheets.settingRow(
            context, pal, "music", "Som padrão",
            soundDisplayName(context, prefs.defaultSound),
            Sheets.valueChevron(context, pal, "")
        ) { pickDefaultSound(context, host) }
    )
    defaultsCard.addView(Sheets.divider(context, pal))
    val gradualSwitch = SwitchView(context, pal, prefs.defaultGradual)
    gradualSwitch.onToggle = { prefs.defaultGradual = it }
    defaultsCard.addView(
        Sheets.settingRow(
            context, pal, "volume", "Volume gradual",
            "Começa baixo e sobe em 30 s", gradualSwitch
        )
    )
    defaultsCard.addView(Sheets.divider(context, pal))
    val vibrateSwitch = SwitchView(context, pal, prefs.defaultVibrate)
    vibrateSwitch.onToggle = { prefs.defaultVibrate = it }
    defaultsCard.addView(
        Sheets.settingRow(context, pal, "vibrate", "Vibrar", null, vibrateSwitch)
    )
    root.addView(defaultsCard)

    // soneca e toque
    root.addView(Sheets.sectionTitle(context, pal, "SONECA E TEMPO TOCANDO"))
    val snoozeCard = Sheets.card(context, pal)
    snoozeCard.addView(
        stepperSetting(
            context, pal, "snooze", "Duração da soneca",
            prefs.defaultSnoozeMinutes, 1, 30, "min"
        ) { prefs.defaultSnoozeMinutes = it }
    )
    snoozeCard.addView(Sheets.divider(context, pal))
    snoozeCard.addView(
        stepperSetting(
            context, pal, "repeat", "Máximo de sonecas",
            prefs.defaultMaxSnoozes, 0, 10, ""
        ) { prefs.defaultMaxSnoozes = it }
    )
    snoozeCard.addView(Sheets.divider(context, pal))
    snoozeCard.addView(
        stepperSetting(
            context, pal, "bell", "Tempo máximo tocando",
            prefs.maxRingMinutes, 1, 30, "min"
        ) { prefs.maxRingMinutes = it }
    )
    root.addView(snoozeCard)

    // testar (discreto: é função de teste, não a principal)
    root.addView(Sheets.sectionTitle(context, pal, "CONFIANÇA"))
    val testCard = Sheets.card(context, pal)
    testCard.addView(
        Sheets.settingRow(
            context, pal, "bell", "Testar alarme em 10 segundos",
            "Trave a tela para conferir",
            Sheets.valueChevron(context, pal, "")
        ) { host.testAlarm() }
    )
    root.addView(testCard)

    // backup
    root.addView(Sheets.sectionTitle(context, pal, "BACKUP"))
    val backupCard = Sheets.card(context, pal)
    backupCard.addView(
        Sheets.settingRow(
            context, pal, "upload", "Exportar backup",
            "Salvar alarmes e ajustes num arquivo",
            Sheets.valueChevron(context, pal, "")
        ) { host.exportBackup() }
    )
    backupCard.addView(Sheets.divider(context, pal))
    backupCard.addView(
        Sheets.settingRow(
            context, pal, "download", "Importar backup",
            "Restaurar de um arquivo salvo",
            Sheets.valueChevron(context, pal, "")
        ) { host.importBackup() }
    )
    root.addView(backupCard)

    // sobre
    root.addView(Sheets.sectionTitle(context, pal, "SOBRE"))
    val aboutCard = Sheets.card(context, pal)
    aboutCard.addView(
        Sheets.settingRow(
            context, pal, "info", "Alarme",
            "Sem anúncios, sem conta, tudo neste aparelho",
            Sheets.valueChevron(context, pal, "versão 1.4")
        ) { }
    )
    aboutCard.addView(Sheets.divider(context, pal))
    aboutCard.addView(
        Sheets.settingRow(
            context, pal, "shield", "Informações do app",
            "Permissões e configurações restritas",
            Sheets.valueChevron(context, pal, "")
        ) { host.permissionAction("appinfo") }
    )
    root.addView(aboutCard)

    return scroll
}

private fun segmentedRow(
    context: Context, pal: Pal,
    options: List<String>, selected: Int, onPick: (Int) -> Unit
): LinearLayout {
    val row = context.hbox().apply {
        background = rounded(pal.cardAlt, context.dpF(18f), pal.cardBorder, context.dp(1))
        setPadding(context.dp(4), context.dp(4), context.dp(4), context.dp(4))
    }
    val buttons = mutableListOf<android.widget.TextView>()
    options.forEachIndexed { index, option ->
        val btn = context.label(
            option, 15f, pal.muted, medium = true, gravity = Gravity.CENTER
        ).apply {
            setPadding(0, context.dp(10), 0, context.dp(10))
            minHeight = context.dp(48)
            isClickable = true
            setOnClickListener {
                buttons.forEachIndexed { i, b ->
                    val sel = i == index
                    b.background = if (sel) rounded(pal.accent, context.dpF(14f)) else null
                    b.setTextColor(if (sel) pal.onAccent else pal.muted)
                }
                onPick(index)
            }
        }
        if (index == selected) {
            btn.background = rounded(pal.accent, context.dpF(14f))
            btn.setTextColor(pal.onAccent)
        }
        buttons.add(btn)
        row.addView(
            btn,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        )
    }
    return row
}

private fun stepperSetting(
    context: Context, pal: Pal, icon: String, title: String,
    initial: Int, min: Int, max: Int, suffix: String,
    onChange: (Int) -> Unit
): LinearLayout {
    var value = initial
    val row = context.hbox().apply {
        setPadding(context.dp(4), context.dp(10), context.dp(4), context.dp(10))
    }
    row.addView(
        IconView(context, icon, pal.accent),
        LinearLayout.LayoutParams(context.dp(24), context.dp(24)).apply {
            rightMargin = context.dp(14)
        }
    )
    row.addView(
        context.label(title, 16f, pal.text, medium = true).apply {
            // respiro garantido: o rótulo nunca encosta no botão −
            setPadding(0, 0, context.dp(12), 0)
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
        },
        LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
    )
    val valueLabel = context.label(
        if (suffix.isEmpty()) value.toString() else "$value $suffix",
        16f, pal.text, bold = true, gravity = Gravity.CENTER
    )
    fun step(delta: Int) {
        value = (value + delta).coerceIn(min, max)
        valueLabel.text = if (suffix.isEmpty()) value.toString() else "$value $suffix"
        onChange(value)
    }
    val minus = context.label("−", 22f, pal.accent, bold = true, gravity = Gravity.CENTER)
        .apply {
            background = rounded(pal.cardAlt, context.dpF(16f), pal.cardBorder, context.dp(1))
            isClickable = true
            setOnClickListener { step(-1) }
        }
    val plus = context.label("+", 22f, pal.accent, bold = true, gravity = Gravity.CENTER)
        .apply {
            background = rounded(pal.cardAlt, context.dpF(16f), pal.cardBorder, context.dp(1))
            isClickable = true
            setOnClickListener { step(1) }
        }
    row.addView(minus, LinearLayout.LayoutParams(context.dp(48), context.dp(48)))
    row.addView(
        valueLabel,
        LinearLayout.LayoutParams(context.dp(58), LinearLayout.LayoutParams.WRAP_CONTENT)
    )
    row.addView(plus, LinearLayout.LayoutParams(context.dp(48), context.dp(48)))
    return row
}

private fun soundDisplayName(context: Context, value: String): String =
    com.nadson.alarme.alarm.Sounds.displayName(context, value)

private fun pickDefaultTime(context: Context, host: ScreenHost) {
    val pal = host.pal
    val prefs = host.prefs
    val content = context.vbox()
    content.addView(context.label("Horário padrão", 18f, pal.text, bold = true))
    val wheel = TimeWheelView(
        context, pal, prefs.defaultHour, prefs.defaultMinute, prefs.use24h
    )
    content.addView(wheel)
    lateinit var dialog: Dialog
    val save = context.label(
        "Salvar", 17f, pal.onAccent, bold = true, gravity = Gravity.CENTER
    ).apply {
        background = rounded(pal.accent, context.dpF(26f))
        setPadding(0, context.dp(15), 0, context.dp(15))
        isClickable = true
        setOnClickListener {
            prefs.defaultHour = wheel.hour
            prefs.defaultMinute = wheel.minute
            dialog.dismiss()
            host.refresh()
        }
    }
    content.addView(
        save,
        LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = context.dp(10) }
    )
    dialog = Sheets.bottomSheet(context, pal, content)
    dialog.show()
}

private fun pickDefaultSound(context: Context, host: ScreenHost) {
    SoundPicker.show(
        context, host.pal, "Som padrão", host.prefs.defaultSound,
        onPickAudioFile = { callback -> host.pickAudioFile(callback) },
        onPicked = { value ->
            host.prefs.defaultSound = value
            host.refresh()
        }
    )
}

// ---------------------------------------------------------------------------
// Timer para dormir (folha)
// ---------------------------------------------------------------------------

fun showSleepTimerSheet(context: Context, host: ScreenHost) {
    val pal = host.pal
    val prefs = host.prefs
    val content = context.vbox()
    content.addView(context.label("Timer para dormir", 20f, pal.text, bold = true))
    content.addView(
        context.label(
            "Som relaxante que diminui no fim e para sozinho.",
            14f, pal.muted
        ).apply {
            setPadding(0, context.dp(4), 0, context.dp(6))
            setLineSpacing(0f, 1.3f)
        }
    )

    lateinit var dialog: Dialog

    if (SleepTimerService.isRunning) {
        val remainingMin =
            ((SleepTimerService.endsAtMs - System.currentTimeMillis()) + 59_999) / 60_000
        content.addView(
            context.label(
                "Tocando agora · para em $remainingMin min",
                17f, pal.accent, bold = true, gravity = Gravity.CENTER
            ).apply { setPadding(0, context.dp(14), 0, context.dp(14)) }
        )
        val stop = context.label(
            "Parar agora", 17f, pal.onAccent, bold = true, gravity = Gravity.CENTER
        ).apply {
            background = rounded(pal.accent, context.dpF(26f))
            setPadding(0, context.dp(15), 0, context.dp(15))
            isClickable = true
            setOnClickListener {
                context.startService(
                    android.content.Intent(context, SleepTimerService::class.java)
                        .setAction(SleepTimerService.ACTION_STOP)
                )
                dialog.dismiss()
                host.refresh()
            }
        }
        content.addView(
            stop,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )
        dialog = Sheets.bottomSheet(context, pal, content)
        dialog.show()
        return
    }

    var minutes = prefs.sleepMinutes
    var sound = prefs.sleepSound

    content.addView(Sheets.sectionTitle(context, pal, "DURAÇÃO"))
    val durationOptions = listOf(15, 30, 45, 60, 90)
    val durationRow = context.hbox()
    val durationButtons = mutableListOf<android.widget.TextView>()
    durationOptions.forEach { option ->
        val btn = context.label(
            "$option min", 15f, pal.muted, medium = true, gravity = Gravity.CENTER
        ).apply {
            setPadding(context.dp(12), context.dp(10), context.dp(12), context.dp(10))
            isClickable = true
            setOnClickListener {
                minutes = option
                durationButtons.forEachIndexed { i, b ->
                    val sel = durationOptions[i] == option
                    b.background = if (sel) rounded(pal.accent, context.dpF(18f))
                    else rounded(pal.cardAlt, context.dpF(18f), pal.cardBorder, context.dp(1))
                    b.setTextColor(if (sel) pal.onAccent else pal.muted)
                }
            }
        }
        if (option == minutes) {
            btn.background = rounded(pal.accent, context.dpF(18f))
            btn.setTextColor(pal.onAccent)
        } else {
            btn.background =
                rounded(pal.cardAlt, context.dpF(18f), pal.cardBorder, context.dp(1))
        }
        durationButtons.add(btn)
        durationRow.addView(
            btn,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { rightMargin = context.dp(8) }
        )
    }
    content.addView(durationRow)

    content.addView(Sheets.sectionTitle(context, pal, "SOM"))
    val soundOptions = listOf(
        "brown" to "Chuva",
        "pink" to "Brisa",
        "white" to "Ruído branco"
    )
    val soundRow = context.hbox()
    val soundButtons = mutableListOf<android.widget.TextView>()
    fun refreshSoundButtons() {
        soundButtons.forEachIndexed { i, b ->
            val sel = soundOptions.getOrNull(i)?.first == sound ||
                (i == soundOptions.size && sound !in listOf("brown", "pink", "white"))
            b.background = if (sel) rounded(pal.accent, context.dpF(18f))
            else rounded(pal.cardAlt, context.dpF(18f), pal.cardBorder, context.dp(1))
            b.setTextColor(if (sel) pal.onAccent else pal.muted)
        }
    }
    soundOptions.forEach { (value, name) ->
        val btn = context.label(
            name, 15f, pal.muted, medium = true, gravity = Gravity.CENTER
        ).apply {
            setPadding(context.dp(14), context.dp(10), context.dp(14), context.dp(10))
            isClickable = true
            setOnClickListener {
                sound = value
                refreshSoundButtons()
            }
        }
        soundButtons.add(btn)
        soundRow.addView(
            btn,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { rightMargin = context.dp(8) }
        )
    }
    val fileBtn = context.label(
        "Meu áudio", 15f, pal.muted, medium = true, gravity = Gravity.CENTER
    ).apply {
        setPadding(context.dp(14), context.dp(10), context.dp(14), context.dp(10))
        isClickable = true
        setOnClickListener {
            host.pickAudioFile { uri ->
                sound = uri
                refreshSoundButtons()
            }
        }
    }
    soundButtons.add(fileBtn)
    soundRow.addView(fileBtn)
    refreshSoundButtons()
    content.addView(soundRow)

    val start = context.label(
        "Começar", 17f, pal.onAccent, bold = true, gravity = Gravity.CENTER
    ).apply {
        background = rounded(pal.accent, context.dpF(26f))
        setPadding(0, context.dp(15), 0, context.dp(15))
        isClickable = true
        setOnClickListener {
            prefs.sleepMinutes = minutes
            prefs.sleepSound = sound
            val intent = android.content.Intent(context, SleepTimerService::class.java)
                .setAction(SleepTimerService.ACTION_START)
                .putExtra(SleepTimerService.EXTRA_MINUTES, minutes)
                .putExtra(SleepTimerService.EXTRA_SOUND, sound)
            if (android.os.Build.VERSION.SDK_INT >= 26) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
            dialog.dismiss()
            host.toast("Timer para dormir: $minutes min")
            host.refresh()
        }
    }
    content.addView(
        start,
        LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = context.dp(22) }
    )

    dialog = Sheets.bottomSheet(context, pal, content)
    dialog.show()
}
