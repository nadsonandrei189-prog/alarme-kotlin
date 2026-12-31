package com.nadson.alarme.ui

import android.app.Dialog
import android.content.Context
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.nadson.alarme.RustCore
import com.nadson.alarme.data.Prefs
import java.util.Calendar

/**
 * Folha de criar/editar alarme: roda de hora, rótulo, repetição (data única
 * ou dias da semana), som, vibração, volume gradual, soneca e tarefa.
 */
class AlarmEditSheet(
    private val context: Context,
    private val pal: Pal,
    private val prefs: Prefs,
    private val alarm: RustCore.Alarm,
    private val isNew: Boolean,
    private val onSave: (RustCore.Alarm) -> Unit,
    private val onDelete: ((RustCore.Alarm) -> Unit)?,
    private val onPickAudioFile: ((String) -> Unit) -> Unit,
    private val onRequestStepsPermission: () -> Unit
) {

    private lateinit var dialog: Dialog

    // estado editável (cópia)
    private var hour = alarm.hour
    private var minute = alarm.minute
    private var kind = alarm.kind
    private var year = alarm.year
    private var month = alarm.month
    private var day = alarm.day
    private var mask = alarm.mask
    private var sound = alarm.sound
    private var vibrate = alarm.vibrate
    private var vibPattern = alarm.vibPattern
    private var gradual = alarm.gradual
    private var snoozeMinutes = alarm.snoozeMinutes
    private var maxSnoozes = alarm.maxSnoozes
    private var task = alarm.task

    private lateinit var labelInput: EditText
    private lateinit var repeatBox: LinearLayout
    private lateinit var soundValue: TextView
    private lateinit var vibPatternRow: LinearLayout

    fun show() {
        val content = context.vbox()
        content.addView(
            context.label(
                if (isNew) "Novo alarme" else "Editar alarme",
                20f, pal.text, bold = true
            ).apply { setPadding(0, 0, 0, context.dp(4)) }
        )

        val scroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
        }
        val form = context.vbox()
        scroll.addView(form)
        content.addView(
            scroll,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                height = (context.resources.displayMetrics.heightPixels * 0.62f).toInt()
            }
        )

        // roda de hora
        val wheel = TimeWheelView(context, pal, hour, minute, prefs.use24h)
        wheel.onChange = { h, m -> hour = h; minute = m }
        form.addView(wheel)

        // rótulo
        labelInput = EditText(context).apply {
            setText(alarm.label)
            hint = "Rótulo (ex.: Plantão)"
            setHintTextColor(pal.faint)
            setTextColor(pal.text)
            textSize = 16f
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            background = rounded(pal.cardAlt, context.dpF(16f), pal.cardBorder, context.dp(1))
            setPadding(context.dp(16), context.dp(14), context.dp(16), context.dp(14))
            setSingleLine(true)
        }
        form.addView(
            labelInput,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = context.dp(6) }
        )

        // repetição
        form.addView(Sheets.sectionTitle(context, pal, "REPETIR"))
        form.addView(
            segmented(
                listOf("Uma vez", "Semanal"),
                if (kind == RustCore.KIND_WEEKLY) 1 else 0
            ) { index ->
                kind = if (index == 1) RustCore.KIND_WEEKLY else RustCore.KIND_ONCE
                if (kind == RustCore.KIND_WEEKLY && mask == 0) {
                    mask = 1 shl (Calendar.getInstance().get(Calendar.DAY_OF_WEEK) - 1)
                }
                refreshRepeat()
            }
        )
        repeatBox = context.vbox()
        form.addView(repeatBox)
        refreshRepeat()

        // som
        form.addView(Sheets.sectionTitle(context, pal, "SOM E VIBRAÇÃO"))
        val soundRow = context.hbox().apply {
            setPadding(context.dp(4), context.dp(12), context.dp(4), context.dp(12))
            isClickable = true
            setOnClickListener { showSoundPicker() }
        }
        soundRow.addView(
            IconView(context, "music", pal.accent),
            LinearLayout.LayoutParams(context.dp(24), context.dp(24)).apply {
                rightMargin = context.dp(14)
            }
        )
        val soundTexts = context.vbox().apply {
            setPadding(0, 0, context.dp(12), 0)
        }
        soundTexts.addView(
            context.label("Som do alarme", 16f, pal.text, medium = true)
        )
        // nome do som como subtítulo: nome longo nunca espreme o título
        soundValue = context.label(soundName(sound), 13f, pal.muted).apply {
            setPadding(0, context.dp(2), 0, 0)
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        soundTexts.addView(soundValue)
        soundRow.addView(
            soundTexts,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        )
        soundRow.addView(
            IconView(context, "chevR", pal.faint),
            LinearLayout.LayoutParams(context.dp(20), context.dp(20)).apply {
                leftMargin = context.dp(4)
            }
        )
        form.addView(soundRow)
        form.addView(Sheets.divider(context, pal))

        val vibSwitch = SwitchView(context, pal, vibrate)
        vibSwitch.onToggle = { v ->
            vibrate = v
            vibPatternRow.visibility = if (v) View.VISIBLE else View.GONE
        }
        form.addView(
            Sheets.settingRow(context, pal, "vibrate", "Vibrar", null, vibSwitch)
        )
        vibPatternRow = context.vbox().apply {
            visibility = if (vibrate) View.VISIBLE else View.GONE
            setPadding(context.dp(38), 0, 0, context.dp(6))
        }
        vibPatternRow.addView(
            chips(listOf("Curta", "Forte", "Pulsos"), vibPattern) { vibPattern = it }
        )
        form.addView(vibPatternRow)
        form.addView(Sheets.divider(context, pal))

        val gradualSwitch = SwitchView(context, pal, gradual)
        gradualSwitch.onToggle = { gradual = it }
        form.addView(
            Sheets.settingRow(
                context, pal, "volume", "Volume gradual",
                "Começa baixo e sobe em 30 s", gradualSwitch
            )
        )

        // soneca
        form.addView(Sheets.sectionTitle(context, pal, "SONECA"))
        form.addView(
            stepperRow("snooze", "Duração da soneca", snoozeMinutes, 1, 30, "min") {
                snoozeMinutes = it
            }
        )
        form.addView(Sheets.divider(context, pal))
        form.addView(
            stepperRow("repeat", "Máximo de sonecas", maxSnoozes, 0, 10, "") {
                maxSnoozes = it
            }
        )

        // tarefa
        form.addView(Sheets.sectionTitle(context, pal, "TAREFA PARA ACORDAR"))
        form.addView(
            chips(
                listOf("Nenhuma", "Agitar", "Conta", "Passos"), task
            ) { index ->
                task = index
                if (index == RustCore.TASK_STEPS) onRequestStepsPermission()
            }
        )
        form.addView(
            context.label(
                "Com tarefa, o botão Desligar só libera depois de cumprir.",
                13f, pal.muted
            ).apply { setPadding(context.dp(6), context.dp(8), 0, 0) }
        )

        // botões
        val buttons = context.hbox().apply {
            gravity = Gravity.END
            setPadding(0, context.dp(18), 0, 0)
        }
        if (!isNew && onDelete != null) {
            val delete = context.label(
                "Excluir", 16f, pal.danger, bold = true, gravity = Gravity.CENTER
            ).apply {
                setPadding(context.dp(18), context.dp(14), context.dp(18), context.dp(14))
                isClickable = true
                setOnClickListener {
                    Sheets.confirm(
                        context, pal, "Excluir alarme?",
                        "O alarme das ${formatTime(hour, minute, prefs.use24h)} será apagado.",
                        "Excluir", danger = true
                    ) {
                        dialog.dismiss()
                        onDelete.invoke(alarm)
                    }.show()
                }
            }
            buttons.addView(delete)
            buttons.addView(
                View(context),
                LinearLayout.LayoutParams(0, 1, 1f)
            )
        }
        val cancel = context.label(
            "Cancelar", 16f, pal.muted, medium = true, gravity = Gravity.CENTER
        ).apply {
            setPadding(context.dp(18), context.dp(14), context.dp(18), context.dp(14))
            isClickable = true
            setOnClickListener { dialog.dismiss() }
        }
        buttons.addView(cancel)
        val save = context.label(
            "Salvar", 17f, pal.onAccent, bold = true, gravity = Gravity.CENTER
        ).apply {
            background = rounded(pal.accent, context.dpF(26f))
            setPadding(context.dp(34), context.dp(14), context.dp(34), context.dp(14))
            isClickable = true
            setOnClickListener { save() }
        }
        buttons.addView(save)
        content.addView(buttons)

        dialog = Sheets.bottomSheet(context, pal, content)
        dialog.setOnDismissListener { SoundPicker.stopPreview() }
        dialog.show()
    }

    private fun save() {
        alarm.hour = hour
        alarm.minute = minute
        alarm.kind = kind
        alarm.year = year
        alarm.month = month
        alarm.day = day
        alarm.mask = mask
        alarm.label = labelInput.text.toString().trim()
        alarm.sound = sound
        alarm.vibrate = vibrate
        alarm.vibPattern = vibPattern
        alarm.gradual = gradual
        alarm.snoozeMinutes = snoozeMinutes
        alarm.maxSnoozes = maxSnoozes
        alarm.task = task
        alarm.enabled = true
        dialog.dismiss()
        onSave(alarm)
    }

    private fun refreshRepeat() {
        repeatBox.removeAllViews()
        if (kind == RustCore.KIND_ONCE) {
            val cal = Calendar.getInstance().apply {
                set(Calendar.YEAR, year)
                set(Calendar.MONTH, month - 1)
                set(Calendar.DAY_OF_MONTH, day)
            }
            val weekday = cal.get(Calendar.DAY_OF_WEEK) - 1
            val row = context.hbox().apply {
                setPadding(context.dp(4), context.dp(12), context.dp(4), context.dp(12))
                isClickable = true
                setOnClickListener { showDatePicker() }
            }
            row.addView(
                IconView(context, "calendar", pal.accent),
                LinearLayout.LayoutParams(context.dp(24), context.dp(24)).apply {
                    rightMargin = context.dp(14)
                }
            )
            row.addView(
                context.label("Data", 16f, pal.text, medium = true),
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            )
            row.addView(
                Sheets.valueChevron(
                    context, pal,
                    "${WEEKDAYS_SHORT[weekday]}, $day de ${MONTHS_SHORT[month - 1]} de $year"
                )
            )
            repeatBox.addView(row)
        } else {
            val chipsRow = context.hbox().apply {
                gravity = Gravity.CENTER
                setPadding(0, context.dp(10), 0, context.dp(4))
            }
            for (d in 0..6) {
                val selected = mask and (1 shl d) != 0
                val chip = context.label(
                    WEEKDAY_LETTERS[d], 15f,
                    if (selected) pal.onAccent else pal.muted,
                    bold = selected, gravity = Gravity.CENTER
                ).apply {
                    background = if (selected) circle(pal.accent)
                    else rounded(pal.cardAlt, context.dpF(20f), pal.cardBorder, context.dp(1))
                    isClickable = true
                    setOnClickListener {
                        mask = mask xor (1 shl d)
                        if (mask == 0) mask = 1 shl d // nunca fica vazio
                        refreshRepeat()
                    }
                }
                chipsRow.addView(
                    chip,
                    LinearLayout.LayoutParams(context.dp(40), context.dp(40)).apply {
                        setMargins(context.dp(3), 0, context.dp(3), 0)
                    }
                )
            }
            repeatBox.addView(chipsRow)
            repeatBox.addView(
                context.label(
                    repeatDescription(kind, year, month, day, mask),
                    13f, pal.muted, gravity = Gravity.CENTER
                ).apply { setPadding(0, context.dp(4), 0, 0) }
            )
        }
    }

    /** Mini calendário para escolher a data do alarme único. */
    private fun showDatePicker() {
        var viewYear = year
        var viewMonth = month
        val content = context.vbox()
        val title = context.label("", 18f, pal.text, bold = true)
        val header = context.hbox()
        header.addView(
            title,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        )
        val gridBox = context.vbox()
        lateinit var dateDialog: Dialog

        fun render() {
            title.text = "${MONTHS[viewMonth - 1].replaceFirstChar { it.uppercase() }} de $viewYear"
            gridBox.removeAllViews()
            val today = Calendar.getInstance()
            val cells = RustCore.calendar(
                viewYear, viewMonth, emptyList(),
                today.get(Calendar.YEAR),
                today.get(Calendar.MONTH) + 1,
                today.get(Calendar.DAY_OF_MONTH)
            )
            // cabeçalho da semana
            val weekHeader = context.hbox()
            for (letter in WEEKDAY_LETTERS) {
                weekHeader.addView(
                    context.label(letter, 13f, pal.faint, bold = true, gravity = Gravity.CENTER),
                    LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                )
            }
            gridBox.addView(weekHeader)
            for (row in 0 until 6) {
                val line = context.hbox()
                for (col in 0 until 7) {
                    val cell = cells[row * 7 + col]
                    val isSelected = cell.year == year && cell.month == month && cell.day == day
                    val cellView = context.label(
                        cell.day.toString(), 16f,
                        when {
                            isSelected -> pal.onAccent
                            !cell.inMonth -> pal.faint
                            cell.isPast -> pal.faint
                            else -> pal.text
                        },
                        bold = isSelected || cell.isToday,
                        gravity = Gravity.CENTER
                    ).apply {
                        if (isSelected) background = circle(pal.accent)
                        else if (cell.isToday) background =
                            rounded(pal.chip, context.dpF(20f))
                        isClickable = true
                        setOnClickListener {
                            year = cell.year
                            month = cell.month
                            day = cell.day
                            refreshRepeat()
                            dateDialog.dismiss()
                        }
                    }
                    line.addView(
                        cellView,
                        LinearLayout.LayoutParams(0, context.dp(44), 1f).apply {
                            setMargins(context.dp(2), context.dp(2), context.dp(2), context.dp(2))
                        }
                    )
                }
                gridBox.addView(line)
            }
        }

        val prev = IconView(context, "chevL", pal.muted).apply {
            isClickable = true
            setOnClickListener {
                if (viewMonth == 1) { viewMonth = 12; viewYear-- } else viewMonth--
                render()
            }
        }
        val next = IconView(context, "chevR", pal.muted).apply {
            isClickable = true
            setOnClickListener {
                if (viewMonth == 12) { viewMonth = 1; viewYear++ } else viewMonth++
                render()
            }
        }
        header.addView(prev, LinearLayout.LayoutParams(context.dp(48), context.dp(48)))
        header.addView(next, LinearLayout.LayoutParams(context.dp(48), context.dp(48)))
        content.addView(header)
        content.addView(gridBox)
        render()
        dateDialog = Sheets.bottomSheet(context, pal, content)
        dateDialog.show()
    }

    private fun soundName(value: String): String =
        com.nadson.alarme.alarm.Sounds.displayName(context, value)

    private fun showSoundPicker() {
        SoundPicker.show(
            context, pal, "Som do alarme", sound,
            onPickAudioFile = onPickAudioFile,
            onPicked = { value ->
                sound = value
                soundValue.text = soundName(sound)
            }
        )
    }

    // ------------------------------------------------------------------
    // Componentes pequenos
    // ------------------------------------------------------------------

    private fun segmented(
        options: List<String>, selected: Int, onPick: (Int) -> Unit
    ): LinearLayout {
        val row = context.hbox().apply {
            background = rounded(pal.cardAlt, context.dpF(18f), pal.cardBorder, context.dp(1))
            setPadding(context.dp(4), context.dp(4), context.dp(4), context.dp(4))
        }
        val buttons = mutableListOf<TextView>()
        options.forEachIndexed { index, option ->
            val btn = context.label(
                option, 15f, pal.muted, medium = true, gravity = Gravity.CENTER
            ).apply {
                setPadding(0, context.dp(10), 0, context.dp(10))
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

    private fun chips(
        options: List<String>, selected: Int, onPick: (Int) -> Unit
    ): LinearLayout {
        val row = context.hbox()
        val buttons = mutableListOf<TextView>()
        options.forEachIndexed { index, option ->
            val btn = context.label(
                option, 14f, pal.muted, medium = true, gravity = Gravity.CENTER
            ).apply {
                setPadding(context.dp(14), context.dp(9), context.dp(14), context.dp(9))
                isClickable = true
                setOnClickListener {
                    buttons.forEachIndexed { i, b ->
                        val sel = i == index
                        b.background = if (sel) rounded(pal.accent, context.dpF(18f))
                        else rounded(pal.cardAlt, context.dpF(18f), pal.cardBorder, context.dp(1))
                        b.setTextColor(if (sel) pal.onAccent else pal.muted)
                    }
                    onPick(index)
                }
            }
            if (index == selected) {
                btn.background = rounded(pal.accent, context.dpF(18f))
                btn.setTextColor(pal.onAccent)
            } else {
                btn.background =
                    rounded(pal.cardAlt, context.dpF(18f), pal.cardBorder, context.dp(1))
            }
            buttons.add(btn)
            row.addView(
                btn,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { rightMargin = context.dp(8) }
            )
        }
        return row
    }

    private fun stepperRow(
        icon: String, title: String, initial: Int, min: Int, max: Int,
        suffix: String, onChange: (Int) -> Unit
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
}
