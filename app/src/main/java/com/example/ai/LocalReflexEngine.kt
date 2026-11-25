package com.example.ai

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import com.example.data.ChatMessage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class PendingAudioMemo(
    val id: String,
    val peerAddress: String,
    val fileName: String,
    val rawTranscript: String,
    val createdAtMs: Long
)

/**
 * Tier 3 Zero-Cost Local/Deterministic Fallback Engine + Pending Audio Memo queue.
 * Guarantees 100% functional UX even when cloud credits reach 0 or the device is offline on LAN.
 */
object LocalReflexEngine {
    fun buildPeerBotReply(
        userText: String,
        localIp: String,
        peerCount: Int,
        shortFingerprint: String
    ): String {
        val q = userText.trim().lowercase(Locale.US)
        return when {
            q.contains("ip") || q.contains("network") || q.contains("subnet") || q.contains("port") ->
                "Local Reflex (0 credits): Your device IP is $localIp · Active peers: $peerCount · TCP 8888 / UDP 8889 · Key ID $shortFingerprint."

            q.contains("encrypt") || q.contains("e2ee") || q.contains("security") || q.contains("key") ->
                "Local Reflex (0 credits): Direct messages and streamed files use ECDH P-256 + AES-256-GCM. Your fingerprint is $shortFingerprint."

            q.contains("help") || q.contains("how") || q.contains("qr") ->
                "Local Reflex (0 credits): Tap Share QR or Scan QR to pair devices on the same Wi-Fi, or ask me about network health, encryption, or local transfers."

            q.contains("ping") || q.contains("status") || q.contains("hello") || q.contains("hi") ->
                "Local Reflex (0 credits): Channel online at $localIp ($peerCount known peer(s)). Direct LAN socket ready!"

            else ->
                "Local Reflex (0 credits): Received \"${userText.take(80)}\". Running in zero-quota offline mode on $localIp ($peerCount peer(s) known)."
        }
    }

    fun summarizeMessagesLocally(messages: List<ChatMessage>, peerName: String): String {
        if (messages.isEmpty()) {
            return "Local Catch-Up (0 credits): No messages in this thread with $peerName yet."
        }
        val textMsgs = messages.filter { it.text.isNotBlank() }
        val attachments = messages.count { it.attachmentType != "NONE" }
        val recent = textMsgs.takeLast(4)
        val sdf = SimpleDateFormat("HH:mm", Locale.getDefault())

        return buildString {
            appendLine("Local Catch-Up · $peerName (${messages.size} msgs, $attachments attachment(s))")
            if (recent.isEmpty()) {
                append("• Recent activity consists of $attachments shared media/file item(s).")
            } else {
                recent.forEach { msg ->
                    val who = if (msg.isOutgoing) "You" else msg.senderName
                    val time = sdf.format(Date(msg.timestamp))
                    appendLine("• [$time] $who: ${msg.text.replace('\n', ' ').take(90)}")
                }
            }
        }.trim()
    }

    fun translateLocally(text: String, targetLanguage: String): String {
        val clean = text.trim()
        val lang = targetLanguage.lowercase(Locale.US)
        val glossary = when {
            lang.startsWith("es") || lang.contains("spanish") -> mapOf(
                "hello" to "hola",
                "hi" to "hola",
                "thanks" to "gracias",
                "thank you" to "muchas gracias",
                "on my way" to "en camino",
                "got it" to "entendido",
                "ready" to "listo",
                "yes" to "sí",
                "no" to "no",
                "please" to "por favor",
                "file" to "archivo",
                "connected" to "conectado"
            )

            lang.startsWith("vi") || lang.contains("vietnam") -> mapOf(
                "hello" to "xin chào",
                "hi" to "chào bạn",
                "thanks" to "cảm ơn",
                "thank you" to "cảm ơn rất nhiều",
                "on my way" to "đang trên đường tới",
                "got it" to "đã rõ",
                "ready" to "sẵn sàng",
                "yes" to "vâng",
                "no" to "không",
                "please" to "làm ơn",
                "file" to "tệp tin",
                "connected" to "đã kết nối"
            )

            lang.startsWith("fr") || lang.contains("french") -> mapOf(
                "hello" to "bonjour",
                "hi" to "salut",
                "thanks" to "merci",
                "on my way" to "j'arrive",
                "got it" to "compris",
                "ready" to "prêt"
            )

            else -> emptyMap()
        }

        val normalized = clean.lowercase(Locale.US).trimEnd('!', '.', '?')
        val matched = glossary[normalized]
        return if (matched != null) {
            "Local Quick-Phrase ($targetLanguage): $matched"
        } else {
            "Offline Draft ($targetLanguage, 0 credits): \"$clean\" — reconnect or add Grace Credits for full neural translation."
        }
    }

