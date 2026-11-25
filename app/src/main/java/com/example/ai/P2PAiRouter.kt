package com.example.ai

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import android.util.Log
import com.example.data.ChatMessage
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.max
import kotlin.math.roundToInt

enum class RecoveryReason {
    NONE,
    QUOTA_EXHAUSTED,
    RATE_LIMITED_429,
    NETWORK_OR_TIMEOUT
}

data class AiExecutionResult<T>(
    val data: T,
    val tierUsed: AiCapabilityTier,
    val fromDedupCache: Boolean = false,
    val softNudgeActive: Boolean = false,
    val recoveryReason: RecoveryReason = RecoveryReason.NONE,
    val statusNotice: String? = null,
    val quotaSnapshot: QuotaSnapshot
)

sealed class ChatbotStreamEvent {
    data class Delta(
        val accumulatedText: String,
        val tierUsed: AiCapabilityTier
    ) : ChatbotStreamEvent()

    data class Completed(
        val result: AiExecutionResult<String>
    ) : ChatbotStreamEvent()
}

/**
 * Resilient 3-Tier AI Router with:
 *  - Tier 1: Primary Standard (Firebase.ai gemini-3.8-flash)
 *  - Tier 2: Economy Lite (Firebase.ai gemini-3.5-flash-lite)
 *  - Tier 3: Zero-Cost Local/Deterministic Fallback (LocalReflexEngine / Canvas Studio)
 *  - Optional BYOK Pass-Through (user-supplied key in Android Keystore)
 *  - 45s SHA-256 prompt/media deduplication cache
 *  - <= 768px JPEG 82% bitmap downscaling & 8-turn sliding context window
 */
