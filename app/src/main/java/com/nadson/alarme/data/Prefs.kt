package com.nadson.alarme.data

import android.content.Context
import android.content.SharedPreferences

/** Ajustes do app (SharedPreferences). Chaves estáveis para o backup. */
class Prefs(context: Context) {

    private val sp: SharedPreferences =
        context.applicationContext.getSharedPreferences("alarme_prefs", Context.MODE_PRIVATE)

    /** 0=automático, 1=claro, 2=escuro */
    var themeMode: Int
        get() = sp.getInt(KEY_THEME, 0)
        set(v) = sp.edit().putInt(KEY_THEME, v).apply()

    var defaultHour: Int
        get() = sp.getInt(KEY_DEF_HOUR, 5)
        set(v) = sp.edit().putInt(KEY_DEF_HOUR, v).apply()

    var defaultMinute: Int
        get() = sp.getInt(KEY_DEF_MINUTE, 0)
        set(v) = sp.edit().putInt(KEY_DEF_MINUTE, v).apply()

    var defaultSound: String
        get() = sp.getString(KEY_DEF_SOUND, "") ?: ""
        set(v) = sp.edit().putString(KEY_DEF_SOUND, v).apply()

    var defaultSnoozeMinutes: Int
        get() = sp.getInt(KEY_DEF_SNOOZE_MIN, 9)
        set(v) = sp.edit().putInt(KEY_DEF_SNOOZE_MIN, v).apply()

    var defaultMaxSnoozes: Int
        get() = sp.getInt(KEY_DEF_MAX_SNOOZE, 3)
        set(v) = sp.edit().putInt(KEY_DEF_MAX_SNOOZE, v).apply()

    var defaultGradual: Boolean
        get() = sp.getBoolean(KEY_DEF_GRADUAL, true)
        set(v) = sp.edit().putBoolean(KEY_DEF_GRADUAL, v).apply()

    var defaultVibrate: Boolean
        get() = sp.getBoolean(KEY_DEF_VIBRATE, true)
        set(v) = sp.edit().putBoolean(KEY_DEF_VIBRATE, v).apply()

    /** Tempo máximo tocando antes de virar "perdido" (minutos). */
    var maxRingMinutes: Int
        get() = sp.getInt(KEY_MAX_RING, 10)
        set(v) = sp.edit().putInt(KEY_MAX_RING, v).apply()

    var use24h: Boolean
        get() = sp.getBoolean(KEY_24H, true)
        set(v) = sp.edit().putBoolean(KEY_24H, v).apply()

    /** Último horário escolhido no calendário (fluxo dele: define e toca nos dias). */
    var calendarHour: Int
        get() = sp.getInt(KEY_CAL_HOUR, defaultHour)
        set(v) = sp.edit().putInt(KEY_CAL_HOUR, v).apply()

    var calendarMinute: Int
        get() = sp.getInt(KEY_CAL_MINUTE, defaultMinute)
        set(v) = sp.edit().putInt(KEY_CAL_MINUTE, v).apply()

    var calendarLabel: String
        get() = sp.getString(KEY_CAL_LABEL, "Plantão") ?: "Plantão"
        set(v) = sp.edit().putString(KEY_CAL_LABEL, v).apply()

    /** Som do timer para dormir: "brown", "pink", "white" ou URI de arquivo. */
    var sleepSound: String
        get() = sp.getString(KEY_SLEEP_SOUND, "brown") ?: "brown"
        set(v) = sp.edit().putString(KEY_SLEEP_SOUND, v).apply()

    var sleepMinutes: Int
        get() = sp.getInt(KEY_SLEEP_MINUTES, 30)
        set(v) = sp.edit().putInt(KEY_SLEEP_MINUTES, v).apply()

    // --- estado interno (não vai para o backup) ---

    var askedFullScreen: Boolean
        get() = sp.getBoolean("asked_full_screen", false)
        set(v) = sp.edit().putBoolean("asked_full_screen", v).apply()

    var askedBattery: Boolean
        get() = sp.getBoolean("asked_battery", false)
        set(v) = sp.edit().putBoolean("asked_battery", v).apply()

    /** Ids atualmente agendados no AlarmManager (para cancelar os velhos). */
    var scheduledIds: Set<Long>
        get() = (sp.getString("scheduled_ids", "") ?: "")
            .split(",").mapNotNull { it.toLongOrNull() }.toSet()
        set(v) = sp.edit().putString("scheduled_ids", v.joinToString(",")).apply()

