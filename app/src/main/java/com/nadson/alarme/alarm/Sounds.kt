package com.nadson.alarme.alarm

import android.content.Context
import android.media.RingtoneManager
import android.net.Uri
import com.nadson.alarme.R

/**
 * Sons próprios do app (v1.1). Guardados no campo de texto que já existia
 * (alarme.sound / prefs.defaultSound) como "app:<id>" — nenhum formato de
 * dados muda: "" continua sendo o padrão do sistema e URIs antigas de
 * arquivo/toque continuam valendo. Fontes e licenças em SONS.md:
 * CC0 da Kenney + sintetizados originais. Nenhum tema protegido.
 */
object Sounds {

    const val PREFIX = "app:"

    data class Builtin(val id: String, val name: String, val resId: Int)

    val BUILTINS: List<Builtin> = listOf(
        Builtin("powerup", "Power-up", R.raw.snd_powerup),
        Builtin("jingle_retro", "Jingle retrô", R.raw.snd_jingle_retro),
        Builtin("cristal", "Sininho de cristal", R.raw.snd_cristal),
        Builtin("amanhecer", "Amanhecer", R.raw.snd_amanhecer),
        Builtin("tres_tons", "Três tons", R.raw.snd_tres_tons),
        Builtin("jingle_aco", "Jingle de aço", R.raw.snd_jingle_aco),
        Builtin("sino", "Sino clássico", R.raw.snd_sino),
        Builtin("passaros", "Pássaros", R.raw.snd_passaros),
        Builtin("chuva", "Chuva", R.raw.snd_chuva),
        Builtin("bip", "Bip digital", R.raw.snd_bip)
    )

    fun valueOf(builtin: Builtin): String = PREFIX + builtin.id

    fun builtinOf(value: String): Builtin? =
        if (value.startsWith(PREFIX)) {
            BUILTINS.firstOrNull { it.id == value.removePrefix(PREFIX) }
        } else {
            null
        }

    /** Nome para mostrar na tela, para qualquer valor guardado. */
    fun displayName(context: Context, value: String): String {
        if (value.isEmpty()) return "Padrão do sistema"
        builtinOf(value)?.let { return it.name }
        if (value.startsWith(PREFIX)) return "Padrão do sistema"
        return try {
            RingtoneManager.getRingtone(context, Uri.parse(value))
                ?.getTitle(context) ?: "Arquivo de áudio"
        } catch (e: Exception) {
            "Arquivo de áudio"
        }
    }
}
