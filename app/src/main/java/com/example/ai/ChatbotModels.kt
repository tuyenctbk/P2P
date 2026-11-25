package com.example.ai

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

enum class ChatbotRole {
    USER,
    MODEL
}

data class ChatbotTurn(
    val id: String = UUID.randomUUID().toString(),
    val role: ChatbotRole,
    val text: String,
    val timestamp: Long = System.currentTimeMillis(),
    val tierUsed: AiCapabilityTier? = null,
    val isStreaming: Boolean = false,
    val fromCache: Boolean = false,
    val statusNotice: String? = null
)

/**
 * Persists multi-turn Gemini Chatbot conversation history per peer thread
 * in SharedPreferences JSON so history survives navigation, rotation, and app restarts.
 */
class ChatbotHistoryStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    companion object {
        private const val PREFS_NAME = "p2p_gemini_chatbot_history"
        private const val MAX_STORED_TURNS_PER_THREAD = 40
    }

    private fun keyFor(threadKey: String): String {
        val clean = threadKey.trim().ifBlank { "GLOBAL" }
        return "history_$clean"
    }

    fun getHistory(threadKey: String): List<ChatbotTurn> {
        val raw = prefs.getString(keyFor(threadKey), null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val roleName = obj.optString("role", ChatbotRole.USER.name)
                    val role = runCatching { ChatbotRole.valueOf(roleName) }.getOrDefault(ChatbotRole.USER)
                    val tierName = obj.optString("tierUsed", "")
                    val tier = if (tierName.isNotBlank()) {
                        runCatching { AiCapabilityTier.valueOf(tierName) }.getOrNull()
                    } else {
                        null
                    }
                    val text = obj.optString("text", "")
                    if (text.isNotBlank()) {
                        add(
                            ChatbotTurn(
                                id = obj.optString("id", UUID.randomUUID().toString()),
                                role = role,
                                text = text,
                                timestamp = obj.optLong("timestamp", System.currentTimeMillis()),
                                tierUsed = tier,
                                isStreaming = false,
                                fromCache = obj.optBoolean("fromCache", false),
                                statusNotice = obj.optString("statusNotice", "").takeIf { it.isNotBlank() }
                            )
                        )
                    }
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun saveHistory(threadKey: String, turns: List<ChatbotTurn>) {
        val trimmed = turns
            .filter { !it.isStreaming && it.text.isNotBlank() }
            .takeLast(MAX_STORED_TURNS_PER_THREAD)
        val arr = JSONArray()
        trimmed.forEach { turn ->
            arr.put(
                JSONObject().apply {
                    put("id", turn.id)
                    put("role", turn.role.name)
                    put("text", turn.text)
                    put("timestamp", turn.timestamp)
                    put("tierUsed", turn.tierUsed?.name ?: "")
                    put("fromCache", turn.fromCache)
                    put("statusNotice", turn.statusNotice ?: "")
                }
            )
        }
        prefs.edit().putString(keyFor(threadKey), arr.toString()).apply()
    }

    fun clearHistory(threadKey: String) {
        prefs.edit().remove(keyFor(threadKey)).apply()
    }
}
