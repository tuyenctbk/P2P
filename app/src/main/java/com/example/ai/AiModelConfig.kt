package com.example.ai

/**
 * Centralized, model-agnostic capability tier configuration.
 * All UI screens, ViewModels, and repositories reference capability roles here
 * rather than hardcoding model identifiers.
 */
object AiModelConfig {
    // Tier 1: Primary Standard Reasoning / Multimodal (Free-tier eligible via Firebase AI Logic)
    @Volatile
    var PRIMARY_REASONING_MODEL: String = "gemini-3.8-flash"

    // Tier 2: High-Efficiency Economy Lite (Activated automatically >= 80% quota, on 429, or Eco Lite Mode)
    @Volatile
    var ECONOMY_LITE_MODEL: String = "gemini-3.5-flash-lite"

    // Tier 3: Zero-Cost On-Device Deterministic / Local Engine
    const val LOCAL_FALLBACK_ENGINE: String = "local-reflex-v1"

    // Monthly Free-Tier Allowance constants (Guest vs Free Google Sign-In Starter Tier)
    const val GUEST_MONTHLY_ALLOWANCE: Int = 30
    const val SIGNED_IN_STARTER_MONTHLY_ALLOWANCE: Int = 100
    const val MONTHLY_GRACE_CREDIT_GRANT: Int = 3
    const val SOFT_NUDGE_THRESHOLD: Float = 0.80f

    // Token & Request Hygiene constants
    const val DEDUP_CACHE_WINDOW_MS: Long = 45_000L
    const val MAX_SLIDING_CONTEXT_TURNS: Int = 8
    const val MAX_UPLOAD_IMAGE_DIMENSION_PX: Int = 768
    const val UPLOAD_IMAGE_JPEG_QUALITY: Int = 82
    const val AI_REQUEST_TIMEOUT_MS: Long = 45_000L

    fun applyRemoteConfigOverrides(primaryModel: String?, economyModel: String?) {
        if (!primaryModel.isNullOrBlank() && primaryModel.startsWith("gemini-3")) {
            PRIMARY_REASONING_MODEL = primaryModel.trim()
        }
        if (!economyModel.isNullOrBlank() && economyModel.startsWith("gemini-3")) {
            ECONOMY_LITE_MODEL = economyModel.trim()
        }
    }
}

enum class AiCapabilityTier(val badgeLabel: String) {
    TIER_1_PRIMARY("Standard Flash"),
    TIER_2_ECONOMY_LITE("Eco Lite AI"),
    TIER_3_LOCAL_FALLBACK("Local (0 Credits)"),
    BYOK_DIRECT("BYOK Pass-Through")
}

enum class AiFeatureType(val firestoreField: String, val displayName: String) {
    CHAT("chatUsed", "Copilot Chats"),
    AUDIO("audioUsed", "Voice Notes"),
    VISION("visionUsed", "Photo Checks"),
    STUDIO("studioUsed", "Peer Emblems")
}
