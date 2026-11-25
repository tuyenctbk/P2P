package com.example.ui.screens

import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.WarningAmber
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.Locale
import kotlin.math.abs
import kotlin.math.sin

private data class ParsedAttachmentMetadata(
    val base64Str: String? = null,
    val filePath: String? = null,
    val mimeType: String = "application/octet-stream",
    val fileName: String = "",
    val fileSize: String = "",
    val durationSec: Int = 0,
    val sha256: String = "",
    val isVerified: Boolean = false,
    val isEncrypted: Boolean = false
)

@Composable
fun AttachmentContentView(
    messageId: Long = 0L,
    type: String,
    data: String,
    textColor: Color,
    isOutgoing: Boolean = false,
    isPlaying: Boolean = false,
    playbackProgress: Float = 0f,
    transferProgress: Float? = null,
    onDecodeThumbnail: ((String) -> android.graphics.Bitmap?)? = null,
    onOpenFile: ((filePath: String, mimeType: String) -> Unit)? = null,
    onTogglePlayVoice: ((Long, String) -> Unit)? = null,
    onImageClick: (imageRef: String) -> Unit
) {
    val meta = remember(data) {
        var parsed = ParsedAttachmentMetadata(fileName = data)
        try {
            if (data.trim().startsWith("{")) {
                val json = JSONObject(data)
                parsed = ParsedAttachmentMetadata(
                    fileName = json.optString("fileName", data),
                    fileSize = json.optString("fileSize", ""),
                    mimeType = json.optString("mimeType", "application/octet-stream"),
                    base64Str = json.optString("base64", "").ifBlank { null },
                    filePath = json.optString("filePath", "").ifBlank { null },
                    durationSec = json.optInt("durationSec", 0),
                    sha256 = json.optString("sha256", ""),
                    isVerified = json.optBoolean("verified", false),
                    isEncrypted = json.optBoolean("encrypted", false)
                )
            }
        } catch (_: Exception) {}
        parsed
    }
    val base64Str = meta.base64Str
    val filePath = meta.filePath
    val mimeType = meta.mimeType
    val fileName = meta.fileName
    val fileSize = meta.fileSize
    val durationSec = meta.durationSec
    val sha256 = meta.sha256
    val isVerified = meta.isVerified
    val isEncrypted = meta.isEncrypted

    val fileFormat = remember(fileName, type) {
        when {
            fileName.endsWith(".jpg", true) || fileName.endsWith(".jpeg", true) -> "JPEG"
            fileName.endsWith(".png", true) -> "PNG"
            fileName.endsWith(".mp4", true) -> "MP4"
            fileName.endsWith(".pdf", true) -> "PDF"
            fileName.endsWith(".zip", true) -> "ZIP"
            type.contains("IMAGE", true) -> "JPEG"
            type.contains("VIDEO", true) -> "MP4"
            type.contains("DOCUMENT", true) -> "FILE"
            else -> type.uppercase()
        }
    }

    val displaySizeStr = remember(fileSize, base64Str) {
        if (fileSize.isNotBlank()) fileSize
        else if (!base64Str.isNullOrBlank()) {
            val bytes = (base64Str.length * 3L / 4L)
            if (bytes >= 1024 * 1024) String.format(Locale.US, "%.1f MB", bytes / (1024f * 1024f))
            else "${(bytes / 1024).coerceAtLeast(1)} KB"
        } else "—"
    }

    var isOptInAccepted by remember(messageId) { mutableStateOf(isOutgoing) }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = textColor.copy(alpha = 0.12f),
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 6.dp)
    ) {
        if (!isOptInAccepted && (type == "IMAGE" || type.contains("image", ignoreCase = true) || type == "VIDEO" || type == "DOCUMENT" || type == "FILE")) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.primary
                        ) {
                            Text(
                                text = fileFormat,
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.ExtraBold),
                                color = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.incoming_transfer),
                            style = MaterialTheme.typography.labelSmall,
                            color = textColor.copy(alpha = 0.8f)
                        )
                    }
                    Text(
                        text = displaySizeStr,
                        fontFamily = MonoFontFamily,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = textColor
                    )
                }

                Spacer(modifier = Modifier.height(6.dp))

                Text(
                    text = fileName,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = textColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Spacer(modifier = Modifier.height(8.dp))

                Button(
                    onClick = { isOptInAccepted = true },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("opt_in_download_button_$messageId"),
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                ) {
                    Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.accept_transfer, displaySizeStr),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        } else {
            val imageSourceRef = filePath ?: base64Str
            val bitmap by produceState<android.graphics.Bitmap?>(
                initialValue = null,
                key1 = type,
                key2 = filePath,
                key3 = base64Str
            ) {
                value = if (type == "IMAGE" || type.contains("image", ignoreCase = true)) {
                    withContext(Dispatchers.IO) {
                        when {
                            !filePath.isNullOrBlank() && onDecodeThumbnail != null -> onDecodeThumbnail(filePath)
                            !base64Str.isNullOrBlank() -> try {
                                val bytes = android.util.Base64.decode(base64Str, android.util.Base64.DEFAULT)
                                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                            } catch (_: Exception) {
                                null
                            }
                            else -> null
                        }
                    }
                } else null
            }

            if ((type == "IMAGE" || type.contains("image", ignoreCase = true)) && !imageSourceRef.isNullOrBlank()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onImageClick(if (!filePath.isNullOrBlank()) "FILE:$filePath" else imageSourceRef) }
                        .padding(4.dp)
                ) {
                    val loadedBitmap = bitmap
                    if (loadedBitmap != null) {
                        Image(
                            bitmap = loadedBitmap.asImageBitmap(),
                            contentDescription = fileName,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(168.dp)
                                .clip(RoundedCornerShape(10.dp)),
                            contentScale = ContentScale.Crop
                        )
                    } else {
                        Text(fileName, color = textColor, fontWeight = FontWeight.Bold)
                    }
                    if (transferProgress != null && transferProgress < 1f) {
                        Spacer(modifier = Modifier.height(6.dp))
                        LinearProgressIndicator(
                            progress = { transferProgress },
                            modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)),
                            color = textColor,
                            trackColor = textColor.copy(alpha = 0.25f)
                        )
                    }
                    Spacer(modifier = Modifier.height(5.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Surface(
                                shape = RoundedCornerShape(4.dp),
                                color = textColor.copy(alpha = 0.2f)
                            ) {
                                Text(
                                    text = fileFormat,
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
                                    color = textColor,
                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                )
                            }
                            if (isVerified && sha256.isNotBlank()) {
                                Spacer(modifier = Modifier.width(4.dp))
                                Icon(
                                    imageVector = Icons.Default.Verified,
                                    contentDescription = "SHA-256 Verified",
                                    tint = SuccessGreen,
                                    modifier = Modifier.size(13.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = fileName,
                                style = MaterialTheme.typography.labelSmall,
                                color = textColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(displaySizeStr, fontFamily = MonoFontFamily, fontSize = 10.sp, color = textColor.copy(alpha = 0.8f))
                    }
                }
            } else if (type == "VOICE") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = {
                            if (!base64Str.isNullOrBlank() && onTogglePlayVoice != null) {
                                onTogglePlayVoice(messageId, base64Str)
                            }
                        },
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(textColor.copy(alpha = 0.2f)),
                        colors = IconButtonDefaults.iconButtonColors(contentColor = textColor)
                    ) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = if (isPlaying) "Pause Voice Note" else "Play Voice Note",
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    Spacer(modifier = Modifier.width(10.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        Canvas(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(20.dp)
                        ) {
                            val barWidth = 3.dp.toPx()
                            val gap = 2.dp.toPx()
                            val totalBars = (size.width / (barWidth + gap)).toInt().coerceAtLeast(6)
                            val progressIndex = (totalBars * playbackProgress).toInt()

                            for (i in 0 until totalBars) {
                                val x = i * (barWidth + gap)
                                val normalizedHeight = (0.25f + 0.75f * abs(sin((i * 1.3f) + (messageId * 0.7f).toFloat()))).coerceIn(0.2f, 1f)
                                val barH = normalizedHeight * size.height
                                val isPlayed = i <= progressIndex && isPlaying

                                drawLine(
                                    color = if (isPlayed) textColor else textColor.copy(alpha = 0.35f),
                                    start = Offset(x, (size.height - barH) / 2),
                                    end = Offset(x, (size.height + barH) / 2),
                                    strokeWidth = barWidth,
                                    cap = StrokeCap.Round
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(4.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val currentPlayedSec = if (isPlaying && durationSec > 0) (durationSec * playbackProgress).toInt() else 0
                            val durationStr = if (durationSec > 0) {
                                if (isPlaying) {
                                    String.format(Locale.US, "%02d:%02d / %02d:%02d", currentPlayedSec / 60, currentPlayedSec % 60, durationSec / 60, durationSec % 60)
                                } else {
                                    String.format(Locale.US, "%02d:%02d", durationSec / 60, durationSec % 60)
                                }
                            } else "Voice Clip"

                            Text(
                                text = durationStr,
                                fontFamily = MonoFontFamily,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                color = textColor
                            )
                            Text(
                                text = displaySizeStr,
                                fontFamily = MonoFontFamily,
                                fontSize = 10.sp,
                                color = textColor.copy(alpha = 0.75f)
                            )
                        }
                    }
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = !filePath.isNullOrBlank() && onOpenFile != null) {
                            if (!filePath.isNullOrBlank() && onOpenFile != null) {
                                onOpenFile(filePath, mimeType)
                            }
                        }
                        .padding(10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = textColor.copy(alpha = 0.2f)
                        ) {
                            Text(
                                text = fileFormat,
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                                color = textColor,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = fileName,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = textColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Text(
                                    text = "$fileFormat · $displaySizeStr",
                                    fontFamily = MonoFontFamily,
                                    fontSize = 10.sp,
                                    color = textColor.copy(alpha = 0.8f)
                                )
                                if (isVerified && sha256.isNotBlank()) {
                                    Text(
                                        text = "· SHA-256 ✓",
                                        fontFamily = MonoFontFamily,
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = SuccessGreen
                                    )
                                }
                                if (isEncrypted) {
                                    Icon(
                                        imageVector = Icons.Default.Lock,
                                        contentDescription = "AES-256-GCM Encrypted",
                                        tint = textColor.copy(alpha = 0.75f),
                                        modifier = Modifier.size(11.dp)
                                    )
                                }
                            }
                        }
                        Icon(
                            imageVector = if (!filePath.isNullOrBlank()) Icons.AutoMirrored.Filled.OpenInNew else Icons.Default.Download,
                            contentDescription = "Open file",
                            tint = textColor,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    if (transferProgress != null && transferProgress < 1f) {
                        Spacer(modifier = Modifier.height(6.dp))
                        LinearProgressIndicator(
                            progress = { transferProgress },
                            modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)),
                            color = textColor,
                            trackColor = textColor.copy(alpha = 0.25f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun WifiSignalStrengthIndicator(
    latency: Long,
    isConnected: Boolean,
    modifier: Modifier = Modifier
) {
    val activeLevels = when {
        !isConnected -> 0
        latency <= 15L -> 4
        latency <= 50L -> 3
        latency <= 150L -> 2
        else -> 1
    }

    val activeColor = when {
        !isConnected -> MaterialTheme.colorScheme.outline
        latency <= 15L -> SuccessGreen
        latency <= 50L -> MaterialTheme.colorScheme.secondary
        latency <= 150L -> WarningAmber
        else -> MaterialTheme.colorScheme.error
    }

    val inactiveColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.2f)

    Canvas(
        modifier = modifier
            .padding(bottom = 1.dp)
            .size(14.dp)
    ) {
        val centerX = size.width / 2f
        val centerY = size.height - 2.dp.toPx()

        drawCircle(
            color = if (activeLevels >= 1) activeColor else inactiveColor,
            radius = 1.5.dp.toPx(),
            center = Offset(centerX, centerY)
        )

        val strokeWidth = 1.5.dp.toPx()
        val spacing = 3.dp.toPx()

        for (i in 1..3) {
            val radius = i * spacing
            val arcColor = if (activeLevels >= (i + 1)) activeColor else inactiveColor
            drawArc(
                color = arcColor,
                startAngle = 220f,
                sweepAngle = 100f,
                useCenter = false,
                topLeft = Offset(centerX - radius, centerY - radius),
                size = Size(radius * 2, radius * 2),
                style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
            )
        }
    }
}

@Composable
fun BatteryStatusIndicator(
    batteryLevel: Int,
    modifier: Modifier = Modifier
) {
    val level = batteryLevel.coerceIn(0, 100)
    val color = when {
        level <= 20 -> MaterialTheme.colorScheme.error
        level <= 50 -> WarningAmber
        else -> SuccessGreen
    }
    val inactiveColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Canvas(modifier = Modifier.size(width = 16.dp, height = 9.dp)) {
            val strokeWidth = 1.dp.toPx()
            drawRoundRect(
                color = inactiveColor,
                topLeft = Offset.Zero,
                size = Size(size.width - 2.dp.toPx(), size.height),
                cornerRadius = CornerRadius(1.5.dp.toPx(), 1.5.dp.toPx()),
                style = Stroke(width = strokeWidth)
            )
            drawRoundRect(
                color = inactiveColor,
                topLeft = Offset(size.width - 1.5.dp.toPx(), size.height * 0.3f),
                size = Size(1.5.dp.toPx(), size.height * 0.4f),
                cornerRadius = CornerRadius(0.5.dp.toPx(), 0.5.dp.toPx())
            )
            val maxInnerWidth = size.width - 4.dp.toPx()
            val fillWidth = (maxInnerWidth * (level / 100f)).coerceAtLeast(0f)
            if (fillWidth > 0.5f) {
                drawRoundRect(
                    color = color,
                    topLeft = Offset(strokeWidth + 0.5.dp.toPx(), strokeWidth + 0.5.dp.toPx()),
                    size = Size(fillWidth, (size.height - strokeWidth * 2 - 1.dp.toPx()).coerceAtLeast(1f)),
                    cornerRadius = CornerRadius(0.5.dp.toPx(), 0.5.dp.toPx())
                )
            }
        }
        Text(
            text = "$level%",
            fontFamily = MonoFontFamily,
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold,
            color = color
        )
    }
}
