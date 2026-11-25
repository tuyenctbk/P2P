package com.example.viewmodel

import android.app.Application
import android.content.Context
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.AppDatabase
import com.example.data.ChatMessage
import com.example.data.ChatPeer
import com.example.data.UserPreferencesRepository
import com.example.network.NetworkConnectivityMonitor
import com.example.network.NetworkStatus
import com.example.network.P2PBackgroundSyncScheduler
import com.example.network.P2PNetworkManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.atomic.AtomicBoolean

data class ChatUiState(
    val myName: String = "User",
    val localIp: String = "127.0.0.1",
    val selectedPeerAddress: String? = null,
    val selectedPeerName: String? = null,
    val isSelectedPeerBlocked: Boolean = false,
    val activePeerConnectionState: String = "CONNECTED", // CONNECTED, RECONNECTING, OFFLINE
    val isPeerTyping: Boolean = false,
    val discoveredPeers: Map<String, String> = emptyMap(),
    val isScanning: Boolean = false,
    val searchQuery: String = "",
    val isSearchActive: Boolean = false
)

class ChatViewModel(application: Application) : AndroidViewModel(application) {
    private val database = AppDatabase.getDatabase(application)
    private val chatDao = database.chatDao()
    private val p2pManager = P2PNetworkManager(application)
    private val audioNotifier = com.example.util.AudioNotifier(application)
    private val voiceRecorderManager = com.example.util.VoiceRecorderManager(application)
    val firebaseService = com.example.util.FirebaseService(application)
    val userPreferencesRepository = UserPreferencesRepository(application)
    val connectivityMonitor = NetworkConnectivityMonitor(application)

    // Resilient 3-Tier AI, Hybrid Quota Ledger & On-Device Fallbacks
    private val byokKeyStore = com.example.ai.ByokKeyStore(application)
    private val quotaManager = com.example.ai.UsageQuotaManager.apply {
        initialize(application, byokKeyStore)
    }
    private val aiRouter = com.example.ai.P2PAiRouter(quotaManager, byokKeyStore)
    private val pendingAudioMemoStore = com.example.ai.PendingAudioMemoStore(application)
    private val speechHelper = com.example.ai.OnDeviceSpeechHelper(application)
    private val chatbotHistoryStore = com.example.ai.ChatbotHistoryStore(application)

    val quotaSnapshot: StateFlow<com.example.ai.QuotaSnapshot> = quotaManager.snapshot
    val pendingAudioMemos: StateFlow<List<com.example.ai.PendingAudioMemo>> = pendingAudioMemoStore.memos

    private val _aiState = MutableStateFlow(AiAssistantUiState())
    val aiState: StateFlow<AiAssistantUiState> = _aiState.asStateFlow()

    private val _chatbotMessages = MutableStateFlow<List<com.example.ai.ChatbotTurn>>(
        chatbotHistoryStore.getHistory("GLOBAL")
    )
    val chatbotMessages: StateFlow<List<com.example.ai.ChatbotTurn>> = _chatbotMessages.asStateFlow()

    private val _isChatbotStreaming = MutableStateFlow(false)
    val isChatbotStreaming: StateFlow<Boolean> = _isChatbotStreaming.asStateFlow()

    val conversationalState: StateFlow<ConversationalUiState> = combine(
        _chatbotMessages,
        _isChatbotStreaming,
        quotaManager.snapshot,
        _aiState
    ) { history, streaming, quota, ai ->
        val latestModelTier = history.lastOrNull { it.role == com.example.ai.ChatbotRole.MODEL && it.tierUsed != null }?.tierUsed
            ?: quota.recommendedCloudTier
        ConversationalUiState(
            messages = history,
            isStreaming = streaming,
            activeTier = latestModelTier,
            remainingCredits = quota.remainingCredits,
            monthlyLimit = quota.totalMonthlyLimit,
            isQuotaExhausted = quota.isExhausted,
            isReflexFallbackActive = latestModelTier == com.example.ai.AiCapabilityTier.TIER_3_LOCAL_FALLBACK,
            lastStatusNotice = ai.latestStatusNotice
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, ConversationalUiState())

    private var activeChatbotJob: kotlinx.coroutines.Job? = null
    private var messageHistoryLoadingJob: kotlinx.coroutines.Job? = null
    private val isProcessingScheduled = AtomicBoolean(false)
    private var lastChatbotPrompt: String? = null
    private var lastTranslateInput: Pair<String, String>? = null
    private var lastVisionBitmap: android.graphics.Bitmap? = null
    private var lastEmblemSeed: String = "P2P Mesh Node"

    private val _uiState = MutableStateFlow(ChatUiState())
    val uiState: StateFlow<ChatUiState> = _uiState.asStateFlow()

    // Persistent Jetpack DataStore Flows
    val isOnboardingCompleted: StateFlow<Boolean?> = userPreferencesRepository.onboardingCompletedFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val _pendingDeepLinkToChat = MutableStateFlow(false)
    val pendingDeepLinkToChat: StateFlow<Boolean> = _pendingDeepLinkToChat.asStateFlow()

    fun consumePendingDeepLinkChat() {
        _pendingDeepLinkToChat.value = false
    }

    private val _uiMessageEvent = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val uiMessageEvent: SharedFlow<String> = _uiMessageEvent.asSharedFlow()

    val themeMode: StateFlow<String> = userPreferencesRepository.themeModeFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, "SYSTEM")

