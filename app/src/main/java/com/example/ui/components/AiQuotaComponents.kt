package com.example.ui.components

import android.graphics.Bitmap
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Eco
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.OfflineBolt
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.ai.AiCapabilityTier
import com.example.ai.GoogleSignInButton
import com.example.ai.PeerEmblemSpec
import com.example.ai.PendingAudioMemo
import com.example.ai.QuotaSnapshot
import com.example.ai.RecoveryReason
import com.example.ai.UsageQuotaManager
import com.example.ui.theme.ErrorRed
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.WarningAmber

/**
 * Compact real-time AI credit percentage badge pulling directly from [UsageQuotaManager].
 */
@Composable
fun AiCreditStatusBadge(
    modifier: Modifier = Modifier,
    snapshot: QuotaSnapshot = UsageQuotaManager.snapshot.collectAsStateWithLifecycle().value,
    onClick: (() -> Unit)? = null
) {
    val animatedPct by animateIntAsState(
        targetValue = snapshot.remainingPercentage,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "aiCreditBadgePct"
    )
    val accentColor by animateColorAsState(
        targetValue = when {
            snapshot.byokActive -> MaterialTheme.colorScheme.primary
            snapshot.isExhausted -> ErrorRed
            snapshot.isSoftNudgeActive -> WarningAmber
            else -> SuccessGreen
        },
        label = "aiCreditBadgeColor"
    )
    val statusIcon = when {
        snapshot.byokActive -> Icons.Default.Key
        snapshot.isExhausted -> Icons.Default.OfflineBolt
        snapshot.ecoLiteMode || snapshot.isSoftNudgeActive -> Icons.Default.Eco
        else -> Icons.Default.AutoAwesome
    }
    val accessibilityText = if (snapshot.byokActive) {
        "AI credits: BYOK unlimited, 100 percent active"
    } else {
        "Remaining AI credits: ${snapshot.remainingPercentage} percent, ${snapshot.remainingCredits} of ${snapshot.totalMonthlyLimit} remaining"
    }

    Surface(
        modifier = modifier
            .then(
                if (onClick != null) {
                    Modifier
                        .minimumInteractiveComponentSize()
                        .clickable(onClick = onClick)
                } else {
                    Modifier
                }
            )
            .semantics { contentDescription = accessibilityText }
            .testTag("ai_credit_percentage_badge"),
        shape = RoundedCornerShape(999.dp),
        color = accentColor.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.42f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(
                imageVector = statusIcon,
                contentDescription = null,
                tint = accentColor,
                modifier = Modifier.size(13.dp)
            )
            Text(
                text = if (snapshot.byokActive) stringResource(R.string.ai_byok_badge) else "$animatedPct%",
                fontFamily = MonoFontFamily,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = accentColor,
                maxLines = 1
            )
        }
    }
}

/**
 * Top-level real-time AI credit status bar displaying remaining AI credit percentage,
 * animated meter, and active model tier directly from [UsageQuotaManager.snapshot].
 */
