package com.example

import com.example.ai.AiCapabilityTier
import com.example.ai.AiFeatureType
import com.example.ai.AiModelConfig
import com.example.ai.ChatbotRole
import com.example.ai.ChatbotTurn
import com.example.ai.LocalReflexEngine
import com.example.ai.QuotaReservation
import com.example.ai.QuotaSnapshot
import com.example.ai.UsageQuotaManager
import com.example.ai.UsageQuotaResetScheduler
import com.example.ai.UsageQuotaResetWorker
import com.example.data.ChatMessage
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.concurrent.TimeUnit

class GeminiChatbotFallbackTest {

    @Test
    fun `quota snapshot reports soft nudge, exhausted, and local fallback tier on monthly allowance`() {
        val healthy = QuotaSnapshot(
            baseMonthlyAllowance = AiModelConfig.GUEST_MONTHLY_ALLOWANCE,
            chatUsed = 5,
            visionUsed = 2
        )
        assertFalse(healthy.isExhausted)
        assertEquals(7, healthy.totalCloudUsed)
        assertEquals(23, healthy.remainingCredits)
        assertEquals(AiCapabilityTier.TIER_1_PRIMARY, healthy.recommendedCloudTier)

        val softNudge = QuotaSnapshot(
            baseMonthlyAllowance = AiModelConfig.GUEST_MONTHLY_ALLOWANCE,
            chatUsed = 20,
            visionUsed = 4
        )
        assertTrue(softNudge.isSoftNudgeActive)
        assertEquals(AiCapabilityTier.TIER_2_ECONOMY_LITE, softNudge.recommendedCloudTier)

        val exhausted = QuotaSnapshot(
            baseMonthlyAllowance = AiModelConfig.GUEST_MONTHLY_ALLOWANCE,
            chatUsed = 20,
            visionUsed = 10
        )
        assertTrue(exhausted.isExhausted)
        assertEquals(0, exhausted.remainingCredits)
        assertEquals(0, exhausted.remainingPercentage)
        assertEquals(AiCapabilityTier.TIER_3_LOCAL_FALLBACK, exhausted.recommendedCloudTier)
    }

    @Test
    fun `quota snapshot computes remainingPercentage accurately across tiers and BYOK`() {
        val full = QuotaSnapshot(baseMonthlyAllowance = 30, chatUsed = 0)
        assertEquals(100, full.remainingPercentage)

        val eightyRemaining = QuotaSnapshot(baseMonthlyAllowance = 30, chatUsed = 6)
        assertEquals(80, eightyRemaining.remainingPercentage)

        val twentyRemaining = QuotaSnapshot(baseMonthlyAllowance = 30, chatUsed = 24)
        assertEquals(20, twentyRemaining.remainingPercentage)

        val zeroRemaining = QuotaSnapshot(baseMonthlyAllowance = 30, chatUsed = 35)
        assertEquals(0, zeroRemaining.remainingPercentage)

        val byokOverride = QuotaSnapshot(baseMonthlyAllowance = 30, chatUsed = 30, byokActive = true)
        assertEquals(100, byokOverride.remainingPercentage)
    }

    @Test
    fun `monthly period reset clears chat and vision counts while preserving ecoLiteMode`() {
        val activeMonth = QuotaSnapshot(
            dateIso = "2026-11",
            baseMonthlyAllowance = AiModelConfig.GUEST_MONTHLY_ALLOWANCE,
            chatUsed = 14,
            visionUsed = 6,
            audioUsed = 3,
            studioUsed = 2,
            bonusGraceCredits = 3,
            graceClaimed = true,
            ecoLiteMode = true,
            fallbackCascadeCount = 4,
            dedupCacheHits = 5,
            localFallbackRuns = 2
        )

        assertFalse(activeMonth.needsMonthlyReset("2026-11"))
        assertTrue(activeMonth.needsMonthlyReset("2026-12"))

        val resetSnapshot = activeMonth.resetForNewMonth("2026-12")
        assertEquals("2026-12", resetSnapshot.dateIso)
        assertEquals(0, resetSnapshot.chatUsed)
        assertEquals(0, resetSnapshot.visionUsed)
        assertEquals(0, resetSnapshot.audioUsed)
        assertEquals(0, resetSnapshot.studioUsed)
        assertEquals(0, resetSnapshot.bonusGraceCredits)
        assertFalse(resetSnapshot.graceClaimed)
        assertEquals(0, resetSnapshot.fallbackCascadeCount)
        assertEquals(0, resetSnapshot.totalCloudUsed)
        assertEquals(AiModelConfig.GUEST_MONTHLY_ALLOWANCE, resetSnapshot.remainingCredits)
        assertTrue(resetSnapshot.ecoLiteMode)
    }

