package com.nadson.alarme.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.animation.DecelerateInterpolator
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Seletor de hora em duas rodas (hora e minuto), desenhado à mão:
 * arrasta, solta com inércia e encaixa no valor. Sem picker genérico.
 */
class TimeWheelView(
    context: Context,
    private val pal: Pal,
    initialHour: Int,
    initialMinute: Int,
    private val use24h: Boolean = true
) : View(context) {

    var hour: Int = initialHour
        private set
    var minute: Int = initialMinute
        private set

    var onChange: ((Int, Int) -> Unit)? = null

    // deslocamento contínuo de cada roda (em itens)
    private var hourOffset = initialHour.toFloat()
    private var minuteOffset = initialMinute.toFloat()

    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val bandPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private var activeWheel = -1 // 0=hora, 1=minuto
    private var lastY = 0f
    private var downY = 0f
    private var downTime = 0L
    private var velocityTracker: VelocityTracker? = null
    private var animator: ValueAnimator? = null

    private val itemHeightPx: Float get() = context.dpF(52f)

    init {
        isClickable = true
    }

    fun setTime(h: Int, m: Int) {
        hour = h
        minute = m
        hourOffset = h.toFloat()
        minuteOffset = m.toFloat()
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        setMeasuredDimension(w, context.dp(52 * 5))
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val itemH = itemHeightPx
        val centerY = h / 2f

        // faixa central
        bandPaint.color = pal.chip
        canvas.drawRoundRect(
            RectF(context.dpF(8f), centerY - itemH / 2f, w - context.dpF(8f), centerY + itemH / 2f),
            context.dpF(16f), context.dpF(16f), bandPaint
        )

        val hourCx = w * 0.36f
        val minuteCx = w * 0.64f
        drawWheel(canvas, hourCx, centerY, itemH, hourOffset, 24, isHour = true)
        drawWheel(canvas, minuteCx, centerY, itemH, minuteOffset, 60, isHour = false)

        // dois pontos
        textPaint.color = pal.accent
        textPaint.textSize = context.dpF(30f)
        val fm = textPaint.fontMetrics
        canvas.drawText(":", w / 2f, centerY - (fm.ascent + fm.descent) / 2f, textPaint)
    }

    private fun drawWheel(
        canvas: Canvas, cx: Float, centerY: Float, itemH: Float,
        offset: Float, count: Int, isHour: Boolean
    ) {
        val centerIndex = offset.roundToInt()
        for (i in -3..3) {
            val index = centerIndex + i
            val value = ((index % count) + count) % count
            val distance = index - offset // -3..3 contínuo
            val y = centerY + distance * itemH
            val absDist = abs(distance)
            if (absDist > 2.6f) continue
            val scale = 1f - absDist * 0.16f
            val alpha = (1f - absDist * 0.34f).coerceIn(0.12f, 1f)
            textPaint.textSize = context.dpF(34f) * scale
            textPaint.color = if (absDist < 0.5f) pal.accent else pal.muted
            textPaint.alpha = (alpha * 255).toInt()
            val display = if (isHour && !use24h) {
                when {
                    value == 0 -> 12
                    value > 12 -> value - 12
                    else -> value
                }
            } else value
            val text = if (isHour && !use24h) display.toString()
            else "%02d".format(display)
            val fm = textPaint.fontMetrics
            canvas.drawText(text, cx, y - (fm.ascent + fm.descent) / 2f, textPaint)
        }
        textPaint.alpha = 255
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val w = width.toFloat()
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                animator?.cancel()
                activeWheel = if (event.x < w / 2f) 0 else 1
                lastY = event.y
                downY = event.y
                downTime = System.currentTimeMillis()
                velocityTracker = VelocityTracker.obtain()
                velocityTracker?.addMovement(event)
                parent?.requestDisallowInterceptTouchEvent(true)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                velocityTracker?.addMovement(event)
                val dy = event.y - lastY
                lastY = event.y
                val delta = -dy / itemHeightPx
                if (activeWheel == 0) hourOffset += delta else minuteOffset += delta
                syncValues()
                invalidate()
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                velocityTracker?.addMovement(event)
                velocityTracker?.computeCurrentVelocity(1000)
                val velocityY = velocityTracker?.yVelocity ?: 0f
                velocityTracker?.recycle()
                velocityTracker = null

                val tapped = abs(event.y - downY) < context.dpF(8f) &&
                    System.currentTimeMillis() - downTime < 250
                if (tapped) {
                    // toque acima/abaixo do centro: passo de 1
                    val centerY = height / 2f
                    val step = when {
                        event.y < centerY - itemHeightPx / 2f -> -1
                        event.y > centerY + itemHeightPx / 2f -> 1
                        else -> 0
                    }
                    animateWheelTo(activeWheel, currentOffset(activeWheel).roundToInt() + step)
                } else {
                    // inércia: projeta e encaixa
                    val itemsPerSecond = -velocityY / itemHeightPx
                    val projected = currentOffset(activeWheel) + itemsPerSecond * 0.22f
                    animateWheelTo(activeWheel, projected.roundToInt())
                }
                activeWheel = -1
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun currentOffset(wheel: Int): Float =
        if (wheel == 0) hourOffset else minuteOffset

    private fun animateWheelTo(wheel: Int, targetIndex: Int) {
        val start = currentOffset(wheel)
        animator?.cancel()
        animator = ValueAnimator.ofFloat(start, targetIndex.toFloat()).apply {
            duration = 260
            interpolator = DecelerateInterpolator(1.6f)
            addUpdateListener {
                val v = it.animatedValue as Float
                if (wheel == 0) hourOffset = v else minuteOffset = v
                syncValues()
                invalidate()
            }
            start()
        }
    }

    private fun syncValues() {
        val h = ((hourOffset.roundToInt() % 24) + 24) % 24
        val m = ((minuteOffset.roundToInt() % 60) + 60) % 60
        if (h != hour || m != minute) {
            hour = h
            minute = m
            onChange?.invoke(hour, minute)
        }
    }
}
