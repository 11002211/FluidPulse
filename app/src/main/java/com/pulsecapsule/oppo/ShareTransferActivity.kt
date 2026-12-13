package com.pulsecapsule.oppo

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity

class ShareTransferActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val act = intent?.action
        if (act == Intent.ACTION_SEND) {
            val text = intent.getStringExtra(Intent.EXTRA_TEXT)
            val streamUri: Uri? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(Intent.EXTRA_STREAM)
            }

            if (streamUri != null) {
                Toast.makeText(this, "Wi-Fi ile diğer cihaza gönderiliyor...", Toast.LENGTH_SHORT).show()
                LanTransfer.sendUriFile(this, streamUri) { _, msg ->
                    runOnUiThread {
                        Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
                        finish()
                    }
                }
            } else if (!text.isNullOrEmpty()) {
                LanTransfer.sendClipboard(this, text) { _, msg ->
                    runOnUiThread {
                        Toast.makeText(this, "Pano/Link: $msg", Toast.LENGTH_SHORT).show()
                        finish()
                    }
                }
            } else {
                finish()
            }
        } else {
            finish()
        }
    }
}