    @Test
    fun `UsageQuotaManager singleton reserves chat and vision counts and resets monthly period`(): Unit = runBlocking {
        val currentMonth = UsageQuotaManager.currentMonthIso()
        val cal = Calendar.getInstance().apply { add(Calendar.MONTH, 1) }
        val nextMonth = String.format(java.util.Locale.US, "%04d-%02d", cal.get(Calendar.YEAR), cal.get(Calendar.MONTH) + 1)

        UsageQuotaManager.resetMonthlyPeriodIfNeeded(
            targetMonthIso = currentMonth,
            forceReset = true
        )

        val chatRes = UsageQuotaManager.checkAndReserveQuota(AiFeatureType.CHAT)
        val visionRes = UsageQuotaManager.checkAndReserveQuota(AiFeatureType.VISION)
        assertTrue(chatRes is QuotaReservation.CloudApproved)
        assertTrue(visionRes is QuotaReservation.CloudApproved)

        val afterUsage = UsageQuotaManager.snapshot.value
        assertEquals(1, afterUsage.chatUsed)
        assertEquals(1, afterUsage.visionUsed)
        assertEquals(2, afterUsage.totalCloudUsed)

        val didReset = UsageQuotaManager.resetMonthlyPeriodIfNeeded(targetMonthIso = nextMonth)
        assertTrue(didReset)

        val afterReset = UsageQuotaManager.snapshot.value
        assertEquals(nextMonth, afterReset.dateIso)
        assertEquals(0, afterReset.chatUsed)
        assertEquals(0, afterReset.visionUsed)
        assertEquals(0, afterReset.totalCloudUsed)

        // Calling again for same period without force does not reset
        assertFalse(UsageQuotaManager.resetMonthlyPeriodIfNeeded(targetMonthIso = nextMonth))

        // Restore clean current month state
        UsageQuotaManager.resetMonthlyPeriodIfNeeded(
            targetMonthIso = currentMonth,
            forceReset = true
        )
    }

