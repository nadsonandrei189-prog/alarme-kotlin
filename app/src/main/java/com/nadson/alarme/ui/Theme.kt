package com.nadson.alarme.ui

import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.nadson.alarme.data.Prefs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Identidade visual (v1.2, prévia A aprovada por ele em 2026-12-31):
 * vidro grafite e sálvia estilo iOS — fundo grafite escuro com brilho
 * verde discreto, cards translúcidos arredondados, verde-sálvia nos
 * destaques. Tema claro no mesmo espírito. Só a roupa: o app continua
 * sendo o alarme de escala, funcionamento intocado.
 */
data class Pal(
    val dark: Boolean,
    val skyTop: Int,
    val skyMid: Int,
    val skyGlow: Int,
    val bg: Int,
    val card: Int,
    val cardAlt: Int,
    val cardBorder: Int,
    val text: Int,
    val muted: Int,
    val faint: Int,
    val accent: Int,
    val accentDeep: Int,
    val onAccent: Int,
    val green: Int,
    val snooze: Int,
    val danger: Int,
    val tabBar: Int,
    val chip: Int
)

object Theme {
    val DARK = Pal(
        dark = true,
        skyTop = 0xFF0D1014.toInt(),
        skyMid = 0xFF11161B.toInt(),
        skyGlow = 0xFF22382B.toInt(),
        bg = 0xFF0D1014.toInt(),
        // vidro: translúcido sobre o fundo com brilho
        card = 0xB82A332D.toInt(),
        cardAlt = 0xCC343F37.toInt(),
        cardBorder = 0x40B9D2B4.toInt(),
        text = 0xFFF2F4F2.toInt(),
        muted = 0xFFB4BEB6.toInt(),
        faint = 0xFF8B968E.toInt(),
        accent = 0xFFA9C6A2.toInt(),
        accentDeep = 0xFF87A982.toInt(),
        onAccent = 0xFF16241A.toInt(),
        green = 0xFFA9C6A2.toInt(),
        snooze = 0xFFD9B36C.toInt(),
        danger = 0xFFC47A72.toInt(),
        tabBar = 0xE62E3831.toInt(),
        chip = 0x993A4740.toInt()
    )

    val LIGHT = Pal(
        dark = false,
        skyTop = 0xFFF2F5F1.toInt(),
        skyMid = 0xFFEDF2EC.toInt(),
        skyGlow = 0xFFDCE9DC.toInt(),
        bg = 0xFFF2F5F1.toInt(),
        card = 0xD9FFFFFF.toInt(),
        cardAlt = 0xCCEDF2EC.toInt(),
        cardBorder = 0xFFD5DED3.toInt(),
        text = 0xFF1E2620.toInt(),
        muted = 0xFF56645A.toInt(),
        faint = 0xFF84917F.toInt(),
        accent = 0xFF4F7355.toInt(),
        accentDeep = 0xFF3E5C44.toInt(),
        onAccent = 0xFFFFFFFF.toInt(),
        green = 0xFF4F7355.toInt(),
        snooze = 0xFF9A6B1F.toInt(),
        danger = 0xFFB3554D.toInt(),
        tabBar = 0xF2FFFFFF.toInt(),
        chip = 0xFFE0EAE0.toInt()
    )

    fun resolve(context: Context, prefs: Prefs): Pal = when (prefs.themeMode) {
        1 -> LIGHT
        2 -> DARK
        else -> {
            val night = context.resources.configuration.uiMode and
                Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
            if (night) DARK else LIGHT
        }
    }
}

fun Context.dp(value: Int): Int =
    TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), resources.displayMetrics
    ).toInt()

fun Context.dpF(value: Float): Float =
    TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, value, resources.displayMetrics
    )

fun rounded(color: Int, radiusPx: Float, strokeColor: Int = 0, strokePx: Int = 0): GradientDrawable =
    GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = radiusPx
        setColor(color)
        if (strokePx > 0) setStroke(strokePx, strokeColor)
    }

fun circle(color: Int): GradientDrawable = GradientDrawable().apply {
    shape = GradientDrawable.OVAL
    setColor(color)
}

/** Sem seleção, sem menu de toque longo, sem destaque de toque (padrão dele). */
fun View.noSelect() {
    isLongClickable = false
    setOnLongClickListener { true }
    // destaque de toque transparente
    val out = TypedValue()
    // (o ripple padrão é removido definindo background próprio nas telas)
}

