package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.TextSnippet
import androidx.compose.material.icons.filled.AddCircle
import androidx.compose.material.icons.filled.Assessment
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.ImageSearch
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SettingsBrightness
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.Summarize
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.ChatMessage
import com.example.ui.AppActionLaunchers
import com.example.ui.components.AiCreditStatusBar
import com.example.ui.components.AiInsightResultCard
import com.example.ui.components.GeminiChatbotSheet
import com.example.ui.components.PeerEmblemStudioDialog
import com.example.ui.components.ShimmerMessageHistoryList
import com.example.ui.components.SmartQuotaRecoveryCard
import com.example.ui.components.SoftQuotaNudgeBanner
import com.example.ui.theme.ErrorRed
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.WarningAmber
import com.example.viewmodel.ChatViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun ChatScreen(
    viewModel: ChatViewModel,
    actionLaunchers: AppActionLaunchers,
    onNavigateBack: () -> Unit,
    onNavigateToVideoCall: () -> Unit
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val messages by viewModel.currentMessages.collectAsStateWithLifecycle(initialValue = emptyList())
    val isMessageHistoryLoading by viewModel.isMessageHistoryLoading.collectAsStateWithLifecycle()
    val totalBytesSent by viewModel.totalBytesSent.collectAsStateWithLifecycle()
    val totalBytesReceived by viewModel.totalBytesReceived.collectAsStateWithLifecycle()
    val totalPackets by viewModel.totalPackets.collectAsStateWithLifecycle()
    val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()
    val peerPresence by viewModel.peerPresence.collectAsStateWithLifecycle()
    val savedPeers by viewModel.savedPeers.collectAsStateWithLifecycle()

    val isVoiceNotesEnabled by viewModel.isVoiceNotesEnabled.collectAsStateWithLifecycle()
    val isReactionsEnabled by viewModel.isReactionsEnabled.collectAsStateWithLifecycle()
    val isQuickReplyEnabled by viewModel.isQuickReplyEnabled.collectAsStateWithLifecycle()
    val remoteBannerAnnouncement by viewModel.remoteBannerAnnouncement.collectAsStateWithLifecycle()

    val isVoiceRecording by viewModel.isVoiceRecording.collectAsStateWithLifecycle()
    val recordingDurationSec by viewModel.recordingDurationSec.collectAsStateWithLifecycle()
    val currentVoiceAmplitudes by viewModel.currentVoiceAmplitudes.collectAsStateWithLifecycle()
    val playingVoiceMessageId by viewModel.playingVoiceMessageId.collectAsStateWithLifecycle()
    val voicePlaybackProgress by viewModel.voicePlaybackProgress.collectAsStateWithLifecycle()
    val peerPublicKeys by viewModel.peerPublicKeys.collectAsStateWithLifecycle()
    val transferProgressMap by viewModel.transferProgress.collectAsStateWithLifecycle()
    val quotaSnapshot by viewModel.quotaSnapshot.collectAsStateWithLifecycle()
    val aiState by viewModel.aiState.collectAsStateWithLifecycle()
    val chatbotMessages by viewModel.chatbotMessages.collectAsStateWithLifecycle()
    val isChatbotStreaming by viewModel.isChatbotStreaming.collectAsStateWithLifecycle()
    val appLanguage by viewModel.appLanguage.collectAsStateWithLifecycle()

    val selectedPeer = remember(savedPeers, uiState.selectedPeerAddress) {
        savedPeers.find { it.address == uiState.selectedPeerAddress }
    }

    val dateHeaderFormatter = remember { SimpleDateFormat("MMMM d, yyyy", Locale.getDefault()) }
    val messageTimeFormatter = remember { SimpleDateFormat("h:mm a", Locale.getDefault()) }

    DisposableEffect(Unit) {
        onDispose {
            viewModel.stopVoicePlayback()
            viewModel.cancelVoiceRecording()
        }
    }

    var messageText by remember { mutableStateOf("") }
    var showSecurityDialog by remember { mutableStateOf(false) }
    var showStatsDialog by remember { mutableStateOf(false) }
    var showExportDialog by remember { mutableStateOf(false) }
    var showAttachMenu by remember { mutableStateOf(false) }
    var showAiMenu by remember { mutableStateOf(false) }
    var showChatbotSheet by remember { mutableStateOf(false) }
    var showEmblemStudioDialog by remember { mutableStateOf(false) }
    var showOverflowMenu by remember { mutableStateOf(false) }
    var selectedMsgForAction by remember { mutableStateOf<ChatMessage?>(null) }
    var fullScreenImageRef by remember { mutableStateOf<String?>(null) }
    var showScheduleDialog by remember { mutableStateOf(false) }

    val listState = rememberLazyListState()
    val peerName = uiState.selectedPeerName ?: stringResource(R.string.nav_home)
    val peerAddress = uiState.selectedPeerAddress ?: ""
    val activePeerPubKey = peerPublicKeys[peerAddress] ?: selectedPeer?.publicKeyBase64.orEmpty()
    val isE2eeActive = activePeerPubKey.isNotBlank() && peerAddress != "GROUP"
    val isKeyVerified = selectedPeer?.isKeyVerified == true && isE2eeActive

    // Collect ViewModel user feedback events (file limit, E2EE alerts, retry outcomes, etc.)
    LaunchedEffect(Unit) {
        viewModel.uiMessageEvent.collect { msg ->
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
        }
    }

    val displayedMessages = remember(messages, uiState.searchQuery, uiState.isSearchActive) {
        if (uiState.isSearchActive && uiState.searchQuery.isNotBlank()) {
            messages.filter { it.text.contains(uiState.searchQuery, ignoreCase = true) }
        } else {
            messages
        }
    }

    LaunchedEffect(displayedMessages.size, uiState.isPeerTyping) {
        if (displayedMessages.isNotEmpty() && !uiState.isSearchActive) {
            val lastIdx = (listState.layoutInfo.totalItemsCount - 1)
                .takeIf { it >= 0 } ?: (displayedMessages.size - 1)
            listState.animateScrollToItem(lastIdx)
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Column(modifier = Modifier.fillMaxWidth()) {
                TopAppBar(
                title = {
                    if (uiState.isSearchActive) {
                        OutlinedTextField(
                            value = uiState.searchQuery,
                            onValueChange = { viewModel.setSearchQuery(it) },
                            placeholder = { Text(stringResource(R.string.search_placeholder)) },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(end = 4.dp)
                                .testTag("search_input"),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = MaterialTheme.colorScheme.primary,
                                unfocusedBorderColor = MaterialTheme.colorScheme.outline
                            )
                        )
                    } else {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primaryContainer),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = peerName.take(1).uppercase(),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = peerName,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    if (isE2eeActive) {
                                        Icon(
                                            imageVector = if (isKeyVerified) Icons.Default.VerifiedUser else Icons.Default.Lock,
                                            contentDescription = if (isKeyVerified) "E2EE Verified" else "E2EE Active",
                                            tint = if (isKeyVerified) SuccessGreen else MaterialTheme.colorScheme.primary,
                                            modifier = Modifier
                                                .size(15.dp)
                                                .clickable { showSecurityDialog = true }
                                        )
                                    }
                                    if (uiState.isSelectedPeerBlocked) {
                                        Surface(
                                            shape = RoundedCornerShape(4.dp),
                                            color = MaterialTheme.colorScheme.errorContainer
                                        ) {
                                            Text(
                                                text = "BLOCKED",
                                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
                                                color = MaterialTheme.colorScheme.onErrorContainer,
                                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                            )
                                        }
                                    }
                                }

                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    val isConnected = uiState.activePeerConnectionState == "CONNECTED" &&
                                        (selectedPeer?.isConnected == true || peerAddress == "GROUP")
                                    val statusLabel = when {
                                        uiState.isPeerTyping -> stringResource(R.string.typing_indicator, peerName)
                                        uiState.activePeerConnectionState == "RECONNECTING" -> stringResource(R.string.Scanning)
                                        !isConnected -> stringResource(R.string.offline_status)
                                        peerAddress == "GROUP" -> stringResource(R.string.public_mesh_subtitle)
                                        else -> peerAddress
                                    }
                                    Box(
                                        modifier = Modifier
                                            .size(7.dp)
                                            .clip(CircleShape)
                                            .background(
                                                when {
                                                    uiState.isPeerTyping -> MaterialTheme.colorScheme.primary
                                                    uiState.activePeerConnectionState == "RECONNECTING" -> WarningAmber
                                                    isConnected -> SuccessGreen
                                                    else -> MaterialTheme.colorScheme.outline
                                                }
                                            )
                                    )
                                    Text(
                                        text = statusLabel,
                                        fontFamily = if (uiState.isPeerTyping || peerAddress == "GROUP") MaterialTheme.typography.bodySmall.fontFamily else MonoFontFamily,
                                        fontSize = 11.sp,
                                        color = if (uiState.isPeerTyping) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )

                                    if (peerAddress != "GROUP" && peerAddress.isNotBlank() && isConnected) {
                                        val latency = selectedPeer?.latencyMs ?: 0L
                                        if (latency > 0L) {
                                            WifiSignalStrengthIndicator(latency = latency, isConnected = true)
                                            Text(
                                                text = "${latency}ms",
                                                fontFamily = MonoFontFamily,
                                                fontSize = 10.sp,
                                                color = SuccessGreen
                                            )
                                        }
                                        val peerInfo = peerPresence[peerAddress]
                                        val peerBattery = peerInfo?.batteryLevel
                                        if (peerBattery != null) {
                                            BatteryStatusIndicator(batteryLevel = peerBattery)
                                        }
                                    }
                                }
                            }
                        }
                    }
                },
                navigationIcon = {
                    IconButton(
                        onClick = onNavigateBack,
                        modifier = Modifier.testTag("back_button")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    Box {
                        IconButton(
                            onClick = { showAiMenu = !showAiMenu },
                            modifier = Modifier.testTag("chat_ai_tools_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.AutoAwesome,
                                contentDescription = "AI Copilot Tools",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                        DropdownMenu(
                            expanded = showAiMenu,
                            onDismissRequest = { showAiMenu = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.gemini_chatbot_title)) },
                                leadingIcon = { Icon(Icons.Default.SmartToy, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                                onClick = {
                                    showAiMenu = false
                                    showChatbotSheet = true
                                },
                                modifier = Modifier.testTag("ai_menu_chatbot")
                            )
                            DropdownMenuItem(
                                text = { Text("Catch-Up Summary") },
                                leadingIcon = { Icon(Icons.Default.Summarize, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                                onClick = {
                                    showAiMenu = false
                                    viewModel.summarizeCurrentThread()
                                },
                                modifier = Modifier.testTag("ai_menu_summarize")
                            )
                            DropdownMenuItem(
                                text = { Text("Photo Vision Check") },
                                leadingIcon = { Icon(Icons.Default.ImageSearch, contentDescription = null, tint = MaterialTheme.colorScheme.secondary) },
                                onClick = {
                                    showAiMenu = false
                                    actionLaunchers.launchVisionPhotoCheck()
                                },
                                modifier = Modifier.testTag("ai_menu_vision")
                            )
                            DropdownMenuItem(
                                text = { Text(if (aiState.isDictating) "Stop Voice Dictation" else "Voice Dictate & Polish") },
                                leadingIcon = { Icon(Icons.Default.RecordVoiceOver, contentDescription = null) },
                                onClick = {
                                    showAiMenu = false
                                    if (aiState.isDictating) {
                                        viewModel.stopSpeechDictation()
                                    } else {
                                        actionLaunchers.requestSpeechDictationPermission { granted ->
                                            if (granted) {
                                                viewModel.startSpeechDictation { drafted ->
                                                    messageText = if (messageText.isBlank()) drafted else "$messageText $drafted"
                                                }
                                            } else {
                                                Toast.makeText(context, "Microphone permission required for dictation", Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                    }
                                },
                                modifier = Modifier.testTag("ai_menu_dictate")
                            )
                            DropdownMenuItem(
                                text = { Text("Craft Peer Emblem") },
                                leadingIcon = { Icon(Icons.Default.Palette, contentDescription = null) },
                                onClick = {
                                    showAiMenu = false
                                    showEmblemStudioDialog = true
                                },
                                modifier = Modifier.testTag("ai_menu_emblem")
                            )
                        }
                    }
                    if (peerAddress != "GROUP" && !uiState.isSearchActive) {
                        IconButton(
                            onClick = onNavigateToVideoCall,
                            modifier = Modifier.testTag("video_call_button")
                        ) {
                            Icon(Icons.Default.Videocam, contentDescription = "Start Video Call", tint = MaterialTheme.colorScheme.primary)
                        }
                    }
                    IconButton(
                        onClick = { viewModel.toggleSearch() },
                        modifier = Modifier.testTag("toggle_search_button")
                    ) {
                        Icon(
                            imageVector = if (uiState.isSearchActive) Icons.Default.Close else Icons.Default.Search,
                            contentDescription = "Search"
                        )
                    }
                    Box {
                        IconButton(
                            onClick = { showOverflowMenu = true },
                            modifier = Modifier.testTag("chat_more_options_button")
                        ) {
                            Icon(Icons.Default.MoreVert, contentDescription = "More chat options")
                        }
                        DropdownMenu(
                            expanded = showOverflowMenu,
                            onDismissRequest = { showOverflowMenu = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("Connection Security") },
                                leadingIcon = { Icon(Icons.Default.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                                onClick = {
                                    showOverflowMenu = false
                                    showSecurityDialog = true
                                },
                                modifier = Modifier.testTag("security_info_button")
                            )
                            DropdownMenuItem(
                                text = { Text("Network Traffic Stats") },
                                leadingIcon = { Icon(Icons.Default.Assessment, contentDescription = null, tint = MaterialTheme.colorScheme.secondary) },
                                onClick = {
                                    showOverflowMenu = false
                                    showStatsDialog = true
                                },
                                modifier = Modifier.testTag("stats_button")
                            )
                            if (peerAddress != "GROUP") {
                                DropdownMenuItem(
                                    text = { Text("Ping & Reconnect") },
                                    leadingIcon = { Icon(Icons.Default.Refresh, contentDescription = null) },
                                    onClick = {
                                        showOverflowMenu = false
                                        viewModel.reconnectPeer(peerAddress)
                                    },
                                    modifier = Modifier.testTag("reconnect_button")
                                )
                            }
                            DropdownMenuItem(
                                text = { Text("Export Transcript") },
                                leadingIcon = { Icon(Icons.Default.Download, contentDescription = null) },
                                onClick = {
                                    showOverflowMenu = false
                                    showExportDialog = true
                                },
                                modifier = Modifier.testTag("export_transcript_button")
                            )
                            HorizontalDivider()
                            val nextTheme = when (themeMode) {
                                "LIGHT" -> "DARK"
                                "DARK" -> "SYSTEM"
                                else -> "LIGHT"
                            }
                            DropdownMenuItem(
                                text = { Text("Theme: $themeMode (Tap to switch)") },
                                leadingIcon = {
                                    val icon = when (themeMode) {
                                        "LIGHT" -> Icons.Default.LightMode
                                        "DARK" -> Icons.Default.DarkMode
                                        else -> Icons.Default.SettingsBrightness
                                    }
                                    Icon(icon, contentDescription = null)
                                },
                                onClick = {
                                    viewModel.setThemeMode(nextTheme)
                                    showOverflowMenu = false
                                },
                                modifier = Modifier.testTag("chat_theme_switcher")
                            )
                            if (peerAddress != "GROUP" && peerAddress.isNotBlank()) {
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = if (uiState.isSelectedPeerBlocked) stringResource(R.string.unblock_peer) else stringResource(R.string.block_peer),
                                            color = MaterialTheme.colorScheme.error
                                        )
                                    },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = if (uiState.isSelectedPeerBlocked) Icons.Default.Shield else Icons.Default.Block,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.error
                                        )
                                    },
                                    onClick = {
                                        showOverflowMenu = false
                                        viewModel.toggleBlockSelectedPeer()
                                    },
                                    modifier = Modifier.testTag("block_peer_button")
                                )
                            }
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
                AiCreditStatusBar(
                    onClick = { showChatbotSheet = true }
                )
            }
        },
        bottomBar = {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .imePadding(),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 6.dp,
                border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                if (uiState.isSelectedPeerBlocked) {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp)
                                .navigationBarsPadding(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                "Peer is blocked. Chat is disabled.",
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Button(
                                onClick = { viewModel.toggleBlockSelectedPeer() },
                                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                                modifier = Modifier.testTag("unblock_button")
                            ) {
                                Text("Unblock")
                            }
                        }
                    }
                } else {
                    Column(modifier = Modifier.navigationBarsPadding()) {
                        if (!isVoiceRecording) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState())
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                AssistChip(
                                    onClick = { showChatbotSheet = true },
                                    label = {
                                        Text(
                                            text = if (chatbotMessages.isNotEmpty()) {
                                                "${stringResource(R.string.gemini_chatbot_chip)} (${chatbotMessages.count { !it.isStreaming }})"
                                            } else {
                                                stringResource(R.string.gemini_chatbot_chip)
                                            },
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Default.AutoAwesome,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    },
                                    colors = AssistChipDefaults.assistChipColors(
                                        containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                                        labelColor = MaterialTheme.colorScheme.primary,
                                        leadingIconContentColor = MaterialTheme.colorScheme.primary
                                    ),
                                    modifier = Modifier.testTag("open_gemini_chatbot_chip")
                                )
                                if (isQuickReplyEnabled) {
                                    listOf("👋 Hello!", "📍 Ping Test", "👍 Got it!", "⚡ On my way").forEach { preset ->
                                        SuggestionChip(
                                            onClick = { viewModel.sendMessage(preset) },
                                            label = { Text(preset, style = MaterialTheme.typography.labelMedium) }
                                        )
                                    }
                                }
                            }
                        }

                        if (isVoiceRecording) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                IconButton(
                                    onClick = { viewModel.cancelVoiceRecording() },
                                    modifier = Modifier
                                        .size(44.dp)
                                        .testTag("cancel_voice_record_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Delete,
                                        contentDescription = "Cancel Recording",
                                        tint = MaterialTheme.colorScheme.error
                                    )
                                }

                                Surface(
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(horizontal = 8.dp),
                                    shape = RoundedCornerShape(20.dp),
                                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f))
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 12.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        val infiniteTransition = rememberInfiniteTransition(label = "pulse")
                                        val alpha by infiniteTransition.animateFloat(
                                            initialValue = 0.3f,
                                            targetValue = 1.0f,
                                            animationSpec = infiniteRepeatable(
                                                animation = tween(600, easing = LinearEasing),
                                                repeatMode = RepeatMode.Reverse
                                            ),
                                            label = "pulse_alpha"
                                        )
                                        Box(
                                            modifier = Modifier
                                                .size(10.dp)
                                                .clip(CircleShape)
                                                .background(ErrorRed.copy(alpha = alpha))
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = String.format(Locale.US, "%02d:%02d", recordingDurationSec / 60, recordingDurationSec % 60),
                                            fontFamily = MonoFontFamily,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.error
                                        )
                                        Spacer(modifier = Modifier.width(12.dp))

                                        Canvas(
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(24.dp)
                                        ) {
                                            val barWidth = 3.dp.toPx()
                                            val gap = 2.dp.toPx()
                                            val maxBars = (size.width / (barWidth + gap)).toInt().coerceAtLeast(1)
                                            val amps = currentVoiceAmplitudes.takeLast(maxBars)
                                            val centerY = size.height / 2f

                                            amps.forEachIndexed { index, amp ->
                                                val x = size.width - (amps.size - index) * (barWidth + gap)
                                                val barHeight = (amp.coerceIn(0.1f, 1f) * size.height).coerceAtLeast(4.dp.toPx())
                                                drawLine(
                                                    color = ErrorRed,
                                                    start = Offset(x, centerY - barHeight / 2),
                                                    end = Offset(x, centerY + barHeight / 2),
                                                    strokeWidth = barWidth,
                                                    cap = StrokeCap.Round
                                                )
                                            }
                                        }
                                    }
                                }

                                IconButton(
                                    onClick = { viewModel.sendVoiceRecording() },
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primary)
                                        .testTag("send_voice_button"),
                                    colors = IconButtonDefaults.iconButtonColors(
                                        containerColor = MaterialTheme.colorScheme.primary,
                                        contentColor = MaterialTheme.colorScheme.onPrimary
                                    )
                                ) {
                                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send Voice Message")
                                }
                            }
                        } else {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box {
                                    IconButton(
                                        onClick = { showAttachMenu = !showAttachMenu },
                                        modifier = Modifier
                                            .size(44.dp)
                                            .testTag("attach_button")
                                    ) {
                                        Icon(Icons.Default.AddCircle, contentDescription = "Attach File/Media", tint = MaterialTheme.colorScheme.primary)
                                    }

                                    DropdownMenu(
                                        expanded = showAttachMenu,
                                        onDismissRequest = { showAttachMenu = false }
                                    ) {
                                        DropdownMenuItem(
                                            text = { Text("Take Photo with Camera") },
                                            onClick = {
                                                showAttachMenu = false
                                                actionLaunchers.launchCameraCapture()
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Choose Photo from Gallery") },
                                            onClick = {
                                                showAttachMenu = false
                                                actionLaunchers.launchPhotoPicker()
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Stream Document / File (up to 50 MB)") },
                                            onClick = {
                                                showAttachMenu = false
                                                actionLaunchers.launchFilePicker()
                                            }
                                        )
                                    }
                                }

                                OutlinedTextField(
                                    value = messageText,
                                    onValueChange = { newText ->
                                        messageText = newText
                                        viewModel.sendTypingSignal(newText.isNotBlank())
                                    },
                                    placeholder = { Text(stringResource(R.string.chat_input_hint)) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("message_input"),
                                    shape = RoundedCornerShape(24.dp),
                                    maxLines = 4,
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                                        unfocusedBorderColor = MaterialTheme.colorScheme.outline
                                    )
                                )

                                Spacer(modifier = Modifier.width(4.dp))

                                IconButton(
                                    onClick = {
                                        if (messageText.isNotBlank()) {
                                            showScheduleDialog = true
                                        } else {
                                            Toast.makeText(context, "Type a message first to schedule it", Toast.LENGTH_SHORT).show()
                                        }
                                    },
                                    modifier = Modifier
                                        .size(44.dp)
                                        .testTag("schedule_message_button")
                                ) {
                                    Icon(
                                        Icons.Default.Schedule,
                                        contentDescription = "Schedule Message",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }

                                if (messageText.isBlank()) {
                                    if (isVoiceNotesEnabled) {
                                        IconButton(
                                            onClick = { actionLaunchers.requestVoiceRecord() },
                                            modifier = Modifier
                                                .size(46.dp)
                                                .clip(CircleShape)
                                                .background(MaterialTheme.colorScheme.primaryContainer)
                                                .testTag("record_voice_button"),
                                            colors = IconButtonDefaults.iconButtonColors(
                                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                                contentColor = MaterialTheme.colorScheme.primary
                                            )
                                        ) {
                                            Icon(Icons.Default.Mic, contentDescription = "Record Voice Note")
                                        }
                                    }
                                } else {
                                    IconButton(
                                        onClick = {
                                            viewModel.sendTypingSignal(false)
                                            viewModel.sendMessage(messageText)
                                            messageText = ""
                                        },
                                        modifier = Modifier
                                            .size(46.dp)
                                            .clip(CircleShape)
                                            .background(MaterialTheme.colorScheme.primary)
                                            .testTag("send_button"),
                                        colors = IconButtonDefaults.iconButtonColors(
                                            containerColor = MaterialTheme.colorScheme.primary,
                                            contentColor = MaterialTheme.colorScheme.onPrimary
                                        )
                                    ) {
                                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .background(MaterialTheme.colorScheme.background)
        ) {
            val primaryGlow = MaterialTheme.colorScheme.primary.copy(alpha = 0.10f)
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawRect(
                    Brush.radialGradient(
                        colors = listOf(primaryGlow, Color.Transparent),
                        center = Offset(size.width * 0.5f, 0f),
                        radius = size.width * 0.7f
                    )
                )
            }

            Column(modifier = Modifier.fillMaxSize()) {
                if (remoteBannerAnnouncement.isNotBlank()) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.75f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.Campaign, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = remoteBannerAnnouncement,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                if (aiState.isBusy || aiState.isDictating) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth().height(3.dp))
                        Text(
                            text = if (aiState.isDictating) {
                                "Listening (on-device 0-credit)... ${aiState.liveDictationText}"
                            } else {
                                aiState.activeTaskLabel.ifBlank { "Thinking..." }
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                if (aiState.showSoftNudgeBanner || (quotaSnapshot.isSoftNudgeActive && !quotaSnapshot.ecoLiteMode)) {
                    SoftQuotaNudgeBanner(
                        snapshot = quotaSnapshot,
                        onSwitchToEcoLite = { viewModel.toggleEcoLiteMode(true) },
                        onDismiss = { viewModel.dismissSoftNudge() }
                    )
                }

                if (aiState.showRecoveryCard) {
                    SmartQuotaRecoveryCard(
                        snapshot = quotaSnapshot,
                        reason = aiState.recoveryReason,
                        onClaimGraceCredits = { viewModel.claimMonthlyGraceCredits() },
                        onRetryWithEcoLite = { viewModel.retryLastAiActionWithEcoLite() },
                        onUseLocalAlternative = { viewModel.useLocalFallbackForLastAction() },
                        onSignInSuccess = { viewModel.onAuthSessionChanged() },
                        onSignInError = { err -> Toast.makeText(context, err, Toast.LENGTH_SHORT).show() },
                        onDismiss = { viewModel.dismissRecoveryCard() }
                    )
                }

                if (!aiState.latestInsightBody.isNullOrBlank()) {
                    AiInsightResultCard(
                        title = aiState.latestInsightTitle ?: "AI Copilot",
                        body = aiState.latestInsightBody.orEmpty(),
                        tierUsed = aiState.latestTierUsed,
                        statusNotice = aiState.latestStatusNotice,
                        onInsertIntoComposer = {
                            messageText = aiState.latestInsightBody.orEmpty()
                            viewModel.dismissAiInsight()
                        },
                        onDismiss = { viewModel.dismissAiInsight() }
                    )
                }

                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    if (isMessageHistoryLoading) {
                        ShimmerMessageHistoryList(modifier = Modifier.fillMaxSize())
                    } else if (displayedMessages.isEmpty() && !uiState.isPeerTyping) {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.padding(32.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(64.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primaryContainer),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Lock,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(28.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.height(14.dp))
                                Text(
                                    text = if (uiState.isSearchActive) "No messages matching \"${uiState.searchQuery}\"" else "Direct LAN Channel Ready",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = if (uiState.isSearchActive) "Try another keyword" else "Send a message, photo, file, or voice note directly to $peerName.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (!uiState.isSearchActive) {
                                    Spacer(modifier = Modifier.height(14.dp))
                                    OutlinedButton(
                                        onClick = { showChatbotSheet = true },
                                        modifier = Modifier.testTag("empty_open_gemini_chatbot_btn")
                                    ) {
                                        Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(stringResource(R.string.gemini_chatbot_title))
                                    }
                                }
                            }
                        }
                    } else {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            contentPadding = PaddingValues(vertical = 14.dp)
                        ) {
                            if (uiState.isSearchActive && uiState.searchQuery.isNotBlank()) {
                                item(key = "search_summary") {
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = MaterialTheme.colorScheme.secondaryContainer,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = "Found ${displayedMessages.size} matching message(s)",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.onSecondaryContainer
                                            )
                                            TextButton(
                                                onClick = { viewModel.setSearchQuery("") },
                                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                            ) {
                                                Text("Clear", style = MaterialTheme.typography.labelSmall)
                                            }
                                        }
                                    }
                                }
                            }

                            var lastDateStr = ""
                            val todayStr = dateHeaderFormatter.format(Date())
                            val yesterdayStr = dateHeaderFormatter.format(Date(System.currentTimeMillis() - 86400000L))

                            displayedMessages.forEachIndexed { index, msg ->
                                val currentDateStr = dateHeaderFormatter.format(Date(msg.timestamp))
                                if (currentDateStr != lastDateStr) {
                                    val displayHeader = when (currentDateStr) {
                                        todayStr -> "Today"
                                        yesterdayStr -> "Yesterday"
                                        else -> currentDateStr
                                    }
                                    item(key = "date_header_${index}_$currentDateStr") {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(vertical = 8.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Surface(
                                                shape = RoundedCornerShape(999.dp),
                                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.85f),
                                                border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant)
                                            ) {
                                                Text(
                                                    text = displayHeader,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                                                    fontWeight = FontWeight.SemiBold
                                                )
                                            }
                                        }
                                    }
                                    lastDateStr = currentDateStr
                                }

                                item(key = "msg_${msg.id}_${msg.timestamp}") {
                                    val isOutgoing = msg.isOutgoing
                                    val alignment = if (isOutgoing) Alignment.End else Alignment.Start
                                    val bubbleColor = if (isOutgoing) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.surface
                                    }
                                    val textColor = if (isOutgoing) {
                                        MaterialTheme.colorScheme.onPrimary
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    }

                                    Column(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalAlignment = alignment
                                    ) {
                                        if (peerAddress == "GROUP" && !isOutgoing) {
                                            Text(
                                                text = msg.senderName,
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.padding(start = 6.dp, bottom = 2.dp)
                                            )
                                        }
                                        Surface(
                                            shape = RoundedCornerShape(
                                                topStart = 18.dp,
                                                topEnd = 18.dp,
                                                bottomStart = if (isOutgoing) 18.dp else 4.dp,
                                                bottomEnd = if (isOutgoing) 4.dp else 18.dp
                                            ),
                                            color = bubbleColor,
                                            border = if (!isOutgoing) BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant) else null,
                                            modifier = Modifier
                                                .widthIn(max = 290.dp)
                                                .combinedClickable(
                                                    onClick = {
                                                        if (isOutgoing && msg.status == "FAILED") {
                                                            viewModel.retryFailedMessage(msg)
                                                        }
                                                    },
                                                    onLongClick = { selectedMsgForAction = msg }
                                                )
                                                .testTag("message_bubble")
                                        ) {
                                            Column(modifier = Modifier.padding(horizontal = 13.dp, vertical = 10.dp)) {
                                                if (msg.attachmentType != "NONE") {
                                                    AttachmentContentView(
                                                        messageId = msg.id,
                                                        type = msg.attachmentType,
                                                        data = msg.attachmentData,
                                                        textColor = textColor,
                                                        isOutgoing = isOutgoing,
                                                        isPlaying = playingVoiceMessageId == msg.id,
                                                        playbackProgress = if (playingVoiceMessageId == msg.id) voicePlaybackProgress else 0f,
                                                        transferProgress = transferProgressMap[msg.timestamp],
                                                        onDecodeThumbnail = { path -> viewModel.decodeAttachmentThumbnail(path) },
                                                        onOpenFile = { path, mime -> viewModel.openAttachmentFile(context, path, mime) },
                                                        onTogglePlayVoice = { id, base64 -> viewModel.togglePlayVoice(id, base64) },
                                                        onImageClick = { ref -> fullScreenImageRef = ref }
                                                    )
                                                }

                                                if (msg.text.isNotBlank()) {
                                                    Text(
                                                        text = msg.text,
                                                        color = textColor,
                                                        style = MaterialTheme.typography.bodyLarge
                                                    )
                                                    Spacer(modifier = Modifier.height(4.dp))
                                                }

                                                Row(
                                                    modifier = Modifier.align(Alignment.End),
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    val exactTimeStr = messageTimeFormatter.format(Date(msg.timestamp))
                                                    Text(
                                                        text = if (msg.status == "SCHEDULED") "Scheduled · $exactTimeStr" else exactTimeStr,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = textColor.copy(alpha = 0.72f)
                                                    )
                                                    if (isOutgoing) {
                                                        Spacer(modifier = Modifier.width(4.dp))
                                                        val isRead = msg.status == "READ"
                                                        val statusScale by animateFloatAsState(
                                                            targetValue = if (isRead) 1.2f else 1.0f,
                                                            animationSpec = spring(
                                                                dampingRatio = Spring.DampingRatioMediumBouncy,
                                                                stiffness = Spring.StiffnessLow
                                                            ),
                                                            label = "status_scale"
                                                        )

                                                        AnimatedContent(
                                                            targetState = msg.status,
                                                            transitionSpec = {
                                                                (scaleIn() + fadeIn()).togetherWith(scaleOut() + fadeOut())
                                                            },
                                                            label = "status_icon_transition"
                                                        ) { targetStatus ->
                                                            val (statusIcon, statusTint) = when (targetStatus) {
                                                                "READ" -> Pair(Icons.Default.DoneAll, SuccessGreen)
                                                                "DELIVERED" -> Pair(Icons.Default.DoneAll, textColor.copy(alpha = 0.85f))
                                                                "SENT" -> Pair(Icons.Default.Done, textColor.copy(alpha = 0.7f))
                                                                "SCHEDULED" -> Pair(Icons.Default.Schedule, WarningAmber)
                                                                else -> Pair(Icons.Default.ErrorOutline, ErrorRed)
                                                            }
                                                            Icon(
                                                                imageVector = statusIcon,
                                                                contentDescription = targetStatus,
                                                                modifier = Modifier
                                                                    .size(14.dp)
                                                                    .graphicsLayer(scaleX = statusScale, scaleY = statusScale),
                                                                tint = statusTint
                                                            )
                                                        }
                                                    }
                                                }

                                                if (isOutgoing && msg.status == "FAILED") {
                                                    Spacer(modifier = Modifier.height(4.dp))
                                                    Text(
                                                        text = "Delivery failed · Tap to retry",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.9f),
                                                        fontWeight = FontWeight.SemiBold
                                                    )
                                                }
                                            }
                                        }

                                        if (msg.reactions.isNotBlank()) {
                                            Row(
                                                modifier = Modifier
                                                    .padding(top = 3.dp, start = 4.dp, end = 4.dp)
                                                    .clickable { selectedMsgForAction = msg },
                                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                msg.reactions.split(",").filter { it.isNotBlank() }.distinct().forEach { reactionEmoji ->
                                                    Surface(
                                                        shape = CircleShape,
                                                        color = MaterialTheme.colorScheme.surface,
                                                        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outline)
                                                    ) {
                                                        Text(
                                                            text = reactionEmoji,
                                                            style = MaterialTheme.typography.labelSmall,
                                                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            if (uiState.isPeerTyping) {
                                item(key = "typing_indicator") {
                                    TypingIndicatorBubble(peerName = peerName)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Fullscreen Image Modal Preview (supports both disk-streamed files and legacy base64)
    fullScreenImageRef?.let { ref ->
        val bitmap by produceState<android.graphics.Bitmap?>(initialValue = null, key1 = ref) {
            value = withContext(Dispatchers.IO) {
                try {
                    if (ref.startsWith("FILE:")) {
                        viewModel.decodeAttachmentThumbnail(ref.removePrefix("FILE:"))
                    } else {
                        val bytes = android.util.Base64.decode(ref, android.util.Base64.DEFAULT)
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                    }
                } catch (_: Exception) {
                    null
                }
            }
        }
        AlertDialog(
            onDismissRequest = { fullScreenImageRef = null },
            title = { Text("Media Preview") },
            text = {
                val loadedBitmap = bitmap
                if (loadedBitmap != null) {
                    Image(
                        bitmap = loadedBitmap.asImageBitmap(),
                        contentDescription = "Shared image",
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(320.dp)
                            .clip(RoundedCornerShape(14.dp)),
                        contentScale = ContentScale.Fit
                    )
                } else {
                    Text("Could not decode image payload.")
                }
            },
            confirmButton = {
                if (ref.startsWith("FILE:")) {
                    TextButton(onClick = {
                        viewModel.openAttachmentFile(context, ref.removePrefix("FILE:"), "image/jpeg")
                    }) {
                        Text("Open Externally")
                    }
                }
                TextButton(onClick = { fullScreenImageRef = null }) {
                    Text("Close")
                }
            }
        )
    }

    // Real E2EE ECDH P-256 + AES-256-GCM Security & Safety Number Dialog
    if (showSecurityDialog) {
        val safetyNumber = remember(activePeerPubKey, uiState.localIp, peerAddress) {
            viewModel.computeSafetyNumber(peerAddress) ?: generateSessionFingerprint(uiState.localIp, peerAddress)
        }
        AlertDialog(
            onDismissRequest = { showSecurityDialog = false },
            icon = {
                Icon(
                    imageVector = if (isKeyVerified) Icons.Default.VerifiedUser else Icons.Default.Lock,
                    contentDescription = null,
                    tint = if (isKeyVerified) SuccessGreen else MaterialTheme.colorScheme.primary
                )
            },
            title = {
                Text(
                    when {
                        peerAddress == "GROUP" -> "Local Mesh Group Transport"
                        isKeyVerified -> "E2EE Verified & Pinned"
                        isE2eeActive -> "E2EE Active (ECDH + AES-256-GCM)"
                        else -> "Direct Peer Transport"
                    }
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (peerAddress == "GROUP") {
                        Text("Group Chat fans out directly to each non-blocked peer on your LAN, encrypting per-peer with AES-256-GCM wherever an ECDH key has been exchanged.")
                    } else {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (isE2eeActive) SuccessGreen.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surfaceVariant
                        ) {
                            Column(modifier = Modifier.fillMaxWidth().padding(10.dp)) {
                                Text(
                                    text = if (isE2eeActive) "Cipher: ECDH P-256 · HKDF-SHA256 · AES-256-GCM" else "Handshake Pending (auto-exchanges on send)",
                                    fontFamily = MonoFontFamily,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isE2eeActive) SuccessGreen else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = "Your Key ID: ${viewModel.myShortFingerprint}",
                                    fontFamily = MonoFontFamily,
                                    fontSize = 10.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Text(
                            text = if (isE2eeActive) "Cryptographic Safety Number:" else "Endpoint Address Fingerprint:",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text(
                                text = safetyNumber,
                                fontFamily = MonoFontFamily,
                                fontSize = 11.sp,
                                modifier = Modifier.padding(10.dp),
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Text(
                            text = if (isE2eeActive) {
                                "Both devices compute this identical SHA-256 Safety Number from your EC P-256 public keys. Pinning blocks MITM key substitution."
                            } else {
                                "Tap 'Run Key Handshake' when $peerName is online, or scan their QR code to pin their public key."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (peerAddress != "GROUP") {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = { viewModel.runKeyHandshake(peerAddress) },
                                    modifier = Modifier.weight(1f).testTag("run_handshake_button")
                                ) {
                                    Text("Handshake", style = MaterialTheme.typography.labelSmall)
                                }
                                if (isE2eeActive) {
                                    Button(
                                        onClick = { viewModel.togglePeerKeyVerified(peerAddress) },
                                        modifier = Modifier.weight(1f).testTag("verify_key_button")
                                    ) {
                                        Text(
                                            if (isKeyVerified) "Unpin Key" else "Pin & Verify",
                                            style = MaterialTheme.typography.labelSmall
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSecurityDialog = false }) {
                    Text("Dismiss")
                }
            }
        )
    }

    // Bandwidth Stats Dialog
    if (showStatsDialog) {
        AlertDialog(
            onDismissRequest = { showStatsDialog = false },
            icon = { Icon(Icons.Default.Assessment, contentDescription = null, tint = MaterialTheme.colorScheme.secondary) },
            title = { Text("Network Traffic Monitor") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Live socket transmission stats for this session:", style = MaterialTheme.typography.bodySmall)
                    StatRow("Total Bytes Sent", "$totalBytesSent B", MaterialTheme.colorScheme.primary)
                    StatRow("Total Bytes Received", "$totalBytesReceived B", MaterialTheme.colorScheme.secondary)
                    StatRow("Packets Exchanged", "$totalPackets", MaterialTheme.colorScheme.onSurface)
                    StatRow("Socket Port", "TCP 8888", SuccessGreen)
                }
            },
            confirmButton = {
                TextButton(onClick = { showStatsDialog = false }) {
                    Text("Close")
                }
            }
        )
    }

    if (showExportDialog) {
        AlertDialog(
            onDismissRequest = { showExportDialog = false },
            title = { Text("Export Chat Transcript") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Share conversation history with $peerName:")
                    Button(
                        onClick = {
                            val text = viewModel.exportTranscriptAsText(messages, peerName)
                            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_SUBJECT, "P2P Chat Transcript - $peerName")
                                putExtra(Intent.EXTRA_TEXT, text)
                            }
                            context.startActivity(Intent.createChooser(shareIntent, "Export Plain Text Transcript"))
                            showExportDialog = false
                        },
                        modifier = Modifier.fillMaxWidth().testTag("export_txt_button")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.TextSnippet, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Export as Plain Text (.txt)")
                    }
                    OutlinedButton(
                        onClick = {
                            val json = viewModel.exportTranscriptAsJson(messages, peerName)
                            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                type = "application/json"
                                putExtra(Intent.EXTRA_SUBJECT, "P2P Chat Transcript JSON - $peerName")
                                putExtra(Intent.EXTRA_TEXT, json)
                            }
                            context.startActivity(Intent.createChooser(shareIntent, "Export JSON Transcript"))
                            showExportDialog = false
                        },
                        modifier = Modifier.fillMaxWidth().testTag("export_json_button")
                    ) {
                        Icon(Icons.Default.Code, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Export as JSON (.json)")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showExportDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    // Message Action Dialog (Reactions when enabled + Copy + Retry + Delete)
    selectedMsgForAction?.let { msg ->
        AlertDialog(
            onDismissRequest = { selectedMsgForAction = null },
            title = { Text("Message Actions", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (msg.text.isNotBlank()) {
                        Text(
                            text = "\"${msg.text.take(70)}${if (msg.text.length > 70) "..." else ""}\"",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (isReactionsEnabled) {
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf("👍", "❤️", "😂", "😮", "😢", "🔥", "🎉", "👏", "🚀", "💯").forEach { emoji ->
                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    modifier = Modifier
                                        .size(44.dp)
                                        .clickable {
                                            viewModel.toggleReaction(msg, emoji)
                                            selectedMsgForAction = null
                                        }
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(emoji, fontSize = 20.sp)
                                    }
                                }
                            }
                        }
                    }

                    HorizontalDivider()

                    if (msg.text.isNotBlank()) {
                        OutlinedButton(
                            onClick = {
                                val targetLang = when (appLanguage) {
                                    "es" -> "Spanish"
                                    "vi" -> "Vietnamese"
                                    "fr" -> "French"
                                    "ja" -> "Japanese"
                                    "en", "SYSTEM" -> "Spanish"
                                    else -> appLanguage
                                }
                                viewModel.translateMessageText(msg.text, targetLang)
                                selectedMsgForAction = null
                            },
                            modifier = Modifier.fillMaxWidth().testTag("translate_message_button")
                        ) {
                            Icon(Icons.Default.Translate, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("AI Translate Message")
                        }

                        OutlinedButton(
                            onClick = {
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                clipboard?.setPrimaryClip(ClipData.newPlainText("Message", msg.text))
                                Toast.makeText(context, "Message copied", Toast.LENGTH_SHORT).show()
                                selectedMsgForAction = null
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Copy Text")
                        }
                    }

                    if (msg.isOutgoing && msg.status == "FAILED") {
                        Button(
                            onClick = {
                                viewModel.retryFailedMessage(msg)
                                selectedMsgForAction = null
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Retry Delivery")
                        }
                    }

                    OutlinedButton(
                        onClick = {
                            viewModel.deleteMessage(msg.id)
                            selectedMsgForAction = null
                        },
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.45f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Delete Message")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { selectedMsgForAction = null }) {
                    Text("Close")
                }
            }
        )
    }

    if (showScheduleDialog) {
        var selectedDelayMinutes by remember { mutableIntStateOf(5) }
        val scheduledTime = System.currentTimeMillis() + (selectedDelayMinutes * 60 * 1000L)
        val formattedTime = SimpleDateFormat("MMM dd, HH:mm", Locale.getDefault()).format(Date(scheduledTime))

        AlertDialog(
            onDismissRequest = { showScheduleDialog = false },
            icon = { Icon(Icons.Default.Schedule, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
            title = { Text("Schedule Message") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Queue message locally and transmit automatically when the peer is reachable:")
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(1, 5, 15, 60).forEach { mins ->
                            FilterChip(
                                selected = selectedDelayMinutes == mins,
                                onClick = { selectedDelayMinutes = mins },
                                label = { Text(if (mins < 60) "${mins}m" else "1h") },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                    Text(
                        text = "Scheduled Send: $formattedTime",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = "\"${messageText.take(80)}${if (messageText.length > 80) "..." else ""}\"",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val actualScheduledTime = System.currentTimeMillis() + (selectedDelayMinutes * 60 * 1000L)
                        val actualFormattedTime = SimpleDateFormat("MMM dd, HH:mm", Locale.getDefault()).format(Date(actualScheduledTime))
                        viewModel.scheduleMessage(messageText, actualScheduledTime)
                        messageText = ""
                        showScheduleDialog = false
                        Toast.makeText(context, "Message scheduled for $actualFormattedTime", Toast.LENGTH_SHORT).show()
                    },
                    modifier = Modifier.testTag("confirm_schedule_button")
                ) {
                    Text("Schedule")
                }
            },
            dismissButton = {
                TextButton(onClick = { showScheduleDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showEmblemStudioDialog) {
        PeerEmblemStudioDialog(
            defaultSeed = peerName,
            emblemSpec = aiState.generatedEmblemSpec,
            emblemBitmap = aiState.generatedEmblemBitmap,
            isBusy = aiState.isBusy,
            onGenerate = { seed -> viewModel.craftPeerEmblem(seed) },
            onSendToChat = {
                viewModel.sendGeneratedEmblemToChat()
                showEmblemStudioDialog = false
            },
            onDismiss = {
                viewModel.clearGeneratedEmblemPreview()
                showEmblemStudioDialog = false
            }
        )
    }

    if (showChatbotSheet) {
        GeminiChatbotSheet(
            peerName = peerName,
            messages = chatbotMessages,
            isStreaming = isChatbotStreaming,
            quotaSnapshot = quotaSnapshot,
            showSoftNudgeBanner = aiState.showSoftNudgeBanner,
            showRecoveryCard = aiState.showRecoveryCard,
            recoveryReason = aiState.recoveryReason,
            onSendMessage = { prompt -> viewModel.sendChatbotMessage(prompt) },
            onClearHistory = { viewModel.clearChatbotHistory() },
            onUseReplyInChat = { replyText ->
                messageText = replyText
                showChatbotSheet = false
            },
            onSwitchToEcoLite = { viewModel.toggleEcoLiteMode(true) },
            onDismissSoftNudge = { viewModel.dismissSoftNudge() },
            onClaimGraceCredits = { viewModel.claimMonthlyGraceCredits() },
            onRetryWithEcoLite = { viewModel.retryLastAiActionWithEcoLite() },
            onUseLocalAlternative = { viewModel.useLocalFallbackForLastAction() },
            onSignInSuccess = { viewModel.onAuthSessionChanged() },
            onSignInError = { err -> Toast.makeText(context, err, Toast.LENGTH_SHORT).show() },
            onDismissRecoveryCard = { viewModel.dismissRecoveryCard() },
            onDismiss = { showChatbotSheet = false }
        )
    }
}

@Composable
private fun TypingIndicatorBubble(peerName: String) {
    val infiniteTransition = rememberInfiniteTransition(label = "typing_dots")
    val dot1 by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = -4f,
        animationSpec = infiniteRepeatable(tween(450, delayMillis = 0), RepeatMode.Reverse),
        label = "d1"
    )
    val dot2 by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = -4f,
        animationSpec = infiniteRepeatable(tween(450, delayMillis = 150), RepeatMode.Reverse),
        label = "d2"
    )
    val dot3 by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = -4f,
        animationSpec = infiniteRepeatable(tween(450, delayMillis = 300), RepeatMode.Reverse),
        label = "d3"
    )

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.padding(vertical = 4.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            listOf(dot1, dot2, dot3).forEach { yOff ->
                Box(
                    modifier = Modifier
                        .offset(y = yOff.dp)
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary)
                )
            }
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = stringResource(R.string.typing_indicator, peerName),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun StatRow(label: String, value: String, valueColor: Color) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Text(value, fontFamily = MonoFontFamily, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = valueColor)
    }
}

private fun generateSessionFingerprint(localIp: String, peerIp: String): String {
    val pair = listOf(localIp.trim(), peerIp.trim()).sorted().joinToString("|")
    val digest = MessageDigest.getInstance("SHA-256").digest(pair.toByteArray(Charsets.UTF_8))
    return digest.take(16)
        .chunked(2)
        .joinToString(":") { bytes ->
            bytes.joinToString("") { "%02X".format(Locale.US, it) }
        }
}
