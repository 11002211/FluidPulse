package com.pulsecapsule.oppo

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.media.RingtoneManager
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.KeyEvent
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket

object LocalLanSync {
    private const val UDP_PORT = 45055
    const val TCP_PORT = 45056
    private const val DISCOVER_REQ = "PULSE_CAPSULE_DISCOVER_V3"

    @Volatile private var running = false
    private var udpSocket: DatagramSocket? = null
    private var tcpServer: ServerSocket? = null
    private var multicastLock: WifiManager.MulticastLock? = null

    @Volatile var lastPeerIp: String? = null
    @Volatile var lastPeerName: String = ""

    fun deviceDisplayName(): String = "${Build.MANUFACTURER} ${Build.MODEL}".trim()

    fun startServer(context: Context, db: BatteryLogDb) {
        if (running) return
        running = true
        val appCtx = context.applicationContext
        val myUuid = CapsulePrefs.getDeviceUuid(appCtx)

        try {
            val wm = appCtx.getSystemService(Context.WIFI_SERVICE) as WifiManager
            multicastLock = wm.createMulticastLock("PulseCapsuleLanLock").apply {
                setReferenceCounted(false)
                acquire()
            }
        } catch (_: Exception) {}

        Thread({
            try {
                val sock = DatagramSocket(null).apply {
                    reuseAddress = true
                    broadcast = true
                    bind(InetSocketAddress(UDP_PORT))
                }
                udpSocket = sock
                val buf = ByteArray(512)
                while (running) {
                    val pkt = DatagramPacket(buf, buf.size)
                    sock.receive(pkt)
                    if (!CapsulePrefs.isLanSyncEnabled(appCtx)) continue
                    val msg = String(pkt.data, 0, pkt.length, Charsets.UTF_8).trim()
                    if (msg == DISCOVER_REQ) {
                        val reply = JSONObject().apply {
                            put("uuid", myUuid)
                            put("name", deviceDisplayName())
                            put("port", TCP_PORT)
                        }.toString().toByteArray(Charsets.UTF_8)
                        sock.send(DatagramPacket(reply, reply.size, pkt.address, pkt.port))
                    }
                }
            } catch (_: Exception) {}
        }, "PulseUdpServer").apply { isDaemon = true; start() }

        Thread({
            try {
                val srv = ServerSocket().apply {
                    reuseAddress = true
                    bind(InetSocketAddress(TCP_PORT))
                }
                tcpServer = srv
                while (running) {
                    val client = srv.accept()
                    if (!CapsulePrefs.isLanSyncEnabled(appCtx)) {
                        try { client.close() } catch (_: Exception) {}
                        continue
                    }
                    Thread({
                        handleIncomingClient(appCtx, db, client)
                    }, "PulseTcpClientHandler").apply { isDaemon = true; start() }
                }
            } catch (_: Exception) {}
        }, "PulseTcpServer").apply { isDaemon = true; start() }
    }

