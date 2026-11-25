package com.example.ui

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import com.example.viewmodel.ChatViewModel

/**
 * Dedicated top-level Activity Result & Permission event handler holder.
 * Initialized once at the Activity entry point (`MainActivity.setContent`) outside `NavHost`
 * and `ChatScreen`, completely preventing `IllegalStateException` from missing
 * `LocalActivityResultRegistryOwner` inside nested screens or wrapped locale contexts.
 */
@Stable
class AppActionLaunchers(
    val requestVoiceRecord: () -> Unit,
    val requestSpeechDictationPermission: ((Boolean) -> Unit) -> Unit,
    val launchCameraCapture: () -> Unit,
    val launchPhotoPicker: () -> Unit,
    val launchVisionPhotoCheck: () -> Unit,
    val launchFilePicker: () -> Unit,
    val requestCameraPermission: ((Boolean) -> Unit) -> Unit,
    val requestNotificationPermission: ((Boolean) -> Unit) -> Unit
)

@Composable
fun rememberAppActionLaunchers(viewModel: ChatViewModel): AppActionLaunchers {
    val context = LocalContext.current

    var pendingAudioPermissionCallback by remember { mutableStateOf<((Boolean) -> Unit)?>(null) }
    var pendingCameraPermissionCallback by remember { mutableStateOf<((Boolean) -> Unit)?>(null) }
    var pendingNotificationPermissionCallback by remember { mutableStateOf<((Boolean) -> Unit)?>(null) }

    val audioPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        val callback = pendingAudioPermissionCallback
        pendingAudioPermissionCallback = null
        if (callback != null) {
            callback(isGranted)
        } else if (isGranted) {
            val started = viewModel.startVoiceRecording()
            if (!started) {
                Toast.makeText(context, "Could not start audio recorder", Toast.LENGTH_SHORT).show()
            }
        } else {
            Toast.makeText(context, "Microphone permission required for voice features", Toast.LENGTH_SHORT).show()
        }
    }

    val cameraCaptureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicturePreview()
    ) { bitmap: Bitmap? ->
        bitmap?.let { viewModel.sendImageBitmap(it) }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        val callback = pendingCameraPermissionCallback
        pendingCameraPermissionCallback = null
        if (callback != null) {
            callback(isGranted)
        } else if (isGranted) {
            cameraCaptureLauncher.launch(null)
        } else {
            Toast.makeText(context, "Camera permission is required", Toast.LENGTH_SHORT).show()
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        val callback = pendingNotificationPermissionCallback
        pendingNotificationPermissionCallback = null
        callback?.invoke(isGranted)
    }

    // Google Play Policy compliant zero-permission Android Photo Picker
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        uri?.let { viewModel.sendAttachmentFromUri(context, it, isImage = true) }
    }

    // Photo Picker dedicated to AI Vision Check (downscales <= 768px JPEG before cloud analysis)
    val visionPhotoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        uri?.let { viewModel.analyzePhotoFromUri(context, it) }
    }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        uri?.let { viewModel.sendAttachmentFromUri(context, it, isImage = false) }
    }

    return remember(context, viewModel) {
        AppActionLaunchers(
            requestVoiceRecord = {
                val hasPermission = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.RECORD_AUDIO
                ) == PackageManager.PERMISSION_GRANTED
                if (hasPermission) {
                    val started = viewModel.startVoiceRecording()
                    if (!started) {
                        Toast.makeText(context, "Could not start audio recorder", Toast.LENGTH_SHORT).show()
                    }
                } else {
                    pendingAudioPermissionCallback = null
                    audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                }
            },
            requestSpeechDictationPermission = { onResult ->
                val hasPermission = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.RECORD_AUDIO
                ) == PackageManager.PERMISSION_GRANTED
                if (hasPermission) {
                    onResult(true)
                } else {
                    pendingAudioPermissionCallback = onResult
                    audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                }
            },
            launchCameraCapture = {
                val hasCam = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.CAMERA
                ) == PackageManager.PERMISSION_GRANTED
                if (hasCam) {
                    cameraCaptureLauncher.launch(null)
                } else {
                    pendingCameraPermissionCallback = null
                    cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                }
            },
            launchPhotoPicker = {
                photoPickerLauncher.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                )
            },
            launchVisionPhotoCheck = {
                visionPhotoPickerLauncher.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                )
            },
            launchFilePicker = {
                filePickerLauncher.launch("*/*")
            },
            requestCameraPermission = { onResult ->
                val hasCam = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.CAMERA
                ) == PackageManager.PERMISSION_GRANTED
                if (hasCam) {
                    onResult(true)
                } else {
                    pendingCameraPermissionCallback = onResult
                    cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                }
            },
            requestNotificationPermission = { onResult ->
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                    onResult(true)
                } else {
                    val hasNotif = ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.POST_NOTIFICATIONS
                    ) == PackageManager.PERMISSION_GRANTED
                    if (hasNotif) {
                        onResult(true)
                    } else {
                        pendingNotificationPermissionCallback = onResult
                        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                }
            }
        )
    }
}