    fun buildAudioCleanupDraft(rawTranscript: String): String {
        val cleaned = rawTranscript
            .replace(Regex("\\s+"), " ")
            .trim()
            .replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.getDefault()) else it.toString() }
        return if (cleaned.endsWith(".") || cleaned.endsWith("!") || cleaned.endsWith("?")) {
            cleaned
        } else {
            "$cleaned."
        }
    }

    /**
     * Context- and conversation-history-aware Tier 3 Local 'Reflex' Fallback for the in-chat Gemini Chatbot.
     * Returns deterministic responses (echo/repeat, status updates, thread summaries, drafts) when quota is exhausted or an error occurs.
     */
    fun reflexFallback(
        userText: String,
        chatbotHistory: List<ChatbotTurn> = emptyList(),
        peerMessages: List<ChatMessage> = emptyList(),
        peerName: String = "Peer",
        localIp: String = "127.0.0.1",
        peerCount: Int = 0,
        shortFingerprint: String = "LOCAL",
        failureReason: String? = null
    ): String = buildChatbotFallbackReply(
        userText = userText,
        chatbotHistory = chatbotHistory,
        peerMessages = peerMessages,
        peerName = peerName,
        localIp = localIp,
        peerCount = peerCount,
        shortFingerprint = shortFingerprint,
        failureReason = failureReason
    )

    fun buildChatbotFallbackReply(
        userText: String,
        chatbotHistory: List<ChatbotTurn>,
        peerMessages: List<ChatMessage>,
        peerName: String,
        localIp: String,
        peerCount: Int,
        shortFingerprint: String,
        failureReason: String? = null
    ): String {
        val trimmed = userText.trim()
        val q = trimmed.lowercase(Locale.US)
        val completedTurns = chatbotHistory.filter { !it.isStreaming && it.text.isNotBlank() }

        return when {
            q.startsWith("repeat ") || q.startsWith("echo ") -> {
                val payload = trimmed.substringAfter(' ', "").trim()
                "Local Reflex Echo (0 credits): \"$payload\" · Status: IP=$localIp, Peers=$peerCount, Turns=${completedTurns.size}."
            }

            q.contains("summar") || q.contains("catch up") || q.contains("recap") -> {
                summarizeMessagesLocally(peerMessages, peerName)
            }

            q.contains("draft") || q.contains("reply") || q.contains("respond") -> {
                val lastIncoming = peerMessages.lastOrNull { !it.isOutgoing && it.text.isNotBlank() }
                if (lastIncoming != null) {
                    "Local Draft (0 credits) replying to \"${lastIncoming.text.take(60)}\":\n" +
                        "\"Got your message! Looking at it now and I'll follow up shortly over direct LAN.\""
                } else {
                    "Local Draft (0 credits) for $peerName:\n" +
                        "\"Hey $peerName, direct P2P channel is connected — let me know when you're ready!\""
                }
            }

            q.contains("history") || q.contains("remember") || q.contains("earlier") || q.contains("previous") -> {
                val priorUserTopics = completedTurns
                    .filter { it.role == ChatbotRole.USER }
                    .takeLast(3)
                if (priorUserTopics.isEmpty()) {
                    "Local Reflex (0 credits): This is the start of our conversation for $peerName. Earlier turns you send are saved locally and carried forward."
                } else {
                    buildString {
                        appendLine("Local Memory (${completedTurns.size} saved turns for $peerName):")
                        priorUserTopics.forEachIndexed { idx, turn ->
                            appendLine("${idx + 1}. You asked: \"${turn.text.take(75)}\"")
                        }
                    }.trim()
                }
            }

            q.contains("translate") -> {
                val target = when {
                    q.contains("vietnam") || q.contains("vi") -> "Vietnamese"
                    q.contains("french") || q.contains("fr") -> "French"
                    else -> "Spanish"
                }
                val lastPeerMsg = peerMessages.lastOrNull { it.text.isNotBlank() }?.text ?: trimmed
                translateLocally(lastPeerMsg, target)
            }

            q.contains("ip") || q.contains("network") || q.contains("encrypt") || q.contains("security") ||
                q.contains("e2ee") || q.contains("qr") || q.contains("status") || q.contains("ping") -> {
                buildPeerBotReply(trimmed, localIp, peerCount, shortFingerprint)
            }

            else -> {
                val reasonLabel = failureReason?.takeIf { it.isNotBlank() } ?: "API quota paused / offline"
                val lastTopic = completedTurns
                    .lastOrNull { it.role == ChatbotRole.USER }
                    ?.text
                    ?.take(50)
                val continuityHint = if (lastTopic != null) {
                    " · Last topic: \"$lastTopic\""
                } else {
                    ""
                }
                "Local Reflex (0 credits · $reasonLabel): Echoing \"${trimmed.take(100)}\".\n" +
                    "Status for $peerName: IP=$localIp · Peers=$peerCount · E2EE=$shortFingerprint · ${completedTurns.size} turns saved$continuityHint."
            }
        }
    }
}

class PendingAudioMemoStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val _memos = MutableStateFlow(loadMemos())
    val memos: StateFlow<List<PendingAudioMemo>> = _memos.asStateFlow()

    companion object {
        private const val PREFS_NAME = "p2p_pending_audio_memos"
        private const val KEY_JSON = "pending_memos_json"
    }

    fun addMemo(peerAddress: String, fileName: String, rawTranscript: String): PendingAudioMemo {
        val item = PendingAudioMemo(
            id = "memo_${System.currentTimeMillis()}",
            peerAddress = peerAddress,
            fileName = fileName,
            rawTranscript = rawTranscript,
            createdAtMs = System.currentTimeMillis()
        )
        val updated = listOf(item) + _memos.value
        saveMemos(updated.take(20))
        return item
    }

    fun removeMemo(id: String) {
        saveMemos(_memos.value.filterNot { it.id == id })
    }

    private fun loadMemos(): List<PendingAudioMemo> {
        val raw = prefs.getString(KEY_JSON, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    add(
                        PendingAudioMemo(
                            id = obj.optString("id"),
                            peerAddress = obj.optString("peerAddress"),
                            fileName = obj.optString("fileName"),
                            rawTranscript = obj.optString("rawTranscript"),
                            createdAtMs = obj.optLong("createdAtMs")
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun saveMemos(items: List<PendingAudioMemo>) {
        val arr = JSONArray()
        items.forEach { m ->
            arr.put(
                JSONObject().apply {
                    put("id", m.id)
                    put("peerAddress", m.peerAddress)
                    put("fileName", m.fileName)
                    put("rawTranscript", m.rawTranscript)
                    put("createdAtMs", m.createdAtMs)
                }
            )
        }
        prefs.edit().putString(KEY_JSON, arr.toString()).apply()
        _memos.value = items
    }
}

/**
 * On-device Android SpeechRecognizer wrapper for 0-credit live dictation.
 */
class OnDeviceSpeechHelper(private val context: Context) {
    private var recognizer: SpeechRecognizer? = null

    fun isAvailable(): Boolean = try {
        SpeechRecognizer.isRecognitionAvailable(context)
    } catch (_: Exception) {
        false
    }

    fun startListening(
        onPartial: (String) -> Unit,
        onFinal: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        if (!isAvailable()) {
            onError("On-device speech recognition is unavailable on this device.")
            return
        }
        try {
            recognizer?.destroy()
            val sr = SpeechRecognizer.createSpeechRecognizer(context)
            recognizer = sr
            sr.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {}
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onError(error: Int) {
                    val msg = when (error) {
                        SpeechRecognizer.ERROR_NO_MATCH -> "No speech detected. Try again."
                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Listening timed out."
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission required."
                        else -> "Speech recognizer stopped ($error)."
                    }
                    onError(msg)
                }

                override fun onResults(results: Bundle?) {
                    val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    val best = matches?.firstOrNull().orEmpty().trim()
                    if (best.isNotBlank()) onFinal(best) else onError("No transcript captured.")
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    val matches = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    val best = matches?.firstOrNull().orEmpty().trim()
                    if (best.isNotBlank()) onPartial(best)
                }

                override fun onEvent(eventType: Int, params: Bundle?) {}
            })

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
            }
            sr.startListening(intent)
        } catch (e: Exception) {
            Log.w("OnDeviceSpeechHelper", "Speech recognizer error", e)
            onError("Speech recognition unavailable: ${e.localizedMessage ?: "error"}")
        }
    }

    fun stopListening() {
        try {
            recognizer?.stopListening()
        } catch (_: Exception) {
        }
    }

    fun destroy() {
        try {
            recognizer?.destroy()
        } catch (_: Exception) {
        } finally {
            recognizer = null
        }
    }
}
