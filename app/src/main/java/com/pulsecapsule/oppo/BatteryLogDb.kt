package com.pulsecapsule.oppo

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class BatteryEventRow(
    val timestamp: Long,
    val level: Int,
    val isCharging: Boolean,
    val tempTenths: Int,
    val voltageMv: Int,
    val currentMa: Int
)

data class ChargeSessionRow(
    val startTime: Long,
    val endTime: Long,
    val startLevel: Int,
    val endLevel: Int,
    val maxTempTenths: Int,
    val plugType: String,
    val avgWattTenths: Int
)

data class RemoteDeviceSummary(
    val deviceName: String,
    val lastSyncTs: Long,
    val level: Int,
    val isCharging: Boolean,
    val tempTenths: Int,
    val voltageMv: Int,
    val currentMa: Int
)

class BatteryLogDb(context: Context) : SQLiteOpenHelper(context, "pulsecapsule_stats.db", null, 3) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE battery_events (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                ts INTEGER NOT NULL,
                level INTEGER NOT NULL,
                is_charging INTEGER NOT NULL,
                temp_tenths INTEGER NOT NULL,
                voltage_mv INTEGER NOT NULL,
                current_ma INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_be_ts ON battery_events(ts)")

        db.execSQL(
            """
            CREATE TABLE charge_sessions (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                start_ts INTEGER NOT NULL,
                end_ts INTEGER NOT NULL,
                start_level INTEGER NOT NULL,
                end_level INTEGER NOT NULL,
                max_temp_tenths INTEGER NOT NULL,
                plug_type TEXT NOT NULL,
                avg_watt_tenths INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )

        createRemoteTables(db)
    }

    private fun createRemoteTables(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS remote_summary (
                id INTEGER PRIMARY KEY,
                device_name TEXT NOT NULL,
                last_sync_ts INTEGER NOT NULL,
                level INTEGER NOT NULL,
                is_charging INTEGER NOT NULL,
                temp_tenths INTEGER NOT NULL,
                voltage_mv INTEGER NOT NULL,
                current_ma INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS remote_events (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                ts INTEGER NOT NULL,
                level INTEGER NOT NULL,
                is_charging INTEGER NOT NULL,
                temp_tenths INTEGER NOT NULL,
                voltage_mv INTEGER NOT NULL,
                current_ma INTEGER NOT NULL
            )
            """.trimIndent()
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            try { db.execSQL("ALTER TABLE charge_sessions ADD COLUMN avg_watt_tenths INTEGER NOT NULL DEFAULT 0") } catch (_: Exception) {}
        }
        if (oldVersion < 3) {
            createRemoteTables(db)
        }
    }

    fun insertEvent(level: Int, isCharging: Boolean, tempTenths: Int, voltageMv: Int, currentMa: Int) {
        val cv = ContentValues().apply {
            put("ts", System.currentTimeMillis())
            put("level", level)
            put("is_charging", if (isCharging) 1 else 0)
            put("temp_tenths", tempTenths)
            put("voltage_mv", voltageMv)
            put("current_ma", currentMa)
        }
        writableDatabase.insert("battery_events", null, cv)
    }

    fun insertSession(
        startTs: Long,
        endTs: Long,
        startLevel: Int,
        endLevel: Int,
        maxTempTenths: Int,
        plugType: String,
        avgWattTenths: Int
    ) {
        val cv = ContentValues().apply {
            put("start_ts", startTs)
            put("end_ts", endTs)
            put("start_level", startLevel)
            put("end_level", endLevel)
            put("max_temp_tenths", maxTempTenths)
            put("plug_type", plugType)
            put("avg_watt_tenths", avgWattTenths)
        }
        writableDatabase.insert("charge_sessions", null, cv)
    }

    fun saveRemoteSnapshot(summary: RemoteDeviceSummary, events: List<BatteryEventRow>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("remote_summary", null, null)
            val cv = ContentValues().apply {
                put("id", 1)
                put("device_name", summary.deviceName)
                put("last_sync_ts", summary.lastSyncTs)
                put("level", summary.level)
                put("is_charging", if (summary.isCharging) 1 else 0)
                put("temp_tenths", summary.tempTenths)
                put("voltage_mv", summary.voltageMv)
                put("current_ma", summary.currentMa)
            }
            db.insert("remote_summary", null, cv)

            db.delete("remote_events", null, null)
            for (e in events) {
                val ecv = ContentValues().apply {
                    put("ts", e.timestamp)
                    put("level", e.level)
                    put("is_charging", if (e.isCharging) 1 else 0)
                    put("temp_tenths", e.tempTenths)
                    put("voltage_mv", e.voltageMv)
                    put("current_ma", e.currentMa)
                }
                db.insert("remote_events", null, ecv)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun getRemoteSummary(): RemoteDeviceSummary? {
        readableDatabase.rawQuery(
            "SELECT device_name, last_sync_ts, level, is_charging, temp_tenths, voltage_mv, current_ma FROM remote_summary LIMIT 1",
            null
        ).use { c ->
            if (!c.moveToFirst()) return null
            return RemoteDeviceSummary(
                deviceName = c.getString(0),
                lastSyncTs = c.getLong(1),
                level = c.getInt(2),
                isCharging = c.getInt(3) == 1,
                tempTenths = c.getInt(4),
                voltageMv = c.getInt(5),
                currentMa = c.getInt(6)
            )
        }
    }

    fun getRemoteEvents(limit: Int = 120): List<BatteryEventRow> {
        val list = mutableListOf<BatteryEventRow>()
        readableDatabase.rawQuery(
            "SELECT ts, level, is_charging, temp_tenths, voltage_mv, current_ma FROM remote_events ORDER BY ts DESC LIMIT ?",
            arrayOf(limit.toString())
        ).use { c ->
            while (c.moveToNext()) {
                list.add(
                    BatteryEventRow(
                        timestamp = c.getLong(0),
                        level = c.getInt(1),
                        isCharging = c.getInt(2) == 1,
                        tempTenths = c.getInt(3),
                        voltageMv = c.getInt(4),
                        currentMa = c.getInt(5)
                    )
                )
            }
        }
        return list
    }

    fun clearAllStats() {
        writableDatabase.delete("battery_events", null, null)
        writableDatabase.delete("charge_sessions", null, null)
    }

    fun getEventCount(): Int {
        readableDatabase.rawQuery("SELECT COUNT(*) FROM battery_events", null).use { c ->
            return if (c.moveToFirst()) c.getInt(0) else 0
        }
    }

    fun getLastChargeEndTime(): Long {
        readableDatabase.rawQuery("SELECT end_ts FROM charge_sessions ORDER BY end_ts DESC LIMIT 1", null).use { c ->
            return if (c.moveToFirst()) c.getLong(0) else 0L
        }
    }

    fun getPeakChargeWattTenths(): Int {
        readableDatabase.rawQuery(
            "SELECT MAX(CAST((voltage_mv * ABS(current_ma)) / 100000 AS INTEGER)) FROM battery_events WHERE is_charging = 1",
            null
        ).use { c ->
            return if (c.moveToFirst()) c.getInt(0) else 0
        }
    }

    fun getRecentEvents(limit: Int = 200): List<BatteryEventRow> {
        val list = mutableListOf<BatteryEventRow>()
        readableDatabase.rawQuery(
            "SELECT ts, level, is_charging, temp_tenths, voltage_mv, current_ma FROM battery_events ORDER BY ts DESC LIMIT ?",
            arrayOf(limit.toString())
        ).use { c ->
            while (c.moveToNext()) {
                list.add(
                    BatteryEventRow(
                        timestamp = c.getLong(0),
                        level = c.getInt(1),
                        isCharging = c.getInt(2) == 1,
                        tempTenths = c.getInt(3),
                        voltageMv = c.getInt(4),
                        currentMa = c.getInt(5)
                    )
                )
            }
        }
        return list
    }

    fun getRecentSessions(limit: Int = 60): List<ChargeSessionRow> {
        val list = mutableListOf<ChargeSessionRow>()
        readableDatabase.rawQuery(
            "SELECT start_ts, end_ts, start_level, end_level, max_temp_tenths, plug_type, avg_watt_tenths FROM charge_sessions ORDER BY start_ts DESC LIMIT ?",
            arrayOf(limit.toString())
        ).use { c ->
            while (c.moveToNext()) {
                list.add(
                    ChargeSessionRow(
                        startTime = c.getLong(0),
                        endTime = c.getLong(1),
                        startLevel = c.getInt(2),
                        endLevel = c.getInt(3),
                        maxTempTenths = c.getInt(4),
                        plugType = c.getString(5),
                        avgWattTenths = c.getInt(6)
                    )
                )
            }
        }
        return list
    }

    fun exportCsvString(): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault())
        val sb = StringBuilder("Tarih,Yuzde,SarjDurumu,Sicaklik_C,Voltaj_mV,Akim_mA\n")
        for (row in getRecentEvents(2000)) {
            val d = sdf.format(Date(row.timestamp))
            val st = if (row.isCharging) "Sarj" else "Desarj"
            val temp = String.format(Locale.US, "%.1f", row.tempTenths / 10f)
            sb.append("$d,${row.level},$st,$temp,${row.voltageMv},${row.currentMa}\n")
        }
        return sb.toString()
    }
}
