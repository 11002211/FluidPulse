package com.pulsecapsule.oppo

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity

class CrashReportActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val trace = (intent?.getStringExtra("trace") ?: "Hata detayı bulunamadı.").take(12000)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0E1116"))
            setPadding(36, 48, 36, 36)
        }
        val title = TextView(this).apply {
            text = "PulseCapsule Hata Yakalayıcı"
            setTextColor(Color.parseColor("#EF4444"))
            textSize = 18f
        }
        val btnCopy = Button(this).apply {
            text = "Hatayı Kopyala"
            setOnClickListener {
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("PulseCrash", trace))
                Toast.makeText(this@CrashReportActivity, "Hata kopyalandı!", Toast.LENGTH_SHORT).show()
            }
        }
        val scroll = ScrollView(this)
        val tvTrace = TextView(this).apply {
            text = trace
            setTextColor(Color.parseColor("#E2E8F0"))
            textSize = 11f
            setTextIsSelectable(true)
        }
        scroll.addView(tvTrace)
        root.addView(title)
        root.addView(btnCopy)
        root.addView(scroll)
        setContentView(root)
    }
}
