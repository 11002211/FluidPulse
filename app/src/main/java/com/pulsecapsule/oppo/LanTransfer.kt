package com.pulsecapsule.oppo

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.net.InetSocketAddress
import java.net.Socket

object LanTransfer {

    private fun resolveIp(ctx: Context): String? {
        return LocalLanSync.lastPeerIp ?: LocalLanSync.findPeer(ctx)?.first
    }

    fun sendCommand(ctx: Context, payload: JSONObject, onDone: ((Boolean, String) -> Unit)? = null) {
        Thread({
            try {
                val ip = resolveIp(ctx)
                if (ip == null) {
                    onDone?.invoke(false, "Diğer cihaz aynı Wi-Fi'da bulunamadı.")
                    return@Thread
                }
                val t0 = System.currentTimeMillis()
                val resp = Socket().use { tcp ->
                    tcp.connect(InetSocketAddress(ip, LocalLanSync.TCP_PORT), 2500)
                    tcp.soTimeout = 5000
                    val dos = DataOutputStream(BufferedOutputStream(tcp.getOutputStream()))
                    val dis = DataInputStream(BufferedInputStream(tcp.getInputStream()))
                    val signed = LocalLanSync.signRequest(ctx, payload)
                    dos.writeUTF(signed.toString())
                    dos.flush()
                    dis.readUTF()
                }
                val rtt = (System.currentTimeMillis() - t0).coerceAtLeast(1L)
                val ok = resp == "OK" || resp.startsWith("SAVED:")
                onDone?.invoke(ok, "$resp (${rtt} ms)")
            } catch (e: Exception) {
                onDone?.invoke(false, "Aktarım hatası: ${e.message ?: "Bağlantı yok"}")
            }
        }, "PulseCmdSender").start()
    }

    fun sendClipboard(ctx: Context, text: String, onDone: (Boolean, String) -> Unit) {
        sendCommand(ctx, JSONObject().put("cmd", "CLIPBOARD").put("text", text), onDone)
    }

    fun sendRing(ctx: Context, onDone: (Boolean, String) -> Unit) {
        sendCommand(ctx, JSONObject().put("cmd", "RING"), onDone)
    }

    fun sendRemoteMedia(ctx: Context, keyCode: Int, onDone: (Boolean, String) -> Unit) {
        sendCommand(ctx, JSONObject().put("cmd", "MEDIA_CMD").put("keyCode", keyCode), onDone)
    }

    fun pingPeer(ctx: Context, onDone: (Boolean, String) -> Unit) {
        sendCommand(ctx, JSONObject().put("cmd", "PING")) { ok, msg ->
            if (ok) onDone(true, "✅ Gecikme: ${msg.substringAfterLast("(").removeSuffix(")")}")
            else onDone(false, msg)
        }
    }

    fun notifyBatteryAlert(ctx: Context, text: String) {
        if (!CapsulePrefs.isLanSyncEnabled(ctx)) return
        sendCommand(ctx, JSONObject().put("cmd", "PEER_BATTERY_ALERT").put("text", text), null)
    }

    fun sendSelfApk(ctx: Context, onDone: (Boolean, String) -> Unit) {
        Thread({
            try {
                val apkFile = File(ctx.applicationInfo.sourceDir)
                val verName = try {
                    ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "5.1"
                } catch (_: Exception) {
                    "5.1"
                }
                sendFileStream(ctx, "Pulse_v${verName}.apk", apkFile.length(), FileInputStream(apkFile), onDone)
            } catch (e: Exception) {
                onDone(false, "APK okunamadı: ${e.message}")
            }
        }, "PulseApkSender").start()
    }

    fun sendUriFile(ctx: Context, uri: Uri, onDone: (Boolean, String) -> Unit) {
        Thread({
            try {
                var name = "paylasilan_dosya"
                var size = 0L
                ctx.contentResolver.query(uri, null, null, null, null)?.use { c ->
                    val nameIdx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = c.getColumnIndex(OpenableColumns.SIZE)
                    if (c.moveToFirst()) {
                        if (nameIdx >= 0) name = c.getString(nameIdx) ?: name
                        if (sizeIdx >= 0) size = c.getLong(sizeIdx)
                    }
                }
                val ins = ctx.contentResolver.openInputStream(uri) ?: throw IllegalStateException("Dosya açılamadı")
                var tempCache: File? = null
                try {
                    val streamToSend: java.io.InputStream
                    val exactSize: Long
                    if (size > 0L) {
                        exactSize = size
                        streamToSend = ins
                    } else {
                        tempCache = File.createTempFile("pulse_tx_", ".tmp", ctx.cacheDir)
                        var copied = 0L
                        ins.use { input ->
                            tempCache.outputStream().use { out ->
                                val buf = ByteArray(8192)
                                while (true) {
                                    val n = input.read(buf)
                                    if (n <= 0) break
                                    copied += n
                                    if (copied > 100L * 1024L * 1024L) throw IllegalStateException("100 MB sınırı aşıldı")
                                    out.write(buf, 0, n)
                                }
                            }
                        }
                        exactSize = copied
                        streamToSend = FileInputStream(tempCache)
                    }
                    sendFileStream(ctx, name, exactSize, streamToSend, onDone)
                } finally {
                    tempCache?.delete()
                }
            } catch (e: Exception) {
                onDone(false, "Dosya gönderilemedi: ${e.message}")
            }
        }, "PulseUriSender").start()
    }

    private fun sendFileStream(ctx: Context, fileName: String, size: Long, ins: java.io.InputStream, onDone: (Boolean, String) -> Unit) {
        try {
            val ip = resolveIp(ctx)
            if (ip == null) {
                ins.close()
                onDone(false, "Diğer cihaz aynı Wi-Fi'da bulunamadı.")
                return
            }
            if (size <= 0L || size > 100L * 1024L * 1024L) {
                ins.close()
                onDone(false, "Dosya boyutu geçersiz veya 100 MB sınırını aşıyor.")
                return
            }
            val resp = Socket().use { tcp ->
                tcp.connect(InetSocketAddress(ip, LocalLanSync.TCP_PORT), 3500)
                tcp.soTimeout = 10_000
                val dos = DataOutputStream(BufferedOutputStream(tcp.getOutputStream()))
                val dis = DataInputStream(BufferedInputStream(tcp.getInputStream()))
                val header = LocalLanSync.signRequest(
                    ctx,
                    JSONObject()
                        .put("cmd", "FILE_TRANSFER")
                        .put("fileName", fileName)
                        .put("size", size)
                )
                dos.writeUTF(header.toString())
                val buf = ByteArray(8192)
                ins.use { input ->
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        dos.write(buf, 0, n)
                    }
                }
                dos.flush()
                dis.readUTF()
            }
            val ok = resp == "OK" || resp.startsWith("SAVED:")
            if (ok) onDone(true, "✅ $fileName diğer cihaza gönderildi ($resp).")
            else onDone(false, "❌ Aktarım reddedildi: $resp")
        } catch (e: Exception) {
            onDone(false, "Aktarım hatası: ${e.message}")
        }
    }
}
