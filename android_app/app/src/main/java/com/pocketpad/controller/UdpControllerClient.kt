package com.pocketpad.controller

import android.os.Handler
import android.os.Looper
import android.util.Log
import org.json.JSONObject
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Dual-transport low-latency controller client:
 * - USB Direct (TCP 127.0.0.1:55556 over `adb reverse`) — <1ms, zero firewall/router issues.
 * - Wi-Fi LAN  (UDP 55555) — wireless with auto-discovery + RTT ping.
 *
 * All network I/O strictly runs on background threads (never on Main thread).
 */
class UdpControllerClient(
    private val listener: Listener
) {
    interface Listener {
        fun onConnectionChanged(
            connected: Boolean,
            verified: Boolean,
            pcName: String?,
            rttMs: Int,
            xboxReady: Boolean,
            viaUsb: Boolean,
            slot: Int,
            playerCount: Int
        )
        fun onDiscovered(pcs: List<Protocol.DiscoveredPc>)
        fun onRumble(large: Float, small: Float)
    }

    private companion object {
        const val TAG = "VoltPadNet"
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val sendExec = Executors.newSingleThreadScheduledExecutor()

    private var udpSocket: DatagramSocket? = null
    private var udpRecvThread: Thread? = null

    @Volatile
    private var tcpSocket: Socket? = null

    @Volatile
    private var tcpWriter: BufferedWriter? = null
    private var tcpRecvThread: Thread? = null

    private var tickFuture: ScheduledFuture<*>? = null

    @Volatile
    private var running = false

    @Volatile
    var isConnected = false
        private set

    @Volatile
    private var isVerified = false

    @Volatile
    private var useTcp = false

    @Volatile
    private var targetIp: String? = null

    @Volatile
    private var targetPort: Int = Protocol.DEFAULT_PORT

    @Volatile
    private var connectedPcName: String? = null

    @Volatile
    private var xboxReady: Boolean = true

    @Volatile
    private var lastRttMs: Int = -1

    @Volatile
    private var lastPongTimeMs: Long = 0L

    @Volatile
    var clientId: String = "phone-${java.util.UUID.randomUUID().toString().take(8)}"

    @Volatile
    var preferredSlot: Int = -1 // -1 = Auto, 0..3 = P1..P4

    @Volatile
    private var assignedSlot: Int = -1

    @Volatile
    private var playerCount: Int = 0

    private val seq = AtomicInteger(0)
    private val stateLock = Any()
    private var currentState = Protocol.GamepadState()
    private var lastSentState = Protocol.GamepadState()
    private var lastKeepaliveMs = 0L
    private var lastPingSentMs = 0L

    private val discoveredMap = LinkedHashMap<String, Protocol.DiscoveredPc>()

    fun start() {
        if (running) return
        running = true

        sendExec.execute {
            try {
                val sock = DatagramSocket().apply {
                    broadcast = true
                    soTimeout = 500
                }
                udpSocket = sock
                udpRecvThread = Thread({ udpRecvLoop(sock) }, "VoltPad-UDP-Recv").apply {
                    isDaemon = true
                    start()
                }
            } catch (e: Exception) {
                Log.e(TAG, "UDP socket init failed: ${e.message}")
            }
        }

        // Stable ~90Hz tick (within 60-120Hz) for both wired USB (TCP) and wireless Wi-Fi (UDP)
        tickFuture = sendExec.scheduleAtFixedRate(
            { tick() },
            50L,
            11L,
            TimeUnit.MILLISECONDS
        )
    }

    fun stop() {
        disconnect()
        running = false
        tickFuture?.cancel(false)
        tickFuture = null
        closeTcp()
        try {
            udpSocket?.close()
        } catch (_: Exception) {
        }
        udpSocket = null
        sendExec.shutdownNow()
    }

    /**
     * Try connecting via USB Direct (adb reverse tcp:55556 tcp:55556) first;
     * calls onResult(true/false) on main thread.
     */
    fun tryConnectUsb(onResult: ((Boolean) -> Unit)? = null) {
        sendExec.execute {
            val ok = openTcpInternal("127.0.0.1", Protocol.DEFAULT_TCP_PORT, "USB PC")
            mainHandler.post { onResult?.invoke(ok) }
        }
    }

    fun discoverOnLan(port: Int = Protocol.DEFAULT_PORT) {
        synchronized(discoveredMap) {
            discoveredMap.clear()
        }
        sendExec.execute {
            val sock = udpSocket ?: return@execute
            val now = System.currentTimeMillis()
            val payload = JSONObject().apply {
                put("t", "ping")
                put("ts", now)
                put("discover", true)
            }.toString().toByteArray(Charsets.UTF_8)

            val broadcastTargets = LinkedHashSet<InetAddress>()
            try {
                broadcastTargets.add(InetAddress.getByName("255.255.255.255"))
            } catch (_: Exception) {
            }
            try {
                val interfaces = NetworkInterface.getNetworkInterfaces()
                while (interfaces.hasMoreElements()) {
                    val nif = interfaces.nextElement()
                    if (!nif.isUp || nif.isLoopback) continue
                    for (ia in nif.interfaceAddresses) {
                        ia.broadcast?.let { broadcastTargets.add(it) }
                    }
                }
            } catch (_: Exception) {
            }

            for (addr in broadcastTargets) {
                try {
                    sock.send(DatagramPacket(payload, payload.size, addr, port))
                } catch (_: Exception) {
                }
            }
        }
    }

    fun connectUdp(ip: String, port: Int = Protocol.DEFAULT_PORT, pcName: String? = null) {
        sendExec.execute {
            closeTcp()
            useTcp = false
            targetIp = ip.trim()
            targetPort = port
            connectedPcName = pcName ?: ip.trim()
            isConnected = true
            isVerified = false
            lastRttMs = -1
            seq.set(0)
            lastKeepaliveMs = 0L
            lastPingSentMs = 0L
            lastSentState = Protocol.GamepadState()
            notifyConnection()
            sendPingInternal()
            sendGamepadInternal(force = true)
        }
    }

    fun connectTcp(ip: String, port: Int = Protocol.DEFAULT_TCP_PORT, pcName: String? = null) {
        sendExec.execute {
            openTcpInternal(ip.trim(), port, pcName ?: ip.trim())
        }
    }

    private fun openTcpInternal(ip: String, port: Int, label: String): Boolean {
        closeTcp()
        return try {
            val sock = Socket()
            sock.tcpNoDelay = true
            sock.connect(InetSocketAddress(ip, port), 800)
            val writer = BufferedWriter(OutputStreamWriter(sock.getOutputStream(), Charsets.UTF_8))

            tcpSocket = sock
            tcpWriter = writer
            useTcp = true
            targetIp = ip
            targetPort = port
            connectedPcName = label
            isConnected = true
            isVerified = false
            lastRttMs = 0
            lastPongTimeMs = System.currentTimeMillis()
            seq.set(0)
            lastKeepaliveMs = 0L
            lastPingSentMs = 0L
            lastSentState = Protocol.GamepadState()

            tcpRecvThread = Thread({ tcpRecvLoop(sock) }, "VoltPad-TCP-Recv").apply {
                isDaemon = true
                start()
            }

            notifyConnection()
            sendPingInternal()
            sendGamepadInternal(force = true)
            true
        } catch (e: Exception) {
            Log.w(TAG, "TCP connect $ip:$port failed: ${e.message}")
            closeTcp()
            false
        }
    }

    private fun closeTcp() {
        val sock = tcpSocket
        tcpSocket = null
        tcpWriter = null
        if (sock != null) {
            try {
                sock.close()
            } catch (_: Exception) {
            }
        }
    }

    fun disconnect() {
        val wasConnected = isConnected
        val wasTcp = useTcp
        val ip = targetIp
        val port = targetPort

        if (wasConnected && ip != null) {
            sendExec.execute {
                val bye = JSONObject().apply {
                    put("t", "bye")
                    put("cid", clientId)
                }.toString()
                if (wasTcp) {
                    writeTcpLine(bye)
                    closeTcp()
                } else {
                    val sock = udpSocket
                    if (sock != null) {
                        try {
                            val addr = InetAddress.getByName(ip)
                            val bytes = bye.toByteArray(Charsets.UTF_8)
                            repeat(2) { sock.send(DatagramPacket(bytes, bytes.size, addr, port)) }
                        } catch (_: Exception) {
                        }
                    }
                }
            }
        } else {
            closeTcp()
        }

        isConnected = false
        isVerified = false
        useTcp = false
        targetIp = null
        connectedPcName = null
        lastRttMs = -1
        assignedSlot = -1
        playerCount = 0
        synchronized(stateLock) {
            currentState = Protocol.GamepadState()
        }
        notifyConnection()
    }

    fun updateGamepadState(newState: Protocol.GamepadState) {
        val changed: Boolean
        synchronized(stateLock) {
            changed = newState != currentState
            currentState = newState.copy()
        }
        if (changed && isConnected) {
            sendExec.execute { sendGamepadInternal(force = false) }
        }
    }

    fun sendMouseMove(dx: Float, dy: Float) {
        if (!isConnected) return
        sendJson(JSONObject().apply {
            put("t", "km_move")
            put("dx", kotlin.math.round(dx * 100.0) / 100.0)
            put("dy", kotlin.math.round(dy * 100.0) / 100.0)
        })
    }

    fun sendMouseButton(btn: String, down: Boolean) {
        if (!isConnected) return
        sendJson(JSONObject().apply {
            put("t", "km_btn")
            put("btn", btn)
            put("down", down)
        })
    }

    fun sendMouseScroll(dy: Float) {
        if (!isConnected) return
        sendJson(JSONObject().apply {
            put("t", "km_scroll")
            put("dy", kotlin.math.round(dy * 100.0) / 100.0)
        })
    }

    fun sendKey(key: String, down: Boolean) {
        if (!isConnected) return
        sendJson(JSONObject().apply {
            put("t", "km_key")
            put("key", key)
            put("down", down)
        })
    }

    fun sendText(text: String) {
        if (!isConnected || text.isEmpty()) return
        sendJson(JSONObject().apply {
            put("t", "km_text")
            put("text", text)
        })
    }

    fun sendPadKbmMirror(enabled: Boolean) {
        if (!isConnected) return
        sendJson(JSONObject().apply {
            put("t", "pad_kbm")
            put("enabled", enabled)
        })
    }

    private fun sendJson(json: JSONObject) {
        if (clientId.isNotBlank()) json.put("cid", clientId)
        if (preferredSlot in 0 until Protocol.MAX_PLAYERS) json.put("slot", preferredSlot)
        val line = json.toString()
        sendExec.execute {
            if (useTcp) {
                writeTcpLine(line)
            } else {
                sendUdpRaw(line.toByteArray(Charsets.UTF_8))
            }
        }
    }

    private fun writeTcpLine(line: String): Boolean {
        val w = tcpWriter ?: return false
        return try {
            w.write(line)
            w.newLine()
            w.flush()
            true
        } catch (e: Exception) {
            Log.w(TAG, "TCP write failed: ${e.message}")
            closeTcp()
            if (isConnected && useTcp) {
                isVerified = false
                isConnected = false
                notifyConnection()
            }
            false
        }
    }

    private fun sendUdpRaw(bytes: ByteArray) {
        val ip = targetIp ?: return
        val sock = udpSocket ?: return
        val port = targetPort
        try {
            val addr = InetAddress.getByName(ip)
            sock.send(DatagramPacket(bytes, bytes.size, addr, port))
        } catch (e: Exception) {
            Log.w(TAG, "UDP send failed: ${e.message}")
        }
    }

    private fun tick() {
        if (!running || !isConnected) return
        val now = System.currentTimeMillis()
        sendGamepadInternal(force = false)
        if (now - lastPingSentMs >= 1500L) {
            sendPingInternal()
        }
        // Mark unverified if no pong received for 4s on Wi-Fi UDP
        if (isVerified && (now - lastPongTimeMs) > 4000L) {
            isVerified = false
            lastRttMs = -1
            notifyConnection()
        }
    }

    private fun sendGamepadInternal(force: Boolean) {
        val now = System.currentTimeMillis()
        val snapshot: Protocol.GamepadState
        val shouldSend: Boolean
        synchronized(stateLock) {
            snapshot = currentState.copy()
            val changed = snapshot != lastSentState
            val active = !snapshot.isNeutral()
            val keepaliveDue = (now - lastKeepaliveMs) >= 200L
            shouldSend = force || changed || active || keepaliveDue
            if (shouldSend) {
                lastSentState = snapshot
                lastKeepaliveMs = now
            }
        }
        if (!shouldSend) return

        val bytes = Protocol.buildGamepadPacket(seq.incrementAndGet(), snapshot, clientId, preferredSlot)
        if (useTcp) {
            writeTcpLine(String(bytes, Charsets.UTF_8))
        } else {
            sendUdpRaw(bytes)
        }
    }

    private fun sendPingInternal() {
        lastPingSentMs = System.currentTimeMillis()
        val line = JSONObject().apply {
            put("t", "ping")
            put("ts", lastPingSentMs)
            if (clientId.isNotBlank()) put("cid", clientId)
            if (preferredSlot in 0 until Protocol.MAX_PLAYERS) put("slot", preferredSlot)
        }.toString()
        if (useTcp) {
            writeTcpLine(line)
        } else {
            sendUdpRaw(line.toByteArray(Charsets.UTF_8))
        }
    }

    private fun udpRecvLoop(sock: DatagramSocket) {
        val buf = ByteArray(2048)
        val packet = DatagramPacket(buf, buf.size)
        while (running) {
            try {
                sock.receive(packet)
                val raw = String(packet.data, packet.offset, packet.length, Charsets.UTF_8)
                val senderIp = packet.address?.hostAddress ?: continue
                handleIncomingMessage(raw, senderIp, packet.port, fromTcp = false)
            } catch (_: java.net.SocketTimeoutException) {
            } catch (_: Exception) {
                if (!running) break
            }
        }
    }

    private fun tcpRecvLoop(sock: Socket) {
        try {
            val reader = BufferedReader(InputStreamReader(sock.getInputStream(), Charsets.UTF_8))
            while (running && !sock.isClosed) {
                val line = reader.readLine() ?: break
                if (line.isNotBlank()) {
                    handleIncomingMessage(line, "127.0.0.1", sock.port, fromTcp = true)
                }
            }
        } catch (_: Exception) {
        } finally {
            if (tcpSocket === sock) {
                closeTcp()
                if (isConnected && useTcp) {
                    isConnected = false
                    isVerified = false
                    notifyConnection()
                }
            }
        }
    }

    private fun handleIncomingMessage(raw: String, senderIp: String, senderPort: Int, fromTcp: Boolean) {
        try {
            val json = JSONObject(raw)
            when (json.optString("t")) {
                "pong" -> {
                    val ts = json.optLong("ts", 0L)
                    val rtt = if (ts > 0L) (System.currentTimeMillis() - ts).toInt().coerceAtLeast(0) else 0
                    val name = json.optString("name", senderIp)
                    val xbox = json.optBoolean("xbox", true)

                    if (!fromTcp) {
                        synchronized(discoveredMap) {
                            discoveredMap[senderIp] = Protocol.DiscoveredPc(
                                ip = senderIp,
                                port = senderPort,
                                name = name,
                                xboxReady = xbox,
                                rttMs = rtt
                            )
                            val snapshot = discoveredMap.values.toList()
                            mainHandler.post { listener.onDiscovered(snapshot) }
                        }
                    }

                    if (isConnected && ((fromTcp && useTcp) || (!fromTcp && !useTcp && senderIp == targetIp))) {
                        connectedPcName = name
                        xboxReady = xbox
                        lastRttMs = rtt
                        lastPongTimeMs = System.currentTimeMillis()
                        assignedSlot = json.optInt("slot", 0)
                        playerCount = json.optInt("players", 1)
                        isVerified = true
                        notifyConnection()
                    }
                }

                "rumble" -> {
                    val large = json.optDouble("large", 0.0).toFloat()
                    val small = json.optDouble("small", 0.0).toFloat()
                    mainHandler.post { listener.onRumble(large, small) }
                }
            }
        } catch (_: Exception) {
        }
    }

    private fun notifyConnection() {
        val c = isConnected
        val v = isVerified
        val name = connectedPcName
        val rtt = lastRttMs
        val xbox = xboxReady
        val usb = useTcp
        val slot = assignedSlot
        val players = playerCount
        mainHandler.post {
            listener.onConnectionChanged(c, v, name, rtt, xbox, usb, slot, players)
        }
    }
}