class P2PAiRouter(
    private val quotaManager: UsageQuotaManager = UsageQuotaManager,
    private val byokKeyStore: ByokKeyStore
) {
    private val modelCacheLock = Any()
    private var cachedPrimaryModel: Pair<String, GenerativeModel>? = null
    private var cachedEconomyModel: Pair<String, GenerativeModel>? = null
    private var cachedPrimaryEmblemModel: Pair<String, GenerativeModel>? = null
    private var cachedEconomyEmblemModel: Pair<String, GenerativeModel>? = null

    private fun getPrimaryModel(): GenerativeModel = synchronized(modelCacheLock) {
        val name = AiModelConfig.PRIMARY_REASONING_MODEL
        val current = cachedPrimaryModel
        if (current != null && current.first == name) {
            current.second
        } else {
            Firebase.ai.generativeModel(modelName = name).also { cachedPrimaryModel = name to it }
        }
    }

    private fun getEconomyModel(): GenerativeModel = synchronized(modelCacheLock) {
        val name = AiModelConfig.ECONOMY_LITE_MODEL
        val current = cachedEconomyModel
        if (current != null && current.first == name) {
            current.second
        } else {
            Firebase.ai.generativeModel(modelName = name).also { cachedEconomyModel = name to it }
        }
    }

    private val emblemSchema = Schema.obj(
        properties = mapOf(
            "title" to Schema.string(description = "Short 1-3 word emblem title"),
            "subtitle" to Schema.string(description = "Short motto or network badge under 24 chars"),
            "primaryHex" to Schema.string(description = "Rich dark hex color starting with #"),
            "accentHex" to Schema.string(description = "Bright contrasting accent hex starting with #"),
            "shapeStyle" to Schema.enumeration(
                values = listOf("HEXAGON", "SHIELD", "ORBIT"),
                description = "Geometric crest style"
            ),
            "caption" to Schema.string(description = "One-sentence description of the peer emblem")
        )
    )

    private fun getPrimaryEmblemModel(): GenerativeModel = synchronized(modelCacheLock) {
        val name = AiModelConfig.PRIMARY_REASONING_MODEL
        val current = cachedPrimaryEmblemModel
        if (current != null && current.first == name) {
            current.second
        } else {
            Firebase.ai.generativeModel(
                modelName = name,
                generationConfig = generationConfig {
                    responseMimeType = "application/json"
                    responseSchema = emblemSchema
                }
            ).also { cachedPrimaryEmblemModel = name to it }
        }
    }

    private fun getEconomyEmblemModel(): GenerativeModel = synchronized(modelCacheLock) {
        val name = AiModelConfig.ECONOMY_LITE_MODEL
        val current = cachedEconomyEmblemModel
        if (current != null && current.first == name) {
            current.second
        } else {
            Firebase.ai.generativeModel(
                modelName = name,
                generationConfig = generationConfig {
                    responseMimeType = "application/json"
                    responseSchema = emblemSchema
                }
            ).also { cachedEconomyEmblemModel = name to it }
        }
    }

    private val byokHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .build()
    }

    private data class CachedEntry(
        val timestampMs: Long,
        val text: String,
        val tier: AiCapabilityTier
    )

    private val dedupLock = Any()
    private val dedupCache = object : LinkedHashMap<String, CachedEntry>(24, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CachedEntry>?): Boolean = size > 30
    }

    companion object {
        private const val TAG = "P2PAiRouter"
    }

    // ------------------------------------------------------------------------
    // 1. Multi-Turn In-Chat Gemini Chatbot (Streaming + History + Local Fallback)
    // ------------------------------------------------------------------------
    fun streamChatbotTurn(
        userMessage: String,
        chatbotHistory: List<ChatbotTurn>,
        peerMessages: List<ChatMessage>,
        peerName: String,
        localIp: String,
        peerCount: Int,
        shortFingerprint: String,
        forceEconomyLite: Boolean = false
    ): Flow<ChatbotStreamEvent> = flow {
        val cleanInput = userMessage.trim()
        val dedupHash = sha256(
            "chatbot|$peerName|${chatbotHistory.lastOrNull()?.id ?: "start"}|${chatbotHistory.size}|$cleanInput"
        )
        getCachedResult(dedupHash)?.let { cached ->
            quotaManager.recordDedupCacheHit()
            emit(
                ChatbotStreamEvent.Completed(
                    AiExecutionResult(
                        data = cached.text,
                        tierUsed = cached.tier,
                        fromDedupCache = true,
                        statusNotice = "Instant result from 45s cache (0 credits used)",
                        quotaSnapshot = quotaManager.snapshot.value
                    )
                )
            )
            return@flow
        }

        val reservation = quotaManager.checkAndReserveQuota(AiFeatureType.CHAT, forceEconomyLite)
        if (reservation is QuotaReservation.Exhausted) {
            quotaManager.recordLocalFallbackRun()
            val fallbackText = LocalReflexEngine.buildChatbotFallbackReply(
                userText = cleanInput,
                chatbotHistory = chatbotHistory,
                peerMessages = peerMessages,
                peerName = peerName,
                localIp = localIp,
                peerCount = peerCount,
                shortFingerprint = shortFingerprint
            )
            emit(
                ChatbotStreamEvent.Completed(
                    AiExecutionResult(
                        data = fallbackText,
                        tierUsed = AiCapabilityTier.TIER_3_LOCAL_FALLBACK,
                        recoveryReason = RecoveryReason.QUOTA_EXHAUSTED,
                        statusNotice = "Monthly cloud quota exceeded — answered by Local Fallback Engine (0 credits)",
                        quotaSnapshot = reservation.snapshot
                    )
                )
            )
            return@flow
        }

        val approved = reservation as QuotaReservation.CloudApproved
        val systemText = buildChatbotSystemInstruction(
            peerName = peerName,
            peerMessages = peerMessages,
            localIp = localIp,
            peerCount = peerCount,
            shortFingerprint = shortFingerprint
        )

        if (approved.tier == AiCapabilityTier.BYOK_DIRECT) {
            try {
                val reply = callByokRestChat(
                    modelName = AiModelConfig.PRIMARY_REASONING_MODEL,
                    systemText = systemText,
                    history = chatbotHistory,
                    userMessage = cleanInput
                )
                putCachedResult(dedupHash, reply, AiCapabilityTier.BYOK_DIRECT)
                emit(
                    ChatbotStreamEvent.Completed(
                        AiExecutionResult(
                            data = reply,
                            tierUsed = AiCapabilityTier.BYOK_DIRECT,
                            quotaSnapshot = quotaManager.snapshot.value
                        )
                    )
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "BYOK chatbot failed; falling back locally", e)
                quotaManager.recordLocalFallbackRun()
                val fallbackText = LocalReflexEngine.buildChatbotFallbackReply(
                    userText = cleanInput,
                    chatbotHistory = chatbotHistory,
                    peerMessages = peerMessages,
                    peerName = peerName,
                    localIp = localIp,
                    peerCount = peerCount,
                    shortFingerprint = shortFingerprint
                )
                emit(
                    ChatbotStreamEvent.Completed(
                        AiExecutionResult(
                            data = fallbackText,
                            tierUsed = AiCapabilityTier.TIER_3_LOCAL_FALLBACK,
                            recoveryReason = RecoveryReason.NETWORK_OR_TIMEOUT,
                            statusNotice = "Personal API key failed (${e.localizedMessage ?: "error"}) — Local Fallback used",
                            quotaSnapshot = quotaManager.snapshot.value
                        )
                    )
                )
            }
            return@flow
        }

        val firebaseHistory = buildFirebaseChatHistory(chatbotHistory)
        var activeTier = approved.tier

        try {
            val finalText = streamChatWithTier(
                tier = activeTier,
                systemText = systemText,
                history = firebaseHistory,
                userMessage = cleanInput,
                onDelta = { partial ->
                    emit(ChatbotStreamEvent.Delta(partial, activeTier))
                }
            )
            putCachedResult(dedupHash, finalText, activeTier)
            emit(
                ChatbotStreamEvent.Completed(
                    AiExecutionResult(
                        data = finalText,
                        tierUsed = activeTier,
                        softNudgeActive = approved.triggeredSoftNudge,
                        quotaSnapshot = quotaManager.snapshot.value
                    )
                )
            )
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Chatbot streaming timed out; refunding credit & using local fallback", e)
            quotaManager.refundInteraction(AiFeatureType.CHAT)
            quotaManager.recordLocalFallbackRun()
            val fallbackText = LocalReflexEngine.buildChatbotFallbackReply(
                userText = cleanInput,
                chatbotHistory = chatbotHistory,
                peerMessages = peerMessages,
                peerName = peerName,
                localIp = localIp,
                peerCount = peerCount,
                shortFingerprint = shortFingerprint
            )
            emit(
                ChatbotStreamEvent.Completed(
                    AiExecutionResult(
                        data = fallbackText,
                        tierUsed = AiCapabilityTier.TIER_3_LOCAL_FALLBACK,
                        recoveryReason = RecoveryReason.NETWORK_OR_TIMEOUT,
                        statusNotice = "Cloud AI timed out (credit refunded · Local Fallback used)",
                        quotaSnapshot = quotaManager.snapshot.value
                    )
                )
            )
        } catch (e: CancellationException) {
            quotaManager.refundInteraction(AiFeatureType.CHAT)
            throw e
        } catch (e: Exception) {
            if (isRateLimitError(e) && activeTier == AiCapabilityTier.TIER_1_PRIMARY) {
                Log.w(TAG, "Chatbot Tier 1 hit 429; cascading to Eco Lite", e)
                quotaManager.recordFallbackCascade()
                activeTier = AiCapabilityTier.TIER_2_ECONOMY_LITE
                try {
                    val liteText = streamChatWithTier(
                        tier = activeTier,
                        systemText = systemText,
                        history = firebaseHistory,
                        userMessage = cleanInput,
                        onDelta = { partial ->
                            emit(ChatbotStreamEvent.Delta(partial, activeTier))
                        }
                    )
                    putCachedResult(dedupHash, liteText, activeTier)
                    emit(
                        ChatbotStreamEvent.Completed(
                            AiExecutionResult(
                                data = liteText,
                                tierUsed = activeTier,
                                softNudgeActive = true,
                                statusNotice = "Auto-cascaded to Eco Lite AI",
                                quotaSnapshot = quotaManager.snapshot.value
                            )
                        )
                    )
                    return@flow
                } catch (liteEx: CancellationException) {
                    quotaManager.refundInteraction(AiFeatureType.CHAT)
                    throw liteEx
                } catch (liteEx: Exception) {
                    Log.e(TAG, "Chatbot Tier 2 cascade also failed; refunding credit", liteEx)
                    quotaManager.refundInteraction(AiFeatureType.CHAT)
                    quotaManager.recordLocalFallbackRun()
                    val fallbackText = LocalReflexEngine.buildChatbotFallbackReply(
                        userText = cleanInput,
                        chatbotHistory = chatbotHistory,
                        peerMessages = peerMessages,
                        peerName = peerName,
                        localIp = localIp,
                        peerCount = peerCount,
                        shortFingerprint = shortFingerprint
                    )
                    emit(
                        ChatbotStreamEvent.Completed(
                            AiExecutionResult(
                                data = fallbackText,
                                tierUsed = AiCapabilityTier.TIER_3_LOCAL_FALLBACK,
                                recoveryReason = if (isRateLimitError(liteEx)) RecoveryReason.RATE_LIMITED_429 else RecoveryReason.NETWORK_OR_TIMEOUT,
                                statusNotice = "Cloud AI busy (credit refunded · Local Fallback used)",
                                quotaSnapshot = quotaManager.snapshot.value
                            )
                        )
                    )
                    return@flow
                }
            }

            Log.e(TAG, "Chatbot cloud inference failed; refunding credit & using local fallback", e)
            quotaManager.refundInteraction(AiFeatureType.CHAT)
            quotaManager.recordLocalFallbackRun()
            val reason = if (isRateLimitError(e)) RecoveryReason.RATE_LIMITED_429 else RecoveryReason.NETWORK_OR_TIMEOUT
            val fallbackText = LocalReflexEngine.buildChatbotFallbackReply(
                userText = cleanInput,
                chatbotHistory = chatbotHistory,
                peerMessages = peerMessages,
                peerName = peerName,
                localIp = localIp,
                peerCount = peerCount,
                shortFingerprint = shortFingerprint
            )
            emit(
                ChatbotStreamEvent.Completed(
                    AiExecutionResult(
                        data = fallbackText,
                        tierUsed = AiCapabilityTier.TIER_3_LOCAL_FALLBACK,
                        recoveryReason = reason,
                        statusNotice = "${e.localizedMessage ?: "Cloud AI unavailable"} (credit refunded · Local Fallback used)",
                        quotaSnapshot = quotaManager.snapshot.value
                    )
                )
            )
        }
    }

    // ------------------------------------------------------------------------
    // 1b. Smart Peer Bot Reply (127.0.0.2) with Multi-Turn startChat History
    // ------------------------------------------------------------------------
    suspend fun generatePeerCopilotReply(
        userText: String,
        recentMessages: List<ChatMessage>,
        localIp: String,
        peerCount: Int,
        shortFingerprint: String,
        forceEconomyLite: Boolean = false
    ): AiExecutionResult<String> {
        val peerBotTurns = recentMessages
            .filter { it.text.isNotBlank() }
            .dropLastWhile { it.isOutgoing && it.text.trim() == userText.trim() }
            .map { msg ->
                ChatbotTurn(
                    role = if (msg.isOutgoing) ChatbotRole.USER else ChatbotRole.MODEL,
                    text = msg.text,
                    timestamp = msg.timestamp
                )
            }

        var completed: AiExecutionResult<String>? = null
        streamChatbotTurn(
            userMessage = userText,
            chatbotHistory = peerBotTurns,
            peerMessages = recentMessages,
            peerName = "Peer Bot",
            localIp = localIp,
            peerCount = peerCount,
            shortFingerprint = shortFingerprint,
            forceEconomyLite = forceEconomyLite
        ).collect { event ->
            if (event is ChatbotStreamEvent.Completed) {
                completed = event.result
            }
        }
        return completed ?: AiExecutionResult(
            data = LocalReflexEngine.reflexFallback(
                userText = userText,
                chatbotHistory = peerBotTurns,
                peerMessages = recentMessages,
                peerName = "Peer Bot",
                localIp = localIp,
                peerCount = peerCount,
                shortFingerprint = shortFingerprint
            ),
            tierUsed = AiCapabilityTier.TIER_3_LOCAL_FALLBACK,
            quotaSnapshot = quotaManager.snapshot.value
        )
    }

    // ------------------------------------------------------------------------
    // 2. Thread Catch-Up Summarizer
    // ------------------------------------------------------------------------
    suspend fun summarizeThread(
        messages: List<ChatMessage>,
        peerName: String,
        forceEconomyLite: Boolean = false
    ): AiExecutionResult<String> {
        if (messages.isEmpty()) {
            return AiExecutionResult(
                data = "No messages in this conversation with $peerName yet.",
                tierUsed = AiCapabilityTier.TIER_3_LOCAL_FALLBACK,
                quotaSnapshot = quotaManager.snapshot.value
            )
        }
        val contextBlock = buildSlidingContext(messages)
        val lastId = messages.last().id
        val prompt = """
            Summarize this encrypted peer-to-peer chat thread with "$peerName" in 3-4 crisp bullet points.
            Highlight decisions, pending questions, or shared files.
            Transcript:
            $contextBlock
        """.trimIndent()

        return executeTextWithCascade(
            feature = AiFeatureType.CHAT,
            dedupKeyInput = "summary|$peerName|${messages.size}|$lastId",
            prompt = prompt,
            forceEconomyLite = forceEconomyLite,
            localFallbackProvider = {
                LocalReflexEngine.summarizeMessagesLocally(messages, peerName)
            }
        )
    }

    // ------------------------------------------------------------------------
    // 3. Inline Message Translator
    // ------------------------------------------------------------------------
    suspend fun translateMessage(
        text: String,
        targetLanguageLabel: String,
        forceEconomyLite: Boolean = false
    ): AiExecutionResult<String> {
        val prompt = """
            Translate the following chat message cleanly into $targetLanguageLabel.
            Output only the natural translation without preamble.
            Message: "$text"
        """.trimIndent()

        return executeTextWithCascade(
            feature = AiFeatureType.CHAT,
            dedupKeyInput = "translate|$targetLanguageLabel|$text",
            prompt = prompt,
            forceEconomyLite = forceEconomyLite,
            localFallbackProvider = {
                LocalReflexEngine.translateLocally(text, targetLanguageLabel)
            }
        )
    }

    // ------------------------------------------------------------------------
    // 4. Voice Transcript Cleanup & Summary
    // ------------------------------------------------------------------------
    suspend fun cleanupAudioTranscript(
        rawTranscript: String,
        forceEconomyLite: Boolean = false
    ): AiExecutionResult<String> {
        val prompt = """
            Clean up and punctuate this dictated voice memo into a clear chat message (keep the speaker's exact meaning, fix filler words):
            "$rawTranscript"
        """.trimIndent()

        return executeTextWithCascade(
            feature = AiFeatureType.AUDIO,
            dedupKeyInput = "audio_cleanup|$rawTranscript",
            prompt = prompt,
            forceEconomyLite = forceEconomyLite,
            localFallbackProvider = {
                LocalReflexEngine.buildAudioCleanupDraft(rawTranscript)
            }
        )
    }

    // ------------------------------------------------------------------------
    // 5. Multimodal Vision Photo Check (Downscaled <= 768px, JPEG 82%)
    // ------------------------------------------------------------------------
    suspend fun analyzePhoto(
        sourceBitmap: Bitmap,
        userQuestion: String,
        forceEconomyLite: Boolean = false
    ): AiExecutionResult<String> {
        val downscaled = downscaleAndCompressBitmap(sourceBitmap)
        val bitmap = downscaled.bitmap
        val question = userQuestion.trim().ifBlank {
            "Describe what is in this image concisely, noting any important text, labels, or details to share in chat."
        }
        val dedupHash = sha256("vision|$question|${bitmap.width}x${bitmap.height}|${downscaled.jpegBytes.size}")
        getCachedResult(dedupHash)?.let { cached ->
            quotaManager.recordDedupCacheHit()
            return AiExecutionResult(
                data = cached.text,
                tierUsed = cached.tier,
                fromDedupCache = true,
                statusNotice = "Instant result from 45s cache (0 credits used)",
                quotaSnapshot = quotaManager.snapshot.value
            )
        }

        val reservation = quotaManager.checkAndReserveQuota(AiFeatureType.VISION, forceEconomyLite)
        if (reservation is QuotaReservation.Exhausted) {
            return AiExecutionResult(
                data = "Local Photo Summary (${bitmap.width}×${bitmap.height} JPEG, ${downscaled.jpegBytes.size / 1024} KB): Ready to send directly over encrypted LAN. Monthly cloud vision quota reached.",
                tierUsed = AiCapabilityTier.TIER_3_LOCAL_FALLBACK,
                recoveryReason = RecoveryReason.QUOTA_EXHAUSTED,
                statusNotice = "Monthly cloud limit reached",
                quotaSnapshot = reservation.snapshot
            )
        }

        val approved = reservation as QuotaReservation.CloudApproved
        if (approved.tier == AiCapabilityTier.BYOK_DIRECT) {
            return try {
                val reply = callByokRestMultimodal(
                    modelName = AiModelConfig.PRIMARY_REASONING_MODEL,
                    prompt = question,
                    jpegBytes = downscaled.jpegBytes
                )
                putCachedResult(dedupHash, reply, AiCapabilityTier.BYOK_DIRECT)
                AiExecutionResult(
                    data = reply,
                    tierUsed = AiCapabilityTier.BYOK_DIRECT,
                    quotaSnapshot = quotaManager.snapshot.value
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "BYOK vision call failed", e)
                AiExecutionResult(
                    data = "Photo ready (${bitmap.width}×${bitmap.height}). Personal API key request failed: ${e.localizedMessage ?: "error"}",
                    tierUsed = AiCapabilityTier.TIER_3_LOCAL_FALLBACK,
                    recoveryReason = RecoveryReason.NETWORK_OR_TIMEOUT,
                    statusNotice = e.localizedMessage,
                    quotaSnapshot = quotaManager.snapshot.value
                )
            }
        }

        var activeTier = approved.tier
        try {
            val responseText = runVisionModel(activeTier, question, bitmap)
            putCachedResult(dedupHash, responseText, activeTier)
            return AiExecutionResult(
                data = responseText,
                tierUsed = activeTier,
                softNudgeActive = approved.triggeredSoftNudge,
                quotaSnapshot = quotaManager.snapshot.value
            )
        } catch (e: CancellationException) {
            quotaManager.refundInteraction(AiFeatureType.VISION)
            throw e
        } catch (e: Exception) {
            if (isRateLimitError(e) && activeTier == AiCapabilityTier.TIER_1_PRIMARY) {
                Log.w(TAG, "Vision Tier 1 hit 429; cascading to Eco Lite", e)
                quotaManager.recordFallbackCascade()
                activeTier = AiCapabilityTier.TIER_2_ECONOMY_LITE
                try {
                    val liteReply = runVisionModel(activeTier, question, bitmap)
                    putCachedResult(dedupHash, liteReply, activeTier)
                    return AiExecutionResult(
                        data = liteReply,
                        tierUsed = activeTier,
                        softNudgeActive = true,
                        statusNotice = "Auto-switched to Eco Lite AI",
                        quotaSnapshot = quotaManager.snapshot.value
                    )
                } catch (liteEx: CancellationException) {
                    quotaManager.refundInteraction(AiFeatureType.VISION)
                    throw liteEx
                } catch (liteEx: Exception) {
                    Log.e(TAG, "Vision Tier 2 retry also failed", liteEx)
                    quotaManager.refundInteraction(AiFeatureType.VISION)
                    quotaManager.recordLocalFallbackRun()
                    return AiExecutionResult(
                        data = "Local Photo Summary (${bitmap.width}×${bitmap.height} JPEG, ${downscaled.jpegBytes.size / 1024} KB): Cloud vision busy; your photo is optimized and ready to share over LAN.",
                        tierUsed = AiCapabilityTier.TIER_3_LOCAL_FALLBACK,
                        recoveryReason = if (isRateLimitError(liteEx)) RecoveryReason.RATE_LIMITED_429 else RecoveryReason.NETWORK_OR_TIMEOUT,
                        statusNotice = liteEx.localizedMessage ?: "Cloud vision unavailable (credit refunded)",
                        quotaSnapshot = quotaManager.snapshot.value
                    )
                }
            }

            Log.e(TAG, "Vision check failed; refunding credit", e)
            quotaManager.refundInteraction(AiFeatureType.VISION)
            quotaManager.recordLocalFallbackRun()
            val reason = when {
                isRateLimitError(e) -> RecoveryReason.RATE_LIMITED_429
                else -> RecoveryReason.NETWORK_OR_TIMEOUT
            }
            return AiExecutionResult(
                data = "Local Photo Summary (${bitmap.width}×${bitmap.height} JPEG, ${downscaled.jpegBytes.size / 1024} KB): Cloud vision timed out or offline — credit refunded.",
                tierUsed = AiCapabilityTier.TIER_3_LOCAL_FALLBACK,
                recoveryReason = reason,
                statusNotice = e.localizedMessage ?: "Cloud request failed (credit refunded)",
                quotaSnapshot = quotaManager.snapshot.value
            )
        }
    }

    // ------------------------------------------------------------------------
    // 6. Collectible Peer Emblem Studio (AI spec + Canvas PNG; Tier 3 fallback)
    // ------------------------------------------------------------------------
    suspend fun craftPeerEmblemSpec(
        themePrompt: String,
        ownerName: String,
        fingerprint: String,
        forceEconomyLite: Boolean = false
    ): AiExecutionResult<PeerEmblemSpec> {
        val localFallback = PeerEmblemCanvasGenerator.buildDeterministicSpec(themePrompt, ownerName, fingerprint)
        val prompt = """
            Design a visual badge specification for a peer-to-peer chat user "$ownerName" inspired by: "$themePrompt".
            Key ID: ${fingerprint.take(9)}.
            Return clean hex colors (dark primaryHex, vibrant accentHex), a short title, subtitle, shapeStyle (HEXAGON, SHIELD, or ORBIT), and caption.
        """.trimIndent()

        val dedupHash = sha256("emblem|$themePrompt|$ownerName|${fingerprint.take(9)}")
        getCachedResult(dedupHash)?.let { cached ->
            parseEmblemJson(cached.text, cached.tier)?.let { parsed ->
                quotaManager.recordDedupCacheHit()
                return AiExecutionResult(
                    data = parsed,
                    tierUsed = cached.tier,
                    fromDedupCache = true,
                    statusNotice = "Loaded from 45s cache (0 credits used)",
                    quotaSnapshot = quotaManager.snapshot.value
                )
            }
        }

        val reservation = quotaManager.checkAndReserveQuota(AiFeatureType.STUDIO, forceEconomyLite)
        if (reservation is QuotaReservation.Exhausted) {
            quotaManager.recordLocalFallbackRun()
            return AiExecutionResult(
                data = localFallback,
                tierUsed = AiCapabilityTier.TIER_3_LOCAL_FALLBACK,
                recoveryReason = RecoveryReason.QUOTA_EXHAUSTED,
                statusNotice = "Crafted locally on Canvas (0 credits)",
                quotaSnapshot = reservation.snapshot
            )
        }

        val approved = reservation as QuotaReservation.CloudApproved
        if (approved.tier == AiCapabilityTier.BYOK_DIRECT) {
            return try {
                val raw = callByokRestText(
                    modelName = AiModelConfig.PRIMARY_REASONING_MODEL,
                    prompt = "$prompt\nRespond with raw JSON object containing keys: title, subtitle, primaryHex, accentHex, shapeStyle, caption."
                )
                val parsed = parseEmblemJson(extractJsonObject(raw), AiCapabilityTier.BYOK_DIRECT)
                    ?: localFallback
                putCachedResult(dedupHash, raw, AiCapabilityTier.BYOK_DIRECT)
                AiExecutionResult(
                    data = parsed,
                    tierUsed = AiCapabilityTier.BYOK_DIRECT,
                    quotaSnapshot = quotaManager.snapshot.value
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "BYOK emblem failed", e)
                AiExecutionResult(
                    data = localFallback,
                    tierUsed = AiCapabilityTier.TIER_3_LOCAL_FALLBACK,
                    recoveryReason = RecoveryReason.NETWORK_OR_TIMEOUT,
                    statusNotice = e.localizedMessage,
                    quotaSnapshot = quotaManager.snapshot.value
                )
            }
        }

        var activeTier = approved.tier
        return try {
            val jsonText = runStructuredEmblemModel(activeTier, prompt)
            val parsed = parseEmblemJson(jsonText, activeTier) ?: throw IllegalStateException("Malformed emblem JSON")
            putCachedResult(dedupHash, jsonText, activeTier)
            AiExecutionResult(
                data = parsed,
                tierUsed = activeTier,
                softNudgeActive = approved.triggeredSoftNudge,
                quotaSnapshot = quotaManager.snapshot.value
            )
        } catch (e: CancellationException) {
            quotaManager.refundInteraction(AiFeatureType.STUDIO)
            throw e
        } catch (e: Exception) {
            if (isRateLimitError(e) && activeTier == AiCapabilityTier.TIER_1_PRIMARY) {
                quotaManager.recordFallbackCascade()
                activeTier = AiCapabilityTier.TIER_2_ECONOMY_LITE
                try {
                    val liteJson = runStructuredEmblemModel(activeTier, prompt)
                    val parsed = parseEmblemJson(liteJson, activeTier) ?: throw IllegalStateException("Malformed emblem JSON")
                    putCachedResult(dedupHash, liteJson, activeTier)
                    return AiExecutionResult(
                        data = parsed,
                        tierUsed = activeTier,
                        softNudgeActive = true,
                        statusNotice = "Auto-switched to Eco Lite AI",
                        quotaSnapshot = quotaManager.snapshot.value
                    )
                } catch (liteEx: CancellationException) {
                    quotaManager.refundInteraction(AiFeatureType.STUDIO)
                    throw liteEx
                } catch (_: Exception) {
                    // Fall through to refund & local Canvas fallback
                }
            }
            Log.e(TAG, "Emblem AI failed; using local Canvas renderer and refunding credit", e)
            quotaManager.refundInteraction(AiFeatureType.STUDIO)
            quotaManager.recordLocalFallbackRun()
            AiExecutionResult(
                data = localFallback,
                tierUsed = AiCapabilityTier.TIER_3_LOCAL_FALLBACK,
                recoveryReason = if (isRateLimitError(e)) RecoveryReason.RATE_LIMITED_429 else RecoveryReason.NETWORK_OR_TIMEOUT,
                statusNotice = "Crafted locally on Canvas (credit refunded)",
                quotaSnapshot = quotaManager.snapshot.value
            )
        }
    }

    // ------------------------------------------------------------------------
    // Core 3-Tier Cascade Execution for Text Tasks
    // ------------------------------------------------------------------------
    private suspend fun executeTextWithCascade(
        feature: AiFeatureType,
        dedupKeyInput: String,
        prompt: String,
        forceEconomyLite: Boolean,
        localFallbackProvider: () -> String
    ): AiExecutionResult<String> {
        val dedupHash = sha256(dedupKeyInput)
        getCachedResult(dedupHash)?.let { cached ->
            quotaManager.recordDedupCacheHit()
            return AiExecutionResult(
                data = cached.text,
                tierUsed = cached.tier,
                fromDedupCache = true,
                statusNotice = "Instant result from 45s cache (0 credits)",
                quotaSnapshot = quotaManager.snapshot.value
            )
        }

        val reservation = quotaManager.checkAndReserveQuota(feature, forceEconomyLite)
        if (reservation is QuotaReservation.Exhausted) {
            quotaManager.recordLocalFallbackRun()
            return AiExecutionResult(
                data = localFallbackProvider(),
                tierUsed = AiCapabilityTier.TIER_3_LOCAL_FALLBACK,
                recoveryReason = RecoveryReason.QUOTA_EXHAUSTED,
                statusNotice = "Monthly cloud limit reached — using zero-quota local engine",
                quotaSnapshot = reservation.snapshot
            )
        }

        val approved = reservation as QuotaReservation.CloudApproved
        if (approved.tier == AiCapabilityTier.BYOK_DIRECT) {
            return try {
                val reply = callByokRestText(AiModelConfig.PRIMARY_REASONING_MODEL, prompt)
                putCachedResult(dedupHash, reply, AiCapabilityTier.BYOK_DIRECT)
                AiExecutionResult(
                    data = reply,
                    tierUsed = AiCapabilityTier.BYOK_DIRECT,
                    quotaSnapshot = quotaManager.snapshot.value
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "BYOK call failed; falling back locally", e)
                quotaManager.recordLocalFallbackRun()
                AiExecutionResult(
                    data = localFallbackProvider(),
                    tierUsed = AiCapabilityTier.TIER_3_LOCAL_FALLBACK,
                    recoveryReason = RecoveryReason.NETWORK_OR_TIMEOUT,
                    statusNotice = "Personal API key failed (${e.localizedMessage ?: "error"})",
                    quotaSnapshot = quotaManager.snapshot.value
                )
            }
        }

        var activeTier = approved.tier
        try {
            val text = runTextModel(activeTier, prompt)
            putCachedResult(dedupHash, text, activeTier)
            return AiExecutionResult(
                data = text,
                tierUsed = activeTier,
                softNudgeActive = approved.triggeredSoftNudge,
                quotaSnapshot = quotaManager.snapshot.value
            )
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "AI text generation timed out; refunding credit", e)
            quotaManager.refundInteraction(feature)
            quotaManager.recordLocalFallbackRun()
            return AiExecutionResult(
                data = localFallbackProvider(),
                tierUsed = AiCapabilityTier.TIER_3_LOCAL_FALLBACK,
                recoveryReason = RecoveryReason.NETWORK_OR_TIMEOUT,
                statusNotice = "Cloud AI timed out (credit refunded)",
                quotaSnapshot = quotaManager.snapshot.value
            )
        } catch (e: CancellationException) {
            quotaManager.refundInteraction(feature)
            throw e
        } catch (e: Exception) {
            if (isRateLimitError(e) && activeTier == AiCapabilityTier.TIER_1_PRIMARY) {
                Log.w(TAG, "Tier 1 returned 429 RESOURCE_EXHAUSTED; cascading to Tier 2 Eco Lite", e)
                quotaManager.recordFallbackCascade()
                activeTier = AiCapabilityTier.TIER_2_ECONOMY_LITE
                try {
                    val liteText = runTextModel(activeTier, prompt)
                    putCachedResult(dedupHash, liteText, activeTier)
                    return AiExecutionResult(
                        data = liteText,
                        tierUsed = activeTier,
                        softNudgeActive = true,
                        statusNotice = "Auto-cascaded to Eco Lite AI",
                        quotaSnapshot = quotaManager.snapshot.value
                    )
                } catch (liteEx: CancellationException) {
                    quotaManager.refundInteraction(feature)
                    throw liteEx
                } catch (liteEx: Exception) {
                    Log.e(TAG, "Tier 2 cascade failed; refunding credit", liteEx)
                    quotaManager.refundInteraction(feature)
                    quotaManager.recordLocalFallbackRun()
                    return AiExecutionResult(
                        data = localFallbackProvider(),
                        tierUsed = AiCapabilityTier.TIER_3_LOCAL_FALLBACK,
                        recoveryReason = if (isRateLimitError(liteEx)) RecoveryReason.RATE_LIMITED_429 else RecoveryReason.NETWORK_OR_TIMEOUT,
                        statusNotice = liteEx.localizedMessage ?: "Cloud AI busy (credit refunded)",
                        quotaSnapshot = quotaManager.snapshot.value
                    )
                }
            }

            Log.e(TAG, "Cloud AI generation failed; refunding credit", e)
            quotaManager.refundInteraction(feature)
            quotaManager.recordLocalFallbackRun()
            val reason = if (isRateLimitError(e)) RecoveryReason.RATE_LIMITED_429 else RecoveryReason.NETWORK_OR_TIMEOUT
            return AiExecutionResult(
                data = localFallbackProvider(),
                tierUsed = AiCapabilityTier.TIER_3_LOCAL_FALLBACK,
                recoveryReason = reason,
                statusNotice = e.localizedMessage ?: "Offline or unavailable (credit refunded)",
                quotaSnapshot = quotaManager.snapshot.value
            )
        }
    }

    private suspend fun streamChatWithTier(
        tier: AiCapabilityTier,
        systemText: String,
        history: List<Content>,
        userMessage: String,
        onDelta: suspend (String) -> Unit
    ): String {
        val modelName = if (tier == AiCapabilityTier.TIER_2_ECONOMY_LITE) {
            AiModelConfig.ECONOMY_LITE_MODEL
        } else {
            AiModelConfig.PRIMARY_REASONING_MODEL
        }
        val chatModel = Firebase.ai.generativeModel(
            modelName = modelName,
            systemInstruction = content { text(systemText) }
        )
        val chat = chatModel.startChat(history = history)
        val accumulated = StringBuilder()
        withTimeout(AiModelConfig.AI_REQUEST_TIMEOUT_MS) {
            chat.sendMessageStream(userMessage).collect { chunk ->
                val chunkText = chunk.text.orEmpty()
                if (chunkText.isNotEmpty()) {
                    accumulated.append(chunkText)
                    onDelta(accumulated.toString())
                }
            }
        }
        val final = accumulated.toString().trim()
        if (final.isBlank()) {
            throw IllegalStateException("Chatbot model returned an empty response.")
        }
        return final
    }

    private fun buildChatbotSystemInstruction(
        peerName: String,
        peerMessages: List<ChatMessage>,
        localIp: String,
        peerCount: Int,
        shortFingerprint: String
    ): String {
        val threadContext = buildSlidingContext(peerMessages)
        return """
            You are the built-in Gemini Copilot inside P2P Connect, an encrypted local-network Wi-Fi/LAN peer-to-peer messenger.
            Active Chat Peer: "$peerName"
            Device Network State: Local IP=$localIp, Active Peers=$peerCount, ECDH Key ID=$shortFingerprint
            Recent LAN Thread Context:
            $threadContext

            Instructions:
            - Remember and build on our multi-turn conversation history.
            - Help the user draft replies, summarize or translate peer messages, brainstorm, or troubleshoot LAN P2P/E2EE networking.
            - Keep answers clear, concise, and ready to copy or insert directly into the chat composer when drafting replies.
        """.trimIndent()
    }

    internal fun sanitizeChatTurns(turns: List<ChatbotTurn>): List<ChatbotTurn> {
        val window = turns
            .filter { !it.isStreaming && it.text.isNotBlank() }
            .takeLast(AiModelConfig.MAX_SLIDING_CONTEXT_TURNS * 2)
        if (window.isEmpty()) return emptyList()

        // Ensure history begins cleanly on a user turn and merges/skips invalid consecutive roles
        val cleaned = mutableListOf<ChatbotTurn>()
        for (turn in window) {
            if (cleaned.isEmpty() && turn.role != ChatbotRole.USER) continue
            val last = cleaned.lastOrNull()
            if (last != null && last.role == turn.role) {
                cleaned[cleaned.lastIndex] = last.copy(text = "${last.text}\n${turn.text}")
            } else {
                cleaned.add(turn)
            }
        }
        return cleaned
    }

    private fun buildFirebaseChatHistory(turns: List<ChatbotTurn>): List<Content> {
        return sanitizeChatTurns(turns).map { turn ->
            val roleStr = if (turn.role == ChatbotRole.USER) "user" else "model"
            content(role = roleStr) { text(turn.text) }
        }
    }

    private suspend fun runTextModel(tier: AiCapabilityTier, prompt: String): String {
        val model = if (tier == AiCapabilityTier.TIER_2_ECONOMY_LITE) getEconomyModel() else getPrimaryModel()
        val response = withTimeout(AiModelConfig.AI_REQUEST_TIMEOUT_MS) {
            model.generateContent(prompt)
        }
        val text = response.text?.trim()
        if (text.isNullOrBlank()) {
            throw IllegalStateException("Model returned an empty response.")
        }
        return text
    }

    private suspend fun runVisionModel(tier: AiCapabilityTier, prompt: String, bitmap: Bitmap): String {
        val model = if (tier == AiCapabilityTier.TIER_2_ECONOMY_LITE) getEconomyModel() else getPrimaryModel()
        val response = withTimeout(AiModelConfig.AI_REQUEST_TIMEOUT_MS) {
            model.generateContent(
                content {
                    image(bitmap)
                    text(prompt)
                }
            )
        }
        val text = response.text?.trim()
        if (text.isNullOrBlank()) {
            throw IllegalStateException("Vision model returned an empty response.")
        }
        return text
    }

    private suspend fun runStructuredEmblemModel(tier: AiCapabilityTier, prompt: String): String {
        val model = if (tier == AiCapabilityTier.TIER_2_ECONOMY_LITE) getEconomyEmblemModel() else getPrimaryEmblemModel()
        val response = withTimeout(AiModelConfig.AI_REQUEST_TIMEOUT_MS) {
            model.generateContent(prompt)
        }
        val text = response.text?.trim()
        if (text.isNullOrBlank()) {
            throw IllegalStateException("Emblem model returned empty JSON.")
        }
        return text
    }

    // ------------------------------------------------------------------------
    // Optional End-User BYOK Direct REST Pass-Through (0 developer quota)
    // ------------------------------------------------------------------------
    private suspend fun callByokRestChat(
        modelName: String,
        systemText: String,
        history: List<ChatbotTurn>,
        userMessage: String
    ): String = withContext(Dispatchers.IO) {
        val apiKey = byokKeyStore.getDecryptedApiKey()
            ?: throw IllegalStateException("BYOK key not configured")
        val contentsArray = JSONArray()
        val sanitized = sanitizeChatTurns(history).toMutableList()
        // Ensure the appended userMessage never produces consecutive "user" turns (Gemini REST 400).
        if (sanitized.lastOrNull()?.role == ChatbotRole.USER) {
            val prev = sanitized.removeAt(sanitized.lastIndex)
            val mergedPrompt = if (prev.text == userMessage) userMessage else "${prev.text}\n$userMessage"
            for (turn in sanitized) {
                contentsArray.put(JSONObject().apply {
                    put("role", if (turn.role == ChatbotRole.USER) "user" else "model")
                    put("parts", JSONArray().put(JSONObject().put("text", turn.text)))
                })
            }
            contentsArray.put(JSONObject().apply {
                put("role", "user")
                put("parts", JSONArray().put(JSONObject().put("text", mergedPrompt)))
            })
        } else {
            for (turn in sanitized) {
                contentsArray.put(JSONObject().apply {
                    put("role", if (turn.role == ChatbotRole.USER) "user" else "model")
                    put("parts", JSONArray().put(JSONObject().put("text", turn.text)))
                })
            }
            contentsArray.put(JSONObject().apply {
                put("role", "user")
                put("parts", JSONArray().put(JSONObject().put("text", userMessage)))
            })
        }
        val bodyJson = JSONObject().apply {
            put("system_instruction", JSONObject().apply {
                put("parts", JSONArray().put(JSONObject().put("text", systemText)))
            })
            put("contents", contentsArray)
        }
        executeByokRequest(modelName, apiKey, bodyJson)
    }

    private suspend fun callByokRestText(modelName: String, prompt: String): String = withContext(Dispatchers.IO) {
        val apiKey = byokKeyStore.getDecryptedApiKey()
            ?: throw IllegalStateException("BYOK key not configured")
        val bodyJson = JSONObject().apply {
            put("contents", JSONArray().put(JSONObject().apply {
                put("parts", JSONArray().put(JSONObject().put("text", prompt)))
            }))
        }
        executeByokRequest(modelName, apiKey, bodyJson)
    }

    private suspend fun callByokRestMultimodal(
        modelName: String,
        prompt: String,
        jpegBytes: ByteArray
    ): String = withContext(Dispatchers.IO) {
        val apiKey = byokKeyStore.getDecryptedApiKey()
            ?: throw IllegalStateException("BYOK key not configured")
        val parts = JSONArray().apply {
            put(JSONObject().apply {
                put("inline_data", JSONObject().apply {
                    put("mime_type", "image/jpeg")
                    put("data", Base64.encodeToString(jpegBytes, Base64.NO_WRAP))
                })
            })
            put(JSONObject().put("text", prompt))
        }
        val bodyJson = JSONObject().apply {
            put("contents", JSONArray().put(JSONObject().put("parts", parts)))
        }
        executeByokRequest(modelName, apiKey, bodyJson)
    }

    private fun executeByokRequest(modelName: String, apiKey: String, bodyJson: JSONObject): String {
        val url = "https://generativelanguage.googleapis.com/v1beta/models/$modelName:generateContent"
        val request = Request.Builder()
            .url(url)
            .addHeader("x-goog-api-key", apiKey)
            .post(bodyJson.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        byokHttpClient.newCall(request).execute().use { response ->
            val rawBody = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IllegalStateException("HTTP ${response.code}: ${rawBody.take(140)}")
            }
            val parsed = JSONObject(rawBody)
            val text = parsed.optJSONArray("candidates")
                ?.optJSONObject(0)
                ?.optJSONObject("content")
                ?.optJSONArray("parts")
                ?.optJSONObject(0)
                ?.optString("text")
                ?.trim()
            if (text.isNullOrBlank()) throw IllegalStateException("Empty BYOK response")
            return text
        }
    }

    // ------------------------------------------------------------------------
    // Hygiene Helpers (Sliding Context, Image Downscaling, Dedup Cache)
    // ------------------------------------------------------------------------
    private fun buildSlidingContext(messages: List<ChatMessage>): String {
        val window = messages
            .filter { it.text.isNotBlank() || it.attachmentType != "NONE" }
            .takeLast(AiModelConfig.MAX_SLIDING_CONTEXT_TURNS)
        if (window.isEmpty()) return "(empty)"
        return window.joinToString("\n") { msg ->
            val speaker = if (msg.isOutgoing) "You" else msg.senderName
            val body = if (msg.text.isNotBlank()) msg.text.take(240) else "[${msg.attachmentType} attachment]"
            "$speaker: $body"
        }
    }

    private data class DownscaledImage(val bitmap: Bitmap, val jpegBytes: ByteArray)

    private fun downscaleAndCompressBitmap(source: Bitmap): DownscaledImage {
        val maxEdge = AiModelConfig.MAX_UPLOAD_IMAGE_DIMENSION_PX
        val longest = max(source.width, source.height).coerceAtLeast(1)
        val scaled = if (longest > maxEdge) {
            val scale = maxEdge.toFloat() / longest.toFloat()
            val targetW = (source.width * scale).roundToInt().coerceAtLeast(1)
            val targetH = (source.height * scale).roundToInt().coerceAtLeast(1)
            Bitmap.createScaledBitmap(source, targetW, targetH, true)
        } else {
            source
        }
        val baos = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, AiModelConfig.UPLOAD_IMAGE_JPEG_QUALITY, baos)
        val bytes = baos.toByteArray()
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: scaled
        if (scaled !== source && scaled !== decoded && !scaled.isRecycled) {
            scaled.recycle()
        }
        return DownscaledImage(decoded, bytes)
    }

    private fun parseEmblemJson(jsonStr: String, tierUsed: AiCapabilityTier): PeerEmblemSpec? {
        return try {
            val json = JSONObject(jsonStr)
            PeerEmblemSpec(
                title = json.optString("title", "Peer Crest").take(20),
                subtitle = json.optString("subtitle", "P2P MESH NODE").take(28),
                primaryHex = json.optString("primaryHex", "#312E81"),
                accentHex = json.optString("accentHex", "#06B6D4"),
                shapeStyle = json.optString("shapeStyle", "HEXAGON"),
                tierUsed = tierUsed,
                caption = json.optString("caption", "Custom AI Peer Emblem")
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun extractJsonObject(raw: String): String {
        val start = raw.indexOf('{')
        val end = raw.lastIndexOf('}')
        return if (start >= 0 && end > start) raw.substring(start, end + 1) else raw
    }

    private fun isRateLimitError(throwable: Throwable): Boolean {
        val msg = generateSequence(throwable) { it.cause }
            .mapNotNull { it.message }
            .joinToString(" ")
            .lowercase()
        return msg.contains("429") ||
            msg.contains("resource_exhausted") ||
            msg.contains("quota") ||
            msg.contains("rate limit")
    }

    private fun getCachedResult(key: String): CachedEntry? {
        val now = System.currentTimeMillis()
        synchronized(dedupLock) {
            val entry = dedupCache[key] ?: return null
            return if (now - entry.timestampMs <= AiModelConfig.DEDUP_CACHE_WINDOW_MS) {
                entry
            } else {
                dedupCache.remove(key)
                null
            }
        }
    }

    private fun putCachedResult(key: String, text: String, tier: AiCapabilityTier) {
        synchronized(dedupLock) {
            dedupCache[key] = CachedEntry(System.currentTimeMillis(), text, tier)
        }
    }

    private fun sha256(input: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(Locale.US, it) }
    }
}
