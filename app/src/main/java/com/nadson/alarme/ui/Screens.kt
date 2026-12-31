package com.nadson.alarme.ui

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.nadson.alarme.RustCore
import com.nadson.alarme.alarm.Scheduler
import com.nadson.alarme.alarm.SleepTimerService
import com.nadson.alarme.data.Prefs
import java.util.Calendar

/** Ponte das telas para a MainActivity (ações que precisam de Activity). */
interface ScreenHost {
    val pal: Pal
    val prefs: Prefs
    fun alarms(): List<RustCore.Alarm>
    fun history(): List<RustCore.HistoryEvent>
    fun refresh()
    fun editAlarm(alarm: RustCore.Alarm, isNew: Boolean)
    fun quickAddAlarm(alarm: RustCore.Alarm)
    fun newAlarm()
    fun toggleAlarm(alarm: RustCore.Alarm, enabled: Boolean)
    fun deleteAlarm(alarm: RustCore.Alarm)
    fun deletePastAlarms()
    fun openSleepTimer()
    fun testAlarm()
    fun exportBackup()
    fun importBackup()
    fun pickAudioFile(onPicked: (String) -> Unit)
    fun permissionAction(kind: String)
    fun onThemeChanged()
    fun toast(text: String)
}

fun Context.toastShort(text: String) {
    Toast.makeText(this, text, Toast.LENGTH_SHORT).show()
}

