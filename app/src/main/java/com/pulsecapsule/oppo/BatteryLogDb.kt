package com.pulsecapsule.oppo

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicInteger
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

    private val insertCounter = AtomicInteger(0)

    override fun onCreate(db: SQLiteDatabase) {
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
            CREATE TABLE IF NOT EXISTS charge_sessions (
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
        """)
        db.execSQL("""
            CREATE TABLE IF NOT EXISTS remote_events (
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
        db.beginTransaction()
        try {
            if (oldVersion < 5) {
                db.execSQL("CREATE TABLE IF NOT EXISTS remote_summary (id INTEGER PRIMARY KEY, device_name TEXT NOT NULL, last_sync_ts INTEGER NOT NULL, level INTEGER NOT NULL, is_charging INTEGER NOT NULL, temp_tenths INTEGER NOT NULL, voltage_mv INTEGER NOT NULL, current_ma INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS remote_events (id INTEGER PRIMARY KEY AUTOINCREMENT, ts INTEGER NOT NULL, level INTEGER NOT NULL, is_charging INTEGER NOT NULL, temp_tenths INTEGER NOT NULL, voltage_mv INTEGER NOT NULL, current_ma INTEGER NOT NULL)")
                ensureColumn(db, "charge_sessions", "avg_watt_tenths", "INTEGER NOT NULL DEFAULT 0")
                ensureColumn(db, "charge_sessions", "plug_type", "TEXT NOT NULL DEFAULT ''")
                ensureColumn(db, "battery_events", "voltage_mv", "INTEGER NOT NULL DEFAULT 0")
                ensureColumn(db, "battery_events", "current_ma", "INTEGER NOT NULL DEFAULT 0")
            }
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_battery_events_ts ON battery_events(ts)")
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    private fun tableExists(db: SQLiteDatabase, table: String): Boolean {
        db.rawQuery(
            "SELECT name FROM sqlite_master WHERE type='table' AND name=?",
            arrayOf(table)
        ).use { c ->
            return c.moveToFirst()
        }
    }

    private fun ensureColumn(db: SQLiteDatabase, table: String, column: String, definition: String) {
        if (!tableExists(db, table)) return
        val cols = mutableSetOf<String>()
        db.rawQuery("PRAGMA table_info($table)", null).use { c ->
            val nameIdx = c.getColumnIndex("name")
            while (c.moveToNext()) {
                if (nameIdx >= 0) cols.add(c.getString(nameIdx))
            }
        }
        if (!cols.contains(column)) {
            db.execSQL("ALTER TABLE $table ADD COLUMN $column $definition")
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
        val rowId = writableDatabase.insert("battery_events", null, cv)
        if (rowId > 0L && insertCounter.incrementAndGet() % 50 == 0) pruneOldRecordsLocked()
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
        } catch (e: Exception) {
            AppLog.w("BatteryLogDb", "Eski kayıt temizleme hatası", e)
        }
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

        // Batarya tarafı Termal & Güç Dengesi İndeksi (priz/kablo kaybını değil, sadece cihaz içi W ve °C dengesini yansıtır)
        val tempPenalty = ((peakTempTenths - 340).coerceAtLeast(0) / 3).coerceAtMost(35)
        val measuredWatt = if (isChargingNow) currentWatt else avgSessionWatt
        val wattBonus = (measuredWatt * 2.0).toInt().coerceIn(0, 25)
        val hasThermalBase = isChargingNow || sessions.isNotEmpty()
        val score = if (hasThermalBase) (75 + wattBonus - tempPenalty).coerceIn(30, 100) else 0
        val label = when {
            !isChargingNow && sessions.isEmpty() -> "Şarjda Değil"
            !isChargingNow -> "Son Şarj: ${String.format("%.1f", avgSessionWatt)}W"
            score >= 86 -> "Serin & Hızlı"
            score >= 68 -> "Dengeli"
            else -> "Isınma Eğilimi"
        }

        val insight = when {
            sessions.isEmpty() -> "Alışkanlık analizi için ilk birkaç şarj döngüsü kaydediliyor."
            peakTempC >= 41.0 -> "Son kayıtlarda sıcaklık ${String.format("%.1f", peakTempC)}°C'ye çıktı; şarjda ağır kullanımdan kaçının."
            avgSessionWatt >= 14.0 -> "Ortalama ${String.format("%.1f", avgSessionWatt)}W hızlı dolum alışkanlığı sağlıklı görünüyor."
            else -> "Son ${sessions.size} şarj oturumu stabil (${String.format("%.1f", avgSessionWatt)}W ort.)."
        }

        // Gerçek kesintisiz (ardışık) örneklere dayalı kalan/dolum tahmini; yeterli veri yoksa uydurma sabit kullanmaz
        val estText = if (isChargingNow) {
            val chgBlock = events.takeWhile { it.isCharging }
            val liveRate = if (chgBlock.size >= 2) {
                val oldest = chgBlock.last()
                val newest = chgBlock.first()
                val hrs = (newest.timestamp - oldest.timestamp) / 3_600_000.0
                val gained = newest.level - oldest.level
                if (hrs >= 0.05 && gained >= 1) (gained / hrs).coerceIn(2.0, 180.0) else null
            } else null

            val ratePerHour = liveRate ?: sessions.firstOrNull()?.let { s ->
                val hrs = (s.endTs - s.startTs) / 3_600_000.0
                val gained = s.endLevel - s.startLevel
                if (hrs >= 0.05 && gained >= 1) (gained / hrs).coerceIn(2.0, 180.0) else null
            }

            if (ratePerHour != null) {
                val mins = (((100 - currentPct).coerceAtLeast(0) / ratePerHour) * 60).toInt()
                "Tam şarja tahmini: ~$mins dk"
            } else {
                "Şarj hızı ölçülüyor..."
            }
        } else {
            val disBlock = events.takeWhile { !it.isCharging }
            val drainPerHour = if (disBlock.size >= 2) {
                val oldest = disBlock.last()
                val newest = disBlock.first()
                val hrs = (newest.timestamp - oldest.timestamp) / 3_600_000.0
                val dropped = oldest.level - newest.level
                if (hrs >= (10.0 / 60.0) && dropped >= 1) (dropped / hrs).coerceIn(1.0, 60.0) else null
            } else null

            if (drainPerHour != null) {
                val hrsLeft = currentPct / drainPerHour
                val h = hrsLeft.toInt()
                val m = ((hrsLeft - h) * 60).toInt()
                "Tahmini kalan kullanım: ~${h} sa ${m} dk"
            } else {
                "Kullanım tahmini için veri toplanıyor"
            }
        }

        return BatteryHealthReport(score, label, avgSessionWatt, peakTempC, insight, estText)
    }

    suspend fun recentEventsAsync(limit: Int = 120): List<BatteryEventRow> = withContext(Dispatchers.IO) {
        getRecentEvents(limit)
    }

    suspend fun recentSessionsAsync(limit: Int = 60): List<ChargeSessionRow> = withContext(Dispatchers.IO) {
        getRecentSessions(limit)
    }

    suspend fun saveRemoteSnapshotAsync(summary: RemoteDeviceSummary, events: List<BatteryEventRow>) = withContext(Dispatchers.IO) {
        saveRemoteSnapshot(summary, events)
    }

    suspend fun remoteSummaryAsync(): RemoteDeviceSummary? = withContext(Dispatchers.IO) {
        getRemoteSummary()
    }

    suspend fun remoteEventsAsync(limit: Int = 80): List<BatteryEventRow> = withContext(Dispatchers.IO) {
        getRemoteEvents(limit)
    }

    suspend fun buildHealthReportAsync(currentPct: Int, isChargingNow: Boolean, currentTempTenths: Int, currentWatt: Double): BatteryHealthReport =
        withContext(Dispatchers.IO) {
            buildHealthReport(currentPct, isChargingNow, currentTempTenths, currentWatt)
        }

    @Synchronized
    fun clearLocal() {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("battery_events", null, null)
            db.delete("charge_sessions", null, null)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    @Synchronized
    fun clearRemote() {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("remote_summary", null, null)
            db.delete("remote_events", null, null)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    @Synchronized
    fun clearAll() {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("battery_events", null, null)
            db.delete("charge_sessions", null, null)
            db.delete("remote_summary", null, null)
            db.delete("remote_events", null, null)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }
}