    /** Próximo alarme para o widget: "triggerMs|rótulo". */
    var nextAlarmWidget: String
        get() = sp.getString("next_widget", "") ?: ""
        set(v) = sp.edit().putString("next_widget", v).apply()

    /** Soneca pendente "alarmId|triggerMs|count" (sobrevive a reboot). */
    var pendingSnooze: String
        get() = sp.getString("pending_snooze", "") ?: ""
        set(v) = sp.edit().putString("pending_snooze", v).apply()

    /** Preferências exportáveis (backup). */
    fun exportable(): List<Pair<String, String>> = listOf(
        KEY_THEME to themeMode.toString(),
        KEY_DEF_HOUR to defaultHour.toString(),
        KEY_DEF_MINUTE to defaultMinute.toString(),
        KEY_DEF_SOUND to defaultSound,
        KEY_DEF_SNOOZE_MIN to defaultSnoozeMinutes.toString(),
        KEY_DEF_MAX_SNOOZE to defaultMaxSnoozes.toString(),
        KEY_DEF_GRADUAL to if (defaultGradual) "1" else "0",
        KEY_DEF_VIBRATE to if (defaultVibrate) "1" else "0",
        KEY_MAX_RING to maxRingMinutes.toString(),
        KEY_24H to if (use24h) "1" else "0",
        KEY_CAL_HOUR to calendarHour.toString(),
        KEY_CAL_MINUTE to calendarMinute.toString(),
        KEY_CAL_LABEL to calendarLabel,
        KEY_SLEEP_SOUND to sleepSound,
        KEY_SLEEP_MINUTES to sleepMinutes.toString()
    )

    fun importable(pairs: List<Pair<String, String>>) {
        val map = pairs.toMap()
        map[KEY_THEME]?.toIntOrNull()?.let { themeMode = it }
        map[KEY_DEF_HOUR]?.toIntOrNull()?.let { defaultHour = it }
        map[KEY_DEF_MINUTE]?.toIntOrNull()?.let { defaultMinute = it }
        map[KEY_DEF_SOUND]?.let { defaultSound = it }
        map[KEY_DEF_SNOOZE_MIN]?.toIntOrNull()?.let { defaultSnoozeMinutes = it }
        map[KEY_DEF_MAX_SNOOZE]?.toIntOrNull()?.let { defaultMaxSnoozes = it }
        map[KEY_DEF_GRADUAL]?.let { defaultGradual = it == "1" }
        map[KEY_DEF_VIBRATE]?.let { defaultVibrate = it == "1" }
        map[KEY_MAX_RING]?.toIntOrNull()?.let { maxRingMinutes = it }
        map[KEY_24H]?.let { use24h = it == "1" }
        map[KEY_CAL_HOUR]?.toIntOrNull()?.let { calendarHour = it }
        map[KEY_CAL_MINUTE]?.toIntOrNull()?.let { calendarMinute = it }
        map[KEY_CAL_LABEL]?.let { calendarLabel = it }
        map[KEY_SLEEP_SOUND]?.let { sleepSound = it }
        map[KEY_SLEEP_MINUTES]?.toIntOrNull()?.let { sleepMinutes = it }
    }

    companion object {
        private const val KEY_THEME = "theme"
        private const val KEY_DEF_HOUR = "default_hour"
        private const val KEY_DEF_MINUTE = "default_minute"
        private const val KEY_DEF_SOUND = "default_sound"
        private const val KEY_DEF_SNOOZE_MIN = "default_snooze_minutes"
        private const val KEY_DEF_MAX_SNOOZE = "default_max_snoozes"
        private const val KEY_DEF_GRADUAL = "default_gradual"
        private const val KEY_DEF_VIBRATE = "default_vibrate"
        private const val KEY_MAX_RING = "max_ring_minutes"
        private const val KEY_24H = "use_24h"
        private const val KEY_CAL_HOUR = "calendar_hour"
        private const val KEY_CAL_MINUTE = "calendar_minute"
        private const val KEY_CAL_LABEL = "calendar_label"
        private const val KEY_SLEEP_SOUND = "sleep_sound"
        private const val KEY_SLEEP_MINUTES = "sleep_minutes"
    }
}
