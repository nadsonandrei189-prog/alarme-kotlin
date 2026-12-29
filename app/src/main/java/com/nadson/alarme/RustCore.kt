package com.nadson.alarme

/**
 * Ponte Kotlin -> núcleo Rust (`libalarme_core.so`).
 *
 * O Rust é dono das decisões: próximo disparo, grade do calendário,
 * contagem regressiva, regras de soneca/pós-disparo, estatísticas e o
 * formato de backup. Esta casca só traduz o protocolo de linhas da ponte
 * JNI e executa o que o Android exige em Kotlin.
 */
object RustCore {

    init {
        System.loadLibrary("alarme_core")
    }

    const val KIND_ONCE = 0
    const val KIND_WEEKLY = 1

    const val TASK_NONE = 0
    const val TASK_SHAKE = 1
    const val TASK_MATH = 2
    const val TASK_STEPS = 3

    const val ACTION_DISMISSED = 0
    const val ACTION_SNOOZED = 1
    const val ACTION_MISSED = 2

    data class Alarm(
        var id: Long = 0,
        var kind: Int = KIND_ONCE,
        var year: Int = 2026,
        var month: Int = 1,
        var day: Int = 1,
        var mask: Int = 0,
        var hour: Int = 5,
        var minute: Int = 0,
        var enabled: Boolean = true,
        var label: String = "",
        var sound: String = "",
        var vibrate: Boolean = true,
        var vibPattern: Int = 1,
        var gradual: Boolean = true,
        var snoozeMinutes: Int = 9,
        var maxSnoozes: Int = 3,
        var task: Int = TASK_NONE,
        var createdMs: Long = 0,
        var updatedMs: Long = 0
    ) {
        fun toLine(): String = listOf(
            id.toString(), kind.toString(), year.toString(), month.toString(),
            day.toString(), mask.toString(), hour.toString(), minute.toString(),
            if (enabled) "1" else "0", encode(label), encode(sound),
            if (vibrate) "1" else "0", vibPattern.toString(),
            if (gradual) "1" else "0", snoozeMinutes.toString(),
            maxSnoozes.toString(), task.toString(),
            createdMs.toString(), updatedMs.toString()
        ).joinToString("\t")

        companion object {
            fun fromLine(line: String): Alarm? {
                val f = line.split("\t")
                if (f.size != 19) return null
                return try {
                    Alarm(
                        id = f[0].toLong(), kind = f[1].toInt(),
                        year = f[2].toInt(), month = f[3].toInt(), day = f[4].toInt(),
                        mask = f[5].toInt(), hour = f[6].toInt(), minute = f[7].toInt(),
                        enabled = f[8] == "1", label = decode(f[9]), sound = decode(f[10]),
                        vibrate = f[11] == "1", vibPattern = f[12].toInt(),
                        gradual = f[13] == "1", snoozeMinutes = f[14].toInt(),
                        maxSnoozes = f[15].toInt(), task = f[16].toInt(),
                        createdMs = f[17].toLong(), updatedMs = f[18].toLong()
                    )
                } catch (e: Exception) {
                    null
                }
            }
        }
    }

    data class HistoryEvent(
        var id: Long = 0,
        var alarmId: Long = 0,
        var scheduledMs: Long = 0,
        var firedMs: Long = 0,
        var action: Int = ACTION_DISMISSED,
        var snoozeCount: Int = 0,
        var label: String = ""
    ) {
        fun toLine(): String = listOf(
            id.toString(), alarmId.toString(), scheduledMs.toString(),
            firedMs.toString(), action.toString(), snoozeCount.toString(),
            encode(label)
        ).joinToString("\t")

        companion object {
            fun fromLine(line: String): HistoryEvent? {
                val f = line.split("\t")
                if (f.size != 7) return null
                return try {
                    HistoryEvent(
                        id = f[0].toLong(), alarmId = f[1].toLong(),
                        scheduledMs = f[2].toLong(), firedMs = f[3].toLong(),
                        action = f[4].toInt(), snoozeCount = f[5].toInt(),
                        label = decode(f[6])
                    )
                } catch (e: Exception) {
                    null
                }
            }
        }
    }

    data class Plan(val nextId: Long, val nextTriggerMs: Long, val entries: List<Pair<Long, Long>>)

    data class Cell(
        val year: Int, val month: Int, val day: Int, val flags: Int,
        val alarmCount: Int, val firstHour: Int, val firstMinute: Int
    ) {
        val inMonth get() = flags and 1 != 0
        val isToday get() = flags and 2 != 0
        val isPast get() = flags and 4 != 0
        val hasEnabled get() = flags and 8 != 0
        val hasDisabled get() = flags and 16 != 0
    }

