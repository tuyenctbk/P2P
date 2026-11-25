package com.example.ui.screens

import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.QrCode
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.Unarchive
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.WifiTethering
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.ChatPeer
import com.example.ui.AppActionLaunchers
import com.example.ui.QrCodeView
import com.example.ui.QrScannerDialog
import com.example.ui.components.AiCreditStatusBar
import com.example.ui.components.AppCheckVerificationDialog
import com.example.ui.components.DiagnosticOverlayCard
import com.example.ui.components.ShimmerDiscoveryPeerList
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.SuccessGreen
import com.example.viewmodel.ChatViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    viewModel: ChatViewModel,
    actionLaunchers: AppActionLaunchers,
    onNavigateToChat: () -> Unit,
    onNavigateToSettings: () -> Unit
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val savedPeers by viewModel.savedPeers.collectAsStateWithLifecycle()
    val activePeers by viewModel.activePeers.collectAsStateWithLifecycle()
    val archivedPeers by viewModel.archivedPeers.collectAsStateWithLifecycle()
    val searchTimeFormatter = remember { SimpleDateFormat("MMM dd, HH:mm", Locale.getDefault()) }
    val searchQuery by viewModel.globalSearchQuery.collectAsStateWithLifecycle()
    val globalSearchResults by viewModel.globalSearchResults.collectAsStateWithLifecycle()

    val isDiscoveryLoading by viewModel.isDiscoveryLoading.collectAsStateWithLifecycle()
    val isAppCheckVerified by viewModel.isAppCheckVerified.collectAsStateWithLifecycle()
    val remoteBannerAnnouncement by viewModel.remoteBannerAnnouncement.collectAsStateWithLifecycle()

    val wifiSwitchBannerVisible by viewModel.wifiSwitchBannerVisible.collectAsStateWithLifecycle()
    val lastNetworkMessage by viewModel.lastNetworkMessage.collectAsStateWithLifecycle()
    val networkStatus by viewModel.networkStatus.collectAsStateWithLifecycle()
    val nsdStatus by viewModel.nsdStatus.collectAsStateWithLifecycle()
    val isMeshServiceRunning by viewModel.isMeshServiceRunning.collectAsStateWithLifecycle()

    val isOverlayVisible by viewModel.isDiagnosticOverlayVisible.collectAsStateWithLifecycle()
    val sendSpeedBps by viewModel.sendSpeedBps.collectAsStateWithLifecycle()
    val recvSpeedBps by viewModel.recvSpeedBps.collectAsStateWithLifecycle()
    val totalBytesSent by viewModel.totalBytesSent.collectAsStateWithLifecycle()
    val totalBytesReceived by viewModel.totalBytesReceived.collectAsStateWithLifecycle()
    val totalPackets by viewModel.totalPackets.collectAsStateWithLifecycle()
    val batteryLevel by viewModel.batteryLevel.collectAsStateWithLifecycle()
    val isBatteryThrottled by viewModel.isBatteryThrottled.collectAsStateWithLifecycle()

    var showConnectTabsDialog by remember { mutableStateOf(false) }
    var showHowToDialog by remember { mutableStateOf(false) }
    var showEditNicknameDialog by remember { mutableStateOf(false) }
    var showAppCheckDialog by remember { mutableStateOf(false) }
    var showScannerDialog by remember { mutableStateOf(false) }
    var manualIp by remember { mutableStateOf("") }
    var manualName by remember { mutableStateOf("") }
    var manualPubKey by remember { mutableStateOf<String?>(null) }
    var nicknameInput by remember { mutableStateOf(uiState.myName) }
    var connectTabSelected by remember { mutableIntStateOf(0) }
    var peerTabSelected by remember { mutableIntStateOf(0) }

    LaunchedEffect(uiState.myName) {
        nicknameInput = uiState.myName
    }

    val currentPeersList = if (peerTabSelected == 0) activePeers else archivedPeers
    val filteredPeers = remember(currentPeersList, searchQuery) {
        if (searchQuery.isBlank()) currentPeersList else currentPeersList.filter {
            it.name.contains(searchQuery, ignoreCase = true) || it.address.contains(searchQuery, ignoreCase = true)
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Column(modifier = Modifier.fillMaxWidth()) {
                TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Image(
                            painter = painterResource(id = R.drawable.img_p2p_icon_fg_1795620012953),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(30.dp)
                                .clip(RoundedCornerShape(8.dp))
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text(
                                text = stringResource(R.string.app_name),
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = if (networkStatus.isConnected) "LAN ${networkStatus.subnetPrefix}.*" else stringResource(R.string.offline_status),
                                fontFamily = MonoFontFamily,
                                fontSize = 10.sp,
                                color = if (networkStatus.isConnected) SuccessGreen else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                },
                actions = {
                    IconButton(
                        onClick = { showHowToDialog = true },
                        modifier = Modifier.testTag("help_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.HelpOutline,
                            contentDescription = "Show Pairing Guide",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(
                        onClick = {
                            connectTabSelected = 0
                            showConnectTabsDialog = true
                        },
                        modifier = Modifier.testTag("connect_tabs_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.QrCode,
                            contentDescription = "Connect & Share",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                    IconButton(
                        onClick = onNavigateToSettings,
                        modifier = Modifier.testTag("settings_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Settings,
                            contentDescription = "Open Settings",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
                AiCreditStatusBar(
                    onClick = onNavigateToSettings
                )
            }
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = {
                    connectTabSelected = 1
                    showConnectTabsDialog = true
                },
                modifier = Modifier.testTag("connect_fab"),
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                shape = RoundedCornerShape(18.dp)
            ) {
                Icon(Icons.Default.Add, contentDescription = "Connect Peer")
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .background(MaterialTheme.colorScheme.background)
        ) {
            // Subtle Ambient Mesh Gradient Glows
            val primaryGlow = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
            val secondaryGlow = MaterialTheme.colorScheme.secondary.copy(alpha = 0.10f)
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawRect(
                    Brush.radialGradient(
                        colors = listOf(primaryGlow, Color.Transparent),
                        center = Offset(0f, 0f),
                        radius = size.width * 0.75f
                    )
                )
                drawRect(
                    Brush.radialGradient(
                        colors = listOf(secondaryGlow, Color.Transparent),
                        center = Offset(size.width, size.height),
                        radius = size.width * 0.85f
                    )
                )
            }

            // Unified smooth LazyColumn so banners, quick actions, and peers scroll effortlessly
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 92.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (isOverlayVisible) {
                    item(key = "diagnostic_overlay") {
                        DiagnosticOverlayCard(
                            sendSpeedBps = sendSpeedBps,
                            recvSpeedBps = recvSpeedBps,
                            totalBytesSent = totalBytesSent,
                            totalBytesReceived = totalBytesReceived,
                            totalPackets = totalPackets,
                            batteryLevel = batteryLevel,
                            isBatteryThrottled = isBatteryThrottled,
                            onClose = { viewModel.toggleDiagnosticOverlay() }
                        )
                    }
                }

                if (wifiSwitchBannerVisible) {
                    item(key = "wifi_switch_banner") {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.5f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("wifi_switch_banner")
                        ) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.WifiTethering,
                                            contentDescription = "Wi-Fi Network Changed",
                                            tint = MaterialTheme.colorScheme.onSecondaryContainer
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = "Wi-Fi Subnet Changed",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer
                                        )
                                    }
                                    IconButton(
                                        onClick = { viewModel.dismissWifiSwitchBanner() },
                                        modifier = Modifier.size(32.dp)
                                    ) {
                                        Icon(
                                            Icons.Default.Close,
                                            contentDescription = "Dismiss Network Notification",
                                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = lastNetworkMessage
                                        ?: "Switched Wi-Fi network. Peers must be on ${networkStatus.subnetPrefix}.* for direct LAN messaging.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer
                                )
                                Spacer(modifier = Modifier.height(10.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.End
                                ) {
                                    OutlinedButton(
                                        onClick = {
                                            viewModel.triggerDiscoveryRefresh()
                                            viewModel.dismissWifiSwitchBanner()
                                        },
                                        colors = ButtonDefaults.outlinedButtonColors(
                                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                                        ),
                                        modifier = Modifier.testTag("rescan_network_button")
                                    ) {
                                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Re-scan Subnet", style = MaterialTheme.typography.labelMedium)
                                    }
                                }
                            }
                        }
                    }
                }

                if (remoteBannerAnnouncement.isNotBlank()) {
                    item(key = "remote_banner") {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.Campaign, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text = remoteBannerAnnouncement,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }

                // Local Node Identity Hero Card
                item(key = "identity_card") {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                nicknameInput = uiState.myName
                                showEditNicknameDialog = true
                            }
                            .testTag("local_profile_card"),
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surface
                        ),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(46.dp)
                                            .clip(CircleShape)
                                            .background(
                                                Brush.linearGradient(
                                                    listOf(
                                                        MaterialTheme.colorScheme.primary,
                                                        MaterialTheme.colorScheme.secondary
                                                    )
                                                )
                                            ),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = uiState.myName.take(1).uppercase(),
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = Color.White
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(
                                                text = "@${uiState.myName}",
                                                style = MaterialTheme.typography.titleMedium,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Icon(
                                                imageVector = Icons.Default.Edit,
                                                contentDescription = "Edit Nickname",
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(14.dp)
                                            )
                                        }
                                        Spacer(modifier = Modifier.height(2.dp))
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Box(
                                                modifier = Modifier
                                                    .size(7.dp)
                                                    .clip(CircleShape)
                                                    .background(if (networkStatus.isConnected) SuccessGreen else MaterialTheme.colorScheme.outline)
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(
                                                text = "${uiState.localIp} · TCP 8888",
                                                fontFamily = MonoFontFamily,
                                                fontSize = 12.sp,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }

                                Surface(
                                    onClick = {
                                        connectTabSelected = 0
                                        showConnectTabsDialog = true
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    modifier = Modifier.size(44.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Default.QrCode,
                                            contentDescription = "Show My QR Code",
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(22.dp)
                                        )
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(10.dp))

                            // E2EE Key, mDNS & Always-On Mesh Status Pills
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = SuccessGreen.copy(alpha = 0.14f)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Lock,
                                            contentDescription = null,
                                            tint = SuccessGreen,
                                            modifier = Modifier.size(12.dp)
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(
                                            text = "E2EE ${viewModel.myShortFingerprint}",
                                            fontFamily = MonoFontFamily,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = SuccessGreen
                                        )
                                    }
                                }

                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                                    modifier = Modifier.weight(1f, fill = false)
                                ) {
                                    Text(
                                        text = if (isMeshServiceRunning) "Mesh Active · mDNS" else "mDNS: $nsdStatus",
                                        fontFamily = MonoFontFamily,
                                        fontSize = 10.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.height(10.dp))

                            // Compact App Check Integrity Pill
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                                border = BorderStroke(
                                    0.5.dp,
                                    if (isAppCheckVerified) SuccessGreen.copy(alpha = 0.45f)
                                    else MaterialTheme.colorScheme.outline
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { showAppCheckDialog = true }
                                    .testTag("home_app_check_badge")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(
                                            imageVector = Icons.Default.Security,
                                            contentDescription = null,
                                            tint = if (isAppCheckVerified) SuccessGreen else MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(15.dp)
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = if (isAppCheckVerified) "App Check Verified · Local Mesh Ready" else "Verify App Check Integrity",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                    Text(
                                        text = "Inspect",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }
                }

                // Global Search Bar
                item(key = "global_search") {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { viewModel.setGlobalSearchQuery(it) },
                        placeholder = { Text(stringResource(R.string.search_placeholder)) },
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = "Search") },
                        trailingIcon = {
                            if (searchQuery.isNotBlank()) {
                                IconButton(onClick = { viewModel.setGlobalSearchQuery("") }) {
                                    Icon(Icons.Default.Clear, contentDescription = "Clear")
                                }
                            }
                        },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("global_search_input"),
                        shape = RoundedCornerShape(16.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = MaterialTheme.colorScheme.surface,
                            unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor = MaterialTheme.colorScheme.outline
                        )
                    )
                }

                // Search Results Section
                if (searchQuery.isNotBlank()) {
                    item(key = "search_header") {
                        Text(
                            text = "Message History Matches (${globalSearchResults.size})",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    if (globalSearchResults.isEmpty()) {
                        item(key = "search_empty") {
                            Text(
                                text = "No messages matching \"$searchQuery\"",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(vertical = 4.dp)
                            )
                        }
                    } else {
                        items(globalSearchResults.take(8), key = { "search_msg_${it.id}" }) { msg ->
                            val resolvedPeerName = if (msg.peerAddress == "GROUP") {
                                "Public Group Chat"
                            } else {
                                savedPeers.find { it.address == msg.peerAddress }?.name
                                    ?: if (msg.isOutgoing) msg.peerAddress else msg.senderName
                            }
                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        viewModel.selectPeer(msg.peerAddress, resolvedPeerName)
                                        viewModel.setSearchQuery(searchQuery)
                                        viewModel.setSearchActive(true)
                                        onNavigateToChat()
                                    },
                                shape = RoundedCornerShape(12.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                            ) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = if (msg.peerAddress == "GROUP") "Group Chat (${msg.senderName})" else "$resolvedPeerName · ${if (msg.isOutgoing) "You" else msg.senderName}",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                        val timeStr = searchTimeFormatter.format(Date(msg.timestamp))
                                        Text(
                                            text = timeStr,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Spacer(modifier = Modifier.height(3.dp))
                                    Text(
                                        text = msg.text,
                                        style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }

                // Quick Channels (2-column compact cards to keep peer list above the fold)
                item(key = "quick_channels") {
                    val publicMeshLabel = stringResource(R.string.public_mesh_title)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedCard(
                            modifier = Modifier
                                .weight(1f)
                                .clickable {
                                    viewModel.selectPeer("GROUP", publicMeshLabel)
                                    onNavigateToChat()
                                }
                                .testTag("group_chat_card"),
                            shape = RoundedCornerShape(18.dp),
                            colors = CardDefaults.outlinedCardColors(
                                containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                            ),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f))
                        ) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                Box(
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(MaterialTheme.colorScheme.primary),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        Icons.Default.Group,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onPrimary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.height(10.dp))
                                Text(
                                    text = publicMeshLabel,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1
                                )
                                Text(
                                    text = stringResource(R.string.public_mesh_subtitle),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        OutlinedCard(
                            modifier = Modifier
                                .weight(1f)
                                .clickable {
                                    showScannerDialog = true
                                }
                                .testTag("qr_pair_card"),
                            shape = RoundedCornerShape(18.dp),
                            colors = CardDefaults.outlinedCardColors(
                                containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f)
                            ),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.25f))
                        ) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                Box(
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(MaterialTheme.colorScheme.secondary),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        Icons.Default.QrCodeScanner,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSecondary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.height(10.dp))
                                Text(
                                    text = stringResource(R.string.qr_pair_title),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1
                                )
                                Text(
                                    text = stringResource(R.string.qr_pair_subtitle),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                // Segmented Peer Tabs + Quick Scan Button
                item(key = "peer_tabs") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Surface(
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                        ) {
                            Row(modifier = Modifier.padding(4.dp)) {
                                Surface(
                                    onClick = { peerTabSelected = 0 },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("tab_active_peers"),
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (peerTabSelected == 0) MaterialTheme.colorScheme.primary else Color.Transparent
                                ) {
                                    Box(
                                        modifier = Modifier.padding(vertical = 9.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = "Active (${activePeers.size})",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = if (peerTabSelected == 0) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                Surface(
                                    onClick = { peerTabSelected = 1 },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("tab_archived_peers"),
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (peerTabSelected == 1) MaterialTheme.colorScheme.primary else Color.Transparent
                                ) {
                                    Box(
                                        modifier = Modifier.padding(vertical = 9.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = "Archived (${archivedPeers.size})",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = if (peerTabSelected == 1) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }

                        Surface(
                            onClick = { viewModel.triggerDiscoveryRefresh() },
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            modifier = Modifier
                                .size(44.dp)
                                .testTag("scan_subnet_icon_button")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.Radar,
                                    contentDescription = "Scan Local Subnet",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }

                // Peer List / Loading / Empty State
                if (isDiscoveryLoading) {
                    item(key = "shimmer_loading") {
                        ShimmerDiscoveryPeerList(modifier = Modifier.fillMaxWidth())
                    }
                } else if (filteredPeers.isEmpty()) {
                    item(key = "empty_peers") {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(20.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f)
                            ),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 24.dp, vertical = 32.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(64.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primaryContainer),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Radar,
                                        contentDescription = null,
                                        modifier = Modifier.size(32.dp),
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                                Spacer(modifier = Modifier.height(14.dp))
                                Text(
                                    text = when {
                                        searchQuery.isNotBlank() -> "No peers match \"$searchQuery\""
                                        peerTabSelected == 1 -> "No archived conversations"
                                        else -> "Scanning for nearby peers"
                                    },
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    textAlign = TextAlign.Center
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = if (peerTabSelected == 1) {
                                        "Archived chats will appear here."
                                    } else {
                                        "Ensure both devices share the same Wi-Fi subnet, or pair instantly via QR code."
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center
                                )
                                if (peerTabSelected == 0) {
                                    Spacer(modifier = Modifier.height(16.dp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        OutlinedButton(
                                            onClick = { viewModel.triggerDiscoveryRefresh() },
                                            shape = RoundedCornerShape(12.dp)
                                        ) {
                                            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text("Scan Subnet")
                                        }
                                        Button(
                                            onClick = {
                                                connectTabSelected = 0
                                                showConnectTabsDialog = true
                                            },
                                            shape = RoundedCornerShape(12.dp)
                                        ) {
                                            Icon(Icons.Default.QrCode, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text("Pair QR")
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else {
                    items(filteredPeers, key = { it.address }) { peer ->
                        PeerListRowCard(
                            peer = peer,
                            onOpenChat = {
                                viewModel.selectPeer(peer.address, peer.name)
                                onNavigateToChat()
                            },
                            onToggleArchive = {
                                if (peer.isArchived) {
                                    viewModel.unarchivePeer(peer.address)
                                } else {
                                    viewModel.archivePeer(peer.address)
                                }
                            }
                        )
                    }
                }
            }
        }
    }

    // Connect Tabs Dialog (Tab 0: Share Mine, Tab 1: Connect to Peer)
    if (showConnectTabsDialog) {
        val context = LocalContext.current
        val qrData = "p2pconnect://add?ip=${Uri.encode(uiState.localIp)}&name=${Uri.encode(uiState.myName)}&pub=${Uri.encode(viewModel.myPublicKeyBase64)}"

        AlertDialog(
            onDismissRequest = { showConnectTabsDialog = false },
            title = {
                TabRow(selectedTabIndex = connectTabSelected) {
                    Tab(
                        selected = connectTabSelected == 0,
                        onClick = { connectTabSelected = 0 },
                        text = { Text("Share Mine") },
                        modifier = Modifier.testTag("tab_share_mine")
                    )
                    Tab(
                        selected = connectTabSelected == 1,
                        onClick = { connectTabSelected = 1 },
                        text = { Text("Connect to Peer") },
                        modifier = Modifier.testTag("tab_connect_peer")
                    )
                }
            },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (connectTabSelected == 0) {
                        Text(
                            text = "Let nearby peers scan this code or paste your E2EE profile link.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = Color.White,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(184.dp)
                                    .padding(12.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                QrCodeView(
                                    data = qrData,
                                    modifier = Modifier.size(160.dp),
                                    qrColor = Color(0xFF090D16),
                                    backgroundColor = Color.White
                                )
                            }
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = "${uiState.myName} · ${uiState.localIp}",
                                fontFamily = MonoFontFamily,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "E2EE Key ID: ${viewModel.myShortFingerprint}",
                                fontFamily = MonoFontFamily,
                                fontSize = 11.sp,
                                color = SuccessGreen
                            )
                        }
                        OutlinedButton(
                            onClick = {
                                val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                                val clip = android.content.ClipData.newPlainText("P2P Profile QR", qrData)
                                clipboard?.setPrimaryClip(clip)
                                android.widget.Toast.makeText(context, "Profile link copied!", android.widget.Toast.LENGTH_SHORT).show()
                            },
                            modifier = Modifier.testTag("copy_profile_link_button")
                        ) {
                            Icon(Icons.Default.ContentCopy, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Copy Profile Link")
                        }
                    } else {
                        OutlinedButton(
                            onClick = {
                                showConnectTabsDialog = false
                                showScannerDialog = true
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("scan_qr_button")
                        ) {
                            Icon(Icons.Default.QrCodeScanner, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Scan QR via Camera / Link")
                        }

                        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

                        OutlinedTextField(
                            value = manualIp,
                            onValueChange = { input ->
                                val parsed = parsePastedConnectionInfo(input)
                                if (parsed != null) {
                                    manualIp = parsed.first
                                    if (parsed.second.isNotBlank()) manualName = parsed.second
                                    manualPubKey = parsed.third
                                } else {
                                    manualIp = input
                                    manualPubKey = null
                                }
                            },
                            label = { Text("Peer IP Address or Profile Link") },
                            placeholder = { Text("192.168.1.5, Name@IP, or p2pconnect://...") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("ip_input")
                        )
                        OutlinedTextField(
                            value = manualName,
                            onValueChange = { manualName = it },
                            label = { Text("Peer Name (Optional)") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("name_input")
                        )
                        if (!manualPubKey.isNullOrBlank()) {
                            Text(
                                text = "✓ E2EE public key attached — will pin on connect",
                                style = MaterialTheme.typography.labelSmall,
                                color = SuccessGreen
                            )
                        }
                        Button(
                            onClick = {
                                if (manualIp.isNotBlank()) {
                                    viewModel.addManualPeer(manualIp, manualName, manualPubKey)
                                    showConnectTabsDialog = false
                                    manualIp = ""
                                    manualName = ""
                                    manualPubKey = null
                                    onNavigateToChat()
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("dialog_connect_button")
                        ) {
                            Text("Connect")
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showConnectTabsDialog = false }) {
                    Text("Close")
                }
            }
        )
    }

    // Edit Nickname Dialog (triggered by tapping Local Profile Card)
    if (showEditNicknameDialog) {
        AlertDialog(
            onDismissRequest = { showEditNicknameDialog = false },
            title = { Text("Edit Mesh Nickname") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = nicknameInput,
                        onValueChange = { nicknameInput = it },
                        label = { Text(stringResource(R.string.nickname_label)) },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("edit_nickname_input")
                    )
                    TextButton(
                        onClick = {
                            showEditNicknameDialog = false
                            onNavigateToSettings()
                        },
                        modifier = Modifier.testTag("open_full_settings_button")
                    ) {
                        Icon(Icons.Default.Settings, contentDescription = null)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Open Full Settings")
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (nicknameInput.isNotBlank()) {
                            viewModel.updateNickname(nicknameInput)
                            showEditNicknameDialog = false
                        }
                    },
                    modifier = Modifier.testTag("save_nickname_dialog_button")
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { showEditNicknameDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showScannerDialog) {
        QrScannerDialog(
            actionLaunchers = actionLaunchers,
            onDismiss = { showScannerDialog = false },
            onPeerScanned = { ip, name, pubKey ->
                viewModel.connectToPeerFromQrScan(ip, name, pubKey)
                onNavigateToChat()
            }
        )
    }

    if (showHowToDialog) {
        QrScannerHowToDialog(
            onDismiss = { showHowToDialog = false }
        )
    }

    if (showAppCheckDialog) {
        AppCheckVerificationDialog(
            viewModel = viewModel,
            onDismiss = { showAppCheckDialog = false }
        )
    }
}

@Composable
private fun PeerListRowCard(
    peer: ChatPeer,
    onOpenChat: () -> Unit,
    onToggleArchive: () -> Unit
) {
    val isOnline = peer.presenceState == "ONLINE" || peer.presenceState == "TYPING" || peer.isConnected
    val presenceColor = when {
        peer.isBlocked -> MaterialTheme.colorScheme.error
        peer.presenceState == "TYPING" -> MaterialTheme.colorScheme.primary
        isOnline -> SuccessGreen
        else -> MaterialTheme.colorScheme.outline
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpenChat)
            .testTag("peer_item_${peer.address}"),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.secondaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = peer.name.take(1).uppercase(),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                }
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .size(12.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surface)
                        .padding(2.dp)
                        .clip(CircleShape)
                        .background(presenceColor)
                )
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = peer.name,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (peer.isKeyVerified) {
                        Icon(
                            imageVector = Icons.Default.VerifiedUser,
                            contentDescription = "Verified E2EE Key",
                            tint = SuccessGreen,
                            modifier = Modifier.size(14.dp)
                        )
                    } else if (peer.publicKeyBase64.isNotBlank()) {
                        Icon(
                            imageVector = Icons.Default.Lock,
                            contentDescription = "E2EE Active",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(13.dp)
                        )
                    }
                    if (isOnline && peer.latencyMs > 0L) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = SuccessGreen.copy(alpha = 0.14f)
                        ) {
                            Text(
                                text = "${peer.latencyMs}ms",
                                fontFamily = MonoFontFamily,
                                fontSize = 10.sp,
                                color = SuccessGreen,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(2.dp))
                val statusLabel = when {
                    peer.isBlocked -> "Blocked · ${peer.address}"
                    peer.presenceState == "TYPING" -> "typing..."
                    isOnline -> "Online · ${peer.address}"
                    else -> "Offline · ${peer.address}"
                }
                Text(
                    text = statusLabel,
                    fontFamily = if (peer.presenceState == "TYPING") MaterialTheme.typography.bodySmall.fontFamily else MonoFontFamily,
                    fontSize = 11.sp,
                    color = when {
                        peer.isBlocked -> MaterialTheme.colorScheme.error
                        peer.presenceState == "TYPING" -> MaterialTheme.colorScheme.primary
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            IconButton(
                onClick = onToggleArchive,
                modifier = Modifier.testTag("archive_peer_${peer.address}")
            ) {
                Icon(
                    imageVector = if (peer.isArchived) Icons.Default.Unarchive else Icons.Default.Archive,
                    contentDescription = if (peer.isArchived) "Unarchive Peer" else "Archive Peer",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
            }

            Icon(
                Icons.AutoMirrored.Filled.Chat,
                contentDescription = "Chat",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
fun QrScannerHowToDialog(onDismiss: () -> Unit) {
    var currentStep by remember { mutableIntStateOf(0) }

    val steps = listOf(
        Triple(
            Icons.Default.QrCode,
            "1. Share Your QR Code",
            "Open 'Share Mine' on your screen. Nearby peers can scan it or paste your copied p2pconnect:// link."
        ),
        Triple(
            Icons.Default.QrCodeScanner,
            "2. Scan or Enter Peer IP",
            "Tap 'Connect to Peer' to scan a QR code or paste their IP address directly when on the same Wi-Fi network."
        ),
        Triple(
            Icons.Default.CheckCircle,
            "3. Chat Directly Over LAN",
            "Messages, photos, documents, and voice notes travel straight between devices on TCP port 8888 with zero central servers."
        )
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.Info,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("How to Pair Peers", fontWeight = FontWeight.Bold)
            }
        },
        text = {
            val (icon, title, desc) = steps[currentStep]
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    steps.forEachIndexed { index, _ ->
                        val isCurrent = currentStep == index
                        Box(
                            modifier = Modifier
                                .height(6.dp)
                                .width(if (isCurrent) 20.dp else 6.dp)
                                .clip(CircleShape)
                                .background(
                                    if (isCurrent) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                                )
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(32.dp)
                    )
                }

                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center
                )

                Text(
                    text = desc,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (currentStep < steps.size - 1) {
                        currentStep++
                    } else {
                        onDismiss()
                    }
                }
            ) {
                Text(if (currentStep < steps.size - 1) "Next" else "Got It")
            }
        },
        dismissButton = {
            if (currentStep > 0) {
                TextButton(onClick = { currentStep-- }) {
                    Text("Back")
                }
            } else {
                TextButton(onClick = onDismiss) {
                    Text("Skip")
                }
            }
        }
    )
}

internal fun parsePastedConnectionInfo(input: String): Triple<String, String, String?>? {
    val trimmed = input.trim()

    // 1. Parse p2pconnect://add?ip=...&name=...&pub=... deep link format
    if (trimmed.startsWith("p2pconnect://", ignoreCase = true)) {
        try {
            val uri = Uri.parse(trimmed)
            val ip = uri.getQueryParameter("ip")?.trim()
            val name = uri.getQueryParameter("name")?.trim().orEmpty()
            val pubKey = uri.getQueryParameter("pub")?.trim()?.ifBlank { null }
            if (!ip.isNullOrBlank()) {
                return Triple(ip, name, pubKey)
            }
        } catch (_: Exception) {}
    }

    // 2. Parse name@ip format
    if (trimmed.contains("@") && !trimmed.contains("\n")) {
        val parts = trimmed.split("@")
        if (parts.size == 2) {
            val name = parts[0].trim()
            val ip = parts[1].trim()
            if (ip.contains(".")) {
                return Triple(ip, name, null)
            }
        }
    }

    // 3. Parse multi-line share text format
    if (trimmed.contains("\n")) {
        var ip = ""
        var name = ""
        for (line in trimmed.lines()) {
            val lower = line.lowercase()
            if (lower.contains("code:")) {
                val code = line.substringAfter("code:", "").trim()
                if (code.contains("@")) {
                    val parts = code.split("@")
                    if (parts.size == 2) {
                        return Triple(parts[1].trim(), parts[0].trim(), null)
                    }
                }
            } else if (lower.contains("ip:")) {
                ip = line.substringAfter("ip:", "").trim()
            } else if (lower.contains("name:")) {
                name = line.substringAfter("name:", "").trim()
            }
        }
        if (ip.isNotBlank() && ip.contains(".")) {
            return Triple(ip, name, null)
        }
    }

    return null
}

@Composable
fun AppLogoFavicon(
    modifier: Modifier = Modifier
) {
    val primaryColor = MaterialTheme.colorScheme.primary
    val secondaryColor = MaterialTheme.colorScheme.secondary
    val outlineColor = MaterialTheme.colorScheme.outline

    Canvas(modifier = modifier.size(24.dp)) {
        val w = size.width
        val h = size.height
        val cx = w / 2f
        val cy = h / 2f

        drawCircle(
            color = primaryColor.copy(alpha = 0.25f),
            radius = w * 0.45f,
            style = Stroke(width = 1.5.dp.toPx())
        )

        val strokeW = 1.dp.toPx()
        val x1 = cx - w * 0.22f
        val y1 = cy - h * 0.22f
        val x2 = cx + w * 0.22f
        val y2 = cy + h * 0.22f
        val x3 = cx + w * 0.22f
        val y3 = cy - h * 0.22f
        val x4 = cx - w * 0.22f
        val y4 = cy + h * 0.22f

        drawLine(color = outlineColor.copy(alpha = 0.4f), start = Offset(x1, y1), end = Offset(x2, y2), strokeWidth = strokeW)
        drawLine(color = outlineColor.copy(alpha = 0.4f), start = Offset(x3, y3), end = Offset(x4, y4), strokeWidth = strokeW)
        drawLine(color = outlineColor.copy(alpha = 0.4f), start = Offset(x1, y1), end = Offset(x3, y3), strokeWidth = strokeW)
        drawLine(color = outlineColor.copy(alpha = 0.4f), start = Offset(x1, y1), end = Offset(x4, y4), strokeWidth = strokeW)
        drawLine(color = outlineColor.copy(alpha = 0.4f), start = Offset(x2, y2), end = Offset(x3, y3), strokeWidth = strokeW)
        drawLine(color = outlineColor.copy(alpha = 0.4f), start = Offset(x2, y2), end = Offset(x4, y4), strokeWidth = strokeW)

        drawCircle(color = primaryColor, radius = 2.5.dp.toPx(), center = Offset(x1, y1))
        drawCircle(color = secondaryColor, radius = 2.5.dp.toPx(), center = Offset(x2, y2))
        drawCircle(color = Color(0xFFEC4899), radius = 2.2.dp.toPx(), center = Offset(x3, y3))
        drawCircle(color = SuccessGreen, radius = 2.2.dp.toPx(), center = Offset(x4, y4))
        drawCircle(color = primaryColor, radius = 3.5.dp.toPx(), center = Offset(cx, cy))
        drawCircle(color = Color(0xFF22D3EE), radius = 1.75.dp.toPx(), center = Offset(cx, cy))
    }
}