/** Linha de alarme reutilizável (hora, rótulo/descrição, interruptor). */
fun alarmRow(
    context: Context,
    pal: Pal,
    prefs: Prefs,
    alarm: RustCore.Alarm,
    description: String,
    onTap: () -> Unit,
    onToggle: (Boolean) -> Unit
): LinearLayout {
    val row = context.hbox().apply {
        setPadding(context.dp(6), context.dp(12), context.dp(6), context.dp(12))
        isClickable = true
        setOnClickListener { onTap() }
    }
    val timeColor = if (alarm.enabled) pal.text else pal.faint
    val timeBox = context.vbox()
    val timeLine = context.hbox()
    timeLine.addView(
        context.label(
            formatTime(alarm.hour, alarm.minute, prefs.use24h),
            30f, timeColor, light = true
        )
    )
    if (!prefs.use24h) {
        timeLine.addView(
            context.label(amPm(alarm.hour), 13f, pal.muted, medium = true).apply {
                setPadding(context.dp(4), 0, 0, context.dp(4))
            }
        )
    }
    timeBox.addView(timeLine)
    val labelText = alarm.label.ifEmpty { "Alarme" }
    timeBox.addView(
        context.label(
            "$labelText · $description", 13.5f,
            if (alarm.enabled) pal.muted else pal.faint
        ).apply {
            setPadding(0, context.dp(2), context.dp(12), 0)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
    )
    row.addView(
        timeBox,
        LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
    )
    // coluna fixa do ícone de tarefa (reservada mesmo sem tarefa):
    // interruptores de todas as linhas na mesma posição
    if (alarm.task != RustCore.TASK_NONE) {
        val iconName = when (alarm.task) {
            RustCore.TASK_SHAKE -> "shake"
            RustCore.TASK_MATH -> "math"
            else -> "steps"
        }
        row.addView(
            IconView(context, iconName, pal.faint),
            LinearLayout.LayoutParams(context.dp(20), context.dp(20)).apply {
                rightMargin = context.dp(12)
            }
        )
    } else {
        row.addView(
            View(context),
            LinearLayout.LayoutParams(context.dp(20), context.dp(20)).apply {
                rightMargin = context.dp(12)
            }
        )
    }
    val switch = SwitchView(context, pal, alarm.enabled)
    switch.onToggle = onToggle
    row.addView(
        switch,
        LinearLayout.LayoutParams(context.dp(52), context.dp(48))
    )
    return row
}

private fun descriptionFor(
    alarm: RustCore.Alarm, triggerMs: Long?, nowMs: Long, offsetMs: Long
): String {
    return if (alarm.kind == RustCore.KIND_WEEKLY) {
        repeatDescription(alarm.kind, alarm.year, alarm.month, alarm.day, alarm.mask)
    } else if (triggerMs != null) {
        val cal = Calendar.getInstance().apply { timeInMillis = triggerMs }
        val weekday = cal.get(Calendar.DAY_OF_WEEK) - 1
        formatDateShort(alarm.year, alarm.month, alarm.day, weekday) +
            " · " + RustCore.countdown(triggerMs, nowMs)
    } else {
        repeatDescription(alarm.kind, alarm.year, alarm.month, alarm.day, alarm.mask)
    }
}

// ---------------------------------------------------------------------------
// Hoje
// ---------------------------------------------------------------------------

fun buildHomeScreen(context: Context, host: ScreenHost): View {
    val pal = host.pal
    val prefs = host.prefs
    val alarms = host.alarms()
    val now = System.currentTimeMillis()
    val offset = Scheduler.offsetMs(now)
    val plan = RustCore.plan(alarms, now, offset)
    val triggerById = plan.entries.toMap()
    val byId = alarms.associateBy { it.id }
    val cal = Calendar.getInstance()

    val scroll = ScrollView(context).apply {
        isVerticalScrollBarEnabled = false
        isFillViewport = true
        setBackgroundColor(android.graphics.Color.TRANSPARENT)
    }
    val root = context.vbox()
    scroll.addView(
        root,
        FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT
        )
    )

    // cabeçalho sobre o fundo vidro grafite (prévia A: data + hora grande)
    val header = FrameLayout(context)
    val headerContent = context.vbox().apply {
        setPadding(context.dp(22), context.dp(22), context.dp(22), context.dp(6))
    }
    val weekday = cal.get(Calendar.DAY_OF_WEEK) - 1
    headerContent.addView(
        context.label(
            "${WEEKDAYS_FULL[weekday]}, ${cal.get(Calendar.DAY_OF_MONTH)} de " +
                MONTHS[cal.get(Calendar.MONTH)],
            15f, pal.muted, medium = true
        )
    )
    val clockLine = context.hbox()
    clockLine.addView(
        context.label(
            formatTime(
                cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE), prefs.use24h
            ),
            68f, pal.text, light = true
        )
    )
    if (!prefs.use24h) {
        clockLine.addView(
            context.label(
                amPm(cal.get(Calendar.HOUR_OF_DAY)), 18f, pal.muted, medium = true
            ).apply { setPadding(context.dp(6), 0, 0, context.dp(12)) }
        )
    }
    headerContent.addView(clockLine)
    header.addView(
        headerContent,
        FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM
        )
    )
    root.addView(
        header,
        LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
    )

    val content = context.vbox().apply {
        // respiro inferior para o conteúdo não ficar atrás do botão +
        setPadding(context.dp(16), context.dp(14), context.dp(16), context.dp(120))
    }
    root.addView(
        content,
        LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
        )
    )

    // cartão do próximo alarme
    val nextAlarm = byId[plan.nextId]
    if (nextAlarm != null && plan.nextTriggerMs > 0) {
        val card = Sheets.card(context, pal)
        card.setPadding(context.dp(18), context.dp(16), context.dp(18), context.dp(16))
        val top = context.hbox()
        top.addView(
            IconView(context, "bell", pal.green),
            LinearLayout.LayoutParams(context.dp(20), context.dp(20)).apply {
                rightMargin = context.dp(8)
            }
        )
        top.addView(
            context.label("PRÓXIMO ALARME", 13f, pal.green, bold = true).apply {
                letterSpacing = 0.06f
            },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        )
        val switch = SwitchView(context, pal, nextAlarm.enabled)
        switch.onToggle = { host.toggleAlarm(nextAlarm, it) }
        // tamanho explícito, como nas linhas de alarme: interruptor
        // nunca entra em layout sem largura/altura próprias
        top.addView(
            switch,
            LinearLayout.LayoutParams(context.dp(52), context.dp(48))
        )
        card.addView(top)

        val timeRow = context.hbox().apply { setPadding(0, context.dp(6), 0, 0) }
        timeRow.addView(
            context.label(
                formatTime(nextAlarm.hour, nextAlarm.minute, prefs.use24h),
                52f, pal.text, light = true
            )
        )
        if (!prefs.use24h) {
            timeRow.addView(
                context.label(amPm(nextAlarm.hour), 16f, pal.muted, medium = true)
                    .apply { setPadding(context.dp(6), 0, 0, context.dp(10)) }
            )
        }
        card.addView(timeRow)
        val nextCal = Calendar.getInstance().apply { timeInMillis = plan.nextTriggerMs }
        val nextWeekday = nextCal.get(Calendar.DAY_OF_WEEK) - 1
        val labelText = nextAlarm.label.ifEmpty { "Alarme" }
        card.addView(
            context.label(
                "$labelText · " +
                    formatDateShort(
                        nextCal.get(Calendar.YEAR),
                        nextCal.get(Calendar.MONTH) + 1,
                        nextCal.get(Calendar.DAY_OF_MONTH),
                        nextWeekday
                    ) + " · " + RustCore.countdown(plan.nextTriggerMs, now),
                15f, pal.muted
            ).apply { setPadding(0, context.dp(4), 0, 0) }
        )
        card.isClickable = true
        card.setOnClickListener { host.editAlarm(nextAlarm, false) }
        content.addView(card)
    } else {
        val card = Sheets.card(context, pal)
        card.setPadding(context.dp(18), context.dp(18), context.dp(18), context.dp(18))
        val row = context.hbox()
        row.addView(
            IconView(context, "bell", pal.faint),
            LinearLayout.LayoutParams(context.dp(24), context.dp(24)).apply {
                rightMargin = context.dp(12)
            }
        )
        val texts = context.vbox()
        texts.addView(context.label("Nenhum alarme marcado", 17f, pal.text, medium = true))
        texts.addView(
            context.label(
                "Toque no + ou marque os dias no calendário.",
                14f, pal.muted
            ).apply { setPadding(0, context.dp(3), 0, 0) }
        )
        row.addView(texts)
        card.addView(row)
        content.addView(card)
    }

    // timer para dormir
    val sleepCard = Sheets.card(context, pal)
    sleepCard.setPadding(context.dp(18), context.dp(6), context.dp(18), context.dp(6))
    sleepCard.layoutParams = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT,
        LinearLayout.LayoutParams.WRAP_CONTENT
    ).apply { topMargin = context.dp(14) }
    val sleepRunning = SleepTimerService.isRunning
    val sleepSubtitle = if (sleepRunning) {
        val remainingMin = ((SleepTimerService.endsAtMs - now) + 59_999) / 60_000
        "Tocando · para em $remainingMin min"
    } else {
        "Dormir com som relaxante"
    }
    sleepCard.addView(
        Sheets.settingRow(
            context, pal, "moon", "Timer para dormir", sleepSubtitle,
            Sheets.valueChevron(context, pal, "")
        ) { host.openSleepTimer() }
    )
    content.addView(sleepCard)

    // hoje
    val todayAlarms = alarms.filter { alarm ->
        val trigger = triggerById[alarm.id]
        trigger != null && isSameDay(trigger, now)
    }.sortedBy { triggerById[it.id] }
    content.addView(Sheets.sectionTitle(context, pal, "HOJE"))
    if (todayAlarms.isEmpty()) {
        val card = Sheets.card(context, pal)
        card.setPadding(context.dp(18), context.dp(16), context.dp(18), context.dp(16))
        card.addView(
            context.label(
                "Sem alarmes hoje", 15f, pal.muted, gravity = Gravity.CENTER
            )
        )
        content.addView(card)
    } else {
        val card = Sheets.card(context, pal)
        todayAlarms.forEachIndexed { index, alarm ->
            card.addView(
                alarmRow(
                    context, pal, prefs, alarm,
                    descriptionFor(alarm, triggerById[alarm.id], now, offset),
                    onTap = { host.editAlarm(alarm, false) },
                    onToggle = { host.toggleAlarm(alarm, it) }
                )
            )
            if (index < todayAlarms.size - 1) card.addView(Sheets.divider(context, pal))
        }
        content.addView(card)
    }

    // próximos (inclui semanais e futuros; sem repetir os de hoje já listados
    // quando são o próximo imediato — lista completa ordenada por disparo)
    val upcoming = plan.entries.mapNotNull { (id, trigger) ->
        byId[id]?.let { it to trigger }
    }
    val upcomingLater = upcoming.filter { (_, trigger) -> !isSameDay(trigger, now) }
    // semanais desligados e únicos futuros desligados também aparecem
    val disabledFuture = alarms.filter { alarm ->
        !alarm.enabled && (alarm.kind == RustCore.KIND_WEEKLY ||
            isFutureDate(alarm, now))
    }
    if (upcomingLater.isNotEmpty() || disabledFuture.isNotEmpty()) {
        content.addView(Sheets.sectionTitle(context, pal, "PRÓXIMOS"))
        val card = Sheets.card(context, pal)
        val rows = mutableListOf<Pair<RustCore.Alarm, Long?>>()
        upcomingLater.forEach { rows.add(it.first to it.second) }
        disabledFuture.forEach { rows.add(it to null) }
        rows.forEachIndexed { index, (alarm, trigger) ->
            card.addView(
                alarmRow(
                    context, pal, prefs, alarm,
                    descriptionFor(alarm, trigger, now, offset),
                    onTap = { host.editAlarm(alarm, false) },
                    onToggle = { host.toggleAlarm(alarm, it) }
                )
            )
            if (index < rows.size - 1) card.addView(Sheets.divider(context, pal))
        }
        content.addView(card)
    }

    // anteriores (únicos passados)
    val past = alarms.filter { alarm ->
        alarm.kind == RustCore.KIND_ONCE && !isFutureDate(alarm, now) &&
            triggerById[alarm.id] == null
    }
    if (past.isNotEmpty()) {
        content.addView(Sheets.sectionTitle(context, pal, "ANTERIORES"))
        val card = Sheets.card(context, pal)
        past.sortedByDescending { it.year * 10000 + it.month * 100 + it.day }
            .forEachIndexed { index, alarm ->
                card.addView(
                    alarmRow(
                        context, pal, prefs, alarm,
                        descriptionFor(alarm, null, now, offset),
                        onTap = { host.editAlarm(alarm, false) },
                        onToggle = { host.toggleAlarm(alarm, it) }
                    )
                )
                if (index < past.size - 1) card.addView(Sheets.divider(context, pal))
            }
        val clean = context.label(
            "Limpar anteriores", 15f, pal.danger, medium = true,
            gravity = Gravity.CENTER
        ).apply {
            setPadding(0, context.dp(14), 0, context.dp(14))
            isClickable = true
            setOnClickListener {
                Sheets.confirm(
                    context, pal, "Limpar anteriores?",
                    "${past.size} alarme(s) passado(s) serão apagados.",
                    "Limpar", danger = true
                ) { host.deletePastAlarms() }.show()
            }
        }
        card.addView(Sheets.divider(context, pal))
        card.addView(clean)
        content.addView(card)
    }

    // respiro flexível: com poucos alarmes a tela continua preenchida,
    // sem vão morto embaixo; com muitos, some e a lista rola
    content.addView(
        View(context),
        LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
    )

    return scroll
}