    data class Stats(
        val dismissed: Int, val snoozed: Int, val missed: Int,
        val total: Int, val streak: Int,
        val last14: List<Triple<Int, Int, Int>>
    )

    data class SnoozeDecision(val can: Boolean, val triggerMs: Long, val remaining: Int)
    data class AfterFire(val disable: Boolean, val nextMs: Long)

    sealed class BackupResult {
        data class Ok(
            val exportedMs: Long,
            val alarms: List<Alarm>,
            val history: List<HistoryEvent>,
            val prefs: List<Pair<String, String>>
        ) : BackupResult()

        data class Erro(val message: String) : BackupResult()
    }

    private external fun nativePlan(alarmsText: String, nowMs: Long, offsetMs: Long): String
    private external fun nativeCalendar(
        year: Int, month: Int, alarmsText: String,
        todayYear: Int, todayMonth: Int, todayDay: Int
    ): String

    private external fun nativeCountdown(triggerMs: Long, nowMs: Long): String
    private external fun nativeStats(eventsText: String, nowMs: Long, offsetMs: Long): String
    private external fun nativeSnooze(alarmLine: String, snoozesUsed: Int, nowMs: Long): String
    private external fun nativeAfterFire(alarmLine: String, firedMs: Long, offsetMs: Long): String
    private external fun nativeBackupExport(
        alarmsText: String, historyText: String, prefsText: String, exportedMs: Long
    ): String

    private external fun nativeBackupImport(content: String): String

    fun plan(alarms: List<Alarm>, nowMs: Long, offsetMs: Long): Plan {
        val text = alarms.joinToString("\n") { it.toLine() }
        val out = nativePlan(text, nowMs, offsetMs)
        var nextId = -1L
        var nextTrigger = -1L
        val entries = mutableListOf<Pair<Long, Long>>()
        for (line in out.lines()) {
            if (line.isEmpty()) continue
            val f = line.split("\t")
            if (f[0] == "NEXT") {
                if (f.size == 3) {
                    nextId = f[1].toLongOrNull() ?: -1
                    nextTrigger = f[2].toLongOrNull() ?: -1
                }
            } else if (f.size == 2) {
                val id = f[0].toLongOrNull() ?: continue
                val trigger = f[1].toLongOrNull() ?: continue
                entries.add(id to trigger)
            }
        }
        return Plan(nextId, nextTrigger, entries)
    }

    fun calendar(
        year: Int, month: Int, alarms: List<Alarm>,
        todayYear: Int, todayMonth: Int, todayDay: Int
    ): List<Cell> {
        val text = alarms.joinToString("\n") { it.toLine() }
        val out = nativeCalendar(year, month, text, todayYear, todayMonth, todayDay)
        return out.lines().filter { it.isNotEmpty() }.mapNotNull { line ->
            val f = line.split("\t")
            if (f.size != 7) null else Cell(
                f[0].toInt(), f[1].toInt(), f[2].toInt(), f[3].toInt(),
                f[4].toInt(), f[5].toInt(), f[6].toInt()
            )
        }
    }

    fun countdown(triggerMs: Long, nowMs: Long): String = nativeCountdown(triggerMs, nowMs)

    fun stats(events: List<HistoryEvent>, nowMs: Long, offsetMs: Long): Stats {
        val text = events.joinToString("\n") { it.toLine() }
        val out = nativeStats(text, nowMs, offsetMs)
        val map = mutableMapOf<String, String>()
        for (line in out.lines()) {
            val idx = line.indexOf('=')
            if (idx > 0) map[line.substring(0, idx)] = line.substring(idx + 1)
        }
        val series = (map["series"] ?: "").split(";").filter { it.isNotEmpty() }.map { part ->
            val n = part.split(",").map { it.toIntOrNull() ?: 0 }
            Triple(n.getOrElse(0) { 0 }, n.getOrElse(1) { 0 }, n.getOrElse(2) { 0 })
        }
        return Stats(
            dismissed = map["dismissed"]?.toIntOrNull() ?: 0,
            snoozed = map["snoozed"]?.toIntOrNull() ?: 0,
            missed = map["missed"]?.toIntOrNull() ?: 0,
            total = map["total"]?.toIntOrNull() ?: 0,
            streak = map["streak"]?.toIntOrNull() ?: 0,
            last14 = series
        )
    }