    private fun handleIncomingClient(ctx: Context, db: BatteryLogDb, client: Socket) {
        try {
            client.soTimeout = 12_000
            val dis = DataInputStream(BufferedInputStream(client.getInputStream()))
            val dos = DataOutputStream(BufferedOutputStream(client.getOutputStream()))
            val headerLine = dis.readUTF()
            val req = JSONObject(headerLine)
            when (req.optString("cmd", "SNAPSHOT")) {
                "SNAPSHOT" -> {
                    dos.writeUTF(buildSnapshotJson(db))
                    dos.flush()
                }
                "PING" -> {
                    dos.writeUTF(JSONObject().put("pong", System.currentTimeMillis()).toString())
                    dos.flush()
                }
                "CLIPBOARD" -> {
                    val txt = req.optString("text", "")
                    if (txt.isNotEmpty()) {
                        Handler(Looper.getMainLooper()).post {
                            try {
                                val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                cm.setPrimaryClip(ClipData.newPlainText("PulseCapsule", txt))
                                CapsuleStateBus.remotePeerAlertText = "Pano Alındı: ${txt.take(28)}"
                                CapsuleStateBus.remotePeerAlertExpiresAt = System.currentTimeMillis() + 4500L
                                CapsuleStateBus.notifyChanged(triggerReveal = true)
                            } catch (_: Exception) {}
                        }
                    }
                    dos.writeUTF("OK")
                    dos.flush()
                }
                "RING" -> {
                    triggerFindMyRing(ctx)
                    dos.writeUTF("OK")
                    dos.flush()
                }
                "MEDIA_CMD" -> {
                    val key = req.optInt("keyCode", KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
                    Handler(Looper.getMainLooper()).post {
                        SafeSystemBridge.dispatchMediaAction(ctx, key)
                    }
                    dos.writeUTF("OK")
                    dos.flush()
                }
                "PEER_BATTERY_ALERT" -> {
                    val alert = req.optString("text", "")
                    if (alert.isNotEmpty()) {
                        CapsuleStateBus.remotePeerAlertText = alert
                        CapsuleStateBus.remotePeerAlertExpiresAt = System.currentTimeMillis() + 5500L
                        CapsuleStateBus.notifyChanged(triggerReveal = true)
                    }
                    dos.writeUTF("OK")
                    dos.flush()
                }
                "FILE_TRANSFER" -> {
                    val fileName = req.optString("fileName", "dosya.bin").replace("/", "_")
                    val size = req.optLong("size", 0L)
                    val outDir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "PulseCapsule")
                    if (!outDir.exists()) outDir.mkdirs()
                    val outFile = File(outDir, fileName)
                    val buf = ByteArray(8192)
                    var remaining = size
                    FileOutputStream(outFile).use { fos ->
                        while (remaining > 0) {
                            val toRead = minOf(buf.size.toLong(), remaining).toInt()
                            val n = dis.read(buf, 0, toRead)
                            if (n <= 0) break
                            fos.write(buf, 0, n)
                            remaining -= n
                        }
                    }
                    dos.writeUTF("SAVED:${outFile.name}")
                    dos.flush()
                    CapsuleStateBus.remotePeerAlertText = "Dosya Alındı: ${outFile.name}"
                    CapsuleStateBus.remotePeerAlertExpiresAt = System.currentTimeMillis() + 5500L
                    CapsuleStateBus.notifyChanged(triggerReveal = true)
                }
            }
        } catch (_: Exception) {
        } finally {
            try { client.close() } catch (_: Exception) {}
        }
    }