@Composable
fun AiCreditStatusBar(
    modifier: Modifier = Modifier,
    snapshot: QuotaSnapshot = UsageQuotaManager.snapshot.collectAsStateWithLifecycle().value,
    onClick: (() -> Unit)? = null
) {
    val animatedPct by animateIntAsState(
        targetValue = snapshot.remainingPercentage,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "aiCreditBarPct"
    )
    val animatedProgress by animateFloatAsState(
        targetValue = (snapshot.remainingPercentage / 100f).coerceIn(0f, 1f),
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "aiCreditBarProgress"
    )
    val accentColor by animateColorAsState(
        targetValue = when {
            snapshot.byokActive -> MaterialTheme.colorScheme.primary
            snapshot.isExhausted -> ErrorRed
            snapshot.isSoftNudgeActive -> WarningAmber
            else -> SuccessGreen
        },
        label = "aiCreditBarColor"
    )
    val statusIcon = when {
        snapshot.byokActive -> Icons.Default.Key
        snapshot.isExhausted -> Icons.Default.OfflineBolt
        snapshot.ecoLiteMode || snapshot.isSoftNudgeActive -> Icons.Default.Eco
        else -> Icons.Default.AutoAwesome
    }
    val accessibilityText = if (snapshot.byokActive) {
        "AI credits status bar: personal API key active, 100 percent available"
    } else {
        "AI credits status bar: ${snapshot.remainingPercentage} percent remaining, ${snapshot.remainingCredits} of ${snapshot.totalMonthlyLimit} credits left, ${snapshot.recommendedCloudTier.badgeLabel}"
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (onClick != null) {
                    Modifier
                        .heightIn(min = 48.dp)
                        .clickable(onClick = onClick)
                } else {
                    Modifier
                }
            )
            .semantics { contentDescription = accessibilityText }
            .testTag("top_level_ai_credit_bar"),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = statusIcon,
                    contentDescription = null,
                    tint = accentColor,
                    modifier = Modifier.size(15.dp)
                )
                Text(
                    text = stringResource(R.string.ai_credits_label),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1
                )
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = accentColor.copy(alpha = 0.16f)
                ) {
                    Text(
                        text = if (snapshot.byokActive) "100%" else "$animatedPct%",
                        fontFamily = MonoFontFamily,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = accentColor,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }

            LinearProgressIndicator(
                progress = { animatedProgress },
                color = accentColor,
                trackColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f),
                strokeCap = StrokeCap.Round,
                modifier = Modifier
                    .weight(1f)
                    .height(6.dp)
                    .clip(RoundedCornerShape(999.dp))
            )

            Text(
                text = if (snapshot.byokActive) {
                    "BYOK"
                } else {
                    "${snapshot.remainingCredits}/${snapshot.totalMonthlyLimit} · ${snapshot.recommendedCloudTier.badgeLabel}"
                },
                fontFamily = MonoFontFamily,
                fontSize = 10.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Stage 1 Proactive Soft Nudge Banner shown when quota >= 80% and not yet in Eco Lite Mode.
 */
@Composable
fun SoftQuotaNudgeBanner(
    snapshot: QuotaSnapshot,
    onSwitchToEcoLite: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp),
        shape = RoundedCornerShape(14.dp),
        color = WarningAmber.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, WarningAmber.copy(alpha = 0.55f))
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Default.Eco,
                        contentDescription = null,
                        tint = WarningAmber,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "${snapshot.remainingCredits} AI credit(s) left this month · Resets in ${UsageQuotaManager.getTimeUntilResetFormatted()}",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(Icons.Default.Close, contentDescription = "Dismiss nudge", modifier = Modifier.size(16.dp))
                }
            }
            if (!snapshot.ecoLiteMode) {
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.ai_stretch_quota_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                        onClick = onSwitchToEcoLite,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.testTag("soft_nudge_eco_lite_btn")
                    ) {
                        Text(stringResource(R.string.ai_switch_eco_lite), style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
    }
}

/**
 * Stage 2 Smart Quota Recovery Card shown on 429 / Quota Exhausted.
 */
