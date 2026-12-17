package com.pulsecapsule.oppo

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.media.RingtoneManager
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.provider.MediaStore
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
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlin.math.abs

object LocalLanSync {
    private const val UDP_PORT = 45055
    const val TCP_PORT = 45056
    private const val DISCOVER_REQ = "PULSE_CAPSULE_DISCOVER_V3"
    private const val MAX_FILE_SIZE_BYTES = 100L * 1024L * 1024L
    private const val TIMESTAMP_WINDOW_MS = 120_000L

    @Volatile private var running = false
    @Volatile var isServerBound = false
    @Volatile var lastServerError: String? = null
    private var udpSocket: DatagramSocket? = null
    private var tcpServer: ServerSocket? = null
    private var multicastLock: WifiManager.MulticastLock? = null
    private var clientPool: ExecutorService? = null

    private val nonceLock = Any()
    private val recentNonces = LinkedHashMap<String, Long>(64)

    @Volatile var lastPeerIp: String? = null
    @Volatile var lastPeerName: String = ""

    fun deviceDisplayName(): String = "${Build.MANUFACTURER} ${Build.MODEL}".trim()

    internal fun hmacHex(secret: String, data: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(secret.toByteArray(Charsets.UTF_8), "HmacSHA256"))
        return mac.doFinal(data.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
    }

    internal fun canonicalizeValue(value: Any?): String {
        return when (value) {
            null, JSONObject.NULL -> "null"
            is JSONObject -> canonicalPayload(value)
            is JSONArray -> {
                val parts = mutableListOf<String>()
                for (i in 0 until value.length()) {
                    parts.add(canonicalizeValue(value.opt(i)))
                }
                "[${parts.joinToString(",")}]"
            }
            is String -> JSONObject.quote(value)
            is Number, is Boolean -> value.toString()
            else -> JSONObject.quote(value.toString())
        }
    }

    internal fun canonicalPayload(payload: JSONObject): String {
        val keys = mutableListOf<String>()
        val it = payload.keys()
        while (it.hasNext()) {
            val k = it.next()
            if (k != "sig") keys.add(k)
        }
        keys.sort()
        return "{${keys.joinToString(",") { k -> "${JSONObject.quote(k)}:${canonicalizeValue(payload.opt(k))}" }}}"
    }

    fun signRequest(ctx: Context, payload: JSONObject): JSONObject {
        val ts = System.currentTimeMillis()
        val nonce = UUID.randomUUID().toString().replace("-", "").take(16)
        payload.remove("sig")
        payload.put("ts", ts)
        payload.put("nonce", nonce)
        val key = CapsulePrefs.getLanPairKey(ctx)
        val canonical = canonicalPayload(payload)
        val sig = hmacHex(key, canonical)
        payload.put("sig", sig)
        return payload
    }

    private fun verifySignedRequest(ctx: Context, req: JSONObject): Boolean {
        val cmd = req.optString("cmd", "")
        val ts = req.optLong("ts", 0L)
        val nonce = req.optString("nonce", "")
        val sig = req.optString("sig", "")
        if (cmd.isEmpty() || nonce.length < 8 || sig.length < 32) return false
        val now = System.currentTimeMillis()
        if (abs(now - ts) > TIMESTAMP_WINDOW_MS) return false

        val expected = hmacHex(CapsulePrefs.getLanPairKey(ctx), canonicalPayload(req))
        val sigOk = MessageDigest.isEqual(
            sig.toByteArray(Charsets.UTF_8),
            expected.toByteArray(Charsets.UTF_8)
        )
        if (!sigOk) return false

        synchronized(nonceLock) {
            val it = recentNonces.entries.iterator()
            while (it.hasNext()) {
                if (now - it.next().value > TIMESTAMP_WINDOW_MS + 30_000L) it.remove()
            }
            if (recentNonces.containsKey(nonce)) return false
            recentNonces[nonce] = now
            if (recentNonces.size > 256) {
                val oldest = recentNonces.entries.firstOrNull()?.key
                if (oldest != null) recentNonces.remove(oldest)
            }
        }
        return true
    }

