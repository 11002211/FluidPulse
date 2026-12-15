package com.pulsecapsule.oppo

import android.util.Log
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object AppLog {
    private const val MAX_ENTRIES = 120
    private val lock = Any()
    private val ring = ArrayDeque<String>(MAX_ENTRIES)

    private val kvSecretRegex = Regex("(?i)(sig|nonce|pairkey|pair_key|token|secret)=([^\\s&,;]+)")
    private val uriQueryRegex = Regex("((?:content|file|https?)://[^\\s?]+)\\?[^\\s]+")
    private val otpPhraseRegex = Regex("(?i)(otp|kod|code|doğrulama|verification)([^0-9\\n]{0,14})(\\d{4,8})")

    fun redactSensitive(input: String): String {
        if (input.isEmpty()) return input
        var out = kvSecretRegex.replace(input) { mr -> "${mr.groupValues[1]}=[REDACTED]" }
        out = uriQueryRegex.replace(out) { mr -> "${mr.groupValues[1]}?[REDACTED]" }
        out = otpPhraseRegex.replace(out) { mr -> "${mr.groupValues[1]}${mr.groupValues[2]}[OTP-REDACTED]" }
        return out
    }

    fun w(tag: String, message: String, tr: Throwable? = null) {
        val safeMsg = redactSensitive(message)
        if (tr != null) Log.w("Pulse_$tag", safeMsg) else Log.w("Pulse_$tag", safeMsg)
        append("W", tag, safeMsg, tr)
    }

    fun e(tag: String, message: String, tr: Throwable? = null) {
        val safeMsg = redactSensitive(message)
        if (tr != null) Log.e("Pulse_$tag", safeMsg) else Log.e("Pulse_$tag", safeMsg)
        append("E", tag, safeMsg, tr)
    }

    private fun append(level: String, tag: String, safeMessage: String, tr: Throwable?) {
        val ts = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
        val errMsg = tr?.message?.let { redactSensitive(it) } ?: ""
        val err = tr?.let { " (${it.javaClass.simpleName}: $errMsg)" } ?: ""
        val line = "$ts [$level/$tag] $safeMessage$err"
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