    private fun triggerFindMyRing(ctx: Context) {
        try {
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            val rt = RingtoneManager.getRingtone(ctx, uri)
            rt?.play()
            val vib = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (ctx.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                ctx.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vib.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 350, 150, 350, 150, 400), -1))
            }
            CapsuleStateBus.remotePeerAlertText = "Diğer Cihaz Sizi Arıyor!"
            CapsuleStateBus.remotePeerAlertExpiresAt = System.currentTimeMillis() + 5000L
            CapsuleStateBus.notifyChanged(triggerReveal = true)
        } catch (_: Exception) {}
    }

    fun stopServer() {
        running = false
        try { udpSocket?.close() } catch (_: Exception) {}
        try { tcpServer?.close() } catch (_: Exception) {}
        try { if (multicastLock?.isHeld == true) multicastLock?.release() } catch (_: Exception) {}
        udpSocket = null
        tcpServer = null
        multicastLock = null
    }

    private fun buildSnapshotJson(db: BatteryLogDb): String {
        val events = db.getRecentEvents(120)
        val latest = events.firstOrNull()
        val arr = JSONArray()
        for (e in events) {
            arr.put(JSONObject().apply {
                put("ts", e.timestamp)
                put("lvl", e.level)
                put("chg", e.isCharging)
                put("tmp", e.tempTenths)
                put("v", e.voltageMv)
                put("ma", e.currentMa)
            })
        }
        return JSONObject().apply {
            put("name", deviceDisplayName())
            put("lvl", latest?.level ?: -1)
            put("chg", latest?.isCharging ?: false)
            put("tmp", latest?.tempTenths ?: 0)
            put("v", latest?.voltageMv ?: 0)
            put("ma", latest?.currentMa ?: 0)
            put("events", arr)
        }.toString()
    }

    private fun computeSubnetBroadcast(ctx: Context): InetAddress? {
        return try {
            val wm = ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            val dhcp = wm.dhcpInfo ?: return null
            val bcast = (dhcp.ipAddress and dhcp.netmask) or dhcp.netmask.inv()
            val quads = ByteArray(4)
            for (k in 0..3) quads[k] = ((bcast shr (k * 8)) and 0xFF).toByte()
            InetAddress.getByAddress(quads)
        } catch (_: Exception) {
            null
        }
    }

    fun findPeer(ctx: Context): Pair<String, String>? {
        val myUuid = CapsulePrefs.getDeviceUuid(ctx)
        var sock: DatagramSocket? = null
        return try {
            sock = DatagramSocket()
            sock.broadcast = true
            sock.soTimeout = 1800
            val reqBytes = DISCOVER_REQ.toByteArray(Charsets.UTF_8)
            sock.send(DatagramPacket(reqBytes, reqBytes.size, InetAddress.getByName("255.255.255.255"), UDP_PORT))
            computeSubnetBroadcast(ctx)?.let { sub ->
                sock.send(DatagramPacket(reqBytes, reqBytes.size, sub, UDP_PORT))
            }

            val buf = ByteArray(1024)
            val deadline = System.currentTimeMillis() + 1800L
            while (System.currentTimeMillis() < deadline) {
                val pkt = DatagramPacket(buf, buf.size)
                sock.receive(pkt)
                val json = JSONObject(String(pkt.data, 0, pkt.length, Charsets.UTF_8))
                val peerUuid = json.optString("uuid", "")
                val foundName = json.optString("name", "Uzak Cihaz")
                if (peerUuid != myUuid) {
                    val ip = pkt.address.hostAddress ?: continue
                    lastPeerIp = ip
                    lastPeerName = foundName
                    return Pair(ip, foundName)
                }
            }
            null
        } catch (_: Exception) {
            null
        } finally {
            try { sock?.close() } catch (_: Exception) {}
        }
    }

    fun discoverAndSync(ctx: Context, db: BatteryLogDb, onDone: (Boolean, String) -> Unit) {
        Thread({
            try {
                val peer = findPeer(ctx)
                if (peer == null) {
                    onDone(false, "Aynı Wi-Fi'da başka PulseCapsule cihazı bulunamadı.")
                    return@Thread
                }
                val (peerIp, peerName) = peer
                val tcp = Socket()
                tcp.connect(InetSocketAddress(peerIp, TCP_PORT), 2500)
                val dos = DataOutputStream(BufferedOutputStream(tcp.getOutputStream()))
                val dis = DataInputStream(BufferedInputStream(tcp.getInputStream()))
                dos.writeUTF(JSONObject().put("cmd", "SNAPSHOT").toString())
                dos.flush()
                val line = dis.readUTF()
                tcp.close()

                val obj = JSONObject(line)
                val summary = RemoteDeviceSummary(
                    deviceName = obj.optString("name", peerName),
                    lastSyncTs = System.currentTimeMillis(),
                    level = obj.optInt("lvl", 0),
                    isCharging = obj.optBoolean("chg", false),
                    tempTenths = obj.optInt("tmp", 0),
                    voltageMv = obj.optInt("v", 0),
                    currentMa = obj.optInt("ma", 0)
                )
                val arr = obj.optJSONArray("events") ?: JSONArray()
                val evList = mutableListOf<BatteryEventRow>()
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    evList.add(BatteryEventRow(o.optLong("ts", 0L), o.optInt("lvl", 0), o.optBoolean("chg", false), o.optInt("tmp", 0), o.optInt("v", 0), o.optInt("ma", 0)))
                }
                db.saveRemoteSnapshot(summary, evList)
                onDone(true, "✅ ${summary.deviceName} eşitlendi (${evList.size} kayıt).")
            } catch (e: Exception) {
                onDone(false, "Eşitleme hatası: ${e.message ?: "Bilinmiyor"}")
            }
        }, "PulseSyncClient").start()
    }
}