fun Context.label(
    text: String,
    sizeSp: Float,
    color: Int,
    bold: Boolean = false,
    medium: Boolean = false,
    light: Boolean = false,
    gravity: Int = Gravity.START
): TextView = TextView(this).apply {
    this.text = text
    setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
    setTextColor(color)
    typeface = when {
        bold -> Typeface.create("sans-serif", Typeface.BOLD)
        medium -> Typeface.create("sans-serif-medium", Typeface.NORMAL)
        light -> Typeface.create("sans-serif-light", Typeface.NORMAL)
        else -> Typeface.create("sans-serif", Typeface.NORMAL)
    }
    this.gravity = gravity
    includeFontPadding = false
    setTextIsSelectable(false)
}

fun Context.vbox(): LinearLayout = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL
}

fun Context.hbox(): LinearLayout = LinearLayout(this).apply {
    orientation = LinearLayout.HORIZONTAL
    gravity = Gravity.CENTER_VERTICAL
}

fun LinearLayout.LayoutParams.weight(w: Float): LinearLayout.LayoutParams {
    this.weight = w
    return this
}

// ---------------------------------------------------------------------------
// Formatação pt-BR
// ---------------------------------------------------------------------------

val MONTHS = arrayOf(
    "janeiro", "fevereiro", "março", "abril", "maio", "junho",
    "julho", "agosto", "setembro", "outubro", "novembro", "dezembro"
)
val MONTHS_SHORT = arrayOf(
    "jan", "fev", "mar", "abr", "mai", "jun",
    "jul", "ago", "set", "out", "nov", "dez"
)
val WEEKDAYS_SHORT = arrayOf("dom", "seg", "ter", "qua", "qui", "sex", "sáb")
val WEEKDAYS_FULL = arrayOf(
    "domingo", "segunda-feira", "terça-feira", "quarta-feira",
    "quinta-feira", "sexta-feira", "sábado"
)
val WEEKDAY_LETTERS = arrayOf("D", "S", "T", "Q", "Q", "S", "S")

fun formatTime(hour: Int, minute: Int, use24h: Boolean): String {
    return if (use24h) {
        "%02d:%02d".format(hour, minute)
    } else {
        val h12 = when {
            hour == 0 -> 12
            hour > 12 -> hour - 12
            else -> hour
        }
        "%d:%02d".format(h12, minute)
    }
}

fun amPm(hour: Int): String = if (hour < 12) "AM" else "PM"

/** "sáb, 19 de dez" */
fun formatDateShort(year: Int, month: Int, day: Int, weekday: Int): String =
    "${WEEKDAYS_SHORT[weekday]}, $day de ${MONTHS_SHORT[month - 1]}"

/** Descrição da repetição: "19 de dez de 2026" ou "seg, qua, sex". */
fun repeatDescription(kind: Int, year: Int, month: Int, day: Int, mask: Int): String {
    return if (kind == 0) {
        "$day de ${MONTHS_SHORT[month - 1]} de $year"
    } else {
        when (mask) {
            0x7F -> "todos os dias"
            0b0111110 -> "seg a sex"
            0b1000001 -> "fim de semana"
            else -> (0..6).filter { mask and (1 shl it) != 0 }
                .joinToString(", ") { WEEKDAYS_SHORT[it] }
        }
    }
}

fun greeting(hour: Int): String = when (hour) {
    in 0..4 -> "Boa madrugada"
    in 5..11 -> "Bom dia"
    in 12..17 -> "Boa tarde"
    else -> "Boa noite"
}

// ---------------------------------------------------------------------------
// Fundo vidro grafite (v1.2, prévia A): grafite escuro com brilho verde
// discreto vindo do canto superior direito, atrás dos cards translúcidos.
// ---------------------------------------------------------------------------

class SkyView(context: Context, private val pal: Pal, private val hour: Int) : View(context) {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w == 0f || h == 0f) return
        // base grafite
        paint.shader = LinearGradient(
            0f, 0f, w, h,
            intArrayOf(pal.skyTop, pal.skyMid),
            floatArrayOf(0f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, w, h, paint)
        // brilho verde discreto no canto superior direito
        val glowRadius = maxOf(w, h) * 0.95f
        paint.shader = android.graphics.RadialGradient(
            w * 1.05f, -h * 0.08f, glowRadius,
            intArrayOf(pal.skyGlow, Color.TRANSPARENT),
            floatArrayOf(0f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, w, h, paint)
        paint.shader = null
    }
}