    @Test
    fun `24h WorkManager reset scheduler delay and daily counter reset work cleanly`(): Unit = runBlocking {
        assertEquals(24L, UsageQuotaResetWorker.REPEAT_INTERVAL_HOURS)

        val morning = Calendar.getInstance().apply {
            set(2026, Calendar.NOVEMBER, 25, 7, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val delayMs = UsageQuotaResetScheduler.computeDelayUntilNextDailyBoundaryMs(morning.timeInMillis)
        assertTrue(delayMs in 60_000L..TimeUnit.HOURS.toMillis(24))

        UsageQuotaManager.resetMonthlyPeriodIfNeeded(targetMonthIso = "2026-11", forceReset = true)
        UsageQuotaManager.checkAndReserveQuota(AiFeatureType.CHAT)
        UsageQuotaManager.checkAndReserveQuota(AiFeatureType.VISION)
        assertEquals(2, UsageQuotaManager.snapshot.value.totalCloudUsed)

        val dailyReset = UsageQuotaManager.resetDailyUsageCounters(
            targetDayIso = "2026-11-26",
            targetMonthIso = "2026-11",
            forceReset = true
        )
        assertTrue(dailyReset.isSuccess)
        assertEquals(true, dailyReset.getOrNull())
        assertEquals(0, UsageQuotaManager.snapshot.value.chatUsed)
        assertEquals(0, UsageQuotaManager.snapshot.value.visionUsed)
        assertEquals(0, UsageQuotaManager.snapshot.value.totalCloudUsed)
        assertEquals("2026-11", UsageQuotaManager.snapshot.value.dateIso)

        // Restore clean current period state
        UsageQuotaManager.resetMonthlyPeriodIfNeeded(
            targetMonthIso = UsageQuotaManager.currentMonthIso(),
            forceReset = true
        )
    }

    @Test
    fun `monthly reset countdown formats days and hours cleanly`() {
        val midMonth = Calendar.getInstance().apply {
            set(2026, Calendar.NOVEMBER, 25, 6, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        assertEquals("2026-11", UsageQuotaManager.currentMonthIso(midMonth.timeInMillis))
        val formatted = UsageQuotaManager.getTimeUntilResetFormatted(midMonth.timeInMillis)
        assertTrue(formatted.contains("d ") && formatted.contains("h"))
    }

    @Test
    fun `local fallback engine preserves chatbot conversation history and thread context`() {
        val history = listOf(
            ChatbotTurn(role = ChatbotRole.USER, text = "Check latency on LAN"),
            ChatbotTurn(role = ChatbotRole.MODEL, text = "Latency is 4ms.")
        )
        val peerMsgs = listOf(
            ChatMessage(
                peerAddress = "192.168.1.50",
                senderName = "Alex",
                text = "Can you send the presentation PDF?",
                isOutgoing = false
            )
        )

        val memoryReply = LocalReflexEngine.buildChatbotFallbackReply(
            userText = "What did we talk about earlier?",
            chatbotHistory = history,
            peerMessages = peerMsgs,
            peerName = "Alex",
            localIp = "192.168.1.10",
            peerCount = 2,
            shortFingerprint = "A1B2:C3D4"
        )
        assertTrue(memoryReply.contains("Check latency on LAN"))

        val draftReply = LocalReflexEngine.buildChatbotFallbackReply(
            userText = "Draft a reply",
            chatbotHistory = history,
            peerMessages = peerMsgs,
            peerName = "Alex",
            localIp = "192.168.1.10",
            peerCount = 2,
            shortFingerprint = "A1B2:C3D4"
        )
        assertTrue(draftReply.contains("Can you send the presentation PDF?"))

        val networkReply = LocalReflexEngine.buildChatbotFallbackReply(
            userText = "Check network status",
            chatbotHistory = history,
            peerMessages = peerMsgs,
            peerName = "Alex",
            localIp = "192.168.1.10",
            peerCount = 2,
            shortFingerprint = "A1B2:C3D4"
        )
        assertTrue(networkReply.contains("192.168.1.10"))
        assertTrue(networkReply.contains("A1B2:C3D4"))

        val repeatReply = LocalReflexEngine.reflexFallback(
            userText = "repeat Meeting starts at 3 PM",
            chatbotHistory = history,
            peerMessages = peerMsgs,
            peerName = "Alex",
            localIp = "192.168.1.10",
            peerCount = 2,
            shortFingerprint = "A1B2:C3D4"
        )
        assertTrue(repeatReply.contains("Meeting starts at 3 PM"))
        assertTrue(repeatReply.contains("192.168.1.10"))

        val errorStatusReply = LocalReflexEngine.reflexFallback(
            userText = "Hello Gemini",
            chatbotHistory = history,
            peerMessages = peerMsgs,
            peerName = "Alex",
            localIp = "192.168.1.10",
            peerCount = 2,
            shortFingerprint = "A1B2:C3D4",
            failureReason = "429 RESOURCE_EXHAUSTED"
        )
        assertTrue(errorStatusReply.contains("429 RESOURCE_EXHAUSTED"))
        assertTrue(errorStatusReply.contains("Hello Gemini"))
    }
}