    fun startServer(context: Context, db: BatteryLogDb) {
        if (!CapsulePrefs.isLanSyncEnabled(context)) {
            stopServer()
            return
        }
        if (running) return
        running = true
        isServerBound = false
        lastServerError = null
        val appCtx = context.applicationContext
        val myUuid = CapsulePrefs.getDeviceUuid(appCtx)
        clientPool = ThreadPoolExecutor(
            2, 6, 30L, TimeUnit.SECONDS,
            ArrayBlockingQueue(16),
            ThreadPoolExecutor.AbortPolicy()
        )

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
                    if (msg.startsWith(DISCOVER_REQ)) {
                        val senderUuid = msg.substringAfter("|", "")
                        if (senderUuid.isNotEmpty() && senderUuid != myUuid) {
                            pkt.address.hostAddress?.let { lastPeerIp = it }
                        }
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
                isServerBound = true
                lastServerError = null
                while (running) {
                    val client = srv.accept()
                    if (!CapsulePrefs.isLanSyncEnabled(appCtx)) {
                        try { client.close() } catch (_: Exception) {}
                        continue
                    }
                    client.inetAddress?.hostAddress?.let { ip ->
                        if (ip != "127.0.0.1") lastPeerIp = ip
                    }
                    try {
                        val pool = clientPool
                        if (pool == null || pool.isShutdown) {
                            try { client.close() } catch (_: Exception) {}
                        } else {
                            pool.execute { handleIncomingClient(appCtx, db, client) }
                        }
                    } catch (_: RejectedExecutionException) {
                        try { client.close() } catch (_: Exception) {}
                    }
                }
            } catch (e: Exception) {
                if (running) {
                    lastServerError = e.message ?: "TCP başlatma hatası"
                    isServerBound = false
                    stopServer()
                }
            }
        }, "PulseTcpServer").apply { isDaemon = true; start() }
    }

    private fun handleIncomingClient(ctx: Context, db: BatteryLogDb, client: Socket) {
        try {
            client.soTimeout = 10_000
            val dis = DataInputStream(BufferedInputStream(client.getInputStream()))
            val dos = DataOutputStream(BufferedOutputStream(client.getOutputStream()))
            val headerLine = dis.readUTF()
            val req = JSONObject(headerLine)
            val cmd = req.optString("cmd", "SNAPSHOT")

            // Keşif ve gecikme ölçümü sadece kimlik bilgisi döner, veri/komut çalıştırmaz
            if (cmd == "WHOAMI") {
                dos.writeUTF(JSONObject().apply {
                    put("uuid", CapsulePrefs.getDeviceUuid(ctx))
                    put("name", deviceDisplayName())
                }.toString())
                dos.flush()
                return
            }
            if (cmd == "PING") {
                dos.writeUTF(JSONObject().put("pong", System.currentTimeMillis()).toString())
                dos.flush()
                return
            }

            if (!verifySignedRequest(ctx, req)) {
                dos.writeUTF("ERR_AUTH: Eşleşme PIN'i uyuşmuyor veya istek geçersiz")
                dos.flush()
                return
            }

            when (cmd) {
                "SNAPSHOT" -> {
                    dos.writeUTF(buildSnapshotJson(db))
                    dos.flush()
                }
                "CLIPBOARD" -> {
                    if (!CapsulePrefs.isLanAllowRemote(ctx)) {
                        dos.writeUTF("ERR_DENIED: Uzaktan pano izni kapalı")
                        dos.flush()
                        return
                    }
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
                    if (!CapsulePrefs.isLanAllowRemote(ctx)) {
                        dos.writeUTF("ERR_DENIED: Uzaktan çaldırma izni kapalı")
                        dos.flush()
                        return
                    }
                    triggerFindMyRing(ctx)
                    dos.writeUTF("OK")
                    dos.flush()
                }
                "MEDIA_CMD" -> {
                    if (!CapsulePrefs.isLanAllowRemote(ctx)) {
                        dos.writeUTF("ERR_DENIED: Uzaktan medya izni kapalı")
                        dos.flush()
                        return
                    }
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
                    if (!CapsulePrefs.isLanAllowFiles(ctx)) {
                        dos.writeUTF("ERR_DENIED: Dosya alma izni kapalı")
                        dos.flush()
                        return
                    }
                    val rawName = req.optString("fileName", "dosya.bin")
                    val safeName = File(rawName).name.replace(Regex("[^A-Za-z0-9._-]"), "_").ifEmpty { "dosya.bin" }
                    val size = req.optLong("size", 0L)
                    if (size <= 0L || size > MAX_FILE_SIZE_BYTES) {
                        dos.writeUTF("ERR_SIZE: Geçersiz dosya boyutu (maks 100 MB)")
                        dos.flush()
                        return
                    }
                    val cacheDir = ctx.cacheDir
                    if (cacheDir.usableSpace < size + 16L * 1024L * 1024L) {
                        dos.writeUTF("ERR_DISK: Yetersiz depolama alanı")
                        dos.flush()
                        return
                    }
                    val tmpFile = File.createTempFile("pulse_rx_", ".tmp", cacheDir)
                    var received = 0L
                    try {
                        val buf = ByteArray(8192)
                        FileOutputStream(tmpFile).use { fos ->
                            while (received < size) {
                                val toRead = minOf(buf.size.toLong(), size - received).toInt()
                                val n = dis.read(buf, 0, toRead)
                                if (n <= 0) break
                                fos.write(buf, 0, n)
                                received += n
                            }
                            fos.flush()
                        }
                        if (received != size) {
                            dos.writeUTF("ERR_INCOMPLETE")
                            dos.flush()
                            return
                        }
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            val cv = ContentValues().apply {
                                put(MediaStore.Downloads.DISPLAY_NAME, safeName)
                                put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/PulseCapsule")
                                put(MediaStore.Downloads.IS_PENDING, 1)
                            }
                            val resolver = ctx.contentResolver
                            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv)
                            if (uri == null) {
                                dos.writeUTF("ERR_STORAGE")
                                dos.flush()
                                return
                            }
                            resolver.openOutputStream(uri)?.use { out ->
                                tmpFile.inputStream().use { inp -> inp.copyTo(out) }
                            }
                            cv.clear()
                            cv.put(MediaStore.Downloads.IS_PENDING, 0)
                            resolver.update(uri, cv, null, null)
                        } else {
                            val outDir = File(ctx.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: ctx.filesDir, "PulseCapsule")
                            if (!outDir.exists()) outDir.mkdirs()
                            val outFile = File(outDir, safeName)
                            tmpFile.copyTo(outFile, overwrite = true)
                        }
                        dos.writeUTF("SAVED:$safeName")
                        dos.flush()
                        CapsuleStateBus.remotePeerAlertText = "Dosya Alındı: $safeName"
                        CapsuleStateBus.remotePeerAlertExpiresAt = System.currentTimeMillis() + 5500L
                        CapsuleStateBus.notifyChanged(triggerReveal = true)
                    } finally {
                        tmpFile.delete()
                    }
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
        isServerBound = false
        try { udpSocket?.close() } catch (_: Exception) {}
        try { tcpServer?.close() } catch (_: Exception) {}
        try { clientPool?.shutdownNow() } catch (_: Exception) {}
        try { if (multicastLock?.isHeld == true) multicastLock?.release() } catch (_: Exception) {}
        udpSocket = null
        tcpServer = null
        clientPool = null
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

    @Suppress("DEPRECATION")
    private fun computeSubnetBroadcast(ctx: Context): InetAddress? {
        return try {
            val wm = ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            val dhcp = wm.dhcpInfo ?: return null
            if (dhcp.ipAddress == 0) return null
            val bcast = (dhcp.ipAddress and dhcp.netmask) or dhcp.netmask.inv()
            val quads = ByteArray(4)
            for (k in 0..3) quads[k] = ((bcast shr (k * 8)) and 0xFF).toByte()
            InetAddress.getByAddress(quads)
        } catch (_: Exception) {
            null
        }
    }

    private fun probeTcpPeer(ip: String, myUuid: String, timeoutMs: Int = 240): Pair<String, String>? {
        var tcp: Socket? = null
        return try {
            tcp = Socket()
            tcp.connect(InetSocketAddress(ip, TCP_PORT), timeoutMs)
            tcp.soTimeout = 1000
            val dos = DataOutputStream(BufferedOutputStream(tcp.getOutputStream()))
            val dis = DataInputStream(BufferedInputStream(tcp.getInputStream()))
            dos.writeUTF(JSONObject().put("cmd", "WHOAMI").toString())
            dos.flush()
            val json = JSONObject(dis.readUTF())
            val peerUuid = json.optString("uuid", "")
            val foundName = json.optString("name", "Uzak Cihaz")
            if (peerUuid.isNotEmpty() && peerUuid != myUuid) Pair(ip, foundName) else null
        } catch (_: Exception) {
            null
        } finally {
            try { tcp?.close() } catch (_: Exception) {}
        }
    }

    fun findPeer(ctx: Context): Pair<String, String>? {
        val myUuid = CapsulePrefs.getDeviceUuid(ctx)

        val manualIp = CapsulePrefs.getManualPeerIp(ctx)
        if (manualIp.isNotEmpty()) {
            probeTcpPeer(manualIp, myUuid, 800)?.let {
                lastPeerIp = it.first
                lastPeerName = it.second
                return it
            }
        }

        val savedPeerIp = lastPeerIp ?: CapsulePrefs.getLastVerifiedPeerIp(ctx).ifEmpty { null }
        savedPeerIp?.let { cached ->
            probeTcpPeer(cached, myUuid, 550)?.let {
                lastPeerIp = it.first
                lastPeerName = it.second
                CapsulePrefs.setLastVerifiedPeerIp(ctx, it.first)
                return it
            }
        }

        var sock: DatagramSocket? = null
        try {
            sock = DatagramSocket()
            sock.broadcast = true
            sock.soTimeout = 450
            val reqBytes = "$DISCOVER_REQ|$myUuid".toByteArray(Charsets.UTF_8)
            val targets = mutableListOf(
                InetAddress.getByName("255.255.255.255"),
                InetAddress.getByName("192.168.43.255"),
                InetAddress.getByName("192.168.49.255")
            )
            computeSubnetBroadcast(ctx)?.let { targets.add(it) }
            val localIp = SafeSystemBridge.getLocalIpv4()
            if (localIp.count { it == '.' } == 3) {
                val prefix = localIp.substringBeforeLast(".")
                targets.add(InetAddress.getByName("$prefix.255"))
            }

            val buf = ByteArray(1024)
            for (attempt in 0..2) {
                for (t in targets.distinct()) {
                    try { sock.send(DatagramPacket(reqBytes, reqBytes.size, t, UDP_PORT)) } catch (_: Exception) {}
                }
                val deadline = System.currentTimeMillis() + 450L
                while (System.currentTimeMillis() < deadline) {
                    try {
                        val pkt = DatagramPacket(buf, buf.size)
                        sock.receive(pkt)
                        val json = JSONObject(String(pkt.data, 0, pkt.length, Charsets.UTF_8))
                        val peerUuid = json.optString("uuid", "")
                        val foundName = json.optString("name", "Uzak Cihaz")
                        if (peerUuid != myUuid) {
                            val ip = pkt.address.hostAddress ?: continue
                            lastPeerIp = ip
                            lastPeerName = foundName
                            CapsulePrefs.setLastVerifiedPeerIp(ctx, ip)
                            return Pair(ip, foundName)
                        }
                    } catch (_: Exception) { break }
                }
            }
        } catch (_: Exception) {
        } finally {
            try { sock?.close() } catch (_: Exception) {}
        }

        val myIp = SafeSystemBridge.getLocalIpv4()
        if (myIp.count { it == '.' } == 3) {
            val prefix = myIp.substringBeforeLast(".")
            val found = AtomicReference<Pair<String, String>?>(null)
            val pool = Executors.newFixedThreadPool(4)
            val orderedHosts = (1..30).toList() + (100..140).toList() + (31..99).toList() + (141..254).toList()
            for (host in orderedHosts) {
                if (found.get() != null) break
                val ip = "$prefix.$host"
                if (ip == myIp) continue
                pool.execute {
                    if (found.get() != null) return@execute
                    probeTcpPeer(ip, myUuid, 150)?.let { res ->
                        found.compareAndSet(null, res)
                    }
                }
            }
            pool.shutdown()
            try { pool.awaitTermination(2500L, TimeUnit.MILLISECONDS) } catch (_: Exception) {}
            pool.shutdownNow()
            found.get()?.let {
                lastPeerIp = it.first
                lastPeerName = it.second
                CapsulePrefs.setLastVerifiedPeerIp(ctx, it.first)
                return it
            }
        }
        return null
    }

    fun discoverAndSync(ctx: Context, db: BatteryLogDb, onDone: (Boolean, String) -> Unit) {
        Thread({
            try {
                val peer = findPeer(ctx)
                if (peer == null) {
                    onDone(false, "Aynı Wi-Fi/Hotspot'ta cihaz bulunamadı. Diğer cihazda Pulse servisinin açık olduğundan emin olun veya IP'sini girin.")
                    return@Thread
                }
                val (peerIp, peerName) = peer
                val tcp = Socket()
                tcp.connect(InetSocketAddress(peerIp, TCP_PORT), 2500)
                tcp.soTimeout = 5000
                val dos = DataOutputStream(BufferedOutputStream(tcp.getOutputStream()))
                val dis = DataInputStream(BufferedInputStream(tcp.getInputStream()))
                val req = signRequest(ctx, JSONObject().put("cmd", "SNAPSHOT"))
                dos.writeUTF(req.toString())
                dos.flush()
                val line = dis.readUTF()
                tcp.close()

                if (line.startsWith("ERR_")) {
                    onDone(false, line)
                    return@Thread
                }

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
                onDone(true, "${summary.deviceName} ($peerIp) eşitlendi • ${evList.size} kayıt")
            } catch (e: Exception) {
                onDone(false, "Eşitleme hatası: ${e.message ?: "Bilinmiyor"}")
            }
        }, "PulseSyncClient").start()
    }
}
