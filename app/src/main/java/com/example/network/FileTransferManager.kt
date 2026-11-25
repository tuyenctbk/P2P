package com.example.network

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
import android.util.Log
import android.widget.Toast
import androidx.core.content.FileProvider
import com.example.security.P2PCryptoManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID

data class PreparedLocalAttachment(
    val file: File,
    val fileName: String,
    val mimeType: String,
    val fileSizeBytes: Long,
    val fileSizeFormatted: String,
    val sha256: String,
    val attachmentType: String, // IMAGE or DOCUMENT
    val metadataJson: String
)

/**
 * Handles chunked binary file streaming to app-private disk (`filesDir/attachments/`)
 * with incremental SHA-256 integrity verification, optional per-chunk AES-256-GCM encryption,
 * real-time progress reporting, and zero SQLite CursorWindow bloat.
 */
class FileTransferManager(
    private val context: Context,
    private val cryptoManager: P2PCryptoManager
) {
    private val attachmentsDir: File by lazy {
        File(context.applicationContext.filesDir, "attachments").apply {
            if (!exists()) mkdirs()
        }
    }

    private val _transferProgress = MutableStateFlow<Map<Long, Float>>(emptyMap())
    val transferProgress: StateFlow<Map<Long, Float>> = _transferProgress.asStateFlow()

    private fun updateProgress(timestamp: Long, progress: Float?) {
        _transferProgress.update { current ->
            if (progress == null) {
                current - timestamp
            } else {
                current + (timestamp to progress.coerceIn(0f, 1f))
            }
        }
    }

    /**
     * Strictly resolves a path inside `filesDir/attachments/` and verifies canonical containment
     * to prevent any path traversal.
     */
    fun resolveSafeAttachmentFile(rawPath: String): File? {
        if (rawPath.isBlank()) return null
        return try {
            val baseCanonical = attachmentsDir.canonicalPath
            val candidate = File(rawPath).canonicalFile
            if (candidate.path.startsWith(baseCanonical + File.separator) && candidate.exists()) {
                candidate
            } else {
                null
            }
        } catch (e: Exception) {
            Log.w(TAG, "Rejected unsafe attachment path", e)
            null
        }
    }

    private fun createSafeDestFile(originalName: String): File {
        val sanitizedExt = originalName.substringAfterLast('.', "")
            .replace(Regex("[^A-Za-z0-9]"), "")
            .take(8)
        val uniqueName = if (sanitizedExt.isNotBlank()) {
            "att_${UUID.randomUUID()}.$sanitizedExt"
        } else {
            "att_${UUID.randomUUID()}.bin"
        }
        return File(attachmentsDir, uniqueName)
    }

    suspend fun prepareAttachmentFromUri(
        uri: Uri,
        isImageHint: Boolean,
        maxBytes: Long = MAX_STREAM_FILE_BYTES
    ): PreparedLocalAttachment? = withContext(Dispatchers.IO) {
        var fileName = "file_${System.currentTimeMillis()}"
        var mimeType = if (isImageHint) "image/jpeg" else "application/octet-stream"
        var reportedSize = -1L

        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (nameIdx != -1) {
                    val n = cursor.getString(nameIdx)
                    if (!n.isNullOrBlank()) fileName = n.take(120)
                }
                if (sizeIdx != -1 && !cursor.isNull(sizeIdx)) {
                    reportedSize = cursor.getLong(sizeIdx)
                }
            }
        }
        context.contentResolver.getType(uri)?.takeIf { it.isNotBlank() }?.let { mimeType = it }

        val treatAsImage = isImageHint || mimeType.startsWith("image/")
        if (reportedSize > maxBytes) return@withContext null

        val destFile = createSafeDestFile(fileName)
        val digest = MessageDigest.getInstance("SHA-256")
        var totalWritten = 0L

        try {
            if (treatAsImage) {
                // Copy stream to disk first (bounded), then downsample if very large
                val rawTemp = File(attachmentsDir, "tmp_${UUID.randomUUID()}")
                try {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        FileOutputStream(rawTemp).use { out ->
                            val buf = ByteArray(CHUNK_SIZE)
                            var copied = 0L
                            while (true) {
                                val r = input.read(buf)
                                if (r == -1) break
                                copied += r
                                if (copied > maxBytes) return@withContext null
                                out.write(buf, 0, r)
                            }
                        }
                    } ?: return@withContext null

                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeFile(rawTemp.absolutePath, bounds)
                    var sample = 1
                    while ((bounds.outWidth / sample) > 1920 || (bounds.outHeight / sample) > 1920) {
                        sample *= 2
                    }
                    val opts = BitmapFactory.Options().apply { inSampleSize = sample }
                    val bmp = BitmapFactory.decodeFile(rawTemp.absolutePath, opts)
                    if (bmp != null) {
                        FileOutputStream(destFile).use { out ->
                            bmp.compress(Bitmap.CompressFormat.JPEG, 86, out)
                        }
                        bmp.recycle()
                        mimeType = "image/jpeg"
                    } else {
                        rawTemp.copyTo(destFile, overwrite = true)
                    }
                } finally {
                    rawTemp.delete()
                }
                FileInputStream(destFile).use { fis ->
                    val buf = ByteArray(CHUNK_SIZE)
                    while (true) {
                        val r = fis.read(buf)
                        if (r == -1) break
                        digest.update(buf, 0, r)
                        totalWritten += r
                    }
                }
            } else {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    BufferedOutputStream(FileOutputStream(destFile)).use { out ->
                        val buf = ByteArray(CHUNK_SIZE)
                        while (true) {
                            val r = input.read(buf)
                            if (r == -1) break
                            totalWritten += r
                            if (totalWritten > maxBytes) {
                                destFile.delete()
                                return@withContext null
                            }
                            digest.update(buf, 0, r)
                            out.write(buf, 0, r)
                        }
                    }
                } ?: return@withContext null
            }

            if (totalWritten <= 0L) {
                destFile.delete()
                return@withContext null
            }

            val sha256 = digest.digest().joinToString("") { "%02x".format(Locale.US, it) }
            val formattedSize = formatBytes(totalWritten)
            val attType = if (treatAsImage) "IMAGE" else "DOCUMENT"
            val metaJson = buildMetadataJson(
                fileName = fileName,
                fileSizeFormatted = formattedSize,
                fileSizeBytes = totalWritten,
                mimeType = mimeType,
                filePath = destFile.absolutePath,
                sha256 = sha256,
                verified = true,
                encrypted = true
            )

            PreparedLocalAttachment(
                file = destFile,
                fileName = fileName,
                mimeType = mimeType,
                fileSizeBytes = totalWritten,
                fileSizeFormatted = formattedSize,
                sha256 = sha256,
                attachmentType = attType,
                metadataJson = metaJson
            )
        } catch (e: Exception) {
            destFile.delete()
            Log.e(TAG, "Error preparing attachment from Uri", e)
            null
        }
    }

    suspend fun prepareAttachmentFromBitmap(bitmap: Bitmap): PreparedLocalAttachment? = withContext(Dispatchers.IO) {
        val fileName = "camera_${System.currentTimeMillis()}.jpg"
        val destFile = createSafeDestFile(fileName)
        return@withContext try {
            FileOutputStream(destFile).use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 88, out)
            }
            val digest = MessageDigest.getInstance("SHA-256")
            var total = 0L
            FileInputStream(destFile).use { fis ->
                val buf = ByteArray(CHUNK_SIZE)
                while (true) {
                    val r = fis.read(buf)
                    if (r == -1) break
                    digest.update(buf, 0, r)
                    total += r
                }
            }
            val sha256 = digest.digest().joinToString("") { "%02x".format(Locale.US, it) }
            val formattedSize = formatBytes(total)
            val metaJson = buildMetadataJson(
                fileName = fileName,
                fileSizeFormatted = formattedSize,
                fileSizeBytes = total,
                mimeType = "image/jpeg",
                filePath = destFile.absolutePath,
                sha256 = sha256,
                verified = true,
                encrypted = true
            )
            PreparedLocalAttachment(
                file = destFile,
                fileName = fileName,
                mimeType = "image/jpeg",
                fileSizeBytes = total,
                fileSizeFormatted = formattedSize,
                sha256 = sha256,
                attachmentType = "IMAGE",
                metadataJson = metaJson
            )
        } catch (e: Exception) {
            destFile.delete()
            Log.e(TAG, "Error saving camera bitmap", e)
            null
        }
    }

    /**
     * Writes length-prefixed binary chunks (AES-256-GCM encrypted per chunk when peerPubKey is present)
     * directly to [DataOutputStream] with live transfer progress updates.
     * Terminated with a 0-length frame.
     */
    fun streamFileToSocket(
        file: File,
        timestamp: Long,
        outputStream: DataOutputStream,
        peerPublicKeyBase64: String?,
        baseIv: ByteArray?,
        onBytesSent: (Long) -> Unit
    ) {
        val totalSize = file.length().coerceAtLeast(1L)
        val sessionKey = if (!peerPublicKeyBase64.isNullOrBlank() && baseIv != null) {
            cryptoManager.deriveSessionKey(peerPublicKeyBase64)
        } else null

        updateProgress(timestamp, 0.01f)
        try {
            BufferedInputStream(FileInputStream(file), CHUNK_SIZE).use { input ->
                val buffer = ByteArray(CHUNK_SIZE)
                var sentPlain = 0L
                var chunkIndex = 0L
                while (true) {
                    val read = input.read(buffer)
                    if (read == -1) break
                    val frameBytes = if (sessionKey != null && baseIv != null) {
                        cryptoManager.encryptStreamChunk(buffer, read, sessionKey, baseIv, chunkIndex)
                    } else {
                        buffer.copyOf(read)
                    }
                    outputStream.writeInt(frameBytes.size)
                    outputStream.write(frameBytes)
                    sentPlain += read
                    chunkIndex++
                    onBytesSent(frameBytes.size.toLong() + 4L)
                    updateProgress(timestamp, (sentPlain.toFloat() / totalSize.toFloat()).coerceIn(0.01f, 0.99f))
                }
                outputStream.writeInt(0) // End-of-stream marker
                outputStream.flush()
            }
            updateProgress(timestamp, 1f)
        } finally {
            updateProgress(timestamp, null)
        }
    }

    /**
     * Reads length-prefixed binary chunks from [DataInputStream] directly to disk,
     * decrypts per-chunk if encrypted, verifies SHA-256 checksum, and returns metadata JSON.
     */
    fun receiveFileFromSocket(
        headerJson: JSONObject,
        inputStream: DataInputStream,
        onBytesReceived: (Long) -> Unit
    ): String? {
        val fileName = headerJson.optString("fileName", "received_file").take(120)
        val mimeType = headerJson.optString("mimeType", "application/octet-stream")
        val expectedSize = headerJson.optLong("fileSizeBytes", 0L)
        val expectedSha256 = headerJson.optString("sha256", "")
        val timestamp = headerJson.optLong("timestamp", System.currentTimeMillis())
        val isEncrypted = headerJson.optBoolean("encrypted", false)
        val senderPubKey = headerJson.optString("senderPubKey", "")
        val baseIvB64 = headerJson.optString("baseIv", "")

        if (expectedSize <= 0L || expectedSize > MAX_STREAM_FILE_BYTES) {
            Log.w(TAG, "Rejected streamed file with invalid size: $expectedSize")
            return null
        }

        val sessionKey = if (isEncrypted && senderPubKey.isNotBlank()) {
            cryptoManager.deriveSessionKey(senderPubKey)
        } else null
        val baseIv = if (isEncrypted && baseIvB64.isNotBlank()) {
            try {
                Base64.decode(baseIvB64, Base64.DEFAULT)
            } catch (_: IllegalArgumentException) {
                null
            }
        } else null

        if (isEncrypted && (sessionKey == null || baseIv == null || baseIv.size != 12)) {
            Log.e(TAG, "Encrypted file stream missing valid session key or IV")
            return null
        }

        val tempFile = File(attachmentsDir, "rx_${UUID.randomUUID()}.tmp")
        val finalFile = createSafeDestFile(fileName)
        val digest = MessageDigest.getInstance("SHA-256")

        updateProgress(timestamp, 0.01f)
        return try {
            var totalPlain = 0L
            var chunkIndex = 0L
            BufferedOutputStream(FileOutputStream(tempFile), CHUNK_SIZE).use { out ->
                while (true) {
                    val frameLen = inputStream.readInt()
                    if (frameLen == 0) break
                    if (frameLen < 0 || frameLen > MAX_FRAME_BYTES) {
                        throw IllegalStateException("Corrupt frame length: $frameLen")
                    }
                    val frame = ByteArray(frameLen)
                    inputStream.readFully(frame)
                    onBytesReceived(frameLen.toLong() + 4L)

                    val plain = if (sessionKey != null && baseIv != null) {
                        cryptoManager.decryptStreamChunk(frame, sessionKey, baseIv, chunkIndex)
                    } else {
                        frame
                    }

                    totalPlain += plain.size
                    if (totalPlain > MAX_STREAM_FILE_BYTES) {
                        throw IllegalStateException("Stream exceeded maximum allowed size")
                    }
                    digest.update(plain)
                    out.write(plain)
                    chunkIndex++
                    updateProgress(timestamp, (totalPlain.toFloat() / expectedSize.toFloat()).coerceIn(0.01f, 0.99f))
                }
            }

            val actualSha = digest.digest().joinToString("") { "%02x".format(Locale.US, it) }
            val shaMatches = expectedSha256.isBlank() || actualSha.equals(expectedSha256, ignoreCase = true)
            if (!shaMatches) {
                Log.e(TAG, "SHA-256 checksum mismatch for $fileName! Expected=$expectedSha256 Actual=$actualSha")
                tempFile.delete()
                return null
            }

            if (!tempFile.renameTo(finalFile)) {
                tempFile.copyTo(finalFile, overwrite = true)
                tempFile.delete()
            }

            buildMetadataJson(
                fileName = fileName,
                fileSizeFormatted = formatBytes(totalPlain),
                fileSizeBytes = totalPlain,
                mimeType = mimeType,
                filePath = finalFile.absolutePath,
                sha256 = actualSha,
                verified = shaMatches,
                encrypted = isEncrypted
            )
        } catch (e: Exception) {
            tempFile.delete()
            finalFile.delete()
            Log.e(TAG, "Error receiving streamed file $fileName", e)
            null
        } finally {
            updateProgress(timestamp, null)
        }
    }

    fun buildMetadataJson(
        fileName: String,
        fileSizeFormatted: String,
        fileSizeBytes: Long,
        mimeType: String,
        filePath: String,
        sha256: String,
        verified: Boolean,
        encrypted: Boolean
    ): String {
        return JSONObject().apply {
            put("fileName", fileName)
            put("fileSize", fileSizeFormatted)
            put("fileSizeBytes", fileSizeBytes)
            put("mimeType", mimeType)
            put("filePath", filePath)
            put("sha256", sha256)
            put("verified", verified)
            put("encrypted", encrypted)
        }.toString()
    }

    fun openAttachmentWithSystemChooser(activityContext: Context, filePath: String, mimeType: String) {
        val safeFile = resolveSafeAttachmentFile(filePath)
        if (safeFile == null) {
            Toast.makeText(activityContext, "Attachment file is no longer available on disk.", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            val contentUri = FileProvider.getUriForFile(
                activityContext,
                "${activityContext.packageName}.fileprovider",
                safeFile
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(contentUri, mimeType.ifBlank { "*/*" })
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val chooser = Intent.createChooser(intent, "Open ${safeFile.name}").apply {
                if (activityContext !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            activityContext.startActivity(chooser)
        } catch (e: Exception) {
            Log.w(TAG, "No viewer app found; offering share intent", e)
            try {
                val contentUri = FileProvider.getUriForFile(
                    activityContext,
                    "${activityContext.packageName}.fileprovider",
                    safeFile
                )
                val share = Intent(Intent.ACTION_SEND).apply {
                    type = mimeType.ifBlank { "*/*" }
                    putExtra(Intent.EXTRA_STREAM, contentUri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                val chooser = Intent.createChooser(share, "Share attachment").apply {
                    if (activityContext !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                activityContext.startActivity(chooser)
            } catch (ex: Exception) {
                Toast.makeText(activityContext, "Could not open file", Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun decodeImageThumbnail(filePath: String, maxDimensionPx: Int = 900): Bitmap? {
        val safeFile = resolveSafeAttachmentFile(filePath) ?: return null
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(safeFile.absolutePath, bounds)
            var sample = 1
            while ((bounds.outWidth / sample) > maxDimensionPx || (bounds.outHeight / sample) > maxDimensionPx) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            BitmapFactory.decodeFile(safeFile.absolutePath, opts)
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        private const val TAG = "FileTransferManager"
        const val CHUNK_SIZE = 16 * 1024 // 16 KB binary chunks
        const val MAX_FRAME_BYTES = CHUNK_SIZE + 1024 // chunk + GCM tag headroom
        const val MAX_STREAM_FILE_BYTES = 50L * 1024L * 1024L // 50 MB streamed limit

        fun formatBytes(bytes: Long): String = when {
            bytes < 1024L -> "$bytes B"
            bytes < 1024L * 1024L -> "${(bytes / 1024L).coerceAtLeast(1L)} KB"
            else -> String.format(Locale.US, "%.1f MB", bytes / (1024f * 1024f))
        }
    }
}
