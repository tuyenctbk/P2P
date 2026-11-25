package com.example

import androidx.test.core.app.ApplicationProvider
import com.example.ai.AiCapabilityTier
import com.example.ai.ByokKeyStore
import com.example.ai.ChatbotRole
import com.example.ai.ChatbotTurn
import com.example.ai.P2PAiRouter
import com.example.ai.PeerEmblemCanvasGenerator
import com.example.ai.QuotaSnapshot
import com.example.ai.resolveDefaultWebClientId
import com.example.ui.IsoQrEncoder
import com.example.ui.parseQrOrPeerInput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class P2PBugFixesUnitTest {

    @Test
    fun peerEmblemGenerator_handlesIntMinValueHashWithoutCrashing() {
        // "polygenelubricants".hashCode() == Int.MIN_VALUE in JVM/Kotlin
        assertEquals(Int.MIN_VALUE, "polygenelubricants".hashCode())
        val spec = PeerEmblemCanvasGenerator.buildDeterministicSpec(
            seedText = "polygenelubricants",
            ownerName = "Alice",
            fingerprint = "A1B2C3D4"
        )
        assertTrue(spec.shapeStyle in setOf("HEXAGON", "SHIELD", "ORBIT"))
        assertTrue(spec.primaryHex.startsWith("#"))
        assertTrue(spec.accentHex.startsWith("#"))
    }

    @Test
    fun parseQrOrPeerInput_parsesDeepLinkNameAtIpAndPlainIpAndRejectsGarbage() {
        val deepLink = parseQrOrPeerInput("p2pconnect://add?ip=192.168.1.42&name=Alice&pub=ABC123")
        assertNotNull(deepLink)
        assertEquals("192.168.1.42", deepLink?.ip)
        assertEquals("Alice", deepLink?.name)
        assertEquals("ABC123", deepLink?.pubKey)

        val nameAtIp = parseQrOrPeerInput("Bob@10.0.0.5")
        assertNotNull(nameAtIp)
        assertEquals("10.0.0.5", nameAtIp?.ip)
        assertEquals("Bob", nameAtIp?.name)

        val plainIp = parseQrOrPeerInput("192.168.10.20")
        assertNotNull(plainIp)
        assertEquals("192.168.10.20", plainIp?.ip)

        assertNull(parseQrOrPeerInput("hello . world!"))
        assertNull(parseQrOrPeerInput("foo.bar!"))
        assertNull(parseQrOrPeerInput(""))
    }

    @Test
    fun isoQrEncoder_generatesValidSquareMatrixWithFinderPatterns() {
        val matrix = IsoQrEncoder.encodeByteModeLevelL("p2pconnect://add?ip=192.168.1.42&name=Alice")
        assertTrue(matrix.size >= 21)
        assertEquals(matrix.size, matrix[0].size)
        // Top-left 7x7 finder outer border is dark, center (3,3) is dark, (1,1) is light
        assertTrue(matrix[0][0])
        assertTrue(matrix[3][3])
        assertTrue(!matrix[1][1])
        // Dark module at (size - 8, 8)
        assertTrue(matrix[matrix.size - 8][8])
    }

    @Test
    fun aiRouter_sanitizeChatTurns_stripsLeadingModelAndMergesConsecutiveRoles() {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val router = P2PAiRouter(byokKeyStore = ByokKeyStore(ctx))
        val raw = listOf(
            ChatbotTurn(role = ChatbotRole.MODEL, text = "leading model turn"),
            ChatbotTurn(role = ChatbotRole.USER, text = "first user"),
            ChatbotTurn(role = ChatbotRole.USER, text = "second user"),
            ChatbotTurn(role = ChatbotRole.MODEL, text = "first reply"),
            ChatbotTurn(role = ChatbotRole.MODEL, text = "second reply"),
            ChatbotTurn(role = ChatbotRole.MODEL, text = "streaming...", isStreaming = true)
        )
        val cleaned = router.sanitizeChatTurns(raw)
        assertEquals(2, cleaned.size)
        assertEquals(ChatbotRole.USER, cleaned[0].role)
        assertEquals("first user\nsecond user", cleaned[0].text)
        assertEquals(ChatbotRole.MODEL, cleaned[1].role)
        assertEquals("first reply\nsecond reply", cleaned[1].text)
    }

    @Test
    fun resolveDefaultWebClientId_returnsNullGracefullyWhenMissing() {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        // Without google-services.json in repo, resource does not exist and must not crash
        val id = resolveDefaultWebClientId(ctx)
        assertTrue(id == null || id.isNotBlank())
    }

    @Test
    fun quotaSnapshot_monthlyResetPreservesEcoLiteAndResetsCounters() {
        val used = QuotaSnapshot(
            dateIso = "2026-10",
            chatUsed = 20,
            visionUsed = 10,
            bonusGraceCredits = 3,
            graceClaimed = true,
            ecoLiteMode = true
        )
        assertTrue(used.needsMonthlyReset("2026-11"))
        val reset = used.resetForNewMonth("2026-11", preserveEcoLite = true)
        assertEquals("2026-11", reset.dateIso)
        assertEquals(0, reset.totalCloudUsed)
        assertEquals(0, reset.bonusGraceCredits)
        assertEquals(false, reset.graceClaimed)
        assertEquals(true, reset.ecoLiteMode)
        assertEquals(AiCapabilityTier.TIER_2_ECONOMY_LITE, reset.recommendedCloudTier)
    }
}
