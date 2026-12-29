package com.nadson.alarme.ui

import android.app.Dialog
import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ScrollView
import com.nadson.alarme.alarm.Sounds

/**
 * Seletor de som compartilhado (editor de alarme e som padrão).
 * Tocar num nome ouve a prévia e já seleciona; "Pronto" fecha.
 * Grupos: sons do app, padrão/toques do sistema, arquivo próprio.
 */
object SoundPicker {

    private var previewPlayer: MediaPlayer? = null
    private val handler = Handler(Looper.getMainLooper())
    private var stopRunnable: Runnable? = null

    fun show(
        context: Context,
        pal: Pal,
        title: String,
        current: String,
        onPickAudioFile: ((String) -> Unit) -> Unit,
        onPicked: (String) -> Unit
    ) {
        var selected = current
        val content = context.vbox()
        content.addView(
            context.label(title, 18f, pal.text, bold = true).apply {
                setPadding(0, 0, 0, context.dp(4))
            }
        )
        val list = context.vbox()
        val rows = mutableListOf<Pair<String, LinearLayout>>()

        fun refreshRows() {
            for ((value, row) in rows) {
                val isSel = value == selected
                val nameView = row.getChildAt(0) as android.widget.TextView
                nameView.setTextColor(if (isSel) pal.accent else pal.text)
                val check = row.getChildAt(1)
                check.visibility = if (isSel) android.view.View.VISIBLE
                else android.view.View.INVISIBLE
            }
        }

        fun addOption(name: String, value: String) {
            val row = context.hbox().apply {
                setPadding(context.dp(6), context.dp(13), context.dp(6), context.dp(13))
                isClickable = true
                setOnClickListener {
                    selected = value
                    refreshRows()
                    preview(context, value)
                    onPicked(value)
                }
            }
            row.addView(
                context.label(name, 16f, pal.text, medium = value == selected),
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            )
            row.addView(
                IconView(context, "check", pal.accent),
                LinearLayout.LayoutParams(context.dp(22), context.dp(22))
            )
            rows.add(value to row)
            list.addView(row)
            list.addView(Sheets.divider(context, pal))
        }

        list.addView(Sheets.sectionTitle(context, pal, "SONS DO APP"))
        for (builtin in Sounds.BUILTINS) {
            addOption(builtin.name, Sounds.valueOf(builtin))
        }

        list.addView(Sheets.sectionTitle(context, pal, "SISTEMA"))
        addOption("Padrão do sistema", "")
        try {
            val manager = RingtoneManager(context)
            manager.setType(RingtoneManager.TYPE_ALARM)
            val cursor = manager.cursor
            while (cursor.moveToNext()) {
                val name = cursor.getString(RingtoneManager.TITLE_COLUMN_INDEX)
                val uri = manager.getRingtoneUri(cursor.position).toString()
                if (name != null) addOption(name, uri)
            }
            cursor.close()
        } catch (e: Exception) {
            // sem lista do sistema: ficam os do app + padrão + arquivo
        }

        lateinit var dialog: Dialog
        val fileRow = context.hbox().apply {
            setPadding(context.dp(6), context.dp(13), context.dp(6), context.dp(13))
            isClickable = true
            setOnClickListener {
                dialog.dismiss()
                onPickAudioFile { uri ->
                    preview(context, uri)
                    onPicked(uri)
                }
            }
        }
        fileRow.addView(
            IconView(context, "music", pal.accent),
            LinearLayout.LayoutParams(context.dp(24), context.dp(24)).apply {
                rightMargin = context.dp(12)
            }
        )
        fileRow.addView(
            context.label("Escolher arquivo de áudio…", 16f, pal.text, medium = true),
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        )
        list.addView(fileRow)
        refreshRows()

        val scroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            addView(list)
        }
        content.addView(
            scroll,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (context.resources.displayMetrics.heightPixels * 0.55f).toInt()
            )
        )
        val done = context.label(
            "Pronto", 17f, pal.onAccent, bold = true, gravity = Gravity.CENTER
        ).apply {
            background = rounded(pal.accent, context.dpF(26f))
            setPadding(0, context.dp(14), 0, context.dp(14))
            isClickable = true
            setOnClickListener { dialog.dismiss() }
        }
        content.addView(
            done,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = context.dp(12) }
        )
        dialog = Sheets.bottomSheet(context, pal, content)
        dialog.setOnDismissListener { stopPreview() }
        dialog.show()
    }

    /** Prévia de até 5 segundos, no canal de alarme. */
    fun preview(context: Context, value: String) {
        stopPreview()
        try {
            val player = MediaPlayer()
            player.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            val builtin = Sounds.builtinOf(value)
            when {
                builtin != null -> {
                    val afd = context.resources.openRawResourceFd(builtin.resId)
                    player.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
                    afd.close()
                }
                value.isEmpty() -> {
                    val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                        ?: return
                    player.setDataSource(context, uri)
                }
                value.startsWith(Sounds.PREFIX) -> return
                else -> player.setDataSource(context, Uri.parse(value))
            }
            player.isLooping = true
            player.setVolume(0.8f, 0.8f)
            player.prepare()
            player.start()
            previewPlayer = player
            val stop = Runnable { stopPreview() }
            stopRunnable = stop
            handler.postDelayed(stop, 5000)
        } catch (e: Exception) {
            stopPreview()
        }
    }

    fun stopPreview() {
        stopRunnable?.let { handler.removeCallbacks(it) }
        stopRunnable = null
        try {
            previewPlayer?.stop()
        } catch (e: Exception) {
            // já parado
        }
        previewPlayer?.release()
        previewPlayer = null
    }
}
