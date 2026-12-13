package com.pulsecapsule.oppo

import android.app.Application
import android.content.Intent
import android.util.Log

class PulseCapsuleApp : Application() {
    override fun onCreate() {
        super.onCreate()
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                val trace = Log.getStackTraceString(throwable)
                val i = Intent(this, CrashReportActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                    putExtra("trace", trace)
                }
                startActivity(i)
            } catch (_: Exception) {}
            prev?.uncaughtException(thread, throwable)
        }
    }
}
