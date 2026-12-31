package com.nadson.alarme.ui

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.nadson.alarme.R

/**
 * Folhas e diálogos próprios, no estilo do app — nunca diálogo genérico
 * do Android.
 */
object Sheets {

    /** Folha inferior com alça, cantos arredondados e fundo escurecido. */
    fun bottomSheet(context: Context, pal: Pal, content: View): Dialog {
        val dialog = Dialog(context)
        val container = context.vbox().apply {
            background = rounded(pal.card, context.dpF(28f))
            setPadding(context.dp(20), context.dp(10), context.dp(20), context.dp(20))
        }
        // alça
        val handle = View(context).apply {
            background = rounded(pal.faint, context.dpF(3f))
        }
        val handleRow = FrameLayout(context)
        handleRow.addView(
            handle,
            FrameLayout.LayoutParams(context.dp(44), context.dp(5)).apply {
                gravity = Gravity.CENTER
                topMargin = context.dp(2)
                bottomMargin = context.dp(12)
            }
        )
        container.addView(handleRow)
        container.addView(content)

        dialog.setContentView(container)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.WRAP_CONTENT
            )
            setGravity(Gravity.BOTTOM)
            setWindowAnimations(R.style.AlarmeSheetAnimation)
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setDimAmount(0.55f)
        }
        return dialog
    }

    /** Diálogo central de confirmação. */
    fun confirm(
        context: Context,
        pal: Pal,
        title: String,
        message: String,
        confirmText: String,
        danger: Boolean = false,
        onConfirm: () -> Unit
    ): Dialog {
        val dialog = Dialog(context)
        val box = context.vbox().apply {
            background = rounded(pal.card, context.dpF(24f))
            setPadding(context.dp(22), context.dp(22), context.dp(22), context.dp(18))
        }
        box.addView(context.label(title, 19f, pal.text, bold = true))
        box.addView(
            context.label(message, 15f, pal.muted).apply {
                setPadding(0, context.dp(8), 0, context.dp(20))
                setLineSpacing(0f, 1.25f)
            }
        )
        val buttons = context.hbox().apply { gravity = Gravity.END }
        val cancel = context.label(
            "Cancelar", 16f, pal.muted, medium = true, gravity = Gravity.CENTER
        ).apply {
            setPadding(context.dp(18), context.dp(12), context.dp(18), context.dp(12))
            isClickable = true
            setOnClickListener { dialog.dismiss() }
        }
        val confirmBtn = context.label(
            confirmText, 16f,
            if (danger) Color.WHITE else pal.onAccent,
            bold = true, gravity = Gravity.CENTER
        ).apply {
            background = rounded(if (danger) pal.danger else pal.accent, context.dpF(22f))
            setPadding(context.dp(22), context.dp(12), context.dp(22), context.dp(12))
            isClickable = true
            setOnClickListener {
                dialog.dismiss()
                onConfirm()
            }
        }
        buttons.addView(cancel)
        buttons.addView(View(context), LinearLayout.LayoutParams(context.dp(10), 1))
        buttons.addView(confirmBtn)
        box.addView(buttons)

        val wrapper = FrameLayout(context).apply {
            setPadding(context.dp(28), 0, context.dp(28), 0)
            addView(
                box,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT
                )
            )
        }
        dialog.setContentView(wrapper)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.WRAP_CONTENT
            )
            setGravity(Gravity.CENTER)
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setDimAmount(0.55f)
        }
        return dialog
    }

    /** Lista de opções em folha inferior, com marca na escolhida. */
    fun choices(
        context: Context,
        pal: Pal,
        title: String,
        options: List<String>,
        selectedIndex: Int,
        onPick: (Int) -> Unit
    ): Dialog {
        val content = context.vbox()
        content.addView(
            context.label(title, 18f, pal.text, bold = true).apply {
                setPadding(0, 0, 0, context.dp(8))
            }
        )
        val list = context.vbox()
        lateinit var dialog: Dialog
        options.forEachIndexed { index, option ->
            val row = context.hbox().apply {
                setPadding(context.dp(6), context.dp(13), context.dp(6), context.dp(13))
                isClickable = true
                setOnClickListener {
                    dialog.dismiss()
                    onPick(index)
                }
            }
            row.addView(
                context.label(
                    option, 16f,
                    if (index == selectedIndex) pal.accent else pal.text,
                    medium = index == selectedIndex
                ),
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            )
            if (index == selectedIndex) {
                row.addView(
                    IconView(context, "check", pal.accent),
                    LinearLayout.LayoutParams(context.dp(22), context.dp(22))
                )
            }
            list.addView(row)
            if (index < options.size - 1) {
                list.addView(divider(context, pal))
            }
        }
        val scroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            addView(list)
        }
        content.addView(
            scroll,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                // no máximo ~55% da tela
                val maxH = (context.resources.displayMetrics.heightPixels * 0.55f).toInt()
                height = minOf(
                    options.size * context.dp(52) + context.dp(8), maxH
                )
            }
        )
        dialog = bottomSheet(context, pal, content)
        return dialog
    }

    fun divider(context: Context, pal: Pal): View = View(context).apply {
        setBackgroundColor(pal.cardBorder)
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, context.dp(1)
        ).apply {
            leftMargin = context.dp(6)
            rightMargin = context.dp(6)
        }
        alpha = 0.55f
    }

    /** Linha de ajuste: ícone + título/subtítulo + controle à direita. */
    fun settingRow(
        context: Context,
        pal: Pal,
        icon: String,
        title: String,
        subtitle: String? = null,
        trailing: View? = null,
        onClick: (() -> Unit)? = null
    ): LinearLayout {
        val row = context.hbox().apply {
            setPadding(context.dp(4), context.dp(13), context.dp(4), context.dp(13))
            if (onClick != null) {
                isClickable = true
                setOnClickListener { onClick() }
            }
        }
        row.addView(
            IconView(context, icon, pal.accent),
            LinearLayout.LayoutParams(context.dp(24), context.dp(24)).apply {
                rightMargin = context.dp(14)
            }
        )
        val texts = context.vbox().apply {
            // respiro garantido até o controle vizinho: texto nunca
            // encosta nem cola no valor/interruptor da direita
            setPadding(0, 0, context.dp(12), 0)
        }
        texts.addView(context.label(title, 16f, pal.text, medium = true).apply {
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
        })
        if (subtitle != null) {
            texts.addView(
                context.label(subtitle, 13f, pal.muted).apply {
                    setPadding(0, context.dp(2), 0, 0)
                    maxLines = 2
                    ellipsize = android.text.TextUtils.TruncateAt.END
                }
            )
        }
        row.addView(
            texts,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        )
        if (trailing != null) {
            if (trailing is SwitchView) {
                row.addView(
                    trailing,
                    LinearLayout.LayoutParams(context.dp(52), context.dp(48))
                )
            } else {
                row.addView(trailing)
            }
        }
        return row
    }

    /** Valor à direita de uma linha (texto + chevron). */
    fun valueChevron(context: Context, pal: Pal, value: String): LinearLayout {
        val box = context.hbox()
        // valor sempre numa linha, com largura máxima: nome longo (ex.:
        // som escolhido) nunca espreme o título nem estica a linha
        box.addView(context.label(value, 15f, pal.muted).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            maxWidth = context.dp(150)
        })
        box.addView(
            IconView(context, "chevR", pal.faint),
            LinearLayout.LayoutParams(context.dp(20), context.dp(20)).apply {
                leftMargin = context.dp(4)
            }
        )
        return box
    }

    /** Cartão padrão das telas: vidro translúcido arredondado (prévia A). */
    fun card(context: Context, pal: Pal): LinearLayout = context.vbox().apply {
        background = rounded(pal.card, context.dpF(28f), pal.cardBorder, context.dp(1))
        setPadding(context.dp(18), context.dp(8), context.dp(18), context.dp(8))
    }

    /** Título de seção. */
    fun sectionTitle(context: Context, pal: Pal, text: String): TextView =
        context.label(text, 15f, pal.muted, bold = true).apply {
            setPadding(context.dp(6), context.dp(20), 0, context.dp(10))
            letterSpacing = 0.04f
        }
}