// ---------------------------------------------------------------------------
// Ícones desenhados (traço consistente, espaço 24x24)
// ---------------------------------------------------------------------------

class IconView(
    context: Context,
    var icon: String,
    var color: Int,
    private val strokeDp: Float = 1.8f
) : View(context) {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    override fun onDraw(canvas: Canvas) {
        val s = min(width, height) / 24f
        if (s <= 0f) return
        canvas.save()
        canvas.translate((width - 24f * s) / 2f, (height - 24f * s) / 2f)
        canvas.scale(s, s)
        paint.color = color
        paint.strokeWidth = strokeDp * 1.4f
        fill.color = color
        drawIcon(canvas, icon, paint, fill)
        canvas.restore()
    }

    companion object {
        /** Desenha um ícone no espaço 24x24 com as tintas dadas. */
        fun drawIcon(canvas: Canvas, icon: String, paint: Paint, fill: Paint) {
            when (icon) {
                "bell" -> {
                    val p = Path().apply {
                        moveTo(6f, 16f)
                        cubicTo(6f, 11f, 7f, 5.5f, 12f, 5.5f)
                        cubicTo(17f, 5.5f, 18f, 11f, 18f, 16f)
                        lineTo(19.5f, 18.5f)
                        lineTo(4.5f, 18.5f)
                        close()
                    }
                    canvas.drawPath(p, paint)
                    canvas.drawLine(12f, 3f, 12f, 5.5f, paint)
                    canvas.drawArc(RectF(9.8f, 19.8f, 14.2f, 23f), 0f, 180f, false, paint)
                }
                "calendar" -> {
                    canvas.drawRoundRect(RectF(3.5f, 5f, 20.5f, 20.5f), 2.5f, 2.5f, paint)
                    canvas.drawLine(3.5f, 10f, 20.5f, 10f, paint)
                    canvas.drawLine(8f, 3f, 8f, 7f, paint)
                    canvas.drawLine(16f, 3f, 16f, 7f, paint)
                    for ((x, y) in listOf(8f to 14f, 12f to 14f, 16f to 14f, 8f to 17.5f, 12f to 17.5f)) {
                        canvas.drawCircle(x, y, 1.05f, fill)
                    }
                }
                "chart" -> {
                    canvas.drawLine(4f, 4f, 4f, 20f, paint)
                    canvas.drawLine(4f, 20f, 21f, 20f, paint)
                    val bars = listOf(8f to 13f, 12.5f to 8f, 17f to 15f)
                    for ((x, top) in bars) {
                        canvas.drawRoundRect(RectF(x - 1.6f, top, x + 1.6f, 20f), 1f, 1f, fill)
                    }
                }
                "gear" -> {
                    canvas.drawCircle(12f, 12f, 3.2f, paint)
                    for (i in 0 until 8) {
                        val a = Math.toRadians(i * 45.0)
                        val x1 = 12f + 6.2f * cos(a).toFloat()
                        val y1 = 12f + 6.2f * sin(a).toFloat()
                        val x2 = 12f + 8.6f * cos(a).toFloat()
                        val y2 = 12f + 8.6f * sin(a).toFloat()
                        canvas.drawLine(x1, y1, x2, y2, paint)
                    }
                    canvas.drawCircle(12f, 12f, 6.2f, paint)
                }
                "plus" -> {
                    canvas.drawLine(12f, 5f, 12f, 19f, paint)
                    canvas.drawLine(5f, 12f, 19f, 12f, paint)
                }
                "moon" -> {
                    val p = Path().apply {
                        addCircle(11f, 12f, 8f, Path.Direction.CW)
                    }
                    val cut = Path().apply {
                        addCircle(15.5f, 9f, 6.8f, Path.Direction.CW)
                    }
                    p.op(cut, Path.Op.DIFFERENCE)
                    canvas.drawPath(p, paint)
                }
                "sun" -> {
                    canvas.drawCircle(12f, 12f, 4.2f, paint)
                    for (i in 0 until 8) {
                        val a = Math.toRadians(i * 45.0)
                        canvas.drawLine(
                            12f + 6.6f * cos(a).toFloat(), 12f + 6.6f * sin(a).toFloat(),
                            12f + 8.8f * cos(a).toFloat(), 12f + 8.8f * sin(a).toFloat(), paint
                        )
                    }
                }
                "chevL" -> {
                    val p = Path().apply { moveTo(15f, 5f); lineTo(8f, 12f); lineTo(15f, 19f) }
                    canvas.drawPath(p, paint)
                }
                "chevR" -> {
                    val p = Path().apply { moveTo(9f, 5f); lineTo(16f, 12f); lineTo(9f, 19f) }
                    canvas.drawPath(p, paint)
                }
                "chevD" -> {
                    val p = Path().apply { moveTo(5f, 9f); lineTo(12f, 16f); lineTo(19f, 9f) }
                    canvas.drawPath(p, paint)
                }
                "check" -> {
                    val p = Path().apply { moveTo(4.5f, 12.5f); lineTo(9.5f, 17.5f); lineTo(19.5f, 6.5f) }
                    canvas.drawPath(p, paint)
                }
                "x" -> {
                    canvas.drawLine(6f, 6f, 18f, 18f, paint)
                    canvas.drawLine(18f, 6f, 6f, 18f, paint)
                }
                "trash" -> {
                    canvas.drawLine(4f, 6.5f, 20f, 6.5f, paint)
                    canvas.drawRoundRect(RectF(6f, 6.5f, 18f, 20.5f), 1.5f, 1.5f, paint)
                    canvas.drawLine(9.5f, 6.5f, 9.5f, 4f, paint)
                    canvas.drawLine(14.5f, 6.5f, 14.5f, 4f, paint)
                    canvas.drawLine(9.5f, 4f, 14.5f, 4f, paint)
                    canvas.drawLine(10f, 10f, 10f, 17f, paint)
                    canvas.drawLine(14f, 10f, 14f, 17f, paint)
                }
                "snooze" -> {
                    // "z" grande + "z" pequeno
                    val p = Path().apply {
                        moveTo(4f, 6f); lineTo(12f, 6f); lineTo(4f, 14f); lineTo(12f, 14f)
                    }
                    canvas.drawPath(p, paint)
                    val p2 = Path().apply {
                        moveTo(14.5f, 13f); lineTo(20f, 13f); lineTo(14.5f, 19.5f); lineTo(20f, 19.5f)
                    }
                    canvas.drawPath(p2, paint)
                }
                "music" -> {
                    canvas.drawCircle(7f, 18f, 3f, paint)
                    canvas.drawCircle(17f, 16f, 3f, paint)
                    canvas.drawLine(10f, 18f, 10f, 5f, paint)
                    canvas.drawLine(20f, 16f, 20f, 3.5f, paint)
                    canvas.drawLine(10f, 5f, 20f, 3.5f, paint)
                }
                "vibrate" -> {
                    canvas.drawRoundRect(RectF(9f, 4f, 15f, 20f), 2f, 2f, paint)
                    canvas.drawLine(4.5f, 8f, 4.5f, 16f, paint)
                    canvas.drawLine(19.5f, 8f, 19.5f, 16f, paint)
                    canvas.drawLine(6.8f, 9.5f, 6.8f, 14.5f, paint)
                    canvas.drawLine(17.2f, 9.5f, 17.2f, 14.5f, paint)
                }
                "tag" -> {
                    val p = Path().apply {
                        moveTo(4f, 4f); lineTo(12f, 4f); lineTo(20f, 12f)
                        lineTo(12f, 20f); lineTo(4f, 12f); close()
                    }
                    canvas.drawPath(p, paint)
                    canvas.drawCircle(8.5f, 8.5f, 1.4f, fill)
                }
                "repeat" -> {
                    canvas.drawArc(RectF(4.5f, 5f, 19.5f, 17f), -30f, 240f, false, paint)
                    val p = Path().apply {
                        moveTo(19.8f, 3.8f); lineTo(19.6f, 8.6f); lineTo(15.2f, 7.2f)
                    }
                    canvas.drawPath(p, paint)
                    canvas.drawArc(RectF(4.5f, 8f, 19.5f, 20f), 150f, 240f, false, paint)
                    val p2 = Path().apply {
                        moveTo(4.2f, 21.2f); lineTo(4.4f, 16.4f); lineTo(8.8f, 17.8f)
                    }
                    canvas.drawPath(p2, paint)
                }
                "shake" -> {
                    canvas.drawRoundRect(RectF(9.5f, 3.5f, 14.5f, 20.5f), 2f, 2f, paint)
                    canvas.drawLine(5f, 7f, 3.5f, 10f, paint)
                    canvas.drawLine(19f, 7f, 20.5f, 10f, paint)
                    canvas.drawLine(5f, 17f, 3.5f, 14f, paint)
                    canvas.drawLine(19f, 17f, 20.5f, 14f, paint)
                }
                "math" -> {
                    canvas.drawRoundRect(RectF(5f, 3.5f, 19f, 20.5f), 2f, 2f, paint)
                    canvas.drawLine(8f, 8f, 16f, 8f, paint)
                    for ((x, y) in listOf(
                        8.5f to 12f, 12f to 12f, 15.5f to 12f,
                        8.5f to 15.5f, 12f to 15.5f, 15.5f to 15.5f
                    )) {
                        canvas.drawCircle(x, y, 1f, fill)
                    }
                }
                "steps" -> {
                    // duas pegadas simplificadas
                    canvas.drawOval(RectF(5f, 4f, 10f, 12f), paint)
                    canvas.drawOval(RectF(5.8f, 13.5f, 9.2f, 17f), paint)
                    canvas.drawOval(RectF(14f, 10f, 19f, 18f), paint)
                    canvas.drawOval(RectF(14.8f, 19f, 18.2f, 22f), paint)
                }
                "clock" -> {
                    canvas.drawCircle(12f, 12f, 8.5f, paint)
                    canvas.drawLine(12f, 7.5f, 12f, 12f, paint)
                    canvas.drawLine(12f, 12f, 15.5f, 14f, paint)
                }
                "pencil" -> {
                    val p = Path().apply {
                        moveTo(4.5f, 19.5f); lineTo(6f, 14.5f); lineTo(16.5f, 4f)
                        lineTo(20f, 7.5f); lineTo(9.5f, 18f); close()
                    }
                    canvas.drawPath(p, paint)
                    canvas.drawLine(14.5f, 6f, 18f, 9.5f, paint)
                }
                "play" -> {
                    val p = Path().apply {
                        moveTo(8f, 5f); lineTo(19f, 12f); lineTo(8f, 19f); close()
                    }
                    canvas.drawPath(p, fill)
                }
                "stop" -> {
                    canvas.drawRoundRect(RectF(6f, 6f, 18f, 18f), 2f, 2f, fill)
                }
                "download" -> {
                    canvas.drawLine(12f, 4f, 12f, 15f, paint)
                    val p = Path().apply { moveTo(6.5f, 10f); lineTo(12f, 15.5f); lineTo(17.5f, 10f) }
                    canvas.drawPath(p, paint)
                    canvas.drawLine(4.5f, 19.5f, 19.5f, 19.5f, paint)
                }
                "upload" -> {
                    canvas.drawLine(12f, 15f, 12f, 4f, paint)
                    val p = Path().apply { moveTo(6.5f, 9f); lineTo(12f, 3.5f); lineTo(17.5f, 9f) }
                    canvas.drawPath(p, paint)
                    canvas.drawLine(4.5f, 19.5f, 19.5f, 19.5f, paint)
                }
                "shield" -> {
                    val p = Path().apply {
                        moveTo(12f, 3.5f); lineTo(19f, 6f); lineTo(19f, 12f)
                        cubicTo(19f, 16.5f, 15.5f, 19.5f, 12f, 20.5f)
                        cubicTo(8.5f, 19.5f, 5f, 16.5f, 5f, 12f)
                        lineTo(5f, 6f); close()
                    }
                    canvas.drawPath(p, paint)
                    val c = Path().apply {
                        moveTo(9f, 12f); lineTo(11.2f, 14.2f); lineTo(15.2f, 9.8f)
                    }
                    canvas.drawPath(c, paint)
                }
                "bed" -> {
                    canvas.drawLine(3.5f, 18f, 20.5f, 18f, paint)
                    canvas.drawLine(3.5f, 18f, 3.5f, 10f, paint)
                    canvas.drawLine(20.5f, 18f, 20.5f, 13f, paint)
                    canvas.drawRoundRect(RectF(5.5f, 11f, 11f, 14.5f), 1.8f, 1.8f, paint)
                    val p = Path().apply {
                        moveTo(11f, 14.5f); cubicTo(14f, 12f, 17f, 12f, 20.5f, 13.5f)
                    }
                    canvas.drawPath(p, paint)
                }
                "info" -> {
                    canvas.drawCircle(12f, 12f, 8.5f, paint)
                    canvas.drawCircle(12f, 8f, 1.2f, fill)
                    canvas.drawLine(12f, 11.5f, 12f, 16.5f, paint)
                }
                "volume" -> {
                    val p = Path().apply {
                        moveTo(4f, 10f); lineTo(8f, 10f); lineTo(14f, 5f)
                        lineTo(14f, 19f); lineTo(8f, 14f); lineTo(4f, 14f); close()
                    }
                    canvas.drawPath(p, paint)
                    canvas.drawArc(RectF(13f, 8f, 20f, 16f), -50f, 100f, false, paint)
                }
                "flame" -> {
                    val p = Path().apply {
                        moveTo(12f, 3.5f)
                        cubicTo(14f, 7f, 17.5f, 9.5f, 17.5f, 14f)
                        cubicTo(17.5f, 17.8f, 15f, 20.5f, 12f, 20.5f)
                        cubicTo(9f, 20.5f, 6.5f, 17.8f, 6.5f, 14f)
                        cubicTo(6.5f, 11f, 8.5f, 9f, 10f, 7f)
                        cubicTo(10.4f, 9f, 11.2f, 10.2f, 12.4f, 10.8f)
                        cubicTo(12f, 8.4f, 11.8f, 5.8f, 12f, 3.5f)
                        close()
                    }
                    canvas.drawPath(p, paint)
                }
                else -> {
                    canvas.drawCircle(12f, 12f, 7f, paint)
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Interruptor (toggle) desenhado, com animação
// ---------------------------------------------------------------------------

class SwitchView(context: Context, private val pal: Pal, initial: Boolean) : View(context) {

    var checked: Boolean = initial
        set(value) {
            field = value
            animateTo(if (value) 1f else 0f)
        }

    var onToggle: ((Boolean) -> Unit)? = null

    private var pos = if (initial) 1f else 0f
    private var animator: android.animation.ValueAnimator? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    init {
        isClickable = true
        setOnClickListener {
            val next = !checked
            checked = next
            onToggle?.invoke(next)
        }
    }

    fun setCheckedSilent(value: Boolean) {
        checked = value
    }

    private fun animateTo(target: Float) {
        animator?.cancel()
        animator = android.animation.ValueAnimator.ofFloat(pos, target).apply {
            duration = 180
            addUpdateListener {
                pos = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        // tamanho desejado fixo 52x48dp (alvo de toque de 48dp; trilho
        // desenhado com 32dp, centrado — ver onDraw). resolveSize
        // respeita o modo da spec: com AT_MOST/UNSPECIFIED vale o
        // desejado, NUNCA o tamanho da spec — usar getSize aqui fazia
        // o interruptor medir a largura/altura inteira disponível e
        // esticar o card do próximo alarme (regressão da v1.4, prints
        // dele em 2026-12-31: card gigante vazio + barra verde larga)
        setMeasuredDimension(
            resolveSize(context.dp(52), widthMeasureSpec),
            resolveSize(context.dp(48), heightMeasureSpec)
        )
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val trackH = minOf(height.toFloat(), context.dpF(32f))
        val top = (height - trackH) / 2f
        val h = trackH
        val r = h / 2f
        // trilho: mistura de cores conforme posição
        val offColor = if (pal.dark) 0xFF333B46.toInt() else 0xFFD8DCD6.toInt()
        paint.color = blend(offColor, pal.green, pos)
        canvas.drawRoundRect(RectF(0f, top, w, top + h), r, r, paint)
        // botão
        val knobR = r - context.dpF(3f)
        val cx = r + (w - 2 * r) * pos
        paint.color = 0xFFFFFFFF.toInt()
        paint.setShadowLayer(context.dpF(2f), 0f, context.dpF(1f), 0x44000000)
        canvas.drawCircle(cx, top + r, knobR, paint)
        paint.clearShadowLayer()
    }

    private fun blend(c1: Int, c2: Int, t: Float): Int {
        val r = (Color.red(c1) + (Color.red(c2) - Color.red(c1)) * t).toInt()
        val g = (Color.green(c1) + (Color.green(c2) - Color.green(c1)) * t).toInt()
        val b = (Color.blue(c1) + (Color.blue(c2) - Color.blue(c1)) * t).toInt()
        return Color.rgb(r, g, b)
    }
}
