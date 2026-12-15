package com.pulsecapsule.oppo

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity

class ShareTransferActivity : AppCompatActivity() {

    companion object {
        private const val MAX_SHARE_FILE_BYTES = 100L * 1024L * 1024L
        private const val MAX_SHARE_TEXT_CHARS = 65_536
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val act = intent?.action
        if (act != Intent.ACTION_SEND) {
            finish()
            return
        }

        val text = intent.getStringExtra(Intent.EXTRA_TEXT)
        val streamUri: Uri? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(Intent.EXTRA_STREAM)
        }

        if (streamUri != null) {
            val validationError = validateIncomingUri(streamUri)
            if (validationError != null) {
                AppLog.w("ShareTransfer", "Geçersiz paylaşım URI reddedildi: $validationError")
                Toast.makeText(this, validationError, Toast.LENGTH_LONG).show()
                finish()
                return
            }
            Toast.makeText(this, "Wi-Fi ile diğer cihaza gönderiliyor...", Toast.LENGTH_SHORT).show()
            LanTransfer.sendUriFile(this, streamUri) { _, msg ->
                runOnUiThread {
                    Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
                    finish()
                }
            }
        } else if (!text.isNullOrEmpty()) {
            if (text.length > MAX_SHARE_TEXT_CHARS) {
                Toast.makeText(this, "Metin sınırı aşıldı (en fazla 64 KB)", Toast.LENGTH_SHORT).show()
                finish()
                return
            }
            LanTransfer.sendClipboard(this, text) { _, msg ->
                runOnUiThread {
                    Toast.makeText(this, "Pano/Link: $msg", Toast.LENGTH_SHORT).show()
                    finish()
                }
            }
        } else {
            finish()
        }
    }

    private fun validateIncomingUri(uri: Uri): String? {
        val scheme = uri.scheme?.lowercase()
        if (scheme != "content" && scheme != "file") {
            return "Desteklenmeyen URI şeması"
        }
        val sizeBytes = try {
            contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
                val idx = c.getColumnIndex(OpenableColumns.SIZE)
                if (idx >= 0 && c.moveToFirst() && !c.isNull(idx)) c.getLong(idx) else -1L
            } ?: -1L
        } catch (_: Exception) {
            -1L
        }
        if (sizeBytes > MAX_SHARE_FILE_BYTES) {
            return "Dosya 100 MB sınırını aşıyor"
        }
        val canOpen = try {
            contentResolver.openInputStream(uri)?.use { true } ?: false
        } catch (_: Exception) {
            false
        }
        if (!canOpen) {
            return "Paylaşılan dosyaya erişilemedi"
        }
        return null
    }
}