private fun isSameDay(aMs: Long, bMs: Long): Boolean {
    val a = Calendar.getInstance().apply { timeInMillis = aMs }
    val b = Calendar.getInstance().apply { timeInMillis = bMs }
    return a.get(Calendar.YEAR) == b.get(Calendar.YEAR) &&
        a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)
}

private fun isFutureDate(alarm: RustCore.Alarm, nowMs: Long): Boolean {
    val cal = Calendar.getInstance().apply {
        set(Calendar.YEAR, alarm.year)
        set(Calendar.MONTH, alarm.month - 1)
        set(Calendar.DAY_OF_MONTH, alarm.day)
        set(Calendar.HOUR_OF_DAY, alarm.hour)
        set(Calendar.MINUTE, alarm.minute)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }
    return cal.timeInMillis > nowMs
}

// ---------------------------------------------------------------------------
// Calendário
// ---------------------------------------------------------------------------

class CalendarScreen(
    private val context: Context,
    private val host: ScreenHost
) {
    private var viewYear: Int
    private var viewMonth: Int

    init {
        val cal = Calendar.getInstance()
        viewYear = cal.get(Calendar.YEAR)
        viewMonth = cal.get(Calendar.MONTH) + 1
    }

    fun build(): View {
        val pal = host.pal
        val prefs = host.prefs
        val scroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            isFillViewport = true
            setBackgroundColor(android.graphics.Color.TRANSPARENT)
        }
        val root = context.vbox().apply {
            setPadding(context.dp(16), context.dp(18), context.dp(16), context.dp(12))
        }
        scroll.addView(
            root,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        // título + navegação
        val header = context.hbox()
        val title = context.label(
            "${MONTHS[viewMonth - 1]} de $viewYear",
            20f, pal.text, bold = true
        ).apply {
            // uma linha só, com respiro até o chip Hoje: nome do mês
            // nunca encosta nem quebra ("setembro de 2027" incluso)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(0, 0, context.dp(10), 0)
        }
        header.addView(
            title,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        )
        val todayChip = context.label(
            "Hoje", 14f, pal.accent, bold = true, gravity = Gravity.CENTER
        ).apply {
            background = rounded(pal.chip, context.dpF(20f), pal.cardBorder, context.dp(1))
            minHeight = context.dp(48)
            setPadding(context.dp(12), context.dp(7), context.dp(12), context.dp(7))
            isClickable = true
            setOnClickListener {
                val cal = Calendar.getInstance()
                viewYear = cal.get(Calendar.YEAR)
                viewMonth = cal.get(Calendar.MONTH) + 1
                host.refresh()
            }
        }
        header.addView(todayChip)
        fun monthArrow(icon: String, delta: Int): android.widget.FrameLayout =
            android.widget.FrameLayout(context).apply {
                // Material 3 Expressive: forma tonal arredondada,
                // chevron grosso na cor de destaque, alvo de 48dp
                background = rounded(
                    pal.chip, context.dpF(16f), pal.cardBorder, context.dp(1)
                )
                isClickable = true
                setOnClickListener {
                    viewMonth += delta
                    if (viewMonth < 1) { viewMonth = 12; viewYear-- }
                    if (viewMonth > 12) { viewMonth = 1; viewYear++ }
                    host.refresh()
                }
                addView(
                    IconView(context, icon, pal.accent, 2.6f),
                    android.widget.FrameLayout.LayoutParams(
                        context.dp(24), context.dp(24), Gravity.CENTER
                    )
                )
            }
        header.addView(
            monthArrow("chevL", -1),
            LinearLayout.LayoutParams(context.dp(48), context.dp(48)).apply {
                leftMargin = context.dp(6)
            }
        )
        header.addView(
            monthArrow("chevR", 1),
            LinearLayout.LayoutParams(context.dp(48), context.dp(48)).apply {
                leftMargin = context.dp(6)
            }
        )
        root.addView(header)

        // barra do horário escolhido (fluxo dele)
        val timeCard = Sheets.card(context, pal)
        timeCard.layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = context.dp(14) }
        timeCard.setPadding(context.dp(18), context.dp(14), context.dp(18), context.dp(14))
        val timeRow = context.hbox()
        timeRow.addView(
            IconView(context, "clock", pal.accent),
            LinearLayout.LayoutParams(context.dp(26), context.dp(26)).apply {
                rightMargin = context.dp(12)
            }
        )
        val timeTexts = context.vbox()
        timeTexts.addView(
            context.label("Horário do plantão", 13f, pal.muted, medium = true)
        )
        timeTexts.addView(
            context.label(
                formatTime(prefs.calendarHour, prefs.calendarMinute, prefs.use24h) +
                    if (prefs.use24h) "" else " " + amPm(prefs.calendarHour),
                26f, pal.text, bold = true
            )
        )
        timeRow.addView(
            timeTexts,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        )
        val labelChip = context.label(
            prefs.calendarLabel.ifEmpty { "Sem rótulo" }, 14f, pal.accent,
            medium = true, gravity = Gravity.CENTER
        ).apply {
            background = rounded(pal.chip, context.dpF(20f), pal.cardBorder, context.dp(1))
            setPadding(context.dp(14), context.dp(8), context.dp(14), context.dp(8))
            isClickable = true
            setOnClickListener { editQuickLabel() }
        }
        timeRow.addView(labelChip)
        timeCard.addView(timeRow)
        timeCard.isClickable = true
        timeCard.setOnClickListener { pickQuickTime() }
        root.addView(timeCard)

        root.addView(
            context.label(
                "Toque num dia para marcar ou desmarcar.",
                13.5f, pal.muted
            ).apply {
                setPadding(context.dp(6), context.dp(12), context.dp(6), context.dp(4))
            },
            // largura total explícita: o texto quebra em várias linhas,
            // nunca sai da tela (360dp - 32dp do root - 12dp do padding)
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )

        // grade do mês
        val gridCard = Sheets.card(context, pal)
        gridCard.setPadding(context.dp(10), context.dp(12), context.dp(10), context.dp(12))
        gridCard.minimumHeight = context.dp(356)
        gridCard.layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
        ).apply { topMargin = context.dp(8) }

        val weekHeader = context.hbox()
        for (letter in WEEKDAY_LETTERS) {
            weekHeader.addView(
                context.label(letter, 13f, pal.faint, bold = true, gravity = Gravity.CENTER),
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            )
        }
        gridCard.addView(weekHeader)

        val today = Calendar.getInstance()
        val cells = RustCore.calendar(
            viewYear, viewMonth, host.alarms(),
            today.get(Calendar.YEAR),
            today.get(Calendar.MONTH) + 1,
            today.get(Calendar.DAY_OF_MONTH)
        )
        for (row in 0 until 6) {
            val line = context.hbox()
            for (col in 0 until 7) {
                val cell = cells[row * 7 + col]
                line.addView(
                    dayCell(cell),
                    LinearLayout.LayoutParams(
                        0, LinearLayout.LayoutParams.MATCH_PARENT, 1f
                    ).apply {
                        setMargins(context.dp(2), context.dp(2), context.dp(2), context.dp(2))
                    }
                )
            }
            // cada semana com o mesmo peso: a grade preenche a altura
            // disponível em qualquer aparelho, sem vão morto embaixo
            gridCard.addView(
                line,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
                )
            )
        }
        root.addView(gridCard)

        // legenda (prévia A): quadradinho preenchido = plantão
        val legend = context.hbox().apply {
            // mesma faixa do botão + flutuante (54dp): legenda à
            // esquerda, + à direita, sem vão morto entre grade e pílula;
            // respiro à direita para o texto terminar antes do botão
            minimumHeight = context.dp(54)
            setPadding(context.dp(6), context.dp(8), context.dp(76), 0)
        }
        legend.addView(
            View(context).apply {
                background = rounded(pal.accent, context.dpF(5f))
            },
            LinearLayout.LayoutParams(context.dp(16), context.dp(16)).apply {
                rightMargin = context.dp(7)
            }
        )
        legend.addView(context.label("plantão", 13.5f, pal.muted))
        legend.addView(
            View(context).apply {
                background = rounded(
                    android.graphics.Color.TRANSPARENT, context.dpF(8f),
                    pal.faint, context.dp(1)
                )
            },
            LinearLayout.LayoutParams(context.dp(15), context.dp(15)).apply {
                leftMargin = context.dp(20)
                rightMargin = context.dp(7)
            }
        )
        // legenda curta: termina antes do botão + flutuante
        legend.addView(context.label("desligado/passado", 13.5f, pal.muted))
        root.addView(legend)

        return scroll
    }

    private fun dayCell(cell: RustCore.Cell): View {
        val pal = host.pal
        // Dia de plantão: célula INTEIRA preenchida em verde-sálvia
        // (pedido dele — distinguir folga de plantão de relance, sem
        // bolinha). Desligado: só contorno. Hoje: contorno claro por
        // dentro, distinguível dos outros plantões.
        val isShift = cell.alarmCount > 0 && cell.hasEnabled && !cell.isPast
        val isOff = cell.alarmCount > 0 && !cell.hasEnabled && !cell.isPast
        val todayStroke =
            if (pal.dark) android.graphics.Color.WHITE else pal.accentDeep
        val box = context.vbox().apply {
            gravity = Gravity.CENTER
            background = when {
                isShift && cell.isToday -> rounded(
                    pal.accent, context.dpF(14f), todayStroke, context.dp(2)
                )
                isShift -> rounded(pal.accent, context.dpF(14f))
                isOff && cell.isToday -> rounded(
                    pal.chip, context.dpF(14f), todayStroke, context.dp(2)
                )
                isOff -> rounded(
                    android.graphics.Color.TRANSPARENT, context.dpF(14f),
                    pal.faint, context.dp(1)
                )
                cell.isToday -> rounded(
                    pal.chip, context.dpF(14f), todayStroke, context.dp(2)
                )
                else -> null
            }
            isClickable = true
            setOnClickListener { onDayTap(cell) }
            setOnLongClickListener {
                onDayLongPress(cell)
                true
            }
        }
        val numberColor = when {
            isShift -> pal.onAccent
            !cell.inMonth -> pal.faint
            cell.isPast -> pal.faint
            cell.isToday -> pal.accent
            else -> pal.text
        }
        box.addView(
            context.label(
                cell.day.toString(), 17f, numberColor,
                bold = cell.isToday || isShift, gravity = Gravity.CENTER
            )
        )
        // mais de um alarme no dia: "+n" discreto sob o número
        if (cell.alarmCount > 1 && !cell.isPast) {
            box.addView(
                context.label(
                    "+${cell.alarmCount - 1}", 10.5f,
                    if (isShift) pal.onAccent else pal.muted,
                    medium = true, gravity = Gravity.CENTER
                )
            )
        }
        return box
    }

    private fun onDayTap(cell: RustCore.Cell) {
        val prefs = host.prefs
        val now = System.currentTimeMillis()
        val cal = Calendar.getInstance().apply {
            set(Calendar.YEAR, cell.year)
            set(Calendar.MONTH, cell.month - 1)
            set(Calendar.DAY_OF_MONTH, cell.day)
            set(Calendar.HOUR_OF_DAY, prefs.calendarHour)
            set(Calendar.MINUTE, prefs.calendarMinute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        // já existe alarme único neste dia e horário? desmarca
        val existing = host.alarms().firstOrNull { alarm ->
            alarm.kind == RustCore.KIND_ONCE &&
                alarm.year == cell.year && alarm.month == cell.month &&
                alarm.day == cell.day &&
                alarm.hour == prefs.calendarHour && alarm.minute == prefs.calendarMinute
        }
        if (existing != null) {
            host.deleteAlarm(existing)
            host.toast(
                "Alarme removido: ${cell.day} de ${MONTHS_SHORT[cell.month - 1]}"
            )
            return
        }
        if (cal.timeInMillis <= now) {
            host.toast("Esse horário já passou")
            return
        }
        val alarm = RustCore.Alarm(
            kind = RustCore.KIND_ONCE,
            year = cell.year, month = cell.month, day = cell.day,
            hour = prefs.calendarHour, minute = prefs.calendarMinute,
            enabled = true,
            label = prefs.calendarLabel,
            sound = prefs.defaultSound,
            vibrate = prefs.defaultVibrate,
            vibPattern = 1,
            gradual = prefs.defaultGradual,
            snoozeMinutes = prefs.defaultSnoozeMinutes,
            maxSnoozes = prefs.defaultMaxSnoozes,
            task = RustCore.TASK_NONE
        )
        host.quickAddAlarm(alarm)
        host.toast(
            "Alarme criado: ${cell.day} de ${MONTHS_SHORT[cell.month - 1]} às " +
                formatTime(prefs.calendarHour, prefs.calendarMinute, prefs.use24h)
        )
    }

    private fun onDayLongPress(cell: RustCore.Cell) {
        val pal = host.pal
        val prefs = host.prefs
        val weekday = Calendar.getInstance().apply {
            set(Calendar.YEAR, cell.year)
            set(Calendar.MONTH, cell.month - 1)
            set(Calendar.DAY_OF_MONTH, cell.day)
        }.get(Calendar.DAY_OF_WEEK) - 1
        val dayAlarms = host.alarms().filter { alarm ->
            when (alarm.kind) {
                RustCore.KIND_ONCE ->
                    alarm.year == cell.year && alarm.month == cell.month &&
                        alarm.day == cell.day
                else -> alarm.mask and (1 shl weekday) != 0
            }
        }.sortedWith(compareBy({ it.hour }, { it.minute }))

        val content = context.vbox()
        content.addView(
            context.label(
                "${WEEKDAYS_FULL[weekday]}, ${cell.day} de ${MONTHS[cell.month - 1]}",
                18f, pal.text, bold = true
            ).apply { setPadding(0, 0, 0, context.dp(8)) }
        )
        lateinit var dialog: android.app.Dialog
        if (dayAlarms.isEmpty()) {
            content.addView(
                context.label("Sem alarmes neste dia.", 15f, pal.muted)
                    .apply { setPadding(0, context.dp(6), 0, context.dp(6)) }
            )
        } else {
            dayAlarms.forEachIndexed { index, alarm ->
                content.addView(
                    alarmRow(
                        context, pal, prefs, alarm,
                        repeatDescription(
                            alarm.kind, alarm.year, alarm.month, alarm.day, alarm.mask
                        ),
                        onTap = {
                            dialog.dismiss()
                            host.editAlarm(alarm, false)
                        },
                        onToggle = { host.toggleAlarm(alarm, it) }
                    )
                )
                if (index < dayAlarms.size - 1) {
                    content.addView(Sheets.divider(context, pal))
                }
            }
        }
        val add = context.label(
            "Adicionar alarme neste dia", 16f, pal.onAccent,
            bold = true, gravity = Gravity.CENTER
        ).apply {
            background = rounded(pal.accent, context.dpF(24f))
            setPadding(0, context.dp(14), 0, context.dp(14))
            isClickable = true
            setOnClickListener {
                dialog.dismiss()
                val alarm = RustCore.Alarm(
                    kind = RustCore.KIND_ONCE,
                    year = cell.year, month = cell.month, day = cell.day,
                    hour = prefs.calendarHour, minute = prefs.calendarMinute,
                    enabled = true,
                    label = prefs.calendarLabel,
                    sound = prefs.defaultSound,
                    vibrate = prefs.defaultVibrate,
                    vibPattern = 1,
                    gradual = prefs.defaultGradual,
                    snoozeMinutes = prefs.defaultSnoozeMinutes,
                    maxSnoozes = prefs.defaultMaxSnoozes,
                    task = RustCore.TASK_NONE
                )
                host.editAlarm(alarm, true)
            }
        }
        content.addView(
            add,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = context.dp(14) }
        )
        dialog = Sheets.bottomSheet(context, pal, content)
        dialog.show()
    }

    private fun pickQuickTime() {
        val pal = host.pal
        val prefs = host.prefs
        val content = context.vbox()
        content.addView(
            context.label("Horário do plantão", 18f, pal.text, bold = true)
        )
        content.addView(
            context.label(
                "Os dias que você tocar no calendário ganham alarme neste horário.",
                14f, pal.muted
            ).apply {
                setPadding(0, context.dp(4), 0, context.dp(6))
                setLineSpacing(0f, 1.3f)
            }
        )
        val wheel = TimeWheelView(
            context, pal, prefs.calendarHour, prefs.calendarMinute, prefs.use24h
        )
        content.addView(wheel)
        lateinit var dialog: android.app.Dialog
        val save = context.label(
            "Salvar", 17f, pal.onAccent, bold = true, gravity = Gravity.CENTER
        ).apply {
            background = rounded(pal.accent, context.dpF(26f))
            setPadding(0, context.dp(15), 0, context.dp(15))
            isClickable = true
            setOnClickListener {
                prefs.calendarHour = wheel.hour
                prefs.calendarMinute = wheel.minute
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

    private fun editQuickLabel() {
        val pal = host.pal
        val prefs = host.prefs
        val content = context.vbox()
        content.addView(
            context.label("Rótulo dos plantões", 18f, pal.text, bold = true)
        )
        val input = android.widget.EditText(context).apply {
            setText(prefs.calendarLabel)
            hint = "Ex.: Plantão"
            setHintTextColor(pal.faint)
            setTextColor(pal.text)
            textSize = 16f
            background = rounded(pal.cardAlt, context.dpF(16f), pal.cardBorder, context.dp(1))
            setPadding(context.dp(16), context.dp(14), context.dp(16), context.dp(14))
            setSingleLine(true)
            setSelection(text.length)
        }
        content.addView(
            input,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = context.dp(14) }
        )
        lateinit var dialog: android.app.Dialog
        val save = context.label(
            "Salvar", 17f, pal.onAccent, bold = true, gravity = Gravity.CENTER
        ).apply {
            background = rounded(pal.accent, context.dpF(26f))
            setPadding(0, context.dp(15), 0, context.dp(15))
            isClickable = true
            setOnClickListener {
                prefs.calendarLabel = input.text.toString().trim()
                dialog.dismiss()
                host.refresh()
            }
        }
        content.addView(
            save,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = context.dp(14) }
        )
        dialog = Sheets.bottomSheet(context, pal, content)
        dialog.show()
    }
}
