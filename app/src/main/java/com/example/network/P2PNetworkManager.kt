package com.example.network

import android.content.Context
import android.util.Base64
import android.util.Log
import com.example.security.P2PCryptoManager
import com.example.util.P2PExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

data class IncomingMessageEvent(
    val peerIp: String,
    val senderName: String,
    val text: String,
    val timestamp: Long,
    val attachmentType: String = "NONE",
    val attachmentData: String = "",
    val isEncrypted: Boolean = false
)

data class StatusUpdateEvent(
    val peerIp: String,
    val timestamp: Long,
    val newStatus: String // DELIVERED, READ
)

data class ReactionEvent(
    val peerIp: String,
    val timestamp: Long,
    val reaction: String,
    val senderName: String,
    val isAdded: Boolean = true
)

data class PeerPresenceInfo(
    val ip: String,
    val name: String,
    val presenceState: String = "ONLINE", // ONLINE, TYPING, OFFLINE
    val lastSeen: Long = System.currentTimeMillis(),
    val batteryLevel: Int = 100
)

class P2PNetworkManager(
    private val context: Context,
    private val startListeners: Boolean = true
) {
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    @Volatile
    private var forcePowerSaver: Boolean = false

    val cryptoManager = P2PCryptoManager(context)
    val fileTransferManager = FileTransferManager(context, cryptoManager)
    val nsdDiscoveryManager = NsdDiscoveryManager(context)

    val transferProgress: StateFlow<Map<Long, Float>> = fileTransferManager.transferProgress
    val nsdStatus: StateFlow<String> = nsdDiscoveryManager.nsdStatus

    private val _incomingMessages = MutableSharedFlow<IncomingMessageEvent>(extraBufferCapacity = 32)
    val incomingMessages: SharedFlow<IncomingMessageEvent> = _incomingMessages.asSharedFlow()

    private val _statusUpdates = MutableSharedFlow<StatusUpdateEvent>(extraBufferCapacity = 16)
    val statusUpdates: SharedFlow<StatusUpdateEvent> = _statusUpdates.asSharedFlow()

    private val _reactionEvents = MutableSharedFlow<ReactionEvent>(extraBufferCapacity = 16)
    val reactionEvents: SharedFlow<ReactionEvent> = _reactionEvents.asSharedFlow()

    private val _keyDiscoveredEvents = MutableSharedFlow<Pair<String, String>>(extraBufferCapacity = 16)
    val keyDiscoveredEvents: SharedFlow<Pair<String, String>> = _keyDiscoveredEvents.asSharedFlow()

    private val _keyMismatchEvents = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val keyMismatchEvents: SharedFlow<String> = _keyMismatchEvents.asSharedFlow()

    private val _discoveredPeers = MutableStateFlow<Map<String, String>>(emptyMap()) // IP -> Name
    val discoveredPeers: StateFlow<Map<String, String>> = _discoveredPeers.asStateFlow()

    private val _peerPresence = MutableStateFlow<Map<String, PeerPresenceInfo>>(emptyMap()) // IP -> PresenceInfo
    val peerPresence: StateFlow<Map<String, PeerPresenceInfo>> = _peerPresence.asStateFlow()

    private val _peerPublicKeys = MutableStateFlow<Map<String, String>>(emptyMap()) // IP -> Base64 PubKey
    val peerPublicKeys: StateFlow<Map<String, String>> = _peerPublicKeys.asStateFlow()

    private val pinnedPeerKeys = ConcurrentHashMap<String, String>()

    private val _localIp = MutableStateFlow("127.0.0.1")
    val localIp: StateFlow<String> = _localIp.asStateFlow()

    private val _totalBytesSent = MutableStateFlow(0L)
    val totalBytesSent: StateFlow<Long> = _totalBytesSent.asStateFlow()

    private val _totalBytesReceived = MutableStateFlow(0L)
    val totalBytesReceived: StateFlow<Long> = _totalBytesReceived.asStateFlow()

    private val _totalPackets = MutableStateFlow(0L)
    val totalPackets: StateFlow<Long> = _totalPackets.asStateFlow()

    private val _sendSpeedBps = MutableStateFlow(0L)
    val sendSpeedBps: StateFlow<Long> = _sendSpeedBps.asStateFlow()

    private val _recvSpeedBps = MutableStateFlow(0L)
    val recvSpeedBps: StateFlow<Long> = _recvSpeedBps.asStateFlow()

    private val _batteryLevel = MutableStateFlow(100)
    val batteryLevel: StateFlow<Int> = _batteryLevel.asStateFlow()

    private val _isBatteryThrottled = MutableStateFlow(false)
    val isBatteryThrottled: StateFlow<Boolean> = _isBatteryThrottled.asStateFlow()

    private val _blockedPeers = MutableStateFlow<Set<String>>(emptySet())

    val bleDiscoveryManager = BleDiscoveryManager(context)
    val blePeers: StateFlow<Map<String, BleDiscoveredPeer>> = bleDiscoveryManager.blePeers
    val bleFallbackStatus: StateFlow<String> = bleDiscoveryManager.fallbackStatus

    private var lastBytesSent = 0L
    private var lastBytesReceived = 0L
    private var serverSocket: ServerSocket? = null
    @Volatile
    private var isServerRunning = false
    private var udpSocket: DatagramSocket? = null
    @Volatile
    private var isUdpRunning = false
    @Volatile
    private var lastNsdName: String? = null

    private val PORT = 8888
    private val UDP_PORT = 8889

    init {
        updateLocalIp()
        if (startListeners) {
            startServer()
            startUdpDiscovery()
            startSpeedAndBatteryTicker()
        }
    }

    fun setBlockedPeers(peers: Set<String>) {
        _blockedPeers.value = peers
    }

    fun registerPeerPublicKey(ip: String, publicKeyBase64: String, isPinned: Boolean = false) {
        val cleanIp = ip.trim()
        val cleanKey = publicKeyBase64.trim()
        if (cleanIp.isEmpty() || !cryptoManager.isValidPublicKey(cleanKey)) return

        val existingPinned = pinnedPeerKeys[cleanIp]
        if (existingPinned != null && existingPinned != cleanKey && !isPinned) {
            Log.w("P2PNetwork", "Public key mismatch detected for pinned peer $cleanIp!")
            _keyMismatchEvents.tryEmit(cleanIp)
            return
        }

        if (isPinned) {
            pinnedPeerKeys[cleanIp] = cleanKey
        }

        var changed = false
        _peerPublicKeys.update { current ->
            if (current[cleanIp] != cleanKey) {
                changed = true
                current + (cleanIp to cleanKey)
            } else {
                current
            }
        }
        if (changed) {
            _keyDiscoveredEvents.tryEmit(cleanIp to cleanKey)
        }
    }

    fun getPeerPublicKey(ip: String): String? = _peerPublicKeys.value[ip.trim()]

    fun startNsdDiscovery(myName: String) {
        if (!startListeners) return
        if (lastNsdName == myName && nsdStatus.value == "ACTIVE") return
        lastNsdName = myName
        nsdDiscoveryManager.start(
            myName = myName,
            port = PORT,
            publicKeyBase64 = cryptoManager.myPublicKeyBase64
        ) { ip, name, pubKey ->
            if (ip != _localIp.value && !_blockedPeers.value.contains(ip)) {
                registerDiscoveredPeer(ip, name, "MDNS")
                if (!pubKey.isNullOrBlank()) {
                    registerPeerPublicKey(ip, pubKey, isPinned = false)
                }
            }
        }
    }

    fun startBleFallbackDiscovery(myName: String) {
        bleDiscoveryManager.startBleAdvertising(myName, _localIp.value)
        bleDiscoveryManager.startBleScanning { ip, name ->
            registerDiscoveredPeer(ip, name, "BLE_NEARBY")
        }
    }

    fun registerDiscoveredPeer(ip: String, name: String, source: String = "MANUAL") {
        if (_blockedPeers.value.contains(ip)) return
        _discoveredPeers.update { it + (ip to name) }
        _peerPresence.update {
            it + (ip to PeerPresenceInfo(
                ip = ip,
                name = name,
                presenceState = "ONLINE",
                lastSeen = System.currentTimeMillis()
            ))
        }
    }

    fun setForcePowerSaver(enabled: Boolean) {
        forcePowerSaver = enabled
        checkBatteryState()
    }

    private fun startSpeedAndBatteryTicker() {
        scope.launch {
            while (true) {
                kotlinx.coroutines.delay(1000)
                val currentSent = _totalBytesSent.value
                val currentRecv = _totalBytesReceived.value

                _sendSpeedBps.value = (currentSent - lastBytesSent).coerceAtLeast(0L)
                _recvSpeedBps.value = (currentRecv - lastBytesReceived).coerceAtLeast(0L)

                lastBytesSent = currentSent
                lastBytesReceived = currentRecv

                checkBatteryState()
            }
        }
    }

    fun checkBatteryState() {
        try {
            val intentFilter = android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED)
            val batteryStatus = context.registerReceiver(null, intentFilter)
            val level = batteryStatus?.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = batteryStatus?.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, -1) ?: -1
            val pct = if (level >= 0 && scale > 0) (level * 100 / scale) else 100
            _batteryLevel.value = pct

            val status = batteryStatus?.getIntExtra(android.os.BatteryManager.EXTRA_STATUS, -1) ?: -1
            val isCharging = status == android.os.BatteryManager.BATTERY_STATUS_CHARGING ||
                status == android.os.BatteryManager.BATTERY_STATUS_FULL

            _isBatteryThrottled.value = (pct <= 20 && !isCharging) || forcePowerSaver
        } catch (e: Exception) {
            Log.e("P2PNetwork", "Error checking battery status", e)
        }
    }

    fun updateLocalIp() {
        val ip = getDeviceIpAddress()
        _localIp.value = ip
    }

    private fun getDeviceIpAddress(): String {
        try {
            val interfaces = Collections.list(NetworkInterface.getNetworkInterfaces())
            for (networkInterface in interfaces) {
                if (!networkInterface.isUp || networkInterface.isLoopback) continue
                val addrs = Collections.list(networkInterface.inetAddresses)
                for (addr in addrs) {
                    if (!addr.isLoopbackAddress) {
                        val sAddr = addr.hostAddress ?: continue
                        val isIPv4 = sAddr.indexOf(':') < 0
                        if (isIPv4) {
                            return sAddr
                        }
                    }
                }
            }
        } catch (e: Exception) {
            Log.e("P2PNetwork", "Error getting IP", e)
        }
        return "127.0.0.1"
    }

    private fun getBroadcastAddresses(): List<InetAddress> {
        val targets = LinkedHashSet<InetAddress>()
        try {
            val interfaces = Collections.list(NetworkInterface.getNetworkInterfaces())
            for (ni in interfaces) {
                if (!ni.isUp || ni.isLoopback) continue
                for (ifaceAddr in ni.interfaceAddresses) {
                    val broadcast = ifaceAddr.broadcast
                    if (broadcast != null) {
                        targets.add(broadcast)
                    }
                }
            }
        } catch (e: Exception) {
            Log.w("P2PNetwork", "Failed enumerating interface broadcast addresses", e)
        }
        try {
            targets.add(InetAddress.getByName("255.255.255.255"))
        } catch (_: Exception) {}
        return targets.toList()
    }

    private fun startServer() {
        if (isServerRunning) return
        scope.launch {
            try {
                serverSocket = ServerSocket().apply {
                    reuseAddress = true
                    bind(InetSocketAddress(PORT))
                }
                isServerRunning = true
                Log.d("P2PNetwork", "TCP Server started on port $PORT (E2EE enabled)")
                while (isServerRunning && serverSocket?.isClosed == false) {
                    try {
                        val clientSocket = serverSocket?.accept() ?: break
                        handleClientConnection(clientSocket)
                    } catch (e: Exception) {
                        if (!isServerRunning) break
                        Log.e("P2PNetwork", "Accept error", e)
                    }
                }
            } catch (e: Exception) {
                Log.e("P2PNetwork", "Server start error", e)
                isServerRunning = false
            }
        }
    }

    /**
     * Reads a single UTF-8 newline-delimited header line directly from [InputStream] without
     * over-buffering subsequent binary stream bytes (essential for FILE_STREAM framing).
     */
    private fun readHeaderLine(input: InputStream, maxBytes: Int = 8 * 1024 * 1024): String? {
        val out = ByteArrayOutputStream(256)
        var count = 0
        while (count < maxBytes) {
            val b = input.read()
            if (b == -1) {
                return if (out.size() == 0) null else out.toString("UTF-8")
            }
            if (b == '\n'.code) break
            if (b != '\r'.code) {
                out.write(b)
                count++
            }
        }
        return out.toString("UTF-8")
    }

    private fun writeLine(output: BufferedOutputStream, line: String) {
        output.write(line.toByteArray(Charsets.UTF_8))
        output.write('\n'.code)
        output.flush()
    }

    private fun handleClientConnection(socket: Socket) {
        scope.launch(Dispatchers.IO) {
            val peerIp = socket.inetAddress.hostAddress ?: "unknown"
            if (_blockedPeers.value.contains(peerIp)) {
                Log.i("P2PNetwork", "Rejected connection from blocked peer $peerIp")
                try { socket.close() } catch (_: Exception) {}
                return@launch
            }
            try {
                socket.soTimeout = 15000
                val bufferedIn = BufferedInputStream(socket.getInputStream(), 16 * 1024)
                val bufferedOut = BufferedOutputStream(socket.getOutputStream(), 16 * 1024)
                val line = readHeaderLine(bufferedIn) ?: return@launch

                val json = JSONObject(line)
                val type = json.optString("type", "MSG")

                when (type) {
                    "PING" -> {
                        writeLine(bufferedOut, "ACK")
                        return@launch
                    }

                    "KEY_EXCHANGE" -> {
                        val remotePub = json.optString("pubKey", "")
                        if (remotePub.isNotBlank()) {
                            registerPeerPublicKey(peerIp, remotePub, isPinned = false)
                        }
                        val ack = JSONObject().apply {
                            put("type", "KEY_EXCHANGE_ACK")
                            put("pubKey", cryptoManager.myPublicKeyBase64)
                        }
                        writeLine(bufferedOut, ack.toString())
                        return@launch
                    }

                    "READ_RECEIPT" -> {
                        val timestamp = json.optLong("timestamp", 0L)
                        _statusUpdates.emit(StatusUpdateEvent(peerIp, timestamp, "READ"))
                        writeLine(bufferedOut, "ACK")
                        return@launch
                    }

                    "REACTION" -> {
                        val senderName = json.optString("sender", "Peer")
                        val timestamp = json.optLong("timestamp", 0L)
                        val reaction = json.optString("reaction", "")
                        val isAdded = json.optBoolean("added", true)
                        _reactionEvents.emit(ReactionEvent(peerIp, timestamp, reaction, senderName, isAdded))
                        writeLine(bufferedOut, "ACK")
                        return@launch
                    }

                    "ENC_MSG" -> {
                        val senderPub = json.optString("senderPubKey", "")
                        val iv = json.optString("iv", "")
                        val ciphertext = json.optString("ciphertext", "")
                        val pinnedKey = pinnedPeerKeys[peerIp]
                        if (pinnedKey != null && senderPub != pinnedKey) {
                            Log.w("P2PNetwork", "Rejected ENC_MSG due to pinned public key mismatch from $peerIp")
                            _keyMismatchEvents.tryEmit(peerIp)
                            writeLine(bufferedOut, "ERR_KEY_MISMATCH")
                            return@launch
                        }
                        val plaintext = cryptoManager.decryptText(iv, ciphertext, senderPub)
                        if (plaintext == null) {
                            writeLine(bufferedOut, "ERR_DECRYPT")
                            return@launch
                        }
                        registerPeerPublicKey(peerIp, senderPub, isPinned = false)
                        val inner = JSONObject(plaintext)
                        val senderName = inner.optString("sender", "Peer")
                        val text = inner.optString("text", "")
                        val timestamp = inner.optLong("timestamp", System.currentTimeMillis())
                        val attType = inner.optString("attachmentType", "NONE")
                        val attData = inner.optString("attachmentData", "")

                        val receivedBytes = line.toByteArray(Charsets.UTF_8).size.toLong()
                        _totalBytesReceived.update { it + receivedBytes }
                        _totalPackets.update { it + 1L }
                        _incomingMessages.emit(
                            IncomingMessageEvent(peerIp, senderName, text, timestamp, attType, attData, isEncrypted = true)
                        )
                        writeLine(bufferedOut, "ACK")
                        return@launch
                    }

                    "FILE_STREAM" -> {
                        val senderName = json.optString("sender", "Peer")
                        val timestamp = json.optLong("timestamp", System.currentTimeMillis())
                        val attType = json.optString("attachmentType", "DOCUMENT")
                        val senderPub = json.optString("senderPubKey", "")
                        val isEncrypted = json.optBoolean("encrypted", false)
                        if (senderPub.isNotBlank()) {
                            val pinnedKey = pinnedPeerKeys[peerIp]
                            if (pinnedKey != null && senderPub != pinnedKey) {
                                _keyMismatchEvents.tryEmit(peerIp)
                                writeLine(bufferedOut, "ERR_KEY_MISMATCH")
                                return@launch
                            }
                            registerPeerPublicKey(peerIp, senderPub, isPinned = false)
                        }
                        socket.soTimeout = 30000
                        val dataIn = DataInputStream(bufferedIn)
                        val metaJson = fileTransferManager.receiveFileFromSocket(json, dataIn) { bytes ->
                            _totalBytesReceived.update { it + bytes }
                        }
                        if (metaJson != null) {
                            _totalPackets.update { it + 1L }
                            _incomingMessages.emit(
                                IncomingMessageEvent(
                                    peerIp = peerIp,
                                    senderName = senderName,
                                    text = "",
                                    timestamp = timestamp,
                                    attachmentType = attType,
                                    attachmentData = metaJson,
                                    isEncrypted = isEncrypted
                                )
                            )
                            writeLine(bufferedOut, "ACK")
                        } else {
                            writeLine(bufferedOut, "ERR_CHECKSUM")
                        }
                        return@launch
                    }

                    else -> {
                        // Legacy plaintext MSG fallback for backwards compatibility
                        val senderName = json.optString("sender", "Peer")
                        val text = json.optString("text", "")
                        val timestamp = json.optLong("timestamp", System.currentTimeMillis())
                        val attType = json.optString("attachmentType", "NONE")
                        val attData = json.optString("attachmentData", "")

                        val receivedBytes = line.toByteArray(Charsets.UTF_8).size.toLong()
                        _totalBytesReceived.update { it + receivedBytes }
                        _totalPackets.update { it + 1L }
                        _incomingMessages.emit(
                            IncomingMessageEvent(peerIp, senderName, text, timestamp, attType, attData, isEncrypted = false)
                        )
                        writeLine(bufferedOut, "ACK")
                    }
                }
            } catch (e: Exception) {
                Log.e("P2PNetwork", "Error handling client connection from $peerIp", e)
            } finally {
                try {
                    socket.close()
                } catch (_: Exception) {}
            }
        }
    }

    suspend fun exchangeKeyWithPeer(targetIp: String): String? = withContext(Dispatchers.IO) {
        if (targetIp == "GROUP" || targetIp.isBlank()) return@withContext null
        val socket = Socket()
        try {
            socket.connect(InetSocketAddress(targetIp, PORT), 2000)
            socket.soTimeout = 3000
            val out = BufferedOutputStream(socket.getOutputStream())
            val input = BufferedInputStream(socket.getInputStream())
            val req = JSONObject().apply {
                put("type", "KEY_EXCHANGE")
                put("pubKey", cryptoManager.myPublicKeyBase64)
            }
            writeLine(out, req.toString())
            val resp = readHeaderLine(input) ?: return@withContext null
            val respJson = JSONObject(resp)
            val peerPub = respJson.optString("pubKey", "")
            if (cryptoManager.isValidPublicKey(peerPub)) {
                registerPeerPublicKey(targetIp, peerPub, isPinned = false)
                peerPub
            } else null
        } catch (e: Exception) {
            Log.d("P2PNetwork", "Key exchange unavailable for $targetIp: ${e.message}")
            null
        } finally {
            try { socket.close() } catch (_: Exception) {}
        }
    }

    suspend fun sendMessage(
        targetIp: String,
        text: String,
        myName: String,
        attachmentType: String = "NONE",
        attachmentData: String = "",
        messageTimestamp: Long = System.currentTimeMillis()
    ): Boolean = withContext(Dispatchers.IO) {
        // Attempt automatic ECDH key exchange if we don't have the peer's public key yet
        val peerPubKey = _peerPublicKeys.value[targetIp] ?: exchangeKeyWithPeer(targetIp)

        val innerJson = JSONObject().apply {
            put("type", "MSG")
            put("sender", myName)
            put("text", text)
            put("timestamp", messageTimestamp)
            put("attachmentType", attachmentType)
            put("attachmentData", attachmentData)
        }.toString()

        fun buildWirePayload(pubKey: String?): String = if (!pubKey.isNullOrBlank()) {
            val encrypted = cryptoManager.encryptText(innerJson, pubKey)
            if (encrypted != null) {
                JSONObject().apply {
                    put("type", "ENC_MSG")
                    put("senderPubKey", encrypted.senderPubKeyBase64)
                    put("iv", encrypted.ivBase64)
                    put("ciphertext", encrypted.ciphertextBase64)
                }.toString()
            } else innerJson
        } else {
            innerJson
        }

        var wirePayload = buildWirePayload(peerPubKey)
        var refreshedKey = false

        var attempts = 0
        val maxAttempts = 3
        while (attempts < maxAttempts) {
            attempts++
            val socket = Socket()
            try {
                socket.connect(InetSocketAddress(targetIp, PORT), 2500)
                socket.soTimeout = 6000
                val out = BufferedOutputStream(socket.getOutputStream())
                val input = BufferedInputStream(socket.getInputStream())

                writeLine(out, wirePayload)
                val response = readHeaderLine(input)

                when (response) {
                    "ACK" -> {
                        val sentBytes = wirePayload.toByteArray(Charsets.UTF_8).size.toLong()
                        _totalBytesSent.update { it + sentBytes }
                        _totalPackets.update { it + 1L }
                        return@withContext true
                    }
                    "ERR_KEY_MISMATCH" -> {
                        Log.w("P2PNetwork", "Peer $targetIp rejected message due to pinned key mismatch")
                        _keyMismatchEvents.tryEmit(targetIp)
                        return@withContext false
                    }
                    "ERR_DECRYPT" -> {
                        if (!refreshedKey && !pinnedPeerKeys.containsKey(targetIp)) {
                            refreshedKey = true
                            _peerPublicKeys.update { it - targetIp }
                            val freshKey = exchangeKeyWithPeer(targetIp)
                            if (!freshKey.isNullOrBlank()) {
                                wirePayload = buildWirePayload(freshKey)
                                continue
                            }
                        }
                        return@withContext false
                    }
                }
            } catch (e: Exception) {
                Log.w("P2PNetwork", "Attempt $attempts failed for $targetIp, retrying...", e)
                if (attempts >= maxAttempts) {
                    P2PExceptionHandler.recordSocketFailure(
                        throwable = e,
                        targetIp = targetIp,
                        port = PORT,
                        action = "SEND_MESSAGE",
                        payloadSize = wirePayload.toByteArray(Charsets.UTF_8).size
                    )
                }
                if (attempts < maxAttempts) {
                    kotlinx.coroutines.delay(300)
                }
            } finally {
                try { socket.close() } catch (_: Exception) {}
            }
        }
        false
    }

    /**
     * Streams a disk-backed attachment in 16 KB chunks over TCP (encrypted per-chunk with AES-256-GCM
     * when the peer's EC public key is available) with SHA-256 verification and live progress updates.
     */
    suspend fun sendStreamedFile(
        targetIp: String,
        myName: String,
        attachment: PreparedLocalAttachment,
        messageTimestamp: Long
    ): Boolean = withContext(Dispatchers.IO) {
        val peerPubKey = _peerPublicKeys.value[targetIp] ?: exchangeKeyWithPeer(targetIp)
        val useEncryption = !peerPubKey.isNullOrBlank()
        val baseIv = if (useEncryption) cryptoManager.generateRandomBaseIv() else null

        val socket = Socket()
        try {
            socket.connect(InetSocketAddress(targetIp, PORT), 3500)
            socket.soTimeout = 30000
            val bufferedOut = BufferedOutputStream(socket.getOutputStream(), 16 * 1024)
            val bufferedIn = BufferedInputStream(socket.getInputStream())

            val header = JSONObject().apply {
                put("type", "FILE_STREAM")
                put("sender", myName)
                put("timestamp", messageTimestamp)
                put("attachmentType", attachment.attachmentType)
                put("fileName", attachment.fileName)
                put("mimeType", attachment.mimeType)
                put("fileSizeBytes", attachment.fileSizeBytes)
                put("sha256", attachment.sha256)
                put("encrypted", useEncryption)
                if (useEncryption && baseIv != null) {
                    put("senderPubKey", cryptoManager.myPublicKeyBase64)
                    put("baseIv", Base64.encodeToString(baseIv, Base64.NO_WRAP))
                }
            }.toString()

            writeLine(bufferedOut, header)
            val dataOut = DataOutputStream(bufferedOut)
            fileTransferManager.streamFileToSocket(
                file = attachment.file,
                timestamp = messageTimestamp,
                outputStream = dataOut,
                peerPublicKeyBase64 = peerPubKey,
                baseIv = baseIv
            ) { bytes ->
                _totalBytesSent.update { it + bytes }
            }

            val response = readHeaderLine(bufferedIn)
            if (response == "ACK") {
                _totalPackets.update { it + 1L }
                return@withContext true
            }
            false
        } catch (e: Exception) {
            Log.e("P2PNetwork", "Streamed file send failed to $targetIp", e)
            P2PExceptionHandler.recordSocketFailure(
                throwable = e,
                targetIp = targetIp,
                port = PORT,
                action = "FILE_STREAM",
                payloadSize = attachment.fileSizeBytes.toInt().coerceAtMost(Int.MAX_VALUE)
            )
            false
        } finally {
            try { socket.close() } catch (_: Exception) {}
        }
    }

    suspend fun sendReadReceipt(targetIp: String, myName: String): Boolean = withContext(Dispatchers.IO) {
        if (targetIp == "GROUP") return@withContext true
        val socket = Socket()
        try {
            socket.connect(InetSocketAddress(targetIp, PORT), 2000)
            socket.soTimeout = 3000
            val out = BufferedOutputStream(socket.getOutputStream())
            val input = BufferedInputStream(socket.getInputStream())
            val json = JSONObject().apply {
                put("type", "READ_RECEIPT")
                put("sender", myName)
                put("timestamp", System.currentTimeMillis())
            }
            writeLine(out, json.toString())
            readHeaderLine(input)
            true
        } catch (_: Exception) {
            false
        } finally {
            try { socket.close() } catch (_: Exception) {}
        }
    }

    suspend fun sendReaction(
        targetIp: String,
        myName: String,
        msgTimestamp: Long,
        reactionEmoji: String,
        isAdded: Boolean = true
    ): Boolean = withContext(Dispatchers.IO) {
        if (targetIp == "GROUP" || targetIp.isBlank()) return@withContext true
        val socket = Socket()
        try {
            socket.connect(InetSocketAddress(targetIp, PORT), 2000)
            socket.soTimeout = 3000
            val out = BufferedOutputStream(socket.getOutputStream())
            val input = BufferedInputStream(socket.getInputStream())
            val json = JSONObject().apply {
                put("type", "REACTION")
                put("sender", myName)
                put("timestamp", msgTimestamp)
                put("reaction", reactionEmoji)
                put("added", isAdded)
            }
            writeLine(out, json.toString())
            readHeaderLine(input)
            true
        } catch (_: Exception) {
            false
        } finally {
            try { socket.close() } catch (_: Exception) {}
        }
    }

    suspend fun pingPeer(targetIp: String): Long = withContext(Dispatchers.IO) {
        if (targetIp.isBlank() || targetIp == "GROUP") return@withContext -1L
        var attempts = 0
        while (attempts < 2) {
            attempts++
            val startTime = System.currentTimeMillis()
            val socket = Socket()
            try {
                socket.connect(InetSocketAddress(targetIp, PORT), 1500)
                socket.soTimeout = 2000
                val out = BufferedOutputStream(socket.getOutputStream())
                val input = BufferedInputStream(socket.getInputStream())

                val json = JSONObject().apply {
                    put("type", "PING")
                    put("timestamp", startTime)
                }
                writeLine(out, json.toString())
                val response = readHeaderLine(input)
                if (response == "ACK") {
                    return@withContext System.currentTimeMillis() - startTime
                }
            } catch (_: Exception) {
                if (attempts < 2) kotlinx.coroutines.delay(200)
            } finally {
                try { socket.close() } catch (_: Exception) {}
            }
        }
        -1L
    }

    private fun startUdpDiscovery() {
        if (isUdpRunning) return
        scope.launch(Dispatchers.IO) {
            try {
                udpSocket = DatagramSocket(null).apply {
                    reuseAddress = true
                    broadcast = true
                    bind(InetSocketAddress(InetAddress.getByName("0.0.0.0"), UDP_PORT))
                }
                isUdpRunning = true
                val buffer = ByteArray(2048)
                while (isUdpRunning && udpSocket?.isClosed == false) {
                    val packet = DatagramPacket(buffer, buffer.size)
                    try {
                        udpSocket?.receive(packet)
                        val message = String(packet.data, 0, packet.length, Charsets.UTF_8).trim()
                        val senderIp = packet.address.hostAddress ?: continue
                        if (senderIp != _localIp.value && !_blockedPeers.value.contains(senderIp)) {
                            if (message.startsWith("P2P_BEACON:")) {
                                val content = message.removePrefix("P2P_BEACON:")
                                val parts = content.split(":")
                                val battLevel = if (parts.size >= 3) parts.last().toIntOrNull() ?: 100 else 100
                                val state = if (parts.size >= 3) parts[parts.size - 2] else parts.getOrNull(1) ?: "ONLINE"
                                val peerName = if (parts.size >= 3) {
                                    parts.dropLast(2).joinToString(":").ifBlank { "Peer" }
                                } else {
                                    parts.getOrNull(0)?.ifBlank { "Peer" } ?: "Peer"
                                }

                                _discoveredPeers.update { it + (senderIp to peerName) }
                                _peerPresence.update {
                                    it + (senderIp to PeerPresenceInfo(
                                        ip = senderIp,
                                        name = peerName,
                                        presenceState = state,
                                        lastSeen = System.currentTimeMillis(),
                                        batteryLevel = battLevel
                                    ))
                                }
                            } else if (message.startsWith("P2P_TYPING:")) {
                                val content = message.removePrefix("P2P_TYPING:")
                                val lastColon = content.lastIndexOf(':')
                                val peerName = if (lastColon > 0) content.substring(0, lastColon) else "Peer"
                                val isTyping = if (lastColon > 0) content.substring(lastColon + 1).toBoolean() else false

                                _peerPresence.update { presenceMap ->
                                    val current = presenceMap[senderIp] ?: PeerPresenceInfo(ip = senderIp, name = peerName)
                                    presenceMap + (senderIp to current.copy(
                                        presenceState = if (isTyping) "TYPING" else "ONLINE",
                                        lastSeen = System.currentTimeMillis()
                                    ))
                                }
                            } else if (message.startsWith("{")) {
                                val json = JSONObject(message)
                                if (json.optString("type") == "PRESENCE") {
                                    val peerName = json.optString("senderName", "Peer").ifBlank { "Peer" }
                                    val state = json.optString("presenceState", "ONLINE")
                                    val battLevel = json.optInt("batteryLevel", 100)
                                    val pubKey = json.optString("pubKey", "")

                                    _discoveredPeers.update { it + (senderIp to peerName) }
                                    _peerPresence.update {
                                        it + (senderIp to PeerPresenceInfo(
                                            ip = senderIp,
                                            name = peerName,
                                            presenceState = state,
                                            lastSeen = System.currentTimeMillis(),
                                            batteryLevel = battLevel
                                        ))
                                    }

                                    if (pubKey.isNotBlank()) {
                                        registerPeerPublicKey(senderIp, pubKey, isPinned = false)
                                    }
                                }
                            }
                        }
                    } catch (_: Exception) {
                        if (!isUdpRunning) break
                    }
                }
            } catch (e: Exception) {
                Log.e("P2PNetwork", "UDP Discovery error", e)
                P2PExceptionHandler.recordUdpDiscoveryFailure(e, UDP_PORT, "LISTENER_LOOP")
                isUdpRunning = false
            }
        }
    }

    private val beaconThrottleCount = AtomicInteger(0)

    fun broadcastPresence(myName: String, state: String = "ONLINE") {
        startNsdDiscovery(myName)
        startBleFallbackDiscovery(myName)
        if (_isBatteryThrottled.value) {
            if (beaconThrottleCount.incrementAndGet() % 3 != 0) {
                return
            }
        }
        scope.launch(Dispatchers.IO) {
            val socket = try {
                DatagramSocket().apply { broadcast = true }
            } catch (e: Exception) {
                Log.e("P2PNetwork", "Broadcast socket error", e)
                return@launch
            }
            try {
                val jsonPayload = JSONObject().apply {
                    put("type", "PRESENCE")
                    put("senderName", myName)
                    put("presenceState", state)
                    put("batteryLevel", _batteryLevel.value)
                    put("pubKey", cryptoManager.myPublicKeyBase64)
                }.toString().toByteArray(Charsets.UTF_8)

                for (addr in getBroadcastAddresses()) {
                    try {
                        socket.send(DatagramPacket(jsonPayload, jsonPayload.size, addr, UDP_PORT))
                    } catch (_: Exception) {}
                }
            } finally {
                try { socket.close() } catch (_: Exception) {}
            }
        }
    }

    fun broadcastTyping(myName: String, isTyping: Boolean) {
        scope.launch(Dispatchers.IO) {
            val socket = try {
                DatagramSocket().apply { broadcast = true }
            } catch (_: Exception) {
                return@launch
            }
            try {
                val message = "P2P_TYPING:$myName:$isTyping".toByteArray(Charsets.UTF_8)
                for (addr in getBroadcastAddresses()) {
                    try {
                        socket.send(DatagramPacket(message, message.size, addr, UDP_PORT))
                    } catch (_: Exception) {}
                }
            } finally {
                try { socket.close() } catch (_: Exception) {}
            }
        }
    }

    fun stop() {
        isServerRunning = false
        try { serverSocket?.close() } catch (_: Exception) {}

        isUdpRunning = false
        try { udpSocket?.close() } catch (_: Exception) {}

        try { nsdDiscoveryManager.shutdown() } catch (_: Exception) {}
        try { bleDiscoveryManager.stopBleDiscovery() } catch (_: Exception) {}

        scope.cancel()
    }
}