    fun snooze(alarm: Alarm, snoozesUsed: Int, nowMs: Long): SnoozeDecision {
        val out = nativeSnooze(alarm.toLine(), snoozesUsed, nowMs)
        val map = parseKvTabs(out)
        return SnoozeDecision(
            can = map["can"] == "1",
            triggerMs = map["trigger"]?.toLongOrNull() ?: 0,
            remaining = map["remaining"]?.toIntOrNull() ?: 0
        )
    }

    fun afterFire(alarm: Alarm, firedMs: Long, offsetMs: Long): AfterFire {
        val out = nativeAfterFire(alarm.toLine(), firedMs, offsetMs)
        val map = parseKvTabs(out)
        return AfterFire(
            disable = map["disable"] == "1",
            nextMs = map["next"]?.toLongOrNull() ?: -1
        )
    }

    fun backupExport(
        alarms: List<Alarm>, history: List<HistoryEvent>,
        prefs: List<Pair<String, String>>, exportedMs: Long
    ): String {
        return nativeBackupExport(
            alarms.joinToString("\n") { it.toLine() },
            history.joinToString("\n") { it.toLine() },
            prefs.joinToString("\n") { "${it.first}\t${it.second}" },
            exportedMs
        )
    }

    fun backupImport(content: String): BackupResult {
        val out = nativeBackupImport(content)
        val lines = out.lines()
        if (lines.isEmpty()) return BackupResult.Erro("arquivo vazio")
        if (lines[0].startsWith("ERRO")) {
            val msg = lines[0].substringAfter("\t", "backup inválido")
            return BackupResult.Erro(msg)
        }
        if (lines[0] != "OK") return BackupResult.Erro("backup inválido")
        var i = 1
        fun readCount(prefix: String): Int {
            if (i >= lines.size) return -1
            val line = lines[i]
            if (!line.startsWith(prefix)) return -1
            i++
            return line.substring(prefix.length).toIntOrNull() ?: -1
        }
        val exportedMs = if (i < lines.size && lines[i].startsWith("exported_ms=")) {
            val v = lines[i].substringAfter("=").toLongOrNull() ?: 0
            i++
            v
        } else 0
        val alarmCount = readCount("alarms=")
        if (alarmCount < 0) return BackupResult.Erro("backup corrompido")
        val alarms = mutableListOf<Alarm>()
        repeat(alarmCount) {
            if (i >= lines.size) return BackupResult.Erro("backup corrompido")
            Alarm.fromLine(lines[i])?.let { alarms.add(it) }
                ?: return BackupResult.Erro("alarme inválido no backup")
            i++
        }
        val historyCount = readCount("history=")
        if (historyCount < 0) return BackupResult.Erro("backup corrompido")
        val history = mutableListOf<HistoryEvent>()
        repeat(historyCount) {
            if (i >= lines.size) return BackupResult.Erro("backup corrompido")
            HistoryEvent.fromLine(lines[i])?.let { history.add(it) }
                ?: return BackupResult.Erro("evento inválido no backup")
            i++
        }
        val prefsCount = readCount("prefs=")
        if (prefsCount < 0) return BackupResult.Erro("backup corrompido")
        val prefs = mutableListOf<Pair<String, String>>()
        repeat(prefsCount) {
            if (i >= lines.size) return BackupResult.Erro("backup corrompido")
            val parts = lines[i].split("\t", limit = 2)
            if (parts.size == 2) prefs.add(parts[0] to decode(parts[1]))
            i++
        }
        return BackupResult.Ok(exportedMs, alarms, history, prefs)
    }

    private fun parseKvTabs(text: String): Map<String, String> {
        val map = mutableMapOf<String, String>()
        for (part in text.split("\t")) {
            val idx = part.indexOf('=')
            if (idx > 0) map[part.substring(0, idx)] = part.substring(idx + 1)
        }
        return map
    }

    /** Mesmo percent-encoding mínimo do núcleo Rust. */
    fun encode(text: String): String {
        val sb = StringBuilder()
        for (c in text) {
            when (c) {
                '%' -> sb.append("%25")
                '\t' -> sb.append("%09")
                '\n' -> sb.append("%0A")
                '\r' -> sb.append("%0D")
                else -> sb.append(c)
            }
        }
        return sb.toString()
    }

    fun decode(text: String): String {
        val sb = StringBuilder()
        var i = 0
        while (i < text.length) {
            if (text[i] == '%' && i + 2 < text.length) {
                val v = text.substring(i + 1, i + 3).toIntOrNull(16)
                if (v != null) {
                    sb.append(v.toChar())
                    i += 3
                    continue
                }
            }
            sb.append(text[i])
            i++
        }
        return sb.toString()
    }
}
