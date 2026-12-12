package com.pulsecapsule.oppo

import android.content.Context
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.PrintWriter
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket

object LocalLanSync {
    private const val UDP_PORT = 45055
    private const val TCP_PORT = 45056
    private const val DISCOVER_REQ = "PULSE_CAPSULE_DISCOVER_V3"

    @Volatile private var running = false
    private var udpSocket: DatagramSocket? = null
    private var tcpServer: ServerSocket? = null

    fun deviceDisplayName(): String = "${Build.MANUFACTURER} ${Build.MODEL}".trim()

    fun startServer(context: Context, db: BatteryLogDb) {
        if (running) return
        running = true

        // 1. Pasif UDP Keşif Dinleyicisi (0% CPU, paket gelene kadar bloklu bekler)
        Thread({
            try {
                val sock = DatagramSocket(UDP_PORT)
                sock.broadcast = true
                udpSocket = sock
                val buf = ByteArray(256)
                while (running) {
                    val pkt = DatagramPacket(buf, buf.size)
                    sock.receive(pkt)
                    if (!CapsulePrefs.isLanSyncEnabled(context)) continue
                    val msg = String(pkt.data, 0, pkt.length, Charsets.UTF_8).trim()
                    if (msg == DISCOVER_REQ) {
                        val reply = JSONObject().apply {
                            put("name", deviceDisplayName())
                            put("port", TCP_PORT)
                        }.toString().toByteArray(Charsets.UTF_8)
                        val respPkt = DatagramPacket(reply, reply.size, pkt.address, pkt.port)
                        sock.send(respPkt)
                    }
                }
            } catch (_: Exception) {
            }
        }, "PulseUdpServer").apply { isDaemon = true; start() }

        // 2. Pasif TCP JSON Veri Sunucusu
        Thread({
            try {
                val srv = ServerSocket(TCP_PORT)
                tcpServer = srv
                while (running) {
                    val client = srv.accept()
                    if (!CapsulePrefs.isLanSyncEnabled(context)) {
                        client.close()
                        continue
                    }
                    try {
                        val payload = buildSnapshotJson(db)
                        PrintWriter(client.getOutputStream(), true).use { pw ->
                            pw.println(payload)
                        }
                    } catch (_: Exception) {
                    } finally {
                        try { client.close() } catch (_: Exception) {}
                    }
                }
            } catch (_: Exception) {
            }
        }, "PulseTcpServer").apply { isDaemon = true; start() }
    }

    fun stopServer() {
        running = false
        try { udpSocket?.close() } catch (_: Exception) {}
        try { tcpServer?.close() } catch (_: Exception) {}
        udpSocket = null
        tcpServer = null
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

    fun discoverAndSync(db: BatteryLogDb, onDone: (Boolean, String) -> Unit) {
        Thread({
            var sock: DatagramSocket? = null
            try {
                sock = DatagramSocket()
                sock.broadcast = true
                sock.soTimeout = 2200

                val reqBytes = DISCOVER_REQ.toByteArray(Charsets.UTF_8)
                val broadcastAddr = InetAddress.getByName("255.255.255.255")
                sock.send(DatagramPacket(reqBytes, reqBytes.size, broadcastAddr, UDP_PORT))

                val buf = ByteArray(1024)
                var peerIp: String? = null
                var peerPort = TCP_PORT
                var peerName = "Uzak Cihaz"

                val deadline = System.currentTimeMillis() + 2200L
                while (System.currentTimeMillis() < deadline) {
                    try {
                        val pkt = DatagramPacket(buf, buf.size)
                        sock.receive(pkt)
                        val json = JSONObject(String(pkt.data, 0, pkt.length, Charsets.UTF_8))
                        val foundName = json.optString("name", "")
                        if (foundName.isNotEmpty() && foundName != deviceDisplayName()) {
                            peerIp = pkt.address.hostAddress
                            peerPort = json.optInt("port", TCP_PORT)
                            peerName = foundName
                            break
                        }
                    } catch (_: Exception) {
                        break
                    }
                }

                if (peerIp == null) {
                    onDone(false, "Aynı Wi-Fi'da başka PulseCapsule cihazı bulunamadı.")
                    return@Thread
                }

                val tcp = Socket()
                tcp.connect(InetSocketAddress(peerIp, peerPort), 2500)
                val line = BufferedReader(InputStreamReader(tcp.getInputStream())).readLine()
                tcp.close()

                if (line.isNullOrEmpty()) {
                    onDone(false, "Cihaz bulundu ($peerName) ancak veri alınamadı.")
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
                    evList.add(
                        BatteryEventRow(
                            timestamp = o.optLong("ts", 0L),
                            level = o.optInt("lvl", 0),
                            isCharging = o.optBoolean("chg", false),
                            tempTenths = o.optInt("tmp", 0),
                            voltageMv = o.optInt("v", 0),
                            currentMa = o.optInt("ma", 0)
                        )
                    )
                }
                db.saveRemoteSnapshot(summary, evList)
                onDone(true, "✅ ${summary.deviceName} eşitlendi (${evList.size} kayıt).")
            } catch (e: Exception) {
                onDone(false, "Eşitleme hatası: ${e.message ?: "Bilinmiyor"}")
            } finally {
                try { sock?.close() } catch (_: Exception) {}
            }
        }, "PulseSyncClient").start()
    }
}
