package com.nadson.alarme.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.nadson.alarme.RustCore

/**
 * SQLite local: alarmes e histórico de despertares.
 * Na primeira instalação (criação do banco) semeia os plantões conhecidos
 * dele — 05:00 em 19, 22 e 23/12/2026 — para o app já nascer útil.
 * Atualizações nunca sobrescrevem os dados.
 */
class Db(context: Context) : SQLiteOpenHelper(context, "alarme.db", null, 1) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE alarms (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                kind INTEGER NOT NULL,
                year INTEGER NOT NULL,
                month INTEGER NOT NULL,
                day INTEGER NOT NULL,
                mask INTEGER NOT NULL,
                hour INTEGER NOT NULL,
                minute INTEGER NOT NULL,
                enabled INTEGER NOT NULL,
                label TEXT NOT NULL,
                sound TEXT NOT NULL,
                vibrate INTEGER NOT NULL,
                vib_pattern INTEGER NOT NULL,
                gradual INTEGER NOT NULL,
                snooze_minutes INTEGER NOT NULL,
                max_snoozes INTEGER NOT NULL,
                task INTEGER NOT NULL,
                created_ms INTEGER NOT NULL,
                updated_ms INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE history (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                alarm_id INTEGER NOT NULL,
                scheduled_ms INTEGER NOT NULL,
                fired_ms INTEGER NOT NULL,
                action INTEGER NOT NULL,
                snooze_count INTEGER NOT NULL,
                label TEXT NOT NULL
            )
            """.trimIndent()
        )
        val now = System.currentTimeMillis()
        for (day in intArrayOf(19, 22, 23)) {
            val alarm = RustCore.Alarm(
                kind = RustCore.KIND_ONCE, year = 2026, month = 12, day = day,
                hour = 5, minute = 0, enabled = true, label = "Plantão",
                vibrate = true, vibPattern = 1, gradual = true,
                snoozeMinutes = 9, maxSnoozes = 3, task = RustCore.TASK_NONE,
                createdMs = now, updatedMs = now
            )
            db.insert("alarms", null, alarmValues(alarm))
        }
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // v1: nada a migrar ainda. Nunca apagar dados do usuário aqui.
    }

    private fun alarmValues(a: RustCore.Alarm): ContentValues = ContentValues().apply {
        put("kind", a.kind)
        put("year", a.year)
        put("month", a.month)
        put("day", a.day)
        put("mask", a.mask)
        put("hour", a.hour)
        put("minute", a.minute)
        put("enabled", if (a.enabled) 1 else 0)
        put("label", a.label)
        put("sound", a.sound)
        put("vibrate", if (a.vibrate) 1 else 0)
        put("vib_pattern", a.vibPattern)
        put("gradual", if (a.gradual) 1 else 0)
        put("snooze_minutes", a.snoozeMinutes)
        put("max_snoozes", a.maxSnoozes)
        put("task", a.task)
        put("created_ms", a.createdMs)
        put("updated_ms", a.updatedMs)
    }

    fun allAlarms(): List<RustCore.Alarm> {
        val result = mutableListOf<RustCore.Alarm>()
        readableDatabase.query(
            "alarms", null, null, null, null, null, "hour, minute, id"
        ).use { c ->
            while (c.moveToNext()) {
                result.add(
                    RustCore.Alarm(
                        id = c.getLong(c.getColumnIndexOrThrow("id")),
                        kind = c.getInt(c.getColumnIndexOrThrow("kind")),
                        year = c.getInt(c.getColumnIndexOrThrow("year")),
                        month = c.getInt(c.getColumnIndexOrThrow("month")),
                        day = c.getInt(c.getColumnIndexOrThrow("day")),
                        mask = c.getInt(c.getColumnIndexOrThrow("mask")),
                        hour = c.getInt(c.getColumnIndexOrThrow("hour")),
                        minute = c.getInt(c.getColumnIndexOrThrow("minute")),
                        enabled = c.getInt(c.getColumnIndexOrThrow("enabled")) == 1,
                        label = c.getString(c.getColumnIndexOrThrow("label")) ?: "",
                        sound = c.getString(c.getColumnIndexOrThrow("sound")) ?: "",
                        vibrate = c.getInt(c.getColumnIndexOrThrow("vibrate")) == 1,
                        vibPattern = c.getInt(c.getColumnIndexOrThrow("vib_pattern")),
                        gradual = c.getInt(c.getColumnIndexOrThrow("gradual")) == 1,
                        snoozeMinutes = c.getInt(c.getColumnIndexOrThrow("snooze_minutes")),
                        maxSnoozes = c.getInt(c.getColumnIndexOrThrow("max_snoozes")),
                        task = c.getInt(c.getColumnIndexOrThrow("task")),
                        createdMs = c.getLong(c.getColumnIndexOrThrow("created_ms")),
                        updatedMs = c.getLong(c.getColumnIndexOrThrow("updated_ms"))
                    )
                )
            }
        }
        return result
    }

    fun alarmById(id: Long): RustCore.Alarm? = allAlarms().firstOrNull { it.id == id }

    /** Insere (id=0) ou atualiza. Retorna o id. */
    fun saveAlarm(alarm: RustCore.Alarm): Long {
        val db = writableDatabase
        alarm.updatedMs = System.currentTimeMillis()
        return if (alarm.id == 0L) {
            if (alarm.createdMs == 0L) alarm.createdMs = alarm.updatedMs
            val id = db.insert("alarms", null, alarmValues(alarm))
            alarm.id = id
            id
        } else {
            db.update("alarms", alarmValues(alarm), "id=?", arrayOf(alarm.id.toString()))
            alarm.id
        }
    }

    fun deleteAlarm(id: Long) {
        writableDatabase.delete("alarms", "id=?", arrayOf(id.toString()))
    }

    fun setEnabled(id: Long, enabled: Boolean) {
        val values = ContentValues().apply {
            put("enabled", if (enabled) 1 else 0)
            put("updated_ms", System.currentTimeMillis())
        }
        writableDatabase.update("alarms", values, "id=?", arrayOf(id.toString()))
    }

    fun addHistory(event: RustCore.HistoryEvent) {
        val values = ContentValues().apply {
            put("alarm_id", event.alarmId)
            put("scheduled_ms", event.scheduledMs)
            put("fired_ms", event.firedMs)
            put("action", event.action)
            put("snooze_count", event.snoozeCount)
            put("label", event.label)
        }
        val db = writableDatabase
        db.insert("history", null, values)
        // mantém no máximo 500 eventos
        db.execSQL(
            "DELETE FROM history WHERE id NOT IN (SELECT id FROM history ORDER BY fired_ms DESC LIMIT 500)"
        )
    }

    fun allHistory(limit: Int = 500): List<RustCore.HistoryEvent> {
        val result = mutableListOf<RustCore.HistoryEvent>()
        readableDatabase.query(
            "history", null, null, null, null, null, "fired_ms DESC", limit.toString()
        ).use { c ->
            while (c.moveToNext()) {
                result.add(
                    RustCore.HistoryEvent(
                        id = c.getLong(c.getColumnIndexOrThrow("id")),
                        alarmId = c.getLong(c.getColumnIndexOrThrow("alarm_id")),
                        scheduledMs = c.getLong(c.getColumnIndexOrThrow("scheduled_ms")),
                        firedMs = c.getLong(c.getColumnIndexOrThrow("fired_ms")),
                        action = c.getInt(c.getColumnIndexOrThrow("action")),
                        snoozeCount = c.getInt(c.getColumnIndexOrThrow("snooze_count")),
                        label = c.getString(c.getColumnIndexOrThrow("label")) ?: ""
                    )
                )
            }
        }
        return result
    }

    /** Substitui alarmes e histórico (importação de backup confirmada). */
    fun replaceAll(alarms: List<RustCore.Alarm>, history: List<RustCore.HistoryEvent>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("alarms", null, null)
            db.delete("history", null, null)
            for (a in alarms) {
                val values = alarmValues(a)
                if (a.id > 0) values.put("id", a.id)
                db.insert("alarms", null, values)
            }
            for (e in history) {
                val values = ContentValues().apply {
                    if (e.id > 0) put("id", e.id)
                    put("alarm_id", e.alarmId)
                    put("scheduled_ms", e.scheduledMs)
                    put("fired_ms", e.firedMs)
                    put("action", e.action)
                    put("snooze_count", e.snoozeCount)
                    put("label", e.label)
                }
                db.insert("history", null, values)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    companion object {
        @Volatile
        private var instance: Db? = null

        fun get(context: Context): Db =
            instance ?: synchronized(this) {
                instance ?: Db(context.applicationContext).also { instance = it }
            }
    }
}
