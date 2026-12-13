package com.pulsecapsule.oppo

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import kotlin.math.abs

data class BatteryEventRow(
    val timestamp: Long,
    val level: Int,
    val isCharging: Boolean,
    val tempTenths: Int,
    val voltageMv: Int,
    val currentMa: Int
)

data class ChargeSessionRow(
    val startTs: Long,
    val endTs: Long,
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

data class BatteryHealthReport(
    val efficiencyScore: Int,
    val efficiencyLabel: String,
    val avgChargeWatt: Double,
    val peakTempC: Double,
    val habitInsight: String,
    val estTimeText: String
)

class BatteryLogDb(context: Context) : SQLiteOpenHelper(context.applicationContext, "pulse_battery_v3.db", null, 5) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("""
            CREATE TABLE battery_events (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                ts INTEGER NOT NULL,
                level INTEGER NOT NULL,
                is_charging INTEGER NOT NULL,
                temp_tenths INTEGER NOT NULL,
                voltage_mv INTEGER NOT NULL,
                current_ma INTEGER NOT NULL
            )
        """)
        db.execSQL("""
            CREATE TABLE charge_sessions (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                start_ts INTEGER NOT NULL,
                end_ts INTEGER NOT NULL,
                start_level INTEGER NOT NULL,
                end_level INTEGER NOT NULL,
                max_temp INTEGER NOT NULL,
                plug_type TEXT NOT NULL,
                avg_watt_tenths INTEGER NOT NULL
            )
        """)
        db.execSQL("""
            CREATE TABLE remote_summary (
                id INTEGER PRIMARY KEY,
                device_name TEXT NOT NULL,
                last_sync_ts INTEGER NOT NULL,
                level INTEGER NOT NULL,
                is_charging INTEGER NOT NULL,
                temp_tenths INTEGER NOT NULL,
                voltage_mv INTEGER NOT NULL,
                current_ma INTEGER NOT NULL
            )
        """)
        db.execSQL("""
            CREATE TABLE remote_events (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                ts INTEGER NOT NULL,
                level INTEGER NOT NULL,
                is_charging INTEGER NOT NULL,
                temp_tenths INTEGER NOT NULL,
                voltage_mv INTEGER NOT NULL,
                current_ma INTEGER NOT NULL
            )
        """)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 5) {
            db.execSQL("DROP TABLE IF EXISTS charge_sessions")
            db.execSQL("DROP TABLE IF EXISTS remote_summary")
            db.execSQL("DROP TABLE IF EXISTS remote_events")
            db.execSQL("""
                CREATE TABLE IF NOT EXISTS battery_events (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    ts INTEGER NOT NULL,
                    level INTEGER NOT NULL,
                    is_charging INTEGER NOT NULL,
                    temp_tenths INTEGER NOT NULL,
                    voltage_mv INTEGER NOT NULL,
                    current_ma INTEGER NOT NULL
                )
            """)
            db.execSQL("""
                CREATE TABLE charge_sessions (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    start_ts INTEGER NOT NULL,
                    end_ts INTEGER NOT NULL,
                    start_level INTEGER NOT NULL,
                    end_level INTEGER NOT NULL,
                    max_temp INTEGER NOT NULL,
                    plug_type TEXT NOT NULL,
                    avg_watt_tenths INTEGER NOT NULL
                )
            """)
            db.execSQL("""
                CREATE TABLE remote_summary (
                    id INTEGER PRIMARY KEY,
                    device_name TEXT NOT NULL,
                    last_sync_ts INTEGER NOT NULL,
                    level INTEGER NOT NULL,
                    is_charging INTEGER NOT NULL,
                    temp_tenths INTEGER NOT NULL,
                    voltage_mv INTEGER NOT NULL,
                    current_ma INTEGER NOT NULL
                )
            """)
            db.execSQL("""
                CREATE TABLE remote_events (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    ts INTEGER NOT NULL,
                    level INTEGER NOT NULL,
                    is_charging INTEGER NOT NULL,
                    temp_tenths INTEGER NOT NULL,
                    voltage_mv INTEGER NOT NULL,
                    current_ma INTEGER NOT NULL
                )
            """)
        }
    }

    @Synchronized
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
        pruneOldRecordsLocked()
    }

    @Synchronized
    fun insertSession(startTs: Long, endTs: Long, startLvl: Int, endLvl: Int, maxTemp: Int, plugType: String, avgWattTenths: Int) {
        if (endTs - startTs < 20_000L) return
        val cv = ContentValues().apply {
            put("start_ts", startTs)
            put("end_ts", endTs)
            put("start_level", startLvl)
            put("end_level", endLvl)
            put("max_temp", maxTemp)
            put("plug_type", plugType)
            put("avg_watt_tenths", avgWattTenths)
        }
        writableDatabase.insert("charge_sessions", null, cv)
    }

    @Synchronized
    private fun pruneOldRecordsLocked() {
        try {
            val cutoff = System.currentTimeMillis() - 30L * 24L * 3600L * 1000L
            writableDatabase.delete("battery_events", "ts < ?", arrayOf(cutoff.toString()))
            writableDatabase.execSQL(
                "DELETE FROM battery_events WHERE id NOT IN (SELECT id FROM battery_events ORDER BY ts DESC LIMIT 5000)"
            )
        } catch (_: Exception) {}
    }

    @Synchronized
    fun getRecentEvents(limit: Int = 120): List<BatteryEventRow> {
        val out = mutableListOf<BatteryEventRow>()
        val cur = readableDatabase.rawQuery(
            "SELECT ts, level, is_charging, temp_tenths, voltage_mv, current_ma FROM battery_events ORDER BY ts DESC LIMIT ?",
            arrayOf(limit.toString())
        )
        cur.use {
            while (it.moveToNext()) {
                out.add(BatteryEventRow(it.getLong(0), it.getInt(1), it.getInt(2) == 1, it.getInt(3), it.getInt(4), it.getInt(5)))
            }
        }
        return out
    }

    @Synchronized
    fun getRecentSessions(limit: Int = 60): List<ChargeSessionRow> {
        val out = mutableListOf<ChargeSessionRow>()
        val cur = readableDatabase.rawQuery(
            "SELECT start_ts, end_ts, start_level, end_level, max_temp, plug_type, avg_watt_tenths FROM charge_sessions ORDER BY start_ts DESC LIMIT ?",
            arrayOf(limit.toString())
        )
        cur.use {
            while (it.moveToNext()) {
                out.add(ChargeSessionRow(it.getLong(0), it.getLong(1), it.getInt(2), it.getInt(3), it.getInt(4), it.getString(5), it.getInt(6)))
            }
        }
        return out
    }

    @Synchronized
    fun saveRemoteSnapshot(summary: RemoteDeviceSummary, events: List<BatteryEventRow>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("remote_summary", null, null)
            val sv = ContentValues().apply {
                put("id", 1)
                put("device_name", summary.deviceName)
                put("last_sync_ts", summary.lastSyncTs)
                put("level", summary.level)
                put("is_charging", if (summary.isCharging) 1 else 0)
                put("temp_tenths", summary.tempTenths)
                put("voltage_mv", summary.voltageMv)
                put("current_ma", summary.currentMa)
            }
            db.insert("remote_summary", null, sv)

            db.delete("remote_events", null, null)
            for (e in events.take(120)) {
                val ev = ContentValues().apply {
                    put("ts", e.timestamp)
                    put("level", e.level)
                    put("is_charging", if (e.isCharging) 1 else 0)
                    put("temp_tenths", e.tempTenths)
                    put("voltage_mv", e.voltageMv)
                    put("current_ma", e.currentMa)
                }
                db.insert("remote_events", null, ev)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    @Synchronized
    fun getRemoteSummary(): RemoteDeviceSummary? {
        val cur = readableDatabase.rawQuery(
            "SELECT device_name, last_sync_ts, level, is_charging, temp_tenths, voltage_mv, current_ma FROM remote_summary WHERE id = 1",
            null
        )
        cur.use {
            if (it.moveToFirst()) {
                return RemoteDeviceSummary(it.getString(0), it.getLong(1), it.getInt(2), it.getInt(3) == 1, it.getInt(4), it.getInt(5), it.getInt(6))
            }
        }
        return null
    }

    @Synchronized
    fun getRemoteEvents(limit: Int = 80): List<BatteryEventRow> {
        val out = mutableListOf<BatteryEventRow>()
        val cur = readableDatabase.rawQuery(
            "SELECT ts, level, is_charging, temp_tenths, voltage_mv, current_ma FROM remote_events ORDER BY ts DESC LIMIT ?",
            arrayOf(limit.toString())
        )
        cur.use {
            while (it.moveToNext()) {
                out.add(BatteryEventRow(it.getLong(0), it.getInt(1), it.getInt(2) == 1, it.getInt(3), it.getInt(4), it.getInt(5)))
            }
        }
        return out
    }

    fun buildHealthReport(currentPct: Int, isChargingNow: Boolean, currentTempTenths: Int, currentWatt: Double): BatteryHealthReport {
        val events = getRecentEvents(160)
        val sessions = getRecentSessions(25)

        val peakTempTenths = maxOf(currentTempTenths, events.maxOfOrNull { it.tempTenths } ?: currentTempTenths)
        val peakTempC = peakTempTenths / 10.0

        val avgSessionWatt = if (sessions.isNotEmpty()) {
            sessions.map { it.avgWattTenths / 10.0 }.average()
        } else currentWatt

        // Adaptör & Kablo Verimlilik Skoru (0-100)
        val tempPenalty = ((peakTempTenths - 340).coerceAtLeast(0) / 3).coerceAtMost(35)
        val wattBonus = if (isChargingNow) (currentWatt * 2.2).toInt().coerceIn(0, 28) else (avgSessionWatt * 1.8).toInt().coerceIn(0, 22)
        val score = (75 + wattBonus - tempPenalty).coerceIn(30, 100)
        val label = when {
            score >= 86 -> "Mükemmel • Soğuk & Verimli"
            score >= 68 -> "İyi • Dengeli"
            else -> "Zayıf / Isınıyor"
        }

        val insight = when {
            sessions.isEmpty() -> "Alışkanlık analizi için ilk birkaç şarj döngüsü kaydediliyor."
            peakTempC >= 41.0 -> "Son kayıtlarda sıcaklık ${String.format("%.1f", peakTempC)}°C'ye çıktı; şarjda ağır kullanımdan kaçının."
            avgSessionWatt >= 14.0 -> "Ortalama ${String.format("%.1f", avgSessionWatt)}W hızlı dolum alışkanlığı sağlıklı görünüyor."
            else -> "Son ${sessions.size} şarj oturumu stabil (${String.format("%.1f", avgSessionWatt)}W ort.)."
        }

        // Tahmini kalan / dolum süresi
        val estText = if (isChargingNow) {
            val ratePerHour = if (sessions.isNotEmpty()) {
                val s = sessions.first()
                val hrs = ((s.endTs - s.startTs) / 3_600_000.0).coerceAtLeast(0.05)
                ((s.endLevel - s.startLevel) / hrs).coerceIn(18.0, 95.0)
            } else 42.0
            val mins = (((100 - currentPct).coerceAtLeast(0) / ratePerHour) * 60).toInt()
            "Tam şarja tahmini: ~$mins dk"
        } else {
            val disEvents = events.filter { !it.isCharging }
            val drainPerHour = if (disEvents.size >= 4) {
                val first = disEvents.last()
                val last = disEvents.first()
                val hrs = ((last.timestamp - first.timestamp) / 3_600_000.0).coerceAtLeast(0.2)
                (abs(first.level - last.level) / hrs).coerceIn(4.0, 25.0)
            } else 10.5
            val hrsLeft = currentPct / drainPerHour
            val h = hrsLeft.toInt()
            val m = ((hrsLeft - h) * 60).toInt()
            "Tahmini kalan kullanım: ~${h} sa ${m} dk"
        }

        return BatteryHealthReport(score, label, avgSessionWatt, peakTempC, insight, estText)
    }

    @Synchronized
    fun clearAll() {
        writableDatabase.delete("battery_events", null, null)
        writableDatabase.delete("charge_sessions", null, null)
    }
}
