package com.example.ui

import android.Manifest
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.util.Log
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.ui.theme.SuccessGreen

internal data class ParsedQrPeer(
    val ip: String,
    val name: String,
    val pubKey: String?
)

private val IPV4_OR_HOST_REGEX = Regex("^[A-Za-z0-9][A-Za-z0-9.-]{2,251}[A-Za-z0-9]$")

internal fun parseQrOrPeerInput(rawInput: String): ParsedQrPeer? {
    val input = rawInput.trim()
    if (input.isBlank()) return null

    if (input.startsWith("p2pconnect://add?", ignoreCase = true)) {
        return try {
            val uri = input.toUri()
            val ip = uri.getQueryParameter("ip")?.trim().orEmpty()
            val name = uri.getQueryParameter("name")?.trim().orEmpty().ifBlank { "Peer" }
            val pubKey = uri.getQueryParameter("pub")?.trim()?.ifBlank { null }
            if (ip.isNotBlank() && IPV4_OR_HOST_REGEX.matches(ip) && ip.contains(".")) {
                ParsedQrPeer(ip = ip, name = name, pubKey = pubKey)
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    if (input.contains("@")) {
        val parts = input.split("@", limit = 2)
        val parsedName = parts[0].trim().ifBlank { "Peer" }
        val parsedIp = parts[1].trim()
        if (parsedIp.contains(".") && IPV4_OR_HOST_REGEX.matches(parsedIp)) {
            return ParsedQrPeer(ip = parsedIp, name = parsedName, pubKey = null)
        }
        return null
    }

    if (input.contains(".") && input.length >= 7 && IPV4_OR_HOST_REGEX.matches(input)) {
        return ParsedQrPeer(ip = input, name = "Peer_$input", pubKey = null)
    }

    return null
}

@Composable
fun QrScannerDialog(
    actionLaunchers: AppActionLaunchers,
    onDismiss: () -> Unit,
    onPeerScanned: (ip: String, name: String, pubKey: String?) -> Unit
) {
    val context = LocalContext.current
    var scannedInput by remember { mutableStateOf("") }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        )
    }

    Dialog(onDismissRequest = onDismiss) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp)
                .testTag("qr_scanner_dialog"),
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.QrCodeScanner, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        stringResource(R.string.qr_scanner_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }

                Text(
                    text = "Scan a peer's E2EE QR code with your camera, or paste their p2pconnect:// pairing link below.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )

                val infiniteTransition = rememberInfiniteTransition(label = "scanner_laser")
                val scanOffsetY by infiniteTransition.animateFloat(
                    initialValue = 0.12f,
                    targetValue = 0.88f,
                    animationSpec = infiniteRepeatable(
                        animation = tween(1800, easing = LinearEasing),
                        repeatMode = RepeatMode.Reverse
                    ),
                    label = "laser_y"
                )
                val primaryColor = MaterialTheme.colorScheme.primary

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(190.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center
                ) {
                    if (hasCameraPermission) {
                        CameraXLivePreview(
                            lensFacing = CameraSelector.LENS_FACING_BACK,
                            modifier = Modifier.fillMaxSize()
                        )
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val laserY = size.height * scanOffsetY
                            drawLine(
                                color = primaryColor,
                                start = Offset(18.dp.toPx(), laserY),
                                end = Offset(size.width - 18.dp.toPx(), laserY),
                                strokeWidth = 3.dp.toPx(),
                                cap = StrokeCap.Round
                            )
                        }
                        Surface(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(8.dp),
                            shape = RoundedCornerShape(999.dp),
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.82f),
                            border = BorderStroke(0.5.dp, SuccessGreen.copy(alpha = 0.6f))
                        ) {
                            Text(
                                text = "● Live CameraX Viewfinder Active",
                                style = MaterialTheme.typography.labelSmall,
                                color = SuccessGreen,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    } else {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.padding(16.dp)
                        ) {
                            Icon(
                                Icons.Default.CameraAlt,
                                contentDescription = null,
                                modifier = Modifier.size(40.dp),
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = "Enable camera viewfinder to align peer QR codes",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                            OutlinedButton(
                                onClick = {
                                    actionLaunchers.requestCameraPermission { granted ->
                                        hasCameraPermission = granted
                                    }
                                },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.testTag("enable_qr_camera_button")
                            ) {
                                Text("Enable Camera Viewfinder")
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = scannedInput,
                    onValueChange = {
                        scannedInput = it
                        errorMessage = null
                    },
                    label = { Text("Pairing Link or Peer IP") },
                    placeholder = { Text("p2pconnect://add?ip=...&name=...&pub=...") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("qr_input_field"),
                    singleLine = true,
                    isError = errorMessage != null,
                    shape = RoundedCornerShape(14.dp)
                )

                OutlinedButton(
                    onClick = {
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        val pasted = clipboard?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()?.trim()
                        if (!pasted.isNullOrBlank()) {
                            scannedInput = pasted
                            errorMessage = null
                        } else {
                            errorMessage = "Clipboard is empty"
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("paste_qr_link_button"),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Default.ContentPaste, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Paste Pairing Link from Clipboard")
                }

                if (errorMessage != null) {
                    Text(
                        text = errorMessage!!,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                }

                Button(
                    onClick = {
                        val input = scannedInput.trim()
                        if (input.isBlank()) {
                            errorMessage = "Please enter or paste valid peer QR data"
                            return@Button
                        }

                        val parsed = parseQrOrPeerInput(input)
                        if (parsed != null) {
                            onPeerScanned(parsed.ip, parsed.name, parsed.pubKey)
                            onDismiss()
                        } else {
                            errorMessage = "Invalid IP or p2pconnect:// link format"
                        }
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("confirm_qr_scan_button")
                ) {
                    Text("Connect & Pin E2EE Key")
                }

                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Cancel")
                }
            }
        }
    }
}

/**
 * Reusable lifecycle-aware CameraX live preview composable used by both [QrScannerDialog]
 * and [com.example.ui.screens.VideoCallScreen] PiP preview.
 */
@Composable
fun CameraXLivePreview(
    lensFacing: Int,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }

    DisposableEffect(lifecycleOwner, lensFacing) {
        val cameraProviderFuture = ProcessCameraProvider.getInstance(context.applicationContext)
        val executor = ContextCompat.getMainExecutor(context)
        var boundProvider: ProcessCameraProvider? = null
        var isDisposed = false

        cameraProviderFuture.addListener({
            if (isDisposed) return@addListener
            try {
                val cameraProvider = cameraProviderFuture.get()
                if (isDisposed) return@addListener
                boundProvider = cameraProvider
                val preview = Preview.Builder().build().also {
                    it.surfaceProvider = previewView.surfaceProvider
                }
                val selector = CameraSelector.Builder()
                    .requireLensFacing(lensFacing)
                    .build()
                cameraProvider.unbindAll()
                cameraProvider.bindToLifecycle(lifecycleOwner, selector, preview)
            } catch (e: Exception) {
                Log.w("CameraXLivePreview", "CameraX preview unavailable on this device", e)
            }
        }, executor)

        onDispose {
            isDisposed = true
            try {
                boundProvider?.unbindAll()
            } catch (_: Exception) {}
        }
    }

    AndroidView(
        factory = { previewView },
        modifier = modifier
    )
}