    val appLanguage: StateFlow<String> = userPreferencesRepository.appLanguageFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, "SYSTEM")

    val autoPurgeDuration: StateFlow<String> = userPreferencesRepository.autoPurgeDurationFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, "OFF")

    val isPowerSaverEnabled: StateFlow<Boolean> = userPreferencesRepository.powerSaverFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    val isAutoArchiveEnabled: StateFlow<Boolean> = userPreferencesRepository.autoArchiveFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    val isDiagnosticOverlayVisible: StateFlow<Boolean> = userPreferencesRepository.diagnosticOverlayFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    val isBackgroundSyncEnabled: StateFlow<Boolean> = userPreferencesRepository.backgroundSyncEnabledFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, true)

    val lastBackgroundSync: StateFlow<String?> = userPreferencesRepository.lastBackgroundSyncFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val isAlwaysOnMeshEnabled: StateFlow<Boolean> = userPreferencesRepository.alwaysOnMeshFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    val isMeshServiceRunning: StateFlow<Boolean> = com.example.network.P2PMeshForegroundService.isRunning

    // E2EE & Chunked File Streaming & mDNS State
    val myPublicKeyBase64: String get() = p2pManager.cryptoManager.myPublicKeyBase64
    val myShortFingerprint: String get() = p2pManager.cryptoManager.myShortFingerprint
    val peerPublicKeys: StateFlow<Map<String, String>> = p2pManager.peerPublicKeys
    val transferProgress: StateFlow<Map<Long, Float>> = p2pManager.transferProgress
    val nsdStatus: StateFlow<String> = p2pManager.nsdStatus

    // Connectivity & Wi-Fi Listener State
    val networkStatus: StateFlow<NetworkStatus> = connectivityMonitor.networkStatus
    val wifiSwitchBannerVisible: StateFlow<Boolean> = connectivityMonitor.wifiSwitchBannerVisible
    val lastNetworkMessage: StateFlow<String?> = connectivityMonitor.lastNetworkMessage

    val isFirebaseActive: StateFlow<Boolean> = firebaseService.isFirebaseActive
    val firebaseEventsLog: StateFlow<List<String>> = firebaseService.recentEventsLog
    val remoteConfigStatus: StateFlow<String> = firebaseService.remoteConfigStatus
    val remoteAccentColor: StateFlow<String> = firebaseService.uiAccentColor

    // App Health & Diagnostics from Crashlytics and Analytics
    val healthSummary: StateFlow<com.example.util.AppHealthSummary> = com.example.util.P2PExceptionHandler.healthSummary
    val recentErrors: StateFlow<List<com.example.util.P2PDiagnosticErrorEvent>> = com.example.util.P2PExceptionHandler.recentErrors
    val messagesSentCount: StateFlow<Int> = firebaseService.messagesSentCount
    val filesSharedCount: StateFlow<Int> = firebaseService.filesSharedCount
    val discoveriesInitiatedCount: StateFlow<Int> = firebaseService.discoveriesInitiatedCount

    // Firebase App Check with reCAPTCHA flows
    val appCheckStatus: StateFlow<String> = firebaseService.appCheckStatus
    val isAppCheckVerified: StateFlow<Boolean> = firebaseService.isAppCheckVerified
    val lastAppCheckToken: StateFlow<String?> = firebaseService.lastAppCheckToken

    // Dynamic Remote Config Feature Flags
    val isVoiceNotesEnabled: StateFlow<Boolean> = firebaseService.isVoiceNotesEnabled
    val isReactionsEnabled: StateFlow<Boolean> = firebaseService.isReactionsEnabled
    val isAutoPurgeEnabled: StateFlow<Boolean> = firebaseService.isAutoPurgeEnabled
    val isQuickReplyEnabled: StateFlow<Boolean> = firebaseService.isQuickReplyEnabled
    val isAppCheckEnforced: StateFlow<Boolean> = firebaseService.isAppCheckEnforced
    val maxAttachmentSizeMb: StateFlow<Long> = firebaseService.maxAttachmentSizeMb
    val remoteBannerAnnouncement: StateFlow<String> = firebaseService.remoteBannerAnnouncement

    // UX Shimmer Loading States
    private val _isDiscoveryLoading = MutableStateFlow(true)
    val isDiscoveryLoading: StateFlow<Boolean> = _isDiscoveryLoading.asStateFlow()

    private val _isMessageHistoryLoading = MutableStateFlow(false)
    val isMessageHistoryLoading: StateFlow<Boolean> = _isMessageHistoryLoading.asStateFlow()

    val isSoundNotificationsEnabled: StateFlow<Boolean> = audioNotifier.isSoundEnabled
    val isHapticEnabled: StateFlow<Boolean> = audioNotifier.isHapticEnabled

    val isVoiceRecording: StateFlow<Boolean> = voiceRecorderManager.isRecording
    val recordingDurationSec: StateFlow<Int> = voiceRecorderManager.recordingDurationSec
    val currentVoiceAmplitudes: StateFlow<List<Float>> = voiceRecorderManager.currentAmplitudes
    val playingVoiceMessageId: StateFlow<Long?> = voiceRecorderManager.playingMessageId
    val voicePlaybackProgress: StateFlow<Float> = voiceRecorderManager.playbackProgress

    val peerPresence: StateFlow<Map<String, com.example.network.PeerPresenceInfo>> = p2pManager.peerPresence

    private val _globalSearchQuery = MutableStateFlow("")
    val globalSearchQuery: StateFlow<String> = _globalSearchQuery.asStateFlow()

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val globalSearchResults: StateFlow<List<ChatMessage>> = _globalSearchQuery
        .flatMapLatest { query ->
            if (query.isBlank()) {
                flowOf(emptyList())
            } else {
                chatDao.searchMessages(query)
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val totalBytesSent: StateFlow<Long> = p2pManager.totalBytesSent
    val totalBytesReceived: StateFlow<Long> = p2pManager.totalBytesReceived
    val totalPackets: StateFlow<Long> = p2pManager.totalPackets
    val sendSpeedBps: StateFlow<Long> = p2pManager.sendSpeedBps
    val recvSpeedBps: StateFlow<Long> = p2pManager.recvSpeedBps
    val batteryLevel: StateFlow<Int> = p2pManager.batteryLevel
    val isBatteryThrottled: StateFlow<Boolean> = p2pManager.isBatteryThrottled

    val savedPeers: StateFlow<List<ChatPeer>> = chatDao.getAllPeers()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val activePeers: StateFlow<List<ChatPeer>> = chatDao.getActivePeers()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val archivedPeers: StateFlow<List<ChatPeer>> = chatDao.getArchivedPeers()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val scheduledMessages: StateFlow<List<ChatMessage>> = chatDao.getScheduledMessages()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val currentMessages: Flow<List<ChatMessage>> = _uiState
        .flatMapLatest { state ->
            val address = state.selectedPeerAddress
            if (address != null) {
                chatDao.getMessagesForPeer(address)
            } else {
                flowOf(emptyList())
            }
        }

    init {
        // Initialize Firebase Crashlytics custom exception handler and diagnostics
        com.example.util.P2PExceptionHandler.init(application, firebaseService)

        // Load or generate stable display name from DataStore
        viewModelScope.launch {
            val savedName = userPreferencesRepository.myNicknameFlow.first()
            if (savedName.isNullOrBlank()) {
                val generatedName = "User_${(100..999).random()}"
                userPreferencesRepository.setMyNickname(generatedName)
                _uiState.update { it.copy(myName = generatedName) }
            } else {
                _uiState.update { it.copy(myName = savedName) }
            }
        }

        // Sync DataStore Power Saver & Audio/Haptic preferences into runtime managers
        viewModelScope.launch {
            userPreferencesRepository.powerSaverFlow.collect { enabled ->
                p2pManager.setForcePowerSaver(enabled)
            }
        }
        viewModelScope.launch {
            combine(
                userPreferencesRepository.soundEnabledFlow,
                userPreferencesRepository.hapticEnabledFlow
            ) { sound, haptic -> sound to haptic }.collect { (sound, haptic) ->
                audioNotifier.syncPreferences(sound, haptic)
            }
        }

        // Schedule WorkManager 24h AI usage quota reset unconditionally for every user
        com.example.ai.UsageQuotaResetScheduler.scheduleDailyReset(application)

        // Schedule WorkManager periodic background sync only if enabled
        viewModelScope.launch {
            val syncEnabled = userPreferencesRepository.backgroundSyncEnabledFlow.first()
            val powerSaver = userPreferencesRepository.powerSaverFlow.first()
            if (syncEnabled) {
                P2PBackgroundSyncScheduler.schedulePeriodicSync(application, powerSaver)
            }
        }

        // Listen for Wi-Fi / subnet network switch events
        viewModelScope.launch {
            connectivityMonitor.networkChangeEvents.collect { event ->
                android.util.Log.i("ChatViewModel", "Network switched to: ${event.currentNetwork} (${event.currentIp})")
                _uiState.update { it.copy(localIp = event.currentIp) }
                p2pManager.broadcastPresence(_uiState.value.myName)
                triggerDiscoveryRefresh()
            }
        }

        // Load blocked peers and saved E2EE public keys into P2PNetworkManager
        viewModelScope.launch {
            chatDao.getAllPeersList().forEach { peer ->
                if (peer.publicKeyBase64.isNotBlank()) {
                    p2pManager.registerPeerPublicKey(peer.address, peer.publicKeyBase64, isPinned = peer.isKeyVerified)
                }
            }
        }
        viewModelScope.launch {
            p2pManager.keyDiscoveredEvents.collect { (ip, pubKey) ->
                val existing = chatDao.getPeer(ip)
                if (existing != null) {
                    if (existing.publicKeyBase64 != pubKey) {
                        chatDao.updatePeerPublicKey(ip, pubKey, existing.isKeyVerified && existing.publicKeyBase64 == pubKey)
                    }
                }
            }
        }
        viewModelScope.launch {
            p2pManager.keyMismatchEvents.collect { ip ->
                _uiMessageEvent.tryEmit("Security Alert: Peer $ip presented a different key than your verified QR key!")
            }
        }
        viewModelScope.launch {
            userPreferencesRepository.alwaysOnMeshFlow.collect { enabled ->
                if (enabled) {
                    try {
                        com.example.network.P2PMeshForegroundService.start(
                            getApplication(),
                            _uiState.value.myName,
                            _uiState.value.localIp
                        )
                    } catch (_: Exception) {}
                } else {
                    com.example.network.P2PMeshForegroundService.stop(getApplication())
                }
            }
        }
        viewModelScope.launch {
            chatDao.getBlockedPeerAddressesFlow().collect { addresses ->
                p2pManager.setBlockedPeers(addresses.toSet())
            }
        }

        // Initial auto-purge & auto-archive check from persistent DataStore
        viewModelScope.launch {
            val purgeDuration = userPreferencesRepository.autoPurgeDurationFlow.first()
            if (purgeDuration != "OFF" && isAutoPurgeEnabled.value) {
                purgeOldMessages(purgeDuration)
            }
            val autoArchive = userPreferencesRepository.autoArchiveFlow.first()
            if (autoArchive) {
                runAutoArchive()
            }
        }

        // Observe byte transfers for daily diagnostic statistics
        viewModelScope.launch {
            var lastSent = 0L
            p2pManager.totalBytesSent.collect { total ->
                if (total > lastSent) {
                    val diff = total - lastSent
                    updateDailyDataStats(diff, isOutgoing = true)
                }
                lastSent = total
            }
        }

        viewModelScope.launch {
            var lastRecv = 0L
            p2pManager.totalBytesReceived.collect { total ->
                if (total > lastRecv) {
                    val diff = total - lastRecv
                    updateDailyDataStats(diff, isOutgoing = false)
                }
                lastRecv = total
            }
        }

        // Observe local IP
        viewModelScope.launch {
            p2pManager.localIp.collect { ip ->
                _uiState.update { it.copy(localIp = ip) }
            }
        }

        // Observe status updates (DELIVERED, READ)
        viewModelScope.launch {
            p2pManager.statusUpdates.collect { event ->
                if (event.newStatus == "READ") {
                    chatDao.markOutgoingMessagesAsRead(event.peerIp)
                } else {
                    chatDao.updateMessageStatusByTimestamp(event.peerIp, event.timestamp, event.newStatus)
                }
            }
        }

        // Observe reaction events
        viewModelScope.launch {
            p2pManager.reactionEvents.collect { event ->
                if (event.reaction.isBlank()) return@collect
                val msg = chatDao.getMessageByTimestamp(event.peerIp, event.timestamp)
                if (msg != null) {
                    val list = msg.reactions.split(",").filter { it.isNotBlank() }.toMutableList()
                    if (event.isAdded) {
                        if (!list.contains(event.reaction)) list.add(event.reaction)
                    } else {
                        list.remove(event.reaction)
                    }
                    chatDao.updateMessageReactions(msg.id, list.joinToString(","))
                }
            }
        }

        // Observe discovered peers via UDP
        viewModelScope.launch {
            p2pManager.discoveredPeers.collect { map ->
                _uiState.update { it.copy(discoveredPeers = map) }
                for ((ip, name) in map) {
                    val existing = chatDao.getPeer(ip)
                    if (existing?.isBlocked != true) {
                        chatDao.insertPeer(
                            ChatPeer(
                                address = ip,
                                name = name,
                                lastSeen = System.currentTimeMillis(),
                                isConnected = true,
                                presenceState = "ONLINE",
                                isBlocked = false,
                                isArchived = existing?.isArchived ?: false,
                                latencyMs = existing?.latencyMs ?: 0L,
                                publicKeyBase64 = existing?.publicKeyBase64?.ifBlank { p2pManager.getPeerPublicKey(ip).orEmpty() }
                                    ?: p2pManager.getPeerPublicKey(ip).orEmpty(),
                                isKeyVerified = existing?.isKeyVerified ?: false
                            )
                        )
                    }
                }
            }
        }

        // Observe presence & typing updates from network manager
        viewModelScope.launch {
            p2pManager.peerPresence.collect { presenceMap ->
                val currentSelected = _uiState.value.selectedPeerAddress
                if (currentSelected != null && currentSelected != "GROUP") {
                    val info = presenceMap[currentSelected]
                    val isTyping = info?.presenceState == "TYPING"
                    _uiState.update { state ->
                        if (state.selectedPeerAddress != currentSelected) state
                        else state.copy(
                            isPeerTyping = isTyping,
                            activePeerConnectionState = if (info != null) "CONNECTED" else state.activePeerConnectionState
                        )
                    }
                }
            }
        }

        // Observe incoming TCP messages
        viewModelScope.launch {
            p2pManager.incomingMessages.collect { event ->
                val existingPeer = chatDao.getPeer(event.peerIp)
                if (existingPeer?.isBlocked == true) {
                    return@collect
                }
                val message = ChatMessage(
                    peerAddress = event.peerIp,
                    senderName = event.senderName,
                    text = event.text,
                    timestamp = event.timestamp,
                    isOutgoing = false,
                    status = "DELIVERED",
                    attachmentType = event.attachmentType,
                    attachmentData = event.attachmentData
                )
                chatDao.insertMessage(message)

                // Log Analytics event for incoming message
                firebaseService.logMessageReceived(
                    type = event.attachmentType.ifEmpty { "TEXT" },
                    isEncrypted = event.isEncrypted,
                    hasAttachment = event.attachmentType != "NONE"
                )

                if (event.attachmentType == "IMAGE" || event.attachmentType == "DOCUMENT") {
                    audioNotifier.playFileTransferSound()
                } else {
                    audioNotifier.playMessageSound()
                }

                if (_uiState.value.selectedPeerAddress == event.peerIp) {
                    markSelectedChatAsRead()
                }

                // Also mirror incoming messages into Group Chat
                val groupMessage = ChatMessage(
                    peerAddress = "GROUP",
                    senderName = event.senderName,
                    text = event.text,
                    timestamp = event.timestamp,
                    isOutgoing = false,
                    status = "DELIVERED",
                    attachmentType = event.attachmentType,
                    attachmentData = event.attachmentData
                )
                chatDao.insertMessage(groupMessage)

                // Ensure sender is in saved peers while preserving existing archive/latency/key state
                chatDao.insertPeer(
                    ChatPeer(
                        address = event.peerIp,
                        name = event.senderName,
                        lastSeen = System.currentTimeMillis(),
                        isConnected = true,
                        presenceState = "ONLINE",
                        isBlocked = false,
                        isArchived = existingPeer?.isArchived ?: false,
                        latencyMs = existingPeer?.latencyMs ?: 0L,
                        publicKeyBase64 = existingPeer?.publicKeyBase64?.ifBlank { p2pManager.getPeerPublicKey(event.peerIp).orEmpty() }
                            ?: p2pManager.getPeerPublicKey(event.peerIp).orEmpty(),
                        isKeyVerified = existingPeer?.isKeyVerified ?: false
                    )
                )
            }
        }

        // Heartbeat, scheduled messages & keep-alive monitor loop
        viewModelScope.launch {
            while (true) {
                kotlinx.coroutines.delay(3000)
                p2pManager.broadcastPresence(_uiState.value.myName, "ONLINE")

                val presenceMap = p2pManager.peerPresence.value
                val peers = chatDao.getAllPeersList()
                val now = System.currentTimeMillis()

                for (peer in peers) {
                    if (peer.address == "GROUP") {
                        if (!peer.isConnected || peer.presenceState != "ONLINE") {
                            chatDao.insertPeer(peer.copy(isConnected = true, presenceState = "ONLINE", lastSeen = now))
                        }
                    } else {
                        val info = presenceMap[peer.address]
                        if (info != null && (now - info.lastSeen) < 12000) {
                            if (!peer.isConnected || peer.presenceState != info.presenceState || info.lastSeen > peer.lastSeen) {
                                chatDao.insertPeer(peer.copy(isConnected = true, presenceState = info.presenceState, lastSeen = info.lastSeen))
                            }
                        } else if ((now - peer.lastSeen) > 15000 && (peer.isConnected || peer.presenceState != "OFFLINE")) {
                            chatDao.insertPeer(peer.copy(isConnected = false, presenceState = "OFFLINE"))
                        }
                    }
                }

                // Process scheduled messages asynchronously so unreachable peers don't stall presence heartbeats
                viewModelScope.launch {
                    processPendingScheduledMessages()
                }
            }
        }

        // Initial broadcast & discovery shimmer transition
        broadcastPresence()
        viewModelScope.launch {
            kotlinx.coroutines.delay(1200)
            _isDiscoveryLoading.value = false
        }
    }

    fun completeOnboarding() {
        viewModelScope.launch {
            userPreferencesRepository.setOnboardingCompleted(true)
        }
    }

    fun handleDeepLinkPeer(address: String, name: String, publicKeyBase64: String? = null) {
        viewModelScope.launch {
            if (address.isNotBlank()) {
                val trimmedIp = address.trim()
                val peerName = if (name.isBlank()) trimmedIp else name.trim()
                val existing = chatDao.getPeer(trimmedIp)
                val validPub = publicKeyBase64?.trim()?.takeIf { p2pManager.cryptoManager.isValidPublicKey(it) }
                if (validPub != null) {
                    p2pManager.registerPeerPublicKey(trimmedIp, validPub, isPinned = true)
                }
                chatDao.insertPeer(
                    ChatPeer(
                        address = trimmedIp,
                        name = peerName,
                        lastSeen = System.currentTimeMillis(),
                        isConnected = true,
                        isBlocked = existing?.isBlocked ?: false,
                        isArchived = false,
                        latencyMs = existing?.latencyMs ?: 0L,
                        publicKeyBase64 = validPub ?: existing?.publicKeyBase64.orEmpty(),
                        isKeyVerified = (validPub != null) || (existing?.isKeyVerified == true)
                    )
                )
                firebaseService.logPeerConnected(trimmedIp, isManual = true)
                selectPeer(trimmedIp, peerName)
                _pendingDeepLinkToChat.value = true
            }
        }
    }

    fun computeSafetyNumber(peerAddress: String): String? {
        val pubKey = p2pManager.getPeerPublicKey(peerAddress)
            ?: savedPeers.value.find { it.address == peerAddress }?.publicKeyBase64
        if (pubKey.isNullOrBlank()) return null
        return p2pManager.cryptoManager.computeSafetyNumber(pubKey)
    }

    fun runKeyHandshake(peerAddress: String) {
        if (peerAddress.isBlank() || peerAddress == "GROUP") return
        viewModelScope.launch {
            val remotePub = p2pManager.exchangeKeyWithPeer(peerAddress)
            if (remotePub != null) {
                val existing = chatDao.getPeer(peerAddress)
                if (existing != null) {
                    val stillVerified = existing.isKeyVerified && existing.publicKeyBase64 == remotePub
                    chatDao.updatePeerPublicKey(peerAddress, remotePub, stillVerified)
                }
                _uiMessageEvent.tryEmit("ECDH P-256 key handshake verified (AES-256-GCM active).")
            } else {
                _uiMessageEvent.tryEmit("Peer is offline; key exchange will run automatically on connect.")
            }
        }
    }

    fun togglePeerKeyVerified(peerAddress: String) {
        viewModelScope.launch {
            val peer = chatDao.getPeer(peerAddress) ?: return@launch
            val pubKey = peer.publicKeyBase64.ifBlank { p2pManager.getPeerPublicKey(peerAddress).orEmpty() }
            if (pubKey.isBlank()) {
                _uiMessageEvent.tryEmit("Exchange encryption keys first before verifying.")
                return@launch
            }
            val nextVerified = !peer.isKeyVerified
            chatDao.updatePeerPublicKey(peerAddress, pubKey, nextVerified)
            if (nextVerified) {
                p2pManager.registerPeerPublicKey(peerAddress, pubKey, isPinned = true)
                _uiMessageEvent.tryEmit("Peer encryption key pinned & verified.")
            } else {
                _uiMessageEvent.tryEmit("Peer key verification badge cleared.")
            }
        }
    }

    fun setAlwaysOnMeshEnabled(enabled: Boolean) {
        viewModelScope.launch {
            userPreferencesRepository.setAlwaysOnMeshEnabled(enabled)
        }
        if (enabled) {
            try {
                com.example.network.P2PMeshForegroundService.start(
                    getApplication(),
                    _uiState.value.myName,
                    _uiState.value.localIp
                )
                _uiMessageEvent.tryEmit("Always-On Mesh Service started.")
            } catch (e: Exception) {
                _uiMessageEvent.tryEmit("Could not start Mesh Service: ${e.message}")
            }
        } else {
            com.example.network.P2PMeshForegroundService.stop(getApplication())
            _uiMessageEvent.tryEmit("Always-On Mesh Service stopped.")
        }
    }

    fun openAttachmentFile(context: Context, filePath: String, mimeType: String) {
        p2pManager.fileTransferManager.openAttachmentWithSystemChooser(context, filePath, mimeType)
    }

    fun decodeAttachmentThumbnail(filePath: String): android.graphics.Bitmap? {
        return p2pManager.fileTransferManager.decodeImageThumbnail(filePath)
    }

    fun updateNickname(newName: String) {
        if (newName.isNotBlank()) {
            val trimmed = newName.trim()
            _uiState.update { it.copy(myName = trimmed) }
            viewModelScope.launch {
                userPreferencesRepository.setMyNickname(trimmed)
            }
            broadcastPresence()
        }
    }

    fun selectPeer(address: String?, name: String?) {
        val cachedPeer = if (address != null) savedPeers.value.find { it.address == address } else null
        _uiState.update {
            it.copy(
                selectedPeerAddress = address,
                selectedPeerName = name ?: address,
                isSelectedPeerBlocked = cachedPeer?.isBlocked == true,
                isPeerTyping = false,
                activePeerConnectionState = if (cachedPeer != null && !cachedPeer.isConnected && address != "GROUP") "OFFLINE" else "CONNECTED",
                isSearchActive = false,
                searchQuery = ""
            )
        }

        messageHistoryLoadingJob?.cancel()
        _isMessageHistoryLoading.value = address != null
        if (address != null) {
            messageHistoryLoadingJob = viewModelScope.launch {
                kotlinx.coroutines.delay(350)
                _isMessageHistoryLoading.value = false
            }
        }

        activeChatbotJob?.cancel()
        _isChatbotStreaming.value = false
        _chatbotMessages.value = chatbotHistoryStore.getHistory(address ?: "GLOBAL")

        if (address != null) {
            viewModelScope.launch {
                val peer = chatDao.getPeer(address)
                _uiState.update { state ->
                    if (state.selectedPeerAddress == address) {
                        state.copy(isSelectedPeerBlocked = peer?.isBlocked == true)
                    } else {
                        state
                    }
                }
                markSelectedChatAsRead()
            }
        }
    }

    fun setThemeMode(mode: String) {
        viewModelScope.launch {
            userPreferencesRepository.setThemeMode(mode)
        }
        firebaseService.logThemeChanged(mode)
    }

    fun setAppLanguage(languageCode: String) {
        viewModelScope.launch {
            userPreferencesRepository.setAppLanguage(languageCode)
        }
    }

    fun markSelectedChatAsRead() {
        val address = _uiState.value.selectedPeerAddress ?: return
        viewModelScope.launch {
            chatDao.markIncomingMessagesAsRead(address)
            p2pManager.sendReadReceipt(address, _uiState.value.myName)
        }
    }

    fun toggleReaction(message: ChatMessage, emoji: String) {
        viewModelScope.launch {
            val existing = message.reactions.split(",").filter { it.isNotBlank() }.toMutableList()
            val isAdding = !existing.contains(emoji)
            if (isAdding) {
                existing.add(emoji)
            } else {
                existing.remove(emoji)
            }
            val updatedReactions = existing.joinToString(",")
            chatDao.updateMessageReactions(message.id, updatedReactions)
            if (isAdding) {
                firebaseService.logReactionAdded(emoji)
            }

            if (message.peerAddress != "GROUP" && message.peerAddress != "127.0.0.1") {
                p2pManager.sendReaction(
                    targetIp = message.peerAddress,
                    myName = _uiState.value.myName,
                    msgTimestamp = message.timestamp,
                    reactionEmoji = emoji,
                    isAdded = isAdding
                )
            }
        }
    }

    fun setGlobalSearchQuery(query: String) {
        _globalSearchQuery.value = query
    }

    fun exportTranscriptAsText(messages: List<ChatMessage>, peerName: String): String {
        val sb = StringBuilder()
        sb.appendLine("==========================================")
        sb.appendLine("P2P CONNECT - CHAT TRANSCRIPT")
        sb.appendLine("Peer: $peerName")
        sb.appendLine("Exported At: ${java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.getDefault()).format(java.util.Date())}")
        sb.appendLine("==========================================\n")
        val sdf = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.getDefault())
        for (msg in messages) {
            val dateStr = sdf.format(java.util.Date(msg.timestamp))
            val sender = if (msg.isOutgoing) "You" else msg.senderName
            val statusText = if (msg.isOutgoing) " [${msg.status}]" else ""
            val attachment = if (msg.attachmentType != "NONE") " <Attachment: ${msg.attachmentType}>" else ""
            val reactions = if (msg.reactions.isNotBlank()) " (Reactions: ${msg.reactions})" else ""
            sb.appendLine("[$dateStr] $sender: ${msg.text}$attachment$reactions$statusText")
        }
        return sb.toString()
    }

    fun exportTranscriptAsJson(messages: List<ChatMessage>, peerName: String): String {
        val jsonArray = org.json.JSONArray()
        val sdf = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        for (msg in messages) {
            val obj = org.json.JSONObject().apply {
                put("id", msg.id)
                put("peerAddress", msg.peerAddress)
                put("senderName", msg.senderName)
                put("text", msg.text)
                put("timestamp", msg.timestamp)
                put("isoTime", sdf.format(java.util.Date(msg.timestamp)))
                put("isOutgoing", msg.isOutgoing)
                put("status", msg.status)
                put("attachmentType", msg.attachmentType)
                put("attachmentData", msg.attachmentData)
                put("reactions", msg.reactions)
            }
            jsonArray.put(obj)
        }
        val root = org.json.JSONObject().apply {
            put("peerName", peerName)
            put("exportedAt", System.currentTimeMillis())
            put("messagesCount", messages.size)
            put("messages", jsonArray)
        }
        return root.toString(2)
    }

    fun toggleBlockSelectedPeer() {
        val address = _uiState.value.selectedPeerAddress ?: return
        if (_uiState.value.isSelectedPeerBlocked) {
            unblockPeer(address)
        } else {
            blockPeer(address)
        }
    }

    fun blockPeer(address: String) {
        viewModelScope.launch {
            chatDao.updatePeerBlockedStatus(address, true)
            val blocked = chatDao.getAllPeersList().filter { it.isBlocked }.map { it.address }.toSet()
            p2pManager.setBlockedPeers(blocked)
            firebaseService.logPeerBlocked(address)
            if (_uiState.value.selectedPeerAddress == address) {
                _uiState.update { if (it.selectedPeerAddress == address) it.copy(isSelectedPeerBlocked = true) else it }
            }
        }
    }

    fun unblockPeer(address: String) {
        viewModelScope.launch {
            chatDao.updatePeerBlockedStatus(address, false)
            val blocked = chatDao.getAllPeersList().filter { it.isBlocked }.map { it.address }.toSet()
            p2pManager.setBlockedPeers(blocked)
            firebaseService.logEvent("peer_unblocked", mapOf("peer_hash" to address.hashCode().toString()))
            if (_uiState.value.selectedPeerAddress == address) {
                _uiState.update { if (it.selectedPeerAddress == address) it.copy(isSelectedPeerBlocked = false) else it }
            }
        }
    }

    fun broadcastPresence() {
        p2pManager.broadcastPresence(_uiState.value.myName)
    }

    fun addManualPeer(address: String, name: String, publicKeyBase64: String? = null) {
        viewModelScope.launch {
            if (address.isNotBlank()) {
                val trimmedIp = address.trim()
                val peerName = if (name.isBlank()) trimmedIp else name.trim()
                val existing = chatDao.getPeer(trimmedIp)
                val validPub = publicKeyBase64?.trim()?.takeIf { p2pManager.cryptoManager.isValidPublicKey(it) }
                if (validPub != null) {
                    p2pManager.registerPeerPublicKey(trimmedIp, validPub, isPinned = true)
                }
                chatDao.insertPeer(
                    ChatPeer(
                        address = trimmedIp,
                        name = peerName,
                        lastSeen = System.currentTimeMillis(),
                        isConnected = true,
                        isBlocked = existing?.isBlocked ?: false,
                        isArchived = false,
                        latencyMs = existing?.latencyMs ?: 0L,
                        publicKeyBase64 = validPub ?: existing?.publicKeyBase64.orEmpty(),
                        isKeyVerified = (validPub != null) || (existing?.isKeyVerified == true)
                    )
                )
                firebaseService.logPeerConnected(trimmedIp, isManual = true)
                selectPeer(trimmedIp, peerName)
            }
        }
    }

    fun sendMessage(text: String) {
        sendAttachment(text, "NONE", "")
    }

    fun sendAttachment(text: String, attachmentType: String, attachmentData: String) {
        val targetIp = _uiState.value.selectedPeerAddress ?: return
        if (text.isBlank() && attachmentType == "NONE") return

        val myName = _uiState.value.myName
        viewModelScope.launch {
            firebaseService.logMessageSent(
                type = if (attachmentType != "NONE") attachmentType else "TEXT",
                isEncrypted = true,
                hasAttachment = attachmentType != "NONE",
                isScheduled = false
            )

            val msgTimestamp = System.currentTimeMillis()
            if (targetIp == "GROUP") {
                val outgoingMsg = ChatMessage(
                    peerAddress = "GROUP",
                    senderName = myName,
                    text = text.trim(),
                    timestamp = msgTimestamp,
                    isOutgoing = true,
                    status = "DELIVERED",
                    attachmentType = attachmentType,
                    attachmentData = attachmentData
                )
                chatDao.insertMessage(outgoingMsg)

                val allPeers = chatDao.getAllPeersList()
                for (peer in allPeers) {
                    if (!peer.isBlocked && peer.address != "GROUP") {
                        p2pManager.sendMessage(
                            targetIp = peer.address,
                            text = text.trim(),
                            myName = myName,
                            attachmentType = attachmentType,
                            attachmentData = attachmentData,
                            messageTimestamp = msgTimestamp
                        )
                    }
                }
                return@launch
            }

            val peer = chatDao.getPeer(targetIp)
            if (peer?.isBlocked == true) {
                return@launch
            }

            val outgoingMsg = ChatMessage(
                peerAddress = targetIp,
                senderName = myName,
                text = text.trim(),
                timestamp = msgTimestamp,
                isOutgoing = true,
                status = "SENT",
                attachmentType = attachmentType,
                attachmentData = attachmentData
            )
            val insertedId = chatDao.insertMessage(outgoingMsg)

            val success = p2pManager.sendMessage(
                targetIp = targetIp,
                text = text.trim(),
                myName = myName,
                attachmentType = attachmentType,
                attachmentData = attachmentData,
                messageTimestamp = msgTimestamp
            )
            val updatedStatus = if (success) "DELIVERED" else "FAILED"
            chatDao.updateMessageStatus(insertedId, updatedStatus)
            if (!success) {
                _uiMessageEvent.tryEmit("Peer unreachable. Tap the failed message to retry.")
            }
        }
    }

    fun retryFailedMessage(message: ChatMessage) {
        viewModelScope.launch {
            chatDao.updateMessageStatus(message.id, "SENT")
            val success = tryStreamedRetryIfApplicable(message) ?: p2pManager.sendMessage(
                targetIp = message.peerAddress,
                text = message.text,
                myName = _uiState.value.myName,
                attachmentType = message.attachmentType,
                attachmentData = message.attachmentData,
                messageTimestamp = message.timestamp
            )
            chatDao.updateMessageStatus(message.id, if (success) "DELIVERED" else "FAILED")
            if (success) {
                _uiMessageEvent.tryEmit("Message delivered.")
            } else {
                _uiMessageEvent.tryEmit("Retry failed. Check that the peer is online on the same Wi-Fi.")
            }
        }
    }

    private suspend fun tryStreamedRetryIfApplicable(message: ChatMessage): Boolean? {
        if (message.attachmentType == "NONE" || !message.attachmentData.trim().startsWith("{")) return null
        return try {
            val meta = org.json.JSONObject(message.attachmentData)
            val filePath = meta.optString("filePath", "")
            if (filePath.isBlank()) return null
            val safeFile = p2pManager.fileTransferManager.resolveSafeAttachmentFile(filePath) ?: return false
            val prepared = com.example.network.PreparedLocalAttachment(
                file = safeFile,
                fileName = meta.optString("fileName", safeFile.name),
                mimeType = meta.optString("mimeType", "application/octet-stream"),
                fileSizeBytes = meta.optLong("fileSizeBytes", safeFile.length()),
                fileSizeFormatted = meta.optString("fileSize", com.example.network.FileTransferManager.formatBytes(safeFile.length())),
                sha256 = meta.optString("sha256", ""),
                attachmentType = message.attachmentType,
                metadataJson = message.attachmentData
            )
            p2pManager.sendStreamedFile(
                targetIp = message.peerAddress,
                myName = _uiState.value.myName,
                attachment = prepared,
                messageTimestamp = message.timestamp
            )
        } catch (_: Exception) {
            null
        }
    }

    fun deleteMessage(messageId: Long) {
        viewModelScope.launch {
            chatDao.deleteMessage(messageId)
        }
    }

    fun setSearchQuery(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun setSearchActive(active: Boolean) {
        _uiState.update {
            it.copy(
                isSearchActive = active,
                searchQuery = if (!active) "" else it.searchQuery
            )
        }
    }

    fun toggleSearch() {
        setSearchActive(!_uiState.value.isSearchActive)
    }

    fun sendTypingSignal(isTyping: Boolean) {
        if (_uiState.value.selectedPeerAddress == null) return
        p2pManager.broadcastTyping(_uiState.value.myName, isTyping)
    }

    fun sendAttachmentFromUri(context: Context, uri: android.net.Uri, isImage: Boolean) {
        val targetIp = _uiState.value.selectedPeerAddress ?: return
        viewModelScope.launch {
            try {
                val maxMb = maxAttachmentSizeMb.value.coerceIn(5L, 50L)
                val maxBytes = maxMb * 1024L * 1024L

                val prepared = p2pManager.fileTransferManager.prepareAttachmentFromUri(
                    uri = uri,
                    isImageHint = isImage,
                    maxBytes = maxBytes
                )
                if (prepared == null) {
                    _uiMessageEvent.tryEmit("Attachment is empty or exceeds the $maxMb MB streamed transfer limit.")
                    return@launch
                }

                sendPreparedAttachment(targetIp, prepared)
            } catch (e: Exception) {
                android.util.Log.e("ChatViewModel", "Error processing attachment Uri", e)
                com.example.util.P2PExceptionHandler.recordGeneralException(e, "ATTACHMENT_PROCESSING")
                _uiMessageEvent.tryEmit("Could not read selected attachment.")
            }
        }
    }

    fun sendImageBitmap(bitmap: android.graphics.Bitmap) {
        val targetIp = _uiState.value.selectedPeerAddress ?: return
        viewModelScope.launch {
            try {
                val prepared = p2pManager.fileTransferManager.prepareAttachmentFromBitmap(bitmap)
                if (prepared == null) {
                    _uiMessageEvent.tryEmit("Could not save captured photo.")
                    return@launch
                }
                sendPreparedAttachment(targetIp, prepared)
            } catch (e: Exception) {
                android.util.Log.e("ChatViewModel", "Error sending camera bitmap", e)
                com.example.util.P2PExceptionHandler.recordGeneralException(e, "CAMERA_ATTACHMENT")
            }
        }
    }

    private suspend fun sendPreparedAttachment(
        targetIp: String,
        prepared: com.example.network.PreparedLocalAttachment
    ) {
        val myName = _uiState.value.myName
        val msgTimestamp = System.currentTimeMillis()

        firebaseService.logFileShared(
            fileName = prepared.fileName,
            fileSizeBytes = prepared.fileSizeBytes,
            mimeType = prepared.mimeType,
            isSuccess = true,
            transferMode = "P2P_BINARY_STREAM_E2EE"
        )

        if (targetIp == "GROUP") {
            val outgoingMsg = ChatMessage(
                peerAddress = "GROUP",
                senderName = myName,
                text = "",
                timestamp = msgTimestamp,
                isOutgoing = true,
                status = "DELIVERED",
                attachmentType = prepared.attachmentType,
                attachmentData = prepared.metadataJson
            )
            chatDao.insertMessage(outgoingMsg)
            val allPeers = chatDao.getAllPeersList()
            for (peer in allPeers) {
                if (!peer.isBlocked && peer.address != "GROUP") {
                    p2pManager.sendStreamedFile(peer.address, myName, prepared, msgTimestamp)
                }
            }
            return
        }

        val peer = chatDao.getPeer(targetIp)
        if (peer?.isBlocked == true) return

        val outgoingMsg = ChatMessage(
            peerAddress = targetIp,
            senderName = myName,
            text = "",
            timestamp = msgTimestamp,
            isOutgoing = true,
            status = "SENT",
            attachmentType = prepared.attachmentType,
            attachmentData = prepared.metadataJson
        )
        val insertedId = chatDao.insertMessage(outgoingMsg)

        val success = p2pManager.sendStreamedFile(
            targetIp = targetIp,
            myName = myName,
            attachment = prepared,
            messageTimestamp = msgTimestamp
        )
        chatDao.updateMessageStatus(insertedId, if (success) "DELIVERED" else "FAILED")
        if (!success) {
            _uiMessageEvent.tryEmit("File stream failed. Tap the message to retry.")
        }
    }

    fun reconnectPeer(address: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(activePeerConnectionState = "RECONNECTING") }
            kotlinx.coroutines.delay(600)
            val existing = chatDao.getPeer(address)
            val peerName = existing?.name ?: _uiState.value.selectedPeerName ?: address
            val latency = p2pManager.pingPeer(address)
            val isConnected = latency >= 0
            val presenceState = if (isConnected) "ONLINE" else "OFFLINE"
            chatDao.insertPeer(
                ChatPeer(
                    address = address,
                    name = peerName,
                    lastSeen = System.currentTimeMillis(),
                    isConnected = isConnected,
                    presenceState = presenceState,
                    isBlocked = existing?.isBlocked ?: false,
                    isArchived = existing?.isArchived ?: false,
                    latencyMs = if (latency >= 0) latency else (existing?.latencyMs ?: 0L),
                    publicKeyBase64 = existing?.publicKeyBase64?.ifBlank { p2pManager.getPeerPublicKey(address).orEmpty() }
                        ?: p2pManager.getPeerPublicKey(address).orEmpty(),
                    isKeyVerified = existing?.isKeyVerified ?: false
                )
            )
            if (isConnected && address != "GROUP") {
                p2pManager.exchangeKeyWithPeer(address)
            }
            _uiState.update { state ->
                if (state.selectedPeerAddress == address) {
                    state.copy(activePeerConnectionState = if (isConnected) "CONNECTED" else "OFFLINE")
                } else {
                    state
                }
            }
        }
    }

    fun pingSelectedPeer() {
        val targetIp = _uiState.value.selectedPeerAddress ?: return
        reconnectPeer(targetIp)
    }

    fun scheduleMessage(
        text: String,
        scheduledTime: Long
    ) {
        val target = _uiState.value.selectedPeerAddress ?: return
        scheduleMessage(target, text, scheduledTime)
    }

    fun scheduleMessage(
        targetAddress: String,
        text: String,
        scheduledTime: Long,
        attachmentType: String = "NONE",
        attachmentData: String = ""
    ) {
        if (text.isBlank() && attachmentType == "NONE") return
        val myName = _uiState.value.myName
        viewModelScope.launch {
            val msg = ChatMessage(
                peerAddress = targetAddress,
                senderName = myName,
                text = text.trim(),
                timestamp = scheduledTime,
                isOutgoing = true,
                status = "SCHEDULED",
                attachmentType = attachmentType,
                attachmentData = attachmentData,
                scheduledTime = scheduledTime
            )
            chatDao.insertMessage(msg)
        }
    }

    private suspend fun processPendingScheduledMessages() {
        if (!isProcessingScheduled.compareAndSet(false, true)) return
        try {
            val now = System.currentTimeMillis()
            val pending = chatDao.getPendingScheduledMessages(now)
            val myName = _uiState.value.myName

            for (msg in pending) {
                val peerAddress = msg.peerAddress
                val sendTimestamp = System.currentTimeMillis()
                if (peerAddress == "GROUP") {
                    val allPeers = chatDao.getAllPeersList()
                    var anySent = false
                    for (peer in allPeers) {
                        if (!peer.isBlocked && peer.address != "GROUP") {
                            val ok = p2pManager.sendMessage(
                                targetIp = peer.address,
                                text = msg.text,
                                myName = myName,
                                attachmentType = msg.attachmentType,
                                attachmentData = msg.attachmentData,
                                messageTimestamp = sendTimestamp
                            )
                            if (ok) anySent = true
                        }
                    }
                    chatDao.updateMessageStatusAndTimestamp(msg.id, if (anySent) "DELIVERED" else "SENT", sendTimestamp)
                } else {
                    val peer = chatDao.getPeer(peerAddress)
                    if (peer?.isBlocked == true) {
                        chatDao.updateMessageStatus(msg.id, "FAILED")
                        continue
                    }
                    val isDiscovered = p2pManager.discoveredPeers.value.containsKey(peerAddress)
                    if (peer?.isConnected == true || isDiscovered) {
                        val success = p2pManager.sendMessage(
                            targetIp = peerAddress,
                            text = msg.text,
                            myName = myName,
                            attachmentType = msg.attachmentType,
                            attachmentData = msg.attachmentData,
                            messageTimestamp = sendTimestamp
                        )
                        if (success) {
                            chatDao.updateMessageStatusAndTimestamp(msg.id, "DELIVERED", sendTimestamp)
                        }
                    }
                }
            }
        } finally {
            isProcessingScheduled.set(false)
        }
    }

    fun archivePeer(address: String) {
        viewModelScope.launch {
            chatDao.updatePeerArchivedStatus(address, true)
            _uiState.update { state ->
                if (state.selectedPeerAddress == address) {
                    state.copy(selectedPeerAddress = null, selectedPeerName = null)
                } else {
                    state
                }
            }
        }
    }

    fun unarchivePeer(address: String) {
        viewModelScope.launch {
            chatDao.updatePeerArchivedStatus(address, false)
        }
    }

    fun toggleDiagnosticOverlay() {
        val current = isDiagnosticOverlayVisible.value
        viewModelScope.launch {
            userPreferencesRepository.setDiagnosticOverlayVisible(!current)
        }
    }

    fun setSoundNotificationsEnabled(enabled: Boolean) {
        audioNotifier.setSoundEnabled(enabled)
        viewModelScope.launch {
            userPreferencesRepository.setSoundEnabled(enabled)
        }
    }

    fun setHapticEnabled(enabled: Boolean) {
        audioNotifier.setHapticEnabled(enabled)
        viewModelScope.launch {
            userPreferencesRepository.setHapticEnabled(enabled)
        }
    }

    fun setPowerSaverEnabled(enabled: Boolean) {
        p2pManager.setForcePowerSaver(enabled)
        viewModelScope.launch {
            userPreferencesRepository.setPowerSaverEnabled(enabled)
            P2PBackgroundSyncScheduler.schedulePeriodicSync(getApplication(), enabled)
        }
    }

    fun setBackgroundSyncEnabled(enabled: Boolean) {
        viewModelScope.launch {
            userPreferencesRepository.setBackgroundSyncEnabled(enabled)
            if (enabled) {
                val powerSaver = isPowerSaverEnabled.value
                P2PBackgroundSyncScheduler.schedulePeriodicSync(getApplication(), powerSaver)
            } else {
                P2PBackgroundSyncScheduler.cancelBackgroundSync(getApplication())
            }
        }
    }

    fun triggerImmediateBackgroundSync() {
        P2PBackgroundSyncScheduler.triggerOneTimeSync(getApplication())
    }

    fun dismissWifiSwitchBanner() {
        connectivityMonitor.dismissWifiSwitchBanner()
    }

    fun clearHistory() {
        viewModelScope.launch {
            chatDao.clearMessages()
        }
    }

    fun setAutoArchiveEnabled(enabled: Boolean) {
        viewModelScope.launch {
            userPreferencesRepository.setAutoArchiveEnabled(enabled)
        }
        if (enabled) {
            runAutoArchive()
        }
    }

    fun runAutoArchive() {
        viewModelScope.launch {
            val thirtyDaysAgo = System.currentTimeMillis() - (30L * 24 * 60 * 60 * 1000)
            val peers = chatDao.getAllPeersList()
            for (peer in peers) {
                if (peer.lastSeen < thirtyDaysAgo && !peer.isArchived) {
                    chatDao.updatePeerArchivedStatus(peer.address, true)
                }
            }
        }
    }

    private fun updateDailyDataStats(bytes: Long, isOutgoing: Boolean) {
        val sdf = java.text.SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val todayStr = sdf.format(java.util.Date())
        val prefs = getApplication<Application>().getSharedPreferences("p2p_prefs", Context.MODE_PRIVATE)
        val key = if (isOutgoing) "data_sent_$todayStr" else "data_recv_$todayStr"
        val current = prefs.getLong(key, 0L)
        prefs.edit { putLong(key, current + bytes) }
    }

    fun getDailyDataStats(): List<Pair<String, Pair<Long, Long>>> {
        val sdf = java.text.SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val labelSdf = java.text.SimpleDateFormat("E", Locale.getDefault())
        val prefs = getApplication<Application>().getSharedPreferences("p2p_prefs", Context.MODE_PRIVATE)
        val calendar = java.util.Calendar.getInstance()
        val stats = mutableListOf<Pair<String, Pair<Long, Long>>>()

        for (i in 0 until 7) {
            val date = calendar.time
            val dateStr = sdf.format(date)
            val label = labelSdf.format(date)
            
            val sent = prefs.getLong("data_sent_$dateStr", 0L)
            val recv = prefs.getLong("data_recv_$dateStr", 0L)
            stats.add(Pair(label, Pair(sent, recv)))
            calendar.add(java.util.Calendar.DAY_OF_YEAR, -1)
        }
        
        return stats.reversed()
    }

    // --- Voice Recording & Audio Playback ---

    fun startVoiceRecording(): Boolean {
        return voiceRecorderManager.startRecording()
    }

    fun cancelVoiceRecording() {
        voiceRecorderManager.cancelRecording()
    }

    fun sendVoiceRecording() {
        viewModelScope.launch {
            val clipResult = voiceRecorderManager.stopRecordingAsync()
            if (clipResult != null) {
                val jsonMeta = org.json.JSONObject().apply {
                    put("durationSec", clipResult.durationSec)
                    put("base64", clipResult.base64Audio)
                    put("fileName", clipResult.fileName)
                    put("fileSize", clipResult.fileSize)
                    put("mimeType", "audio/mp4")
                }.toString()
                firebaseService.logVoiceClipRecorded(
                    durationSec = clipResult.durationSec,
                    sizeKb = clipResult.sizeBytes / 1024f
                )
                sendAttachment(text = "", attachmentType = "VOICE", attachmentData = jsonMeta)
            }
        }
    }

    fun togglePlayVoice(messageId: Long, base64Audio: String) {
        firebaseService.logVoiceClipPlayed(0)
        voiceRecorderManager.playVoiceClip(messageId, base64Audio)
    }

    fun stopVoicePlayback() {
        voiceRecorderManager.stopPlayback()
    }

    // --- Auto-Purge Old Messages Settings & Operations ---

    fun setAutoPurgeDuration(duration: String) {
        viewModelScope.launch {
            userPreferencesRepository.setAutoPurgeDuration(duration)
        }
        if (duration != "OFF" && isAutoPurgeEnabled.value) {
            viewModelScope.launch {
                purgeOldMessages(duration)
            }
        }
    }

    suspend fun purgeOldMessages(durationKey: String = autoPurgeDuration.value): Int {
        val durationMillis = when (durationKey) {
            "24_HOURS" -> 24L * 60 * 60 * 1000
            "7_DAYS" -> 7L * 24 * 60 * 60 * 1000
            "30_DAYS" -> 30L * 24 * 60 * 60 * 1000
            "90_DAYS" -> 90L * 24 * 60 * 60 * 1000
            else -> return 0
        }
        val cutoff = System.currentTimeMillis() - durationMillis
        val deletedCount = chatDao.purgeMessagesOlderThan(cutoff)
        if (deletedCount > 0) {
            firebaseService.logMessagesPurged(deletedCount, durationKey)
        }
        return deletedCount
    }

    suspend fun getPurgeCandidateCount(durationKey: String = autoPurgeDuration.value): Int {
        val durationMillis = when (durationKey) {
            "24_HOURS" -> 24L * 60 * 60 * 1000
            "7_DAYS" -> 7L * 24 * 60 * 60 * 1000
            "30_DAYS" -> 30L * 24 * 60 * 60 * 1000
            "90_DAYS" -> 90L * 24 * 60 * 60 * 1000
            else -> return 0
        }
        val cutoff = System.currentTimeMillis() - durationMillis
        return chatDao.countMessagesOlderThan(cutoff)
    }

    // --- Firebase Free Services Diagnostic & Configuration ---

    fun testFirebaseDiagnostics() {
        firebaseService.sendTestDiagnosticCrashlyticsLog()
    }

    fun refreshRemoteConfig() {
        firebaseService.fetchRemoteConfig()
    }

    fun logCustomScreenView(screenName: String) {
        firebaseService.logScreenView(screenName)
    }

    fun verifyAppCheck(forceRefresh: Boolean = false, onComplete: (com.example.util.AppCheckVerificationResult) -> Unit = {}) {
        firebaseService.verifyTrafficIntegrity(forceRefresh, onComplete)
    }

    fun updateRemoteFeatureFlag(key: String, enabled: Boolean) {
        firebaseService.updateRemoteFeatureFlag(key, enabled)
    }

    fun updateRemoteConfigLong(key: String, value: Long) {
        firebaseService.updateRemoteConfigLong(key, value)
    }

    fun updateRemoteBanner(bannerText: String) {
        firebaseService.updateRemoteBanner(bannerText)
    }

    fun updateRemoteAccentColor(colorHex: String) {
        firebaseService.updateRemoteAccentColor(colorHex)
    }

    fun clearDiagnosticLogs() {
        com.example.util.P2PExceptionHandler.clearDiagnosticLogs()
    }

    val bleFallbackStatus: StateFlow<String> = p2pManager.bleFallbackStatus
    val blePeers: StateFlow<Map<String, com.example.network.BleDiscoveredPeer>> = p2pManager.blePeers

    fun connectToPeerFromQrScan(ip: String, name: String, publicKeyBase64: String? = null) {
        val trimmedIp = ip.trim()
        val cleanName = name.trim().ifBlank { trimmedIp }
        if (trimmedIp.isBlank()) return
        // Select immediately so navigating to ChatScreen displays the scanned peer right away
        selectPeer(trimmedIp, cleanName)
        viewModelScope.launch {
            val existing = chatDao.getPeer(trimmedIp)
            val validPub = publicKeyBase64?.trim()?.takeIf { p2pManager.cryptoManager.isValidPublicKey(it) }
            if (validPub != null) {
                p2pManager.registerPeerPublicKey(trimmedIp, validPub, isPinned = true)
            }
            p2pManager.registerDiscoveredPeer(trimmedIp, cleanName, "QR_HANDSHAKE")
            chatDao.insertPeer(
                ChatPeer(
                    address = trimmedIp,
                    name = cleanName,
                    lastSeen = System.currentTimeMillis(),
                    isConnected = true,
                    isBlocked = existing?.isBlocked ?: false,
                    isArchived = false,
                    latencyMs = existing?.latencyMs ?: 0L,
                    publicKeyBase64 = validPub ?: existing?.publicKeyBase64.orEmpty(),
                    isKeyVerified = (validPub != null) || (existing?.isKeyVerified == true)
                )
            )
            val pingMs = p2pManager.pingPeer(trimmedIp)
            if (pingMs >= 0) {
                if (validPub == null) {
                    p2pManager.exchangeKeyWithPeer(trimmedIp)
                }
                val handshakeText = "🤝 E2EE P2P Handshake established via QR pairing!"
                val ts = System.currentTimeMillis()
                val sent = p2pManager.sendMessage(
                    targetIp = trimmedIp,
                    myName = _uiState.value.myName,
                    text = handshakeText,
                    messageTimestamp = ts
                )
                if (sent) {
                    chatDao.insertMessage(
                        ChatMessage(
                            peerAddress = trimmedIp,
                            senderName = _uiState.value.myName,
                            text = handshakeText,
                            timestamp = ts,
                            isOutgoing = true,
                            status = "DELIVERED"
                        )
                    )
                }
            }
        }
    }
    fun triggerDiscoveryRefresh() {
        _isDiscoveryLoading.value = true
        firebaseService.logPeerDiscoveryInitiated(
            triggerSource = "MANUAL_SCAN",
            subnetPrefix = networkStatus.value.subnetPrefix,
            broadcastPort = 8889,
            knownPeersCount = uiState.value.discoveredPeers.size
        )
        broadcastPresence()
        viewModelScope.launch {
            kotlinx.coroutines.delay(900)
            _isDiscoveryLoading.value = false
        }
    }

    // =========================================================================
    // Resilient 3-Tier AI Copilot, Quota Ledger & On-Device Fallback Actions
    // =========================================================================

    fun onAuthSessionChanged() {
        quotaManager.refreshAuthAndCloudListener()
        val snap = quotaManager.snapshot.value
        if (snap.isSignedIn) {
            _aiState.value = _aiState.value.copy(showRecoveryCard = false)
            _uiMessageEvent.tryEmit("Signed in · ${com.example.ai.AiModelConfig.SIGNED_IN_STARTER_MONTHLY_ALLOWANCE}/mo Starter Tier & Cloud Sync unlocked.")
        }
    }

    fun signOutGoogleSession(credentialManager: androidx.credentials.CredentialManager) {
        com.example.ai.signOutGoogleAccount(
            credentialManager = credentialManager,
            scope = viewModelScope,
            beforeFirebaseSignOut = { quotaManager.detachCloudListener() },
            onSignOutComplete = {
                quotaManager.refreshAuthAndCloudListener()
                _uiMessageEvent.tryEmit("Signed out. Switched to Guest mode (${com.example.ai.AiModelConfig.GUEST_MONTHLY_ALLOWANCE}/mo).")
            }
        )
    }

    fun toggleEcoLiteMode(enabled: Boolean) {
        viewModelScope.launch {
            quotaManager.toggleEcoLiteMode(enabled)
            _aiState.value = _aiState.value.copy(showSoftNudgeBanner = false)
            _uiMessageEvent.tryEmit(if (enabled) "Eco Lite AI Mode enabled" else "Standard Flash AI restored")
        }
    }

    fun claimMonthlyGraceCredits() {
        viewModelScope.launch {
            quotaManager.claimMonthlyGraceCredits()
                .onSuccess { granted ->
                    _aiState.value = _aiState.value.copy(
                        showRecoveryCard = false,
                        recoveryReason = com.example.ai.RecoveryReason.NONE
                    )
                    _uiMessageEvent.tryEmit("+$granted Free Grace Credits added for this month!")
                }
                .onFailure { err ->
                    _uiMessageEvent.tryEmit(err.message ?: "Already claimed this month.")
                }
        }
    }

    fun resetMonthlyQuotaCounts(force: Boolean = false) {
        viewModelScope.launch {
            val reset = quotaManager.resetMonthlyPeriodIfNeeded(forceReset = force)
            if (reset) {
                _aiState.value = _aiState.value.copy(
                    showRecoveryCard = false,
                    showSoftNudgeBanner = false,
                    recoveryReason = com.example.ai.RecoveryReason.NONE
                )
                _uiMessageEvent.tryEmit("Monthly AI quota reset for ${quotaManager.snapshot.value.dateIso}.")
            }
        }
    }

    fun getMaskedByokHint(): String = byokKeyStore.getMaskedKeyHint()

    fun saveByokApiKey(rawKey: String): Boolean {
        val ok = byokKeyStore.saveApiKey(rawKey)
        quotaManager.refreshByokFlag()
        if (ok) {
            _aiState.value = _aiState.value.copy(showRecoveryCard = false, showSoftNudgeBanner = false)
            _uiMessageEvent.tryEmit("Personal Gemini API key saved in Android Keystore.")
        } else {
            _uiMessageEvent.tryEmit("Invalid API key format.")
        }
        return ok
    }

    fun clearByokApiKey() {
        byokKeyStore.clearApiKey()
        quotaManager.refreshByokFlag()
        _uiMessageEvent.tryEmit("Personal BYOK key removed.")
    }

    fun summarizeCurrentThread(forceEconomyLite: Boolean = false) {
        val peerAddress = _uiState.value.selectedPeerAddress ?: return
        val peerName = _uiState.value.selectedPeerName ?: peerAddress
        viewModelScope.launch {
            _aiState.value = _aiState.value.copy(
                isBusy = true,
                activeTaskLabel = "Summarizing thread...",
                lastFailedAction = "SUMMARY"
            )
            val msgs = chatDao.getMessagesForPeer(peerAddress).first()
            val result = aiRouter.summarizeThread(msgs, peerName, forceEconomyLite)
            _aiState.value = _aiState.value.copy(
                isBusy = false,
                activeTaskLabel = "",
                latestInsightTitle = "Thread Catch-Up · $peerName",
                latestInsightBody = result.data,
                latestTierUsed = result.tierUsed,
                latestStatusNotice = result.statusNotice,
                showSoftNudgeBanner = result.softNudgeActive,
                showRecoveryCard = result.recoveryReason != com.example.ai.RecoveryReason.NONE,
                recoveryReason = result.recoveryReason
            )
        }
    }

    fun translateMessageText(
        text: String,
        targetLanguageLabel: String,
        forceEconomyLite: Boolean = false
    ) {
        if (text.isBlank()) return
        lastTranslateInput = text to targetLanguageLabel
        viewModelScope.launch {
            _aiState.value = _aiState.value.copy(
                isBusy = true,
                activeTaskLabel = "Translating...",
                lastFailedAction = "TRANSLATE"
            )
            val result = aiRouter.translateMessage(text, targetLanguageLabel, forceEconomyLite)
            _aiState.value = _aiState.value.copy(
                isBusy = false,
                activeTaskLabel = "",
                latestInsightTitle = "Translation ($targetLanguageLabel)",
                latestInsightBody = result.data,
                latestTierUsed = result.tierUsed,
                latestStatusNotice = result.statusNotice,
                showSoftNudgeBanner = result.softNudgeActive,
                showRecoveryCard = result.recoveryReason != com.example.ai.RecoveryReason.NONE,
                recoveryReason = result.recoveryReason
            )
        }
    }

    fun analyzePhotoFromUri(context: Context, uri: android.net.Uri, question: String = "") {
        viewModelScope.launch {
            val bitmap = withContext(Dispatchers.IO) {
                try {
                    val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    context.contentResolver.openInputStream(uri)?.use { stream ->
                        android.graphics.BitmapFactory.decodeStream(stream, null, bounds)
                    }
                    var sample = 1
                    val maxEdge = com.example.ai.AiModelConfig.MAX_UPLOAD_IMAGE_DIMENSION_PX * 2
                    while ((bounds.outWidth / sample) > maxEdge || (bounds.outHeight / sample) > maxEdge) {
                        sample *= 2
                    }
                    val opts = android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }
                    context.contentResolver.openInputStream(uri)?.use { stream ->
                        android.graphics.BitmapFactory.decodeStream(stream, null, opts)
                    }
                } catch (e: Exception) {
                    android.util.Log.e("ChatViewModel", "Failed to decode photo for AI Vision Check", e)
                    null
                }
            }
            if (bitmap == null) {
                _uiMessageEvent.tryEmit("Could not read selected photo.")
                return@launch
            }
            lastVisionBitmap = bitmap
            runVisionAnalysisBitmap(bitmap, question, forceEconomyLite = false)
        }
    }

    private suspend fun runVisionAnalysisBitmap(
        bitmap: android.graphics.Bitmap,
        question: String,
        forceEconomyLite: Boolean
    ) {
        _aiState.value = _aiState.value.copy(
            isBusy = true,
            activeTaskLabel = "Checking photo...",
            lastFailedAction = "VISION"
        )
        val result = aiRouter.analyzePhoto(bitmap, question, forceEconomyLite)
        _aiState.value = _aiState.value.copy(
            isBusy = false,
            activeTaskLabel = "",
            latestInsightTitle = "Photo Vision Check",
            latestInsightBody = result.data,
            latestTierUsed = result.tierUsed,
            latestStatusNotice = result.statusNotice,
            showSoftNudgeBanner = result.softNudgeActive,
            showRecoveryCard = result.recoveryReason != com.example.ai.RecoveryReason.NONE,
            recoveryReason = result.recoveryReason
        )
    }

    fun startSpeechDictation(onTranscriptReady: (String) -> Unit) {
        _aiState.value = _aiState.value.copy(isDictating = true, liveDictationText = "")
        speechHelper.startListening(
            onPartial = { partial ->
                _aiState.value = _aiState.value.copy(liveDictationText = partial)
            },
            onFinal = { finalText ->
                _aiState.value = _aiState.value.copy(isDictating = false, liveDictationText = finalText)
                val peerAddress = _uiState.value.selectedPeerAddress ?: "LOCAL"
                if (quotaManager.snapshot.value.isExhausted) {
                    pendingAudioMemoStore.addMemo(peerAddress, "dictation_${System.currentTimeMillis()}", finalText)
                    onTranscriptReady(com.example.ai.LocalReflexEngine.buildAudioCleanupDraft(finalText))
                    _aiState.value = _aiState.value.copy(
                        showRecoveryCard = true,
                        recoveryReason = com.example.ai.RecoveryReason.QUOTA_EXHAUSTED,
                        latestStatusNotice = "Raw transcript drafted locally & saved to Pending Memos"
                    )
                } else {
                    viewModelScope.launch {
                        _aiState.value = _aiState.value.copy(
                            isBusy = true,
                            activeTaskLabel = "Polishing voice draft...",
                            lastFailedAction = "AUDIO_CLEANUP"
                        )
                        val result = aiRouter.cleanupAudioTranscript(finalText)
                        _aiState.value = _aiState.value.copy(
                            isBusy = false,
                            activeTaskLabel = "",
                            latestStatusNotice = result.statusNotice,
                            showSoftNudgeBanner = result.softNudgeActive,
                            showRecoveryCard = result.recoveryReason != com.example.ai.RecoveryReason.NONE,
                            recoveryReason = result.recoveryReason
                        )
                        onTranscriptReady(result.data)
                    }
                }
            },
            onError = { errMsg ->
                _aiState.value = _aiState.value.copy(isDictating = false)
                _uiMessageEvent.tryEmit(errMsg)
            }
        )
    }

    fun stopSpeechDictation() {
        speechHelper.stopListening()
        _aiState.value = _aiState.value.copy(isDictating = false)
    }

    fun processPendingAudioMemo(memo: com.example.ai.PendingAudioMemo) {
        viewModelScope.launch {
            _aiState.value = _aiState.value.copy(isBusy = true, activeTaskLabel = "Polishing saved memo...")
            val result = aiRouter.cleanupAudioTranscript(memo.rawTranscript)
            if (result.tierUsed != com.example.ai.AiCapabilityTier.TIER_3_LOCAL_FALLBACK) {
                pendingAudioMemoStore.removeMemo(memo.id)
            }
            _aiState.value = _aiState.value.copy(
                isBusy = false,
                activeTaskLabel = "",
                latestInsightTitle = "Polished Voice Memo",
                latestInsightBody = result.data,
                latestTierUsed = result.tierUsed,
                latestStatusNotice = result.statusNotice,
                showRecoveryCard = result.recoveryReason != com.example.ai.RecoveryReason.NONE,
                recoveryReason = result.recoveryReason
            )
            _uiMessageEvent.tryEmit("Memo ready: ${result.data.take(60)}")
        }
    }

    fun deletePendingAudioMemo(id: String) {
        pendingAudioMemoStore.removeMemo(id)
    }

    fun craftPeerEmblem(seedPrompt: String, forceEconomyLite: Boolean = false) {
        val cleanSeed = seedPrompt.trim().ifBlank { _uiState.value.selectedPeerName ?: _uiState.value.myName }
        lastEmblemSeed = cleanSeed
        viewModelScope.launch {
            _aiState.value = _aiState.value.copy(
                isBusy = true,
                activeTaskLabel = "Crafting peer emblem...",
                lastFailedAction = "EMBLEM"
            )
            val result = aiRouter.craftPeerEmblemSpec(
                themePrompt = cleanSeed,
                ownerName = _uiState.value.myName,
                fingerprint = myShortFingerprint,
                forceEconomyLite = forceEconomyLite
            )
            val bmp = withContext(Dispatchers.Default) {
                com.example.ai.PeerEmblemCanvasGenerator.renderEmblemBitmap(result.data)
            }
            _aiState.value = _aiState.value.copy(
                isBusy = false,
                activeTaskLabel = "",
                generatedEmblemSpec = result.data,
                generatedEmblemBitmap = bmp,
                showSoftNudgeBanner = result.softNudgeActive,
                showRecoveryCard = result.recoveryReason != com.example.ai.RecoveryReason.NONE,
                recoveryReason = result.recoveryReason
            )
        }
    }

    fun sendGeneratedEmblemToChat() {
        val bmp = _aiState.value.generatedEmblemBitmap ?: return
        sendImageBitmap(bmp)
        _aiState.value = _aiState.value.copy(generatedEmblemBitmap = null, generatedEmblemSpec = null)
        _uiMessageEvent.tryEmit("Peer Emblem shared to chat!")
    }

    fun clearGeneratedEmblemPreview() {
        _aiState.value = _aiState.value.copy(generatedEmblemBitmap = null, generatedEmblemSpec = null)
    }

    fun sendChatbotMessage(prompt: String, forceEconomyLite: Boolean = false) {
        val cleanPrompt = prompt.trim()
        if (cleanPrompt.isBlank()) return

        val threadKey = _uiState.value.selectedPeerAddress ?: "GLOBAL"
        val peerName = _uiState.value.selectedPeerName ?: "Peer"
        lastChatbotPrompt = cleanPrompt

        activeChatbotJob?.cancel()

        val priorHistory = _chatbotMessages.value.filter { !it.isStreaming && it.text.isNotBlank() }
        val userTurn = com.example.ai.ChatbotTurn(
            role = com.example.ai.ChatbotRole.USER,
            text = cleanPrompt
        )
        val placeholderId = java.util.UUID.randomUUID().toString()
        val streamingTurn = com.example.ai.ChatbotTurn(
            id = placeholderId,
            role = com.example.ai.ChatbotRole.MODEL,
            text = "",
            isStreaming = true
        )

        _chatbotMessages.value = priorHistory + userTurn + streamingTurn
        _isChatbotStreaming.value = true
        _aiState.value = _aiState.value.copy(lastFailedAction = "CHATBOT")

        activeChatbotJob = viewModelScope.launch {
            try {
                val peerMessages = if (threadKey != "GLOBAL") {
                    chatDao.getMessagesForPeer(threadKey).first()
                } else {
                    emptyList()
                }
                aiRouter.streamChatbotTurn(
                    userMessage = cleanPrompt,
                    chatbotHistory = priorHistory,
                    peerMessages = peerMessages,
                    peerName = peerName,
                    localIp = _uiState.value.localIp,
                    peerCount = activePeers.value.size,
                    shortFingerprint = myShortFingerprint,
                    forceEconomyLite = forceEconomyLite
                ).collect { event ->
                    when (event) {
                        is com.example.ai.ChatbotStreamEvent.Delta -> {
                            _chatbotMessages.value = _chatbotMessages.value.map { turn ->
                                if (turn.id == placeholderId) {
                                    turn.copy(
                                        text = event.accumulatedText,
                                        tierUsed = event.tierUsed,
                                        isStreaming = true
                                    )
                                } else {
                                    turn
                                }
                            }
                        }

                        is com.example.ai.ChatbotStreamEvent.Completed -> {
                            val res = event.result
                            val finalized = _chatbotMessages.value.map { turn ->
                                if (turn.id == placeholderId) {
                                    turn.copy(
                                        text = res.data,
                                        tierUsed = res.tierUsed,
                                        isStreaming = false,
                                        fromCache = res.fromDedupCache,
                                        statusNotice = res.statusNotice
                                    )
                                } else {
                                    turn
                                }
                            }
                            _chatbotMessages.value = finalized
                            chatbotHistoryStore.saveHistory(threadKey, finalized)
                            _aiState.value = _aiState.value.copy(
                                showSoftNudgeBanner = res.softNudgeActive,
                                showRecoveryCard = res.recoveryReason != com.example.ai.RecoveryReason.NONE,
                                recoveryReason = res.recoveryReason,
                                latestStatusNotice = res.statusNotice
                            )
                        }
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.e("ChatViewModel", "Chatbot stream error", e)
                val peerMessages = if (threadKey != "GLOBAL") {
                    runCatching { chatDao.getMessagesForPeer(threadKey).first() }.getOrDefault(emptyList())
                } else {
                    emptyList()
                }
                val fallback = localReflexFallback(
                    userInput = cleanPrompt,
                    failureReason = e.localizedMessage ?: "Cloud error",
                    peerMessages = peerMessages
                )
                val finalized = _chatbotMessages.value.map { turn ->
                    if (turn.id == placeholderId) {
                        turn.copy(
                            text = fallback,
                            tierUsed = com.example.ai.AiCapabilityTier.TIER_3_LOCAL_FALLBACK,
                            isStreaming = false,
                            statusNotice = "Switched to Local Reflex Fallback (${e.localizedMessage ?: "error"})"
                        )
                    } else {
                        turn
                    }
                }
                _chatbotMessages.value = finalized
                chatbotHistoryStore.saveHistory(threadKey, finalized)
            } finally {
                _isChatbotStreaming.value = false
            }
        }
    }

    /**
     * Deterministic local 'reflex' fallback returning echo/repeating or live status updates
     * when cloud AI quota is exhausted or an API/network error occurs.
     */
    fun localReflexFallback(
        userInput: String,
        failureReason: String? = null,
        peerMessages: List<ChatMessage> = emptyList()
    ): String {
        val peerName = _uiState.value.selectedPeerName ?: "Peer"
        val history = _chatbotMessages.value.filter { !it.isStreaming && it.text.isNotBlank() }
        return com.example.ai.LocalReflexEngine.reflexFallback(
            userText = userInput,
            chatbotHistory = history,
            peerMessages = peerMessages,
            peerName = peerName,
            localIp = _uiState.value.localIp,
            peerCount = activePeers.value.size,
            shortFingerprint = myShortFingerprint,
            failureReason = failureReason
        )
    }

    fun clearChatbotHistory() {
        activeChatbotJob?.cancel()
        _isChatbotStreaming.value = false
        lastChatbotPrompt = null
        val threadKey = _uiState.value.selectedPeerAddress ?: "GLOBAL"
        chatbotHistoryStore.clearHistory(threadKey)
        _chatbotMessages.value = emptyList()
        _uiMessageEvent.tryEmit("Gemini conversation history cleared.")
    }

    fun retryLastAiActionWithEcoLite() {
        val last = _aiState.value.lastFailedAction
        _aiState.value = _aiState.value.copy(showRecoveryCard = false)
        when (last) {
            "CHATBOT" -> lastChatbotPrompt?.let { sendChatbotMessage(it, forceEconomyLite = true) }
            "SUMMARY" -> summarizeCurrentThread(forceEconomyLite = true)
            "TRANSLATE" -> lastTranslateInput?.let { translateMessageText(it.first, it.second, forceEconomyLite = true) }
            "VISION" -> lastVisionBitmap?.let { bmp ->
                viewModelScope.launch { runVisionAnalysisBitmap(bmp, "", forceEconomyLite = true) }
            }
            "EMBLEM" -> craftPeerEmblem(lastEmblemSeed, forceEconomyLite = true)
            else -> summarizeCurrentThread(forceEconomyLite = true)
        }
    }

    fun useLocalFallbackForLastAction() {
        val peerAddress = _uiState.value.selectedPeerAddress
        val peerName = _uiState.value.selectedPeerName ?: "Peer"
        val last = _aiState.value.lastFailedAction
        _aiState.value = _aiState.value.copy(showRecoveryCard = false)
        viewModelScope.launch {
            val msgs = if (peerAddress != null) chatDao.getMessagesForPeer(peerAddress).first() else emptyList()
            if (last == "CHATBOT" && !lastChatbotPrompt.isNullOrBlank()) {
                val prompt = lastChatbotPrompt!!
                val history = _chatbotMessages.value.filter { !it.isStreaming && it.text.isNotBlank() }
                val fallback = localReflexFallback(
                    userInput = prompt,
                    failureReason = "Monthly quota exceeded",
                    peerMessages = msgs
                )
                val updated = history + com.example.ai.ChatbotTurn(
                    role = com.example.ai.ChatbotRole.MODEL,
                    text = fallback,
                    tierUsed = com.example.ai.AiCapabilityTier.TIER_3_LOCAL_FALLBACK,
                    statusNotice = "Answered via Local Reflex Fallback (0 credits)"
                )
                _chatbotMessages.value = updated
                chatbotHistoryStore.saveHistory(peerAddress ?: "GLOBAL", updated)
            } else {
                val body = com.example.ai.LocalReflexEngine.summarizeMessagesLocally(msgs, peerName)
                _aiState.value = _aiState.value.copy(
                    latestInsightTitle = "Local Catch-Up (0 Credits)",
                    latestInsightBody = body,
                    latestTierUsed = com.example.ai.AiCapabilityTier.TIER_3_LOCAL_FALLBACK,
                    latestStatusNotice = "Offline zero-quota fallback used"
                )
            }
        }
    }

    fun dismissAiInsight() {
        _aiState.value = _aiState.value.copy(
            latestInsightTitle = null,
            latestInsightBody = null,
            latestTierUsed = null,
            latestStatusNotice = null
        )
    }

    fun dismissRecoveryCard() {
        _aiState.value = _aiState.value.copy(showRecoveryCard = false)
    }

    fun dismissSoftNudge() {
        _aiState.value = _aiState.value.copy(showSoftNudgeBanner = false)
    }

    override fun onCleared() {
        super.onCleared()
        activeChatbotJob?.cancel()
        messageHistoryLoadingJob?.cancel()
        lastVisionBitmap = null
        quotaManager.detachCloudListener()
        com.example.util.P2PExceptionHandler.detachFirebaseService()
        firebaseService.release()
        speechHelper.destroy()
        connectivityMonitor.unregister()
        voiceRecorderManager.release()
        audioNotifier.release()
        p2pManager.stop()
    }
}

data class ConversationalUiState(
    val messages: List<com.example.ai.ChatbotTurn> = emptyList(),
    val isStreaming: Boolean = false,
    val activeTier: com.example.ai.AiCapabilityTier = com.example.ai.AiCapabilityTier.TIER_1_PRIMARY,
    val remainingCredits: Int = com.example.ai.AiModelConfig.GUEST_MONTHLY_ALLOWANCE,
    val monthlyLimit: Int = com.example.ai.AiModelConfig.GUEST_MONTHLY_ALLOWANCE,
    val isQuotaExhausted: Boolean = false,
    val isReflexFallbackActive: Boolean = false,
    val lastStatusNotice: String? = null
)

data class AiAssistantUiState(
    val isBusy: Boolean = false,
    val activeTaskLabel: String = "",
    val latestInsightTitle: String? = null,
    val latestInsightBody: String? = null,
    val latestTierUsed: com.example.ai.AiCapabilityTier? = null,
    val latestStatusNotice: String? = null,
    val showSoftNudgeBanner: Boolean = false,
    val showRecoveryCard: Boolean = false,
    val recoveryReason: com.example.ai.RecoveryReason = com.example.ai.RecoveryReason.NONE,
    val lastFailedAction: String? = null,
    val isDictating: Boolean = false,
    val liveDictationText: String = "",
    val generatedEmblemSpec: com.example.ai.PeerEmblemSpec? = null,
    val generatedEmblemBitmap: android.graphics.Bitmap? = null
)