@Composable
fun SmartQuotaRecoveryCard(
    snapshot: QuotaSnapshot,
    reason: RecoveryReason,
    onClaimGraceCredits: () -> Unit,
    onRetryWithEcoLite: () -> Unit,
    onUseLocalAlternative: () -> Unit,
    onSignInSuccess: () -> Unit,
    onSignInError: (String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val resetCountdown = remember(snapshot.dateIso) { UsageQuotaManager.getTimeUntilResetFormatted() }
    Card(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f))
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.WarningAmber,
                        contentDescription = null,
                        tint = WarningAmber,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = when (reason) {
                            RecoveryReason.RATE_LIMITED_429 -> "Cloud AI Busy (Auto-Protected)"
                            RecoveryReason.QUOTA_EXHAUSTED -> "Monthly Cloud AI Quota Reached"
                            else -> "Cloud AI Paused — Local Ready"
                        },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                }
                IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Default.Close, contentDescription = "Dismiss recovery card", modifier = Modifier.size(16.dp))
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Schedule, contentDescription = null, modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Resets in $resetCountdown · Used ${snapshot.totalCloudUsed}/${snapshot.totalMonthlyLimit} (${snapshot.dateIso})",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (!snapshot.isSignedIn) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "Sign in with Google to unlock 100 monthly credits + cloud sync (Free)",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        GoogleSignInButton(
                            label = "Unlock 100/mo with Google",
                            onAuthSuccess = onSignInSuccess,
                            onAuthError = onSignInError,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }

            if (!snapshot.graceClaimed) {
                Button(
                    onClick = onClaimGraceCredits,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("recovery_claim_grace_btn")
                ) {
                    Icon(Icons.Default.Bolt, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.ai_claim_grace_credits))
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onRetryWithEcoLite,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("recovery_retry_eco_btn")
                ) {
                    Icon(Icons.Default.Eco, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(stringResource(R.string.ai_eco_lite_retry), style = MaterialTheme.typography.labelSmall, maxLines = 1)
                }

                OutlinedButton(
                    onClick = onUseLocalAlternative,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("recovery_local_fallback_btn")
                ) {
                    Icon(Icons.Default.OfflineBolt, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(stringResource(R.string.ai_local_zero_credit), style = MaterialTheme.typography.labelSmall, maxLines = 1)
                }
            }
        }
    }
}

/**
 * Displays the latest AI insight (Summary / Translation / Vision Check / Dictation Cleanup) cleanly inside ChatScreen.
 */
@Composable
fun AiInsightResultCard(
    title: String,
    body: String,
    tierUsed: AiCapabilityTier?,
    statusNotice: String?,
    onInsertIntoComposer: (() -> Unit)?,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f)),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f))
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Icon(
                        imageVector = Icons.Default.AutoAwesome,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = title,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (tierUsed != null) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.primaryContainer
                    ) {
                        Text(
                            text = tierUsed.badgeLabel,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
                IconButton(onClick = onDismiss, modifier = Modifier.size(30.dp)) {
                    Icon(Icons.Default.Close, contentDescription = "Close AI result", modifier = Modifier.size(16.dp))
                }
            }

            Text(
                text = body,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface
            )

            if (!statusNotice.isNullOrBlank()) {
                Text(
                    text = statusNotice,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            if (onInsertIntoComposer != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(
                        onClick = onInsertIntoComposer,
                        modifier = Modifier.testTag("ai_insert_composer_btn")
                    ) {
                        Text(stringResource(R.string.ai_use_in_message))
                    }
                }
            }
        }
    }
}

/**
 * Collectible Peer Emblem Studio Dialog (Tier 1/2 AI Spec + On-Device Canvas PNG + 1-tap share to chat).
 */
