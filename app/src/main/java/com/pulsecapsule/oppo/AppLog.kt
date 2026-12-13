package com.pulsecapsule.oppo

import android.util.Log
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object AppLog {
    private const val MAX_ENTRIES = 120
    private val lock = Any()
    private val ring = ArrayDeque<String>(MAX_ENTRIES)

    fun w(tag: String, message: String, tr: Throwable? = null) {
        if (tr != null) Log.w("Pulse_$tag", message, tr) else Log.w("Pulse_$tag", message)
        append("W", tag, message, tr)
    }

    fun e(tag: String, message: String, tr: Throwable? = null) {
        if (tr != null) Log.e("Pulse_$tag", message, tr) else Log.e("Pulse_$tag", message)
        append("E", tag, message, tr)
    }

    private fun append(level: String, tag: String, message: String, tr: Throwable?) {
        val ts = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
        val err = tr?.let { " (${it.javaClass.simpleName}: ${it.message})" } ?: ""
        val line = "$ts [$level/$tag] $message$err"
        synchronized(lock) {
            if (ring.size >= MAX_ENTRIES) ring.removeFirst()
            ring.addLast(line)
        }
    }

    fun dumpRecent(): String {
        synchronized(lock) {
            return if (ring.isEmpty()) "Hata kaydı yok." else ring.joinToString("\n")
        }
    }
}
