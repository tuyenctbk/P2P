package com.example.ui.screens

import android.widget.Toast
import com.example.ai.findActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeveloperMode
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.QrCode
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.credentials.CredentialManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.ui.AppActionLaunchers
import com.example.ui.QrScannerDialog
import com.example.ui.ShareProfileDialog
import com.example.ui.components.AiCreditStatusBadge
import com.example.ui.components.AiQuotaSettingsCard
import com.example.ui.components.AppHealthDiagnosticCard
import com.example.ui.components.RemoteConfigFeatureControlCard
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.SuccessGreen
import com.example.viewmodel.ChatViewModel
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.log10
import kotlin.math.pow

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: ChatViewModel,
    actionLaunchers: AppActionLaunchers,
    onNavigateBack: () -> Unit,
    onNavigateToBlockedUsers: () -> Unit
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val appLanguage by viewModel.appLanguage.collectAsStateWithLifecycle()
    val isSoundEnabled by viewModel.isSoundNotificationsEnabled.collectAsStateWithLifecycle()
    val isHapticEnabled by viewModel.isHapticEnabled.collectAsStateWithLifecycle()
    val isPowerSaverEnabled by viewModel.isPowerSaverEnabled.collectAsStateWithLifecycle()
    val isAlwaysOnMeshEnabled by viewModel.isAlwaysOnMeshEnabled.collectAsStateWithLifecycle()
    val isMeshServiceRunning by viewModel.isMeshServiceRunning.collectAsStateWithLifecycle()
    val nsdStatus by viewModel.nsdStatus.collectAsStateWithLifecycle()
    val isOverlayVisible by viewModel.isDiagnosticOverlayVisible.collectAsStateWithLifecycle()
    val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()
    val isFirebaseActive by viewModel.isFirebaseActive.collectAsStateWithLifecycle()
    val firebaseEventsLog by viewModel.firebaseEventsLog.collectAsStateWithLifecycle()
    val remoteConfigStatus by viewModel.remoteConfigStatus.collectAsStateWithLifecycle()
    val networkStatus by viewModel.networkStatus.collectAsStateWithLifecycle()
    val isBackgroundSyncEnabled by viewModel.isBackgroundSyncEnabled.collectAsStateWithLifecycle()
    val lastBackgroundSync by viewModel.lastBackgroundSync.collectAsStateWithLifecycle()
    val isAutoArchiveEnabled by viewModel.isAutoArchiveEnabled.collectAsStateWithLifecycle()
    val isAutoPurgeEnabled by viewModel.isAutoPurgeEnabled.collectAsStateWithLifecycle()
    val autoPurgeDuration by viewModel.autoPurgeDuration.collectAsStateWithLifecycle()
    val quotaSnapshot by viewModel.quotaSnapshot.collectAsStateWithLifecycle()
    val pendingAudioMemos by viewModel.pendingAudioMemos.collectAsStateWithLifecycle()
    val credentialManager = remember(context) { CredentialManager.create(context.findActivity() ?: context) }

    var nicknameInput by remember { mutableStateOf(uiState.myName) }
    var showClearDialog by remember { mutableStateOf(false) }
    var showShareQrDialog by remember { mutableStateOf(false) }
    var showScannerDialog by remember { mutableStateOf(false) }
    var showLanguageDialog by remember { mutableStateOf(false) }
    var showDeveloperSection by remember { mutableStateOf(false) }
    var testEventStatus by remember { mutableStateOf<String?>(null) }
    var syncFeedbackMsg by remember { mutableStateOf<String?>(null) }
    var purgeCountInfo by remember { mutableStateOf<String?>(null) }

    val coroutineScope = rememberCoroutineScope()

    LaunchedEffect(uiState.myName) {
        nicknameInput = uiState.myName
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_title), fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(
                        onClick = onNavigateBack,
                        modifier = Modifier.testTag("settings_back_button")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    AiCreditStatusBadge(
                        modifier = Modifier.padding(end = 12.dp)
                    )
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .background(MaterialTheme.colorScheme.background)
        ) {
            val primaryGlow = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawRect(
                    Brush.radialGradient(
                        colors = listOf(primaryGlow, Color.Transparent),
                        center = Offset(size.width, size.height),
                        radius = size.width * 0.8f
                    )
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // 1. Profile & Pairing Card
                SettingsSectionCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Person, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.profile_and_pairing), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    OutlinedTextField(
                        value = nicknameInput,
                        onValueChange = { nicknameInput = it },
                        label = { Text(stringResource(R.string.display_nickname)) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("nickname_input"),
                        shape = RoundedCornerShape(14.dp),
                        singleLine = true
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                text = "Local IP: ${uiState.localIp}",
                                fontFamily = MonoFontFamily,
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "E2EE Key ID: ${viewModel.myShortFingerprint}",
                                fontFamily = MonoFontFamily,
                                fontSize = 11.sp,
                                color = SuccessGreen
                            )
                        }
                        Button(
                            onClick = {
                                if (nicknameInput.isNotBlank()) {
                                    viewModel.updateNickname(nicknameInput)
                                    Toast.makeText(context, "Nickname updated", Toast.LENGTH_SHORT).show()
                                }
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.testTag("save_nickname_button")
                        ) {
                            Text(stringResource(R.string.save))
                        }
                    }

                    HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { showShareQrDialog = true },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("show_qr_button")
                        ) {
                            Icon(Icons.Default.QrCode, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Share QR")
                        }
                        OutlinedButton(
                            onClick = { showScannerDialog = true },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("scan_qr_button")
                        ) {
                            Icon(Icons.Default.QrCodeScanner, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Scan QR")
                        }
                    }
                }

                // 1b. AI Copilot, Smart Quota & Google Sign-In Starter Tier
                AiQuotaSettingsCard(
                    snapshot = quotaSnapshot,
                    pendingMemos = pendingAudioMemos,
                    maskedByokHint = remember(quotaSnapshot.byokActive) { viewModel.getMaskedByokHint() },
                    onSignInSuccess = { viewModel.onAuthSessionChanged() },
                    onSignInError = { err -> Toast.makeText(context, err, Toast.LENGTH_SHORT).show() },
                    onSignOut = { viewModel.signOutGoogleSession(credentialManager) },
                    onToggleEcoLite = { enabled -> viewModel.toggleEcoLiteMode(enabled) },
                    onClaimGraceCredits = { viewModel.claimMonthlyGraceCredits() },
                    onProcessPendingMemo = { memo -> viewModel.processPendingAudioMemo(memo) },
                    onDeletePendingMemo = { id -> viewModel.deletePendingAudioMemo(id) },
                    onSaveByokKey = { key -> viewModel.saveByokApiKey(key) },
                    onClearByokKey = { viewModel.clearByokApiKey() }
                )

                // 2. Appearance & Preferences Card
                SettingsSectionCard {
                    Text(stringResource(R.string.appearance_and_feedback), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Spacer(modifier = Modifier.height(12.dp))

                    Text(stringResource(R.string.theme_style), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(
                            "SYSTEM" to stringResource(R.string.theme_system),
                            "LIGHT" to stringResource(R.string.theme_light),
                            "DARK" to stringResource(R.string.theme_dark)
                        ).forEach { (mode, label) ->
                            val isSelected = themeMode == mode
                            Surface(
                                onClick = { viewModel.setThemeMode(mode) },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("theme_btn_$mode"),
                                shape = RoundedCornerShape(12.dp),
                                color = if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                                border = BorderStroke(
                                    if (isSelected) 1.5.dp else 1.dp,
                                    if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                                )
                            ) {
                                Box(
                                    modifier = Modifier.padding(vertical = 10.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                        color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }
                    }

                    HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))

                    SettingToggleRow(
                        title = stringResource(R.string.notification_sounds),
                        subtitle = stringResource(R.string.notification_sounds_desc),
                        checked = isSoundEnabled,
                        onCheckedChange = { viewModel.setSoundNotificationsEnabled(it) },
                        testTag = "sound_notifications_switch"
                    )

                    HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                    SettingToggleRow(
                        title = stringResource(R.string.haptic_feedback),
                        subtitle = stringResource(R.string.haptic_feedback_desc),
                        checked = isHapticEnabled,
                        onCheckedChange = { viewModel.setHapticEnabled(it) },
                        testTag = "haptic_feedback_switch"
                    )

                    HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                    SettingToggleRow(
                        title = stringResource(R.string.battery_saver_mode),
                        subtitle = stringResource(R.string.battery_saver_mode_desc),
                        checked = isPowerSaverEnabled,
                        onCheckedChange = { viewModel.setPowerSaverEnabled(it) },
                        testTag = "power_saver_switch"
                    )

                    HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                    SettingToggleRow(
                        title = stringResource(R.string.always_on_mesh),
                        subtitle = if (isMeshServiceRunning) {
                            stringResource(R.string.always_on_mesh_active_desc)
                        } else {
                            stringResource(R.string.always_on_mesh_idle_desc)
                        },
                        checked = isAlwaysOnMeshEnabled,
                        onCheckedChange = { enabled ->
                            if (enabled) {
                                actionLaunchers.requestNotificationPermission { granted ->
                                    if (granted) {
                                        viewModel.setAlwaysOnMeshEnabled(true)
                                    } else {
                                        Toast.makeText(
                                            context,
                                            "Notification permission is needed to run the foreground mesh service",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                }
                            } else {
                                viewModel.setAlwaysOnMeshEnabled(false)
                            }
                        },
                        testTag = "always_on_mesh_switch"
                    )

                    HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                    SettingToggleRow(
                        title = stringResource(R.string.live_telemetry_overlay),
                        subtitle = stringResource(R.string.live_telemetry_overlay_desc),
                        checked = isOverlayVisible,
                        onCheckedChange = { viewModel.toggleDiagnosticOverlay() },
                        testTag = "diagnostic_overlay_switch"
                    )
                }

                // 3. Language & Localization Card
                SettingsSectionCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Language, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(stringResource(R.string.app_language), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        }
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (appLanguage == "SYSTEM") MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.secondaryContainer
                        ) {
                            Text(
                                text = if (appLanguage == "SYSTEM") "Auto (System)" else appLanguage.uppercase(),
                                style = MaterialTheme.typography.labelSmall,
                                color = if (appLanguage == "SYSTEM") MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))
                    val currentSysLang = remember { Locale.getDefault().displayLanguage }
                    Text(
                        text = if (appLanguage == "SYSTEM") "Following system language ($currentSysLang)" else "Custom language override active",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(
                            "SYSTEM" to "Auto",
                            "en" to "English",
                            "es" to "Español",
                            "vi" to "Tiếng Việt"
                        ).forEach { (code, label) ->
                            val isSelected = appLanguage == code
                            Surface(
                                onClick = { viewModel.setAppLanguage(code) },
                                shape = RoundedCornerShape(10.dp),
                                color = if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                                border = BorderStroke(
                                    if (isSelected) 1.5.dp else 1.dp,
                                    if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("lang_quick_btn_$code")
                            ) {
                                Box(
                                    modifier = Modifier.padding(vertical = 8.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                        color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    OutlinedButton(
                        onClick = { showLanguageDialog = true },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("open_all_languages_dialog_btn"),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Default.Language, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Choose from ${ALL_LANGUAGES.size - 1} Supported Languages")
                    }
                }

                // 4. Privacy & Data Management Card
                SettingsSectionCard {
                    Text(stringResource(R.string.privacy_and_retention), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Spacer(modifier = Modifier.height(10.dp))

                    Surface(
                        onClick = onNavigateToBlockedUsers,
                        color = Color.Transparent,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.errorContainer),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Block,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onErrorContainer,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.width(12.dp))
                                Column {
                                    Text(stringResource(R.string.blocked_users_manager), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                                    Text(stringResource(R.string.blocked_users_manager_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            Icon(
                                imageVector = Icons.Default.ChevronRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))

                    Text(stringResource(R.string.auto_purge_messages), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                    Text(
                        stringResource(R.string.auto_purge_messages_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(8.dp))

                    val purgeOptions = listOf(
                        "OFF" to "Off",
                        "24_HOURS" to "24h",
                        "7_DAYS" to "7d",
                        "30_DAYS" to "30d",
                        "90_DAYS" to "90d"
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        purgeOptions.forEach { (key, label) ->
                            val isSelected = autoPurgeDuration == key
                            Surface(
                                onClick = {
                                    if (isAutoPurgeEnabled) {
                                        viewModel.setAutoPurgeDuration(key)
                                        purgeCountInfo = null
                                    }
                                },
                                enabled = isAutoPurgeEnabled,
                                shape = RoundedCornerShape(10.dp),
                                color = if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                                border = BorderStroke(
                                    if (isSelected) 1.5.dp else 1.dp,
                                    if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("purge_option_$key")
                            ) {
                                Box(
                                    modifier = Modifier.padding(vertical = 8.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                        color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }
                    }

                    if (!isAutoPurgeEnabled) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Auto-Purge is currently disabled by Remote Config.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else if (autoPurgeDuration != "OFF") {
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TextButton(
                                onClick = {
                                    coroutineScope.launch {
                                        val deleted = viewModel.purgeOldMessages(autoPurgeDuration)
                                        purgeCountInfo = "Purged $deleted message(s)"
                                    }
                                },
                                modifier = Modifier.testTag("run_purge_now_button")
                            ) {
                                Text("Purge Now", style = MaterialTheme.typography.labelMedium)
                            }
                            if (purgeCountInfo != null) {
                                Text(
                                    text = purgeCountInfo.orEmpty(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }

                    HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))

                    SettingToggleRow(
                        title = stringResource(R.string.auto_archive_chats),
                        subtitle = stringResource(R.string.auto_archive_chats_desc),
                        checked = isAutoArchiveEnabled,
                        onCheckedChange = { viewModel.setAutoArchiveEnabled(it) },
                        testTag = "auto_archive_switch"
                    )

                    HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))

                    OutlinedButton(
                        onClick = { showClearDialog = true },
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f)),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("clear_history_button")
                    ) {
                        Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.clear_all_chat_history))
                    }
                }

                // 5. Daily Data Transfer Chart
                DailyDataTransferChart(viewModel = viewModel)

                // 6. Collapsible Developer, Network & Firebase Diagnostics Section
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showDeveloperSection = !showDeveloperSection }
                                .testTag("developer_diagnostics_toggle"),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    Icons.Default.DeveloperMode,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.secondary
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Column {
                                    Text(
                                        text = stringResource(R.string.network_developer_diagnostics),
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = stringResource(R.string.network_developer_diagnostics_desc),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Icon(
                                imageVector = if (showDeveloperSection) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                contentDescription = if (showDeveloperSection) "Collapse" else "Expand",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        AnimatedVisibility(visible = showDeveloperSection) {
                            Column(
                                modifier = Modifier.padding(top = 16.dp),
                                verticalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                HorizontalDivider()

                                // Network & Subnet Diagnostics
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text("Network & Wi-Fi Subnet", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                        Surface(
                                            shape = RoundedCornerShape(8.dp),
                                            color = if (networkStatus.isConnected) SuccessGreen.copy(alpha = 0.16f) else MaterialTheme.colorScheme.errorContainer
                                        ) {
                                            Text(
                                                text = if (networkStatus.isConnected) "● Connected" else "○ Offline",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (networkStatus.isConnected) SuccessGreen else MaterialTheme.colorScheme.onErrorContainer,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }
                                    Text("Interface: ${networkStatus.networkName}", fontFamily = MonoFontFamily, fontSize = 12.sp)
                                    Text("Local IP: ${networkStatus.localIp} (${networkStatus.subnetPrefix}.*)", fontFamily = MonoFontFamily, fontSize = 12.sp)
                                    Text("Ports: TCP 8888 · UDP 8889", fontFamily = MonoFontFamily, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text("mDNS (NSD): $nsdStatus", fontFamily = MonoFontFamily, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Spacer(modifier = Modifier.height(6.dp))
                                    OutlinedButton(
                                        onClick = { viewModel.triggerDiscoveryRefresh() },
                                        modifier = Modifier.testTag("rescan_network_settings_btn"),
                                        shape = RoundedCornerShape(10.dp)
                                    ) {
                                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Re-scan Local Subnet Peers")
                                    }
                                }

                                HorizontalDivider()

                                // WorkManager Background Sync
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    SettingToggleRow(
                                        title = "WorkManager Background Sync",
                                        subtitle = if (lastBackgroundSync != null) "Last sync: $lastBackgroundSync" else "Periodic sync every 15 min",
                                        checked = isBackgroundSyncEnabled,
                                        onCheckedChange = { viewModel.setBackgroundSyncEnabled(it) },
                                        testTag = "background_sync_switch"
                                    )
                                    if (isBackgroundSyncEnabled) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            OutlinedButton(
                                                onClick = {
                                                    viewModel.triggerImmediateBackgroundSync()
                                                    syncFeedbackMsg = "Sync worker queued"
                                                },
                                                modifier = Modifier.testTag("trigger_background_sync_btn"),
                                                shape = RoundedCornerShape(10.dp)
                                            ) {
                                                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Text("Trigger Sync Now", style = MaterialTheme.typography.labelMedium)
                                            }
                                            if (syncFeedbackMsg != null) {
                                                Text(
                                                    text = syncFeedbackMsg.orEmpty(),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.primary
                                                )
                                            }
                                        }
                                    }
                                }

                                HorizontalDivider()

                                // Firebase Services & Telemetry
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text("Firebase Telemetry", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                        Text(
                                            text = if (isFirebaseActive) "● Active" else "○ Local Fallback",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (isFirebaseActive) SuccessGreen else MaterialTheme.colorScheme.onSurfaceVariant,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                    Text(
                                        text = "Remote Config: $remoteConfigStatus",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        OutlinedButton(
                                            onClick = {
                                                viewModel.testFirebaseDiagnostics()
                                                testEventStatus = "Logged diagnostic event"
                                            },
                                            modifier = Modifier
                                                .weight(1f)
                                                .testTag("test_firebase_diagnostic_button"),
                                            shape = RoundedCornerShape(12.dp)
                                        ) {
                                            Icon(Icons.Default.BugReport, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text("Test Event", fontSize = 12.sp)
                                        }
                                        OutlinedButton(
                                            onClick = {
                                                viewModel.refreshRemoteConfig()
                                                testEventStatus = "Remote Config refresh triggered"
                                            },
                                            modifier = Modifier
                                                .weight(1f)
                                                .testTag("refresh_remote_config_button"),
                                            shape = RoundedCornerShape(12.dp)
                                        ) {
                                            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text("Sync Config", fontSize = 12.sp)
                                        }
                                    }
                                    if (testEventStatus != null) {
                                        Text(
                                            text = testEventStatus.orEmpty(),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    if (firebaseEventsLog.isNotEmpty()) {
                                        Surface(
                                            shape = RoundedCornerShape(10.dp),
                                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Column(modifier = Modifier.padding(10.dp)) {
                                                firebaseEventsLog.take(4).forEach { entry ->
                                                    Text(
                                                        text = entry,
                                                        fontFamily = MonoFontFamily,
                                                        fontSize = 10.sp,
                                                        color = MaterialTheme.colorScheme.onSurface
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }

                                RemoteConfigFeatureControlCard(viewModel = viewModel)
                                AppHealthDiagnosticCard(viewModel = viewModel)
                            }
                        }
                    }
                }
            }
        }
    }

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            title = { Text(stringResource(R.string.clear_chat)) },
            text = { Text(stringResource(R.string.clear_history_confirm_desc)) },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.clearHistory()
                        showClearDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.testTag("confirm_clear_button")
                ) {
                    Text(stringResource(R.string.delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    if (showShareQrDialog) {
        ShareProfileDialog(
            myName = uiState.myName,
            localIp = uiState.localIp,
            publicKeyBase64 = viewModel.myPublicKeyBase64,
            shortFingerprint = viewModel.myShortFingerprint,
            onDismiss = { showShareQrDialog = false }
        )
    }

    if (showScannerDialog) {
        QrScannerDialog(
            actionLaunchers = actionLaunchers,
            onDismiss = { showScannerDialog = false },
            onPeerScanned = { ip, name, pubKey ->
                viewModel.connectToPeerFromQrScan(ip, name, pubKey)
                android.widget.Toast.makeText(context, "Paired with $name ($ip)", android.widget.Toast.LENGTH_SHORT).show()
            }
        )
    }

    if (showLanguageDialog) {
        LanguageSelectionDialog(
            currentLanguage = appLanguage,
            onSelectLanguage = { code ->
                viewModel.setAppLanguage(code)
            },
            onDismiss = { showLanguageDialog = false }
        )
    }
}

@Composable
private fun SettingsSectionCard(
    content: @Composable () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            content()
        }
    }
}

@Composable
private fun SettingToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag)
        )
    }
}

@Composable
fun DailyDataTransferChart(viewModel: ChatViewModel) {
    val totalSent by viewModel.totalBytesSent.collectAsStateWithLifecycle()
    val totalRecv by viewModel.totalBytesReceived.collectAsStateWithLifecycle()
    val stats = remember(totalSent, totalRecv) { viewModel.getDailyDataStats() }
    val maxVal = remember(stats) {
        val highest = stats.maxOfOrNull { maxOf(it.second.first, it.second.second) } ?: 1000000L
        if (highest <= 0L) 1000000L else highest
    }

    var selectedDayIndex by remember { mutableIntStateOf(-1) }

    OutlinedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = stringResource(R.string.daily_network_transfer),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = stringResource(R.string.daily_network_transfer_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(16.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(140.dp)
                    .padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom
            ) {
                stats.forEachIndexed { index, (dayLabel, data) ->
                    val sentBytes = data.first
                    val recvBytes = data.second
                    val sentRatio = if (sentBytes > 0) maxOf(0.06f, sentBytes.toFloat() / maxVal) else 0.03f
                    val recvRatio = if (recvBytes > 0) maxOf(0.06f, recvBytes.toFloat() / maxVal) else 0.03f
                    val isSelected = selectedDayIndex == index

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { selectedDayIndex = if (isSelected) -1 else index },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Bottom
                    ) {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .padding(horizontal = 2.dp),
                            verticalAlignment = Alignment.Bottom,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight(sentRatio)
                                    .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
                                    .background(
                                        if (sentBytes > 0) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.outlineVariant
                                    )
                            )
                            Spacer(modifier = Modifier.width(2.dp))
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight(recvRatio)
                                    .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
                                    .background(
                                        if (recvBytes > 0) MaterialTheme.colorScheme.secondary
                                        else MaterialTheme.colorScheme.outlineVariant
                                    )
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = dayLabel,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            if (selectedDayIndex in stats.indices) {
                val dayData = stats[selectedDayIndex]
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = dayData.first,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "↑ ${formatSize(dayData.second.first)}",
                            fontFamily = MonoFontFamily,
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "↓ ${formatSize(dayData.second.second)}",
                            fontFamily = MonoFontFamily,
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.secondary
                        )
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary))
                    Spacer(modifier = Modifier.width(5.dp))
                    Text("Sent", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(modifier = Modifier.width(14.dp))
                    Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(MaterialTheme.colorScheme.secondary))
                    Spacer(modifier = Modifier.width(5.dp))
                    Text("Received", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

private fun formatSize(bytes: Long): String {
    if (bytes <= 0) return "0 B"
    val units = listOf("B", "KB", "MB", "GB", "TB")
    val digitGroups = (log10(bytes.toDouble()) / log10(1024.0)).toInt().coerceIn(0, units.lastIndex)
    return String.format(Locale.US, "%.1f %s", bytes / 1024.0.pow(digitGroups.toDouble()), units[digitGroups])
}

val ALL_LANGUAGES = listOf(
    "SYSTEM" to ("Auto Select (System Default)" to "Auto select language after device system language"),
    "af" to ("Afrikaans" to "Afrikaans"),
    "am" to ("Amharic" to "አማርኛ"),
    "ar" to ("Arabic" to "العربية"),
    "az" to ("Azerbaijani" to "Azərbaycan"),
    "be" to ("Belarusian" to "Беларуская"),
    "bg" to ("Bulgarian" to "Български"),
    "bn" to ("Bengali" to "বাংলা"),
    "bs" to ("Bosnian" to "Bosanski"),
    "ca" to ("Catalan" to "Català"),
    "cs" to ("Czech" to "Čeština"),
    "da" to ("Danish" to "Dansk"),
    "de" to ("German" to "Deutsch"),
    "el" to ("Greek" to "Ελληνικά"),
    "en" to ("English" to "English"),
    "es" to ("Spanish" to "Español"),
    "et" to ("Estonian" to "Eesti"),
    "eu" to ("Basque" to "Euskara"),
    "fa" to ("Persian" to "فارسی"),
    "fi" to ("Finnish" to "Suomi"),
    "fr" to ("French" to "Français"),
    "gl" to ("Galician" to "Galego"),
    "gu" to ("Gujarati" to "ગુજરાતી"),
    "he" to ("Hebrew" to "עברית"),
    "hi" to ("Hindi" to "हिन्दी"),
    "hr" to ("Croatian" to "Hrvatski"),
    "hu" to ("Hungarian" to "Magyar"),
    "hy" to ("Armenian" to "Հայերեն"),
    "id" to ("Indonesian" to "Bahasa Indonesia"),
    "is" to ("Icelandic" to "Íslenska"),
    "it" to ("Italian" to "Italiano"),
    "ja" to ("Japanese" to "日本語"),
    "ka" to ("Georgian" to "ქართული"),
    "kk" to ("Kazakh" to "Қазақ тілі"),
    "km" to ("Khmer" to "ភាសាខ្មែរ"),
    "kn" to ("Kannada" to "ಕನ್ನಡ"),
    "ko" to ("Korean" to "한국어"),
    "ky" to ("Kyrgyz" to "Кыргызча"),
    "lo" to ("Lao" to "ພາສາລາວ"),
    "lt" to ("Lithuanian" to "Lietuvių"),
    "lv" to ("Latvian" to "Latviešu"),
    "mk" to ("Macedonian" to "Македонски"),
    "ml" to ("Malayalam" to "മലയാളം"),
    "mn" to ("Mongolian" to "Монгол"),
    "mr" to ("Marathi" to "मराठी"),
    "ms" to ("Malay" to "Bahasa Melayu"),
    "my" to ("Burmese" to "မြန်မာဘာသာ"),
    "nb" to ("Norwegian Bokmål" to "Norsk Bokmål"),
    "ne" to ("Nepali" to "नेपाली"),
    "nl" to ("Dutch" to "Nederlands"),
    "no" to ("Norwegian" to "Norsk"),
    "pa" to ("Punjabi" to "ਪੰਜਾਬੀ"),
    "pl" to ("Polish" to "Polski"),
    "pt" to ("Portuguese" to "Português"),
    "ro" to ("Romanian" to "Română"),
    "ru" to ("Russian" to "Русский"),
    "si" to ("Sinhala" to "සිංහල"),
    "sk" to ("Slovak" to "Slovenčina"),
    "sl" to ("Slovenian" to "Slovenščina"),
    "sq" to ("Albanian" to "Shqip"),
    "sr" to ("Serbian" to "Српски"),
    "sv" to ("Swedish" to "Svenska"),
    "sw" to ("Swahili" to "Kiswahili"),
    "ta" to ("Tamil" to "தமிழ்"),
    "te" to ("Telugu" to "తెలుగు"),
    "th" to ("Thai" to "ไทย"),
    "tl" to ("Tagalog / Filipino" to "Filipino"),
    "tr" to ("Turkish" to "Türkçe"),
    "uk" to ("Ukrainian" to "Українська"),
    "ur" to ("Urdu" to "اردو"),
    "uz" to ("Uzbek" to "Oʻzbekcha"),
    "vi" to ("Vietnamese" to "Tiếng Việt"),
    "zh-CN" to ("Chinese (Simplified)" to "简体中文"),
    "zh-TW" to ("Chinese (Traditional)" to "繁體中文")
)

@Composable
fun LanguageSelectionDialog(
    currentLanguage: String,
    onSelectLanguage: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var searchQuery by remember { mutableStateOf("") }
    val filteredLanguages = remember(searchQuery) {
        if (searchQuery.isBlank()) {
            ALL_LANGUAGES
        } else {
            ALL_LANGUAGES.filter {
                it.first.contains(searchQuery, ignoreCase = true) ||
                    it.second.first.contains(searchQuery, ignoreCase = true) ||
                    it.second.second.contains(searchQuery, ignoreCase = true)
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Language, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(modifier = Modifier.width(8.dp))
                Text("Select App Language", fontWeight = FontWeight.Bold)
            }
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Search ${ALL_LANGUAGES.size - 1} languages...") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().testTag("language_search_input")
                )
                Spacer(modifier = Modifier.height(12.dp))
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    items(filteredLanguages.size) { index ->
                        val (code, names) = filteredLanguages[index]
                        val (englishName, nativeName) = names
                        val isSelected = currentLanguage == code

                        Surface(
                            onClick = {
                                onSelectLanguage(code)
                                onDismiss()
                            },
                            shape = RoundedCornerShape(10.dp),
                            color = if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                            modifier = Modifier.fillMaxWidth().testTag("lang_item_$code")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = nativeName,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                                        color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = if (code == "SYSTEM") "Follow device system locale" else "$englishName ($code)",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (isSelected) {
                                    Text(
                                        text = "✓",
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.close))
            }
        }
    )
}