@Composable
fun PeerEmblemStudioDialog(
    defaultSeed: String,
    emblemSpec: PeerEmblemSpec?,
    emblemBitmap: Bitmap?,
    isBusy: Boolean,
    onGenerate: (String) -> Unit,
    onSendToChat: () -> Unit,
    onDismiss: () -> Unit
) {
    var themeInput by remember { mutableStateOf(defaultSeed) }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
        title = { Text("Collectible Peer Emblem", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Craft a stylized P2P crest for this chat. Uses AI styling when online or zero-credit Canvas craft offline.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = themeInput,
                    onValueChange = { themeInput = it },
                    label = { Text("Theme or squad name") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("emblem_prompt_input")
                )
                if (emblemBitmap != null) {
                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        Image(
                            bitmap = emblemBitmap.asImageBitmap(),
                            contentDescription = emblemSpec?.title ?: "Generated Peer Emblem",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .size(170.dp)
                                .clip(RoundedCornerShape(20.dp))
                        )
                    }
                    if (emblemSpec != null) {
                        Text(
                            text = "${emblemSpec.caption} (${emblemSpec.tierUsed.badgeLabel})",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        },
        confirmButton = {
            if (emblemBitmap != null) {
                Button(
                    onClick = onSendToChat,
                    enabled = !isBusy,
                    modifier = Modifier.testTag("send_emblem_to_chat_btn")
                ) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Send PNG")
                }
            } else {
                Button(
                    onClick = { onGenerate(themeInput) },
                    enabled = !isBusy && themeInput.isNotBlank(),
                    modifier = Modifier.testTag("craft_emblem_btn")
                ) {
                    Text(if (isBusy) "Crafting..." else "Craft Emblem")
                }
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (emblemBitmap != null) {
                    TextButton(
                        onClick = { onGenerate(themeInput) },
                        enabled = !isBusy
                    ) {
                        Text("Regenerate")
                    }
                }
                TextButton(onClick = onDismiss) {
                    Text("Close")
                }
            }
        }
    )
}

/**
 * Settings Card: Google Sign-In Starter Tier Unlock, Today's AI Value Receipt,
 * Eco Lite Toggle, Grace Credits, Pending Audio Memos, and Optional Advanced BYOK.
 */
@Composable
fun AiQuotaSettingsCard(
    snapshot: QuotaSnapshot,
    pendingMemos: List<PendingAudioMemo>,
    maskedByokHint: String,
    onSignInSuccess: () -> Unit,
    onSignInError: (String) -> Unit,
    onSignOut: () -> Unit,
    onToggleEcoLite: (Boolean) -> Unit,
    onClaimGraceCredits: () -> Unit,
    onProcessPendingMemo: (PendingAudioMemo) -> Unit,
    onDeletePendingMemo: (String) -> Unit,
    onSaveByokKey: (String) -> Boolean,
    onClearByokKey: () -> Unit
) {
    var showByokDialog by remember { mutableStateOf(false) }
    val resetCountdown = remember(snapshot.dateIso) { UsageQuotaManager.getTimeUntilResetFormatted() }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(modifier = Modifier.width(8.dp))
                    Column {
                        Text("AI Copilot & Smart Quota", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text(
                            text = when {
                                snapshot.byokActive -> "Personal BYOK Key Active · Unlimited"
                                snapshot.isSignedIn -> "Signed-In Starter Tier (${snapshot.totalMonthlyLimit}/mo)"
                                else -> "Guest Mode (${snapshot.totalMonthlyLimit}/mo)"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = if (snapshot.isExhausted) WarningAmber.copy(alpha = 0.2f) else SuccessGreen.copy(alpha = 0.16f)
                ) {
                    Text(
                        text = if (snapshot.byokActive) "BYOK" else "${snapshot.remainingCredits}/${snapshot.totalMonthlyLimit} left",
                        fontFamily = MonoFontFamily,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (snapshot.isExhausted) WarningAmber else SuccessGreen,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            if (!snapshot.byokActive) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    LinearProgressIndicator(
                        progress = { snapshot.usageRatio.coerceIn(0f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(7.dp)
                            .clip(RoundedCornerShape(4.dp))
                    )
                    Text(
                        text = "Period ${snapshot.dateIso} · Resets in $resetCountdown · 24h auto-reset active",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Auth Section: Google Sign-In or Signed-In Account Badge
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (snapshot.isSignedIn) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                Icon(Icons.Default.VerifiedUser, contentDescription = null, tint = SuccessGreen, modifier = Modifier.size(20.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Column {
                                    Text(
                                        text = snapshot.userDisplayName ?: snapshot.userEmail ?: "Google Account Connected",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = if (snapshot.cloudSynced) "Cloud ledger synced · 100/mo unlocked" else "100/mo Starter Tier unlocked",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = SuccessGreen
                                    )
                                }
                            }
                            TextButton(
                                onClick = onSignOut,
                                modifier = Modifier.testTag("google_sign_out_btn")
                            ) {
                                Text("Sign Out")
                            }
                        }
                    } else {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.AccountCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Upgrade free from 30 to 100 monthly credits + cross-device sync",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        GoogleSignInButton(
                            label = "Sign in with Google",
                            onAuthSuccess = onSignInSuccess,
                            onAuthError = onSignInError,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }

            // Eco Lite Mode & +3 Grace Credits
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                    Text("Eco Lite AI Mode", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                    Text(
                        text = "Route cloud AI to fast Flash-Lite to preserve monthly quota",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = snapshot.ecoLiteMode,
                    onCheckedChange = onToggleEcoLite,
                    modifier = Modifier.testTag("eco_lite_mode_switch")
                )
            }

            if (!snapshot.graceClaimed && !snapshot.byokActive) {
                OutlinedButton(
                    onClick = onClaimGraceCredits,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_claim_grace_btn")
                ) {
                    Icon(Icons.Default.Bolt, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Claim Monthly +3 Free Grace Credits")
                }
            }

            HorizontalDivider()

            // Monthly AI Value Receipt
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Monthly AI Value Receipt (${snapshot.dateIso})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text(
                    text = "Chats: ${snapshot.chatUsed} · Audio: ${snapshot.audioUsed} · Vision: ${snapshot.visionUsed} · Emblems: ${snapshot.studioUsed}",
                    fontFamily = MonoFontFamily,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "Cache Hits (0 credits): ${snapshot.dedupCacheHits} · Local Fallbacks: ${snapshot.localFallbackRuns} · Cascades: ${snapshot.fallbackCascadeCount}",
                    fontFamily = MonoFontFamily,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            if (pendingMemos.isNotEmpty()) {
                HorizontalDivider()
                Text("Pending Offline Voice Memos (${pendingMemos.size})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                pendingMemos.take(3).forEach { memo ->
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = memo.rawTranscript,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            TextButton(onClick = { onProcessPendingMemo(memo) }) {
                                Text("Polish")
                            }
                            IconButton(onClick = { onDeletePendingMemo(memo.id) }) {
                                Icon(Icons.Default.Close, contentDescription = "Delete memo", modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
            }

            HorizontalDivider()

            // Optional Advanced BYOK Manager
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showByokDialog = true }
                    .padding(vertical = 4.dp)
                    .testTag("open_byok_dialog_btn"),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Default.Key, contentDescription = null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(20.dp))
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text("Advanced: Personal Gemini API Key (BYOK)", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                        Text(
                            text = if (snapshot.byokActive) "Key saved in Android Keystore ($maskedByokHint)" else "Optional: supply your own key for unlimited direct calls",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Text("Configure", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            }
        }
    }

    if (showByokDialog) {
        var keyInput by remember { mutableStateOf("") }
        var showPlaintext by remember { mutableStateOf(false) }

        AlertDialog(
            onDismissRequest = { showByokDialog = false },
            icon = { Icon(Icons.Default.Key, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
            title = { Text("Personal Gemini API Key (BYOK)") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Optional: your key is encrypted locally via Android Keystore (AES-256-GCM) and never uploaded to our servers.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (snapshot.byokActive) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = SuccessGreen.copy(alpha = 0.14f)
                        ) {
                            Text(
                                text = "Active Key: $maskedByokHint",
                                fontFamily = MonoFontFamily,
                                fontSize = 12.sp,
                                color = SuccessGreen,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }
                    OutlinedTextField(
                        value = keyInput,
                        onValueChange = { keyInput = it },
                        label = { Text("Paste personal Gemini API key") },
                        singleLine = true,
                        visualTransformation = if (showPlaintext) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            TextButton(onClick = { showPlaintext = !showPlaintext }) {
                                Text(if (showPlaintext) "Hide" else "Show", style = MaterialTheme.typography.labelSmall)
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("byok_key_input")
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (onSaveByokKey(keyInput)) {
                            showByokDialog = false
                        }
                    },
                    enabled = keyInput.trim().length >= 16,
                    modifier = Modifier.testTag("save_byok_btn")
                ) {
                    Text("Save Encrypted")
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (snapshot.byokActive) {
                        TextButton(
                            onClick = {
                                onClearByokKey()
                                showByokDialog = false
                            },
                            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                        ) {
                            Text("Remove Key")
                        }
                    }
                    TextButton(onClick = { showByokDialog = false }) {
                        Text("Close")
                    }
                }
            }
        )
    }
}
