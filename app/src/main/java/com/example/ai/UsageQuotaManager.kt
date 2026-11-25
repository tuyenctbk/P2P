package com.example.ai

import android.content.Context
import android.util.Log
import androidx.annotation.Keep
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.R
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.ServerTimestamp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

private val Context.quotaMirrorDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "p2p_ai_usage_quota_mirror"
)

/**
 * Firestore document schema matching /firebase-blueprint.json & /firestore.rules 1:1.
 * Uses `dateIso` in `YYYY-MM` format for monthly period tracking and rollover resets.
 */
@Keep
@IgnoreExtraProperties
data class UsageQuotaDoc(
    val userId: String = "",
    val dateIso: String = "",
    val chatUsed: Int = 0,
    val audioUsed: Int = 0,
    val visionUsed: Int = 0,
    val studioUsed: Int = 0,
    val bonusGraceCredits: Int = 0,
    val graceClaimed: Boolean = false,
    val ecoLiteMode: Boolean = false,
    val fallbackCascadeCount: Int = 0,
    @ServerTimestamp var createdAt: Timestamp? = null,
    @ServerTimestamp var updatedAt: Timestamp? = null
)

data class QuotaSnapshot(
    val dateIso: String = UsageQuotaManager.currentMonthIso(),
    val isSignedIn: Boolean = false,
    val userEmail: String? = null,
    val userDisplayName: String? = null,
    val userId: String? = null,
    val baseMonthlyAllowance: Int = AiModelConfig.GUEST_MONTHLY_ALLOWANCE,
    val chatUsed: Int = 0,
    val audioUsed: Int = 0,
    val visionUsed: Int = 0,
    val studioUsed: Int = 0,
    val bonusGraceCredits: Int = 0,
    val graceClaimed: Boolean = false,
    val ecoLiteMode: Boolean = false,
    val fallbackCascadeCount: Int = 0,
    val dedupCacheHits: Int = 0,
    val localFallbackRuns: Int = 0,
    val byokActive: Boolean = false,
    val cloudSynced: Boolean = false
) {
    val periodIso: String
        get() = dateIso

    val totalCloudUsed: Int
        get() = chatUsed + audioUsed + visionUsed + studioUsed

    val totalMonthlyLimit: Int
        get() = baseMonthlyAllowance + bonusGraceCredits

    val remainingCredits: Int
        get() = (totalMonthlyLimit - totalCloudUsed).coerceAtLeast(0)

    val remainingPercentage: Int
        get() = when {
            byokActive -> 100
            totalMonthlyLimit <= 0 -> 0
            else -> ((remainingCredits.toFloat() / totalMonthlyLimit.toFloat()) * 100f)
                .roundToInt()
                .coerceIn(0, 100)
        }

    val usageRatio: Float
        get() = if (totalMonthlyLimit <= 0) 1f else (totalCloudUsed.toFloat() / totalMonthlyLimit.toFloat()).coerceIn(0f, 1.5f)

    val isSoftNudgeActive: Boolean
        get() = !byokActive && usageRatio >= AiModelConfig.SOFT_NUDGE_THRESHOLD && remainingCredits > 0

    val isExhausted: Boolean
        get() = !byokActive && remainingCredits <= 0

    val recommendedCloudTier: AiCapabilityTier
        get() = when {
            byokActive -> AiCapabilityTier.BYOK_DIRECT
            isExhausted -> AiCapabilityTier.TIER_3_LOCAL_FALLBACK
            ecoLiteMode || isSoftNudgeActive -> AiCapabilityTier.TIER_2_ECONOMY_LITE
            else -> AiCapabilityTier.TIER_1_PRIMARY
        }

    fun needsMonthlyReset(targetMonthIso: String): Boolean = dateIso != targetMonthIso

    fun resetForNewMonth(
        targetMonthIso: String,
        preserveEcoLite: Boolean = true
    ): QuotaSnapshot = copy(
        dateIso = targetMonthIso,
        chatUsed = 0,
        audioUsed = 0,
        visionUsed = 0,
        studioUsed = 0,
        bonusGraceCredits = 0,
        graceClaimed = false,
        ecoLiteMode = if (preserveEcoLite) ecoLiteMode else false,
        fallbackCascadeCount = 0,
        dedupCacheHits = 0,
        localFallbackRuns = 0
    )
}

sealed class QuotaReservation {
    data class CloudApproved(
        val tier: AiCapabilityTier,
        val feature: AiFeatureType,
        val triggeredSoftNudge: Boolean
    ) : QuotaReservation()

    data class Exhausted(
        val snapshot: QuotaSnapshot,
        val canClaimGrace: Boolean
    ) : QuotaReservation()
}

/**
 * Singleton Quota Manager backed by:
 *  - Cloud Firestore (/users/{userId}/usageQuota/monthly) for signed-in cross-device sync
 *  - Jetpack Preferences DataStore (`p2p_ai_usage_quota_mirror`) + StateFlow for instant UI feedback
 *  - Monthly period rollover reset (`resetMonthlyPeriodIfNeeded`) for reliable free-tier management
 */
object UsageQuotaManager {
    private const val TAG = "UsageQuotaManager"
    private const val PERIOD_DOC_ID = "monthly"
    private const val LEGACY_DAILY_DOC_ID = "daily"

    private val KEY_PERIOD_ISO = stringPreferencesKey("period_iso")
    private val KEY_CHAT_USED = intPreferencesKey("chat_used")
    private val KEY_AUDIO_USED = intPreferencesKey("audio_used")
    private val KEY_VISION_USED = intPreferencesKey("vision_used")
    private val KEY_STUDIO_USED = intPreferencesKey("studio_used")
    private val KEY_BONUS_GRACE = intPreferencesKey("bonus_grace_credits")
    private val KEY_GRACE_CLAIMED = booleanPreferencesKey("grace_claimed")
    private val KEY_ECO_LITE = booleanPreferencesKey("eco_lite_mode")
    private val KEY_CASCADE_COUNT = intPreferencesKey("fallback_cascade_count")
    private val KEY_DEDUP_HITS = intPreferencesKey("dedup_cache_hits")
    private val KEY_LOCAL_FALLBACKS = intPreferencesKey("local_fallback_runs")
    private val KEY_LAST_DAILY_RESET_ISO = stringPreferencesKey("last_daily_reset_iso")
    private val KEY_LAST_DAILY_RESET_AT_MS = longPreferencesKey("last_daily_reset_at_ms")

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val mutex = Mutex()

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var byokKeyStore: ByokKeyStore? = null

    @Volatile
    private var initialized: Boolean = false

    @Volatile
    private var hydrated: Boolean = false

    private var listenerRegistration: ListenerRegistration? = null
    private var activeListeningUid: String? = null

    private val _snapshot = MutableStateFlow(QuotaSnapshot())
    val snapshot: StateFlow<QuotaSnapshot> = _snapshot.asStateFlow()

    private val auth: FirebaseAuth?
        get() = try {
            FirebaseAuth.getInstance()
        } catch (_: Exception) {
            null
        }

    private val firestoreDb: FirebaseFirestore?
        get() {
            val ctx = appContext ?: return null
            return try {
                val dbId = ctx.getString(R.string.firestore_database_id)
                if (dbId.isNotBlank()) FirebaseFirestore.getInstance(dbId) else null
            } catch (e: Exception) {
                Log.w(TAG, "Firestore named database unavailable", e)
                null
            }
        }

    fun currentMonthIso(nowMillis: Long = System.currentTimeMillis()): String {
        val sdf = SimpleDateFormat("yyyy-MM", Locale.US)
        return sdf.format(Date(nowMillis))
    }

    fun currentDayIso(nowMillis: Long = System.currentTimeMillis()): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        return sdf.format(Date(nowMillis))
    }

    fun currentDateIso(): String = currentMonthIso()

    fun getTimeUntilResetFormatted(nowMillis: Long = System.currentTimeMillis()): String {
        val now = Calendar.getInstance().apply { timeInMillis = nowMillis }
        val nextMonthStart = Calendar.getInstance().apply {
            timeInMillis = nowMillis
            add(Calendar.MONTH, 1)
            set(Calendar.DAY_OF_MONTH, 1)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val diffMs = (nextMonthStart.timeInMillis - now.timeInMillis).coerceAtLeast(60_000L)
        val totalHours = diffMs / (1000L * 60L * 60L)
        val days = (totalHours / 24L).toInt()
        val hours = (totalHours % 24L).toInt()
        val mins = ((diffMs / (1000L * 60L)) % 60L).toInt()
        return if (days > 0) {
            String.format(Locale.US, "%dd %dh", days, hours)
        } else {
            String.format(Locale.US, "%dh %02dm", hours, mins)
        }
    }

    /**
     * Initializes local DataStore mirroring and attaches the authenticated Firestore listener.
     * Safe to call multiple times from ViewModel/Activity initialization.
     */
    fun initialize(context: Context, keyStore: ByokKeyStore? = null) {
        val ctx = context.applicationContext
        appContext = ctx
        byokKeyStore = keyStore ?: ByokKeyStore(ctx)

        if (!initialized) {
            initialized = true
            scope.launch {
                mutex.withLock { ensureHydratedLocked() }
                refreshAuthAndCloudListener()
            }
        } else {
            refreshByokFlag()
            refreshAuthAndCloudListener()
        }
    }

    private suspend fun ensureHydratedLocked() {
        if (hydrated) return
        val ctx = appContext ?: return
        val prefs = ctx.quotaMirrorDataStore.data
            .catch { exception ->
                if (exception is IOException) {
                    emit(emptyPreferences())
                } else {
                    throw exception
                }
            }
            .first()

        val currentMonth = currentMonthIso()
        val user = auth?.currentUser
        val baseAllowance = if (user != null) {
            AiModelConfig.SIGNED_IN_STARTER_MONTHLY_ALLOWANCE
        } else {
            AiModelConfig.GUEST_MONTHLY_ALLOWANCE
        }
        val byok = byokKeyStore?.isByokConfigured() ?: false
        val storedPeriod = prefs[KEY_PERIOD_ISO]

        val hydratedSnapshot = if (storedPeriod.isNullOrBlank() || storedPeriod != currentMonth) {
            QuotaSnapshot(
                dateIso = currentMonth,
                isSignedIn = user != null,
                userEmail = user?.email,
                userDisplayName = user?.displayName,
                userId = user?.uid,
                baseMonthlyAllowance = baseAllowance,
                ecoLiteMode = prefs[KEY_ECO_LITE] ?: false,
                byokActive = byok
            )
        } else {
            QuotaSnapshot(
                dateIso = currentMonth,
                isSignedIn = user != null,
                userEmail = user?.email,
                userDisplayName = user?.displayName,
                userId = user?.uid,
                baseMonthlyAllowance = baseAllowance,
                chatUsed = prefs[KEY_CHAT_USED] ?: 0,
                audioUsed = prefs[KEY_AUDIO_USED] ?: 0,
                visionUsed = prefs[KEY_VISION_USED] ?: 0,
                studioUsed = prefs[KEY_STUDIO_USED] ?: 0,
                bonusGraceCredits = prefs[KEY_BONUS_GRACE] ?: 0,
                graceClaimed = prefs[KEY_GRACE_CLAIMED] ?: false,
                ecoLiteMode = prefs[KEY_ECO_LITE] ?: false,
                fallbackCascadeCount = prefs[KEY_CASCADE_COUNT] ?: 0,
                dedupCacheHits = prefs[KEY_DEDUP_HITS] ?: 0,
                localFallbackRuns = prefs[KEY_LOCAL_FALLBACKS] ?: 0,
                byokActive = byok
            )
        }

        _snapshot.value = hydratedSnapshot
        hydrated = true
        mirrorToDataStoreLocked(hydratedSnapshot)
    }

    fun refreshByokFlag() {
        val byok = byokKeyStore?.isByokConfigured() ?: false
        _snapshot.update { it.copy(byokActive = byok) }
    }

    /**
     * Attaches or detaches the Firestore snapshot listener based on current Firebase Auth state.
     * Zero Firestore calls or listeners are initiated while unauthenticated.
     */
    fun refreshAuthAndCloudListener() {
        val user = auth?.currentUser
        val uid = user?.uid
        val byok = byokKeyStore?.isByokConfigured() ?: false

        if (uid.isNullOrBlank()) {
            detachListenerOnly()
            _snapshot.update {
                it.copy(
                    isSignedIn = false,
                    userEmail = null,
                    userDisplayName = null,
                    userId = null,
                    baseMonthlyAllowance = AiModelConfig.GUEST_MONTHLY_ALLOWANCE,
                    byokActive = byok,
                    cloudSynced = false
                )
            }
            return
        }

        _snapshot.update {
            it.copy(
                isSignedIn = true,
                userEmail = user.email,
                userDisplayName = user.displayName,
                userId = uid,
                baseMonthlyAllowance = AiModelConfig.SIGNED_IN_STARTER_MONTHLY_ALLOWANCE,
                byokActive = byok
            )
        }

        if (activeListeningUid == uid && listenerRegistration != null) {
            return
        }

        // Remove only the previous listener registration without wiping the newly signed-in snapshot state.
        detachListenerOnly()
        val db = firestoreDb ?: return
        val docRef = db.collection("users").document(uid)
            .collection("usageQuota").document(PERIOD_DOC_ID)

        activeListeningUid = uid
        listenerRegistration = docRef.addSnapshotListener { docSnap, error ->
            if (error != null) {
                handleFirestoreError(error, OperationType.GET, docRef.path)
                return@addSnapshotListener
            }
            if (auth?.currentUser?.uid != uid) return@addSnapshotListener

            scope.launch {
                mutex.withLock {
                    ensureHydratedLocked()
                    if (docSnap == null || !docSnap.exists()) {
                        initializeRemoteDocumentLocked(uid, docRef.path)
                    } else {
                        reconcileRemoteSnapshotLocked(uid, docSnap)
                    }
                }
            }
        }
    }

    private fun detachListenerOnly() {
        listenerRegistration?.remove()
        listenerRegistration = null
        activeListeningUid = null
    }

    fun detachCloudListener() {
        detachListenerOnly()
        _snapshot.update {
            it.copy(
                isSignedIn = false,
                userEmail = null,
                userDisplayName = null,
                userId = null,
                baseMonthlyAllowance = AiModelConfig.GUEST_MONTHLY_ALLOWANCE,
                cloudSynced = false
            )
        }
    }

    /**
     * Checks monthly period rollover and reserves 1 credit atomically before a cloud AI call.
     * Mirrors immediately to StateFlow & DataStore, then syncs to Firestore.
     * Callers must invoke [refundInteraction] if the cloud AI call fails or times out.
     */
    suspend fun checkAndReserveQuota(
        feature: AiFeatureType,
        forceEconomyLite: Boolean = false
    ): QuotaReservation = mutex.withLock {
        ensureHydratedLocked()
        ensureMonthlyRolloverLocked()
        val current = _snapshot.value.copy(
            byokActive = byokKeyStore?.isByokConfigured() ?: false
        )

        if (current.byokActive) {
            _snapshot.value = current
            return@withLock QuotaReservation.CloudApproved(
                tier = AiCapabilityTier.BYOK_DIRECT,
                feature = feature,
                triggeredSoftNudge = false
            )
        }

        if (current.isExhausted) {
            _snapshot.value = current
            return@withLock QuotaReservation.Exhausted(
                snapshot = current,
                canClaimGrace = !current.graceClaimed
            )
        }

        val chosenTier = if (forceEconomyLite || current.ecoLiteMode || current.isSoftNudgeActive) {
            AiCapabilityTier.TIER_2_ECONOMY_LITE
        } else {
            AiCapabilityTier.TIER_1_PRIMARY
        }

        val updated = when (feature) {
            AiFeatureType.CHAT -> current.copy(chatUsed = current.chatUsed + 1)
            AiFeatureType.AUDIO -> current.copy(audioUsed = current.audioUsed + 1)
            AiFeatureType.VISION -> current.copy(visionUsed = current.visionUsed + 1)
            AiFeatureType.STUDIO -> current.copy(studioUsed = current.studioUsed + 1)
        }

        _snapshot.value = updated
        mirrorToDataStoreLocked(updated)
        pushAction1CountersToCloudLocked(updated)

        QuotaReservation.CloudApproved(
            tier = chosenTier,
            feature = feature,
            triggeredSoftNudge = updated.isSoftNudgeActive
        )
    }

    /**
     * Refunds a previously reserved credit when a cloud AI call times out, throws, or yields empty output.
     */
    suspend fun refundInteraction(feature: AiFeatureType) = mutex.withLock {
        ensureHydratedLocked()
        ensureMonthlyRolloverLocked()
        val current = _snapshot.value
        val updated = when (feature) {
            AiFeatureType.CHAT -> current.copy(chatUsed = (current.chatUsed - 1).coerceAtLeast(0))
            AiFeatureType.AUDIO -> current.copy(audioUsed = (current.audioUsed - 1).coerceAtLeast(0))
            AiFeatureType.VISION -> current.copy(visionUsed = (current.visionUsed - 1).coerceAtLeast(0))
            AiFeatureType.STUDIO -> current.copy(studioUsed = (current.studioUsed - 1).coerceAtLeast(0))
        }
        _snapshot.value = updated
        mirrorToDataStoreLocked(updated)
        pushAction1CountersToCloudLocked(updated)
    }

    suspend fun recordFallbackCascade() = mutex.withLock {
        ensureHydratedLocked()
        ensureMonthlyRolloverLocked()
        val updated = _snapshot.value.copy(
            fallbackCascadeCount = _snapshot.value.fallbackCascadeCount + 1
        )
        _snapshot.value = updated
        mirrorToDataStoreLocked(updated)
        pushAction1CountersToCloudLocked(updated)
    }

    suspend fun recordDedupCacheHit() = mutex.withLock {
        ensureHydratedLocked()
        ensureMonthlyRolloverLocked()
        val updated = _snapshot.value.copy(
            dedupCacheHits = _snapshot.value.dedupCacheHits + 1
        )
        _snapshot.value = updated
        mirrorToDataStoreLocked(updated)
    }

    suspend fun recordLocalFallbackRun() = mutex.withLock {
        ensureHydratedLocked()
        ensureMonthlyRolloverLocked()
        val updated = _snapshot.value.copy(
            localFallbackRuns = _snapshot.value.localFallbackRuns + 1
        )
        _snapshot.value = updated
        mirrorToDataStoreLocked(updated)
    }

    suspend fun toggleEcoLiteMode(enabled: Boolean) = mutex.withLock {
        ensureHydratedLocked()
        ensureMonthlyRolloverLocked()
        val updated = _snapshot.value.copy(ecoLiteMode = enabled)
        _snapshot.value = updated
        mirrorToDataStoreLocked(updated)

        val uid = auth?.currentUser?.uid
        val db = firestoreDb
        if (!uid.isNullOrBlank() && db != null) {
            val docRef = db.collection("users").document(uid)
                .collection("usageQuota").document(PERIOD_DOC_ID)
            try {
                // Matches Action 2 in firestore.rules: ['ecoLiteMode', 'updatedAt']
                docRef.update(
                    mapOf(
                        "ecoLiteMode" to enabled,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleFirestoreError(e, OperationType.UPDATE, docRef.path)
            }
        }
    }

    suspend fun claimMonthlyGraceCredits(): Result<Int> = mutex.withLock {
        ensureHydratedLocked()
        ensureMonthlyRolloverLocked()
        val current = _snapshot.value
        if (current.graceClaimed) {
            return@withLock Result.failure(IllegalStateException("Monthly +3 grace credits already claimed this month."))
        }

        val newBonus = current.bonusGraceCredits + AiModelConfig.MONTHLY_GRACE_CREDIT_GRANT
        val updated = current.copy(
            bonusGraceCredits = newBonus,
            graceClaimed = true
        )
        _snapshot.value = updated
        mirrorToDataStoreLocked(updated)

        val uid = auth?.currentUser?.uid
        val db = firestoreDb
        if (!uid.isNullOrBlank() && db != null) {
            val docRef = db.collection("users").document(uid)
                .collection("usageQuota").document(PERIOD_DOC_ID)
            try {
                // Matches Action 3 in firestore.rules: ['bonusGraceCredits', 'graceClaimed', 'updatedAt']
                docRef.update(
                    mapOf(
                        "bonusGraceCredits" to newBonus,
                        "graceClaimed" to true,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleFirestoreError(e, OperationType.UPDATE, docRef.path)
            }
        }
        Result.success(AiModelConfig.MONTHLY_GRACE_CREDIT_GRANT)
    }

    /**
     * Resets AI usage counts (chat, vision, audio, studio, bonus grace, and fallback cascades)
     * whenever the active monthly period (`YYYY-MM`) changes or [forceReset] is requested.
     * Mirrors immediately to StateFlow & DataStore, then syncs the reset to Firestore.
     *
     * @return true if counts were reset, false if already within [targetMonthIso].
     */
    suspend fun resetMonthlyPeriodIfNeeded(
        targetMonthIso: String = currentMonthIso(),
        forceReset: Boolean = false
    ): Boolean = mutex.withLock {
        ensureHydratedLocked()
        ensureMonthlyRolloverLocked(targetMonthIso = targetMonthIso, forceReset = forceReset)
    }

    /**
     * Resets daily AI usage counters (`chatUsed`, `audioUsed`, `visionUsed`, `studioUsed`,
     * `fallbackCascadeCount`) across local DataStore/StateFlow and Cloud Firestore.
     * Designed to be executed automatically every 24 hours by [UsageQuotaResetWorker] for all users.
     *
     * - Mirrors immediately to DataStore and StateFlow.
     * - When signed in, resets counters in Firestore using `firestore.rules`-compliant Action 1
     *   (same month) or Action 4 (new month), or initializes the document if missing.
     * - Also resets a legacy `usageQuota/daily` document if one exists for the signed-in user.
     *
     * @return `Result.success(true)` if reset occurred, `Result.success(false)` if already reset
     *         within the current 24h/day cycle and not forced, or `Result.failure(e)` on Firestore error.
     */
    suspend fun resetDailyUsageCounters(
        targetDayIso: String = currentDayIso(),
        targetMonthIso: String = currentMonthIso(),
        nowMillis: Long = System.currentTimeMillis(),
        forceReset: Boolean = false
    ): kotlin.Result<Boolean> = mutex.withLock {
        ensureHydratedLocked()
        val ctx = appContext
        val prefs = try {
            ctx?.quotaMirrorDataStore?.data
                ?.catch { exception ->
                    if (exception is IOException) emit(emptyPreferences()) else throw exception
                }
                ?.first()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }

        val lastResetDay = prefs?.get(KEY_LAST_DAILY_RESET_ISO)
        val lastResetAtMs = prefs?.get(KEY_LAST_DAILY_RESET_AT_MS) ?: 0L
        val twentyHoursElapsed = lastResetAtMs > 0L &&
            (nowMillis - lastResetAtMs) >= TimeUnit.HOURS.toMillis(20)
        val current = _snapshot.value
        val monthRolledOver = current.needsMonthlyReset(targetMonthIso)
        val dayRolledOver = lastResetDay != targetDayIso

        if (!forceReset && !monthRolledOver && !dayRolledOver && !twentyHoursElapsed) {
            return@withLock kotlin.Result.success(false)
        }

        val updated = if (monthRolledOver) {
            current.resetForNewMonth(targetMonthIso = targetMonthIso, preserveEcoLite = true)
        } else {
            current.copy(
                dateIso = targetMonthIso,
                chatUsed = 0,
                audioUsed = 0,
                visionUsed = 0,
                studioUsed = 0,
                fallbackCascadeCount = 0,
                dedupCacheHits = 0,
                localFallbackRuns = 0
            )
        }

        _snapshot.value = updated
        mirrorToDataStoreLocked(
            snapshot = updated,
            lastDailyResetIso = targetDayIso,
            lastDailyResetAtMs = nowMillis
        )

        val uid = auth?.currentUser?.uid
        val db = firestoreDb
        if (uid.isNullOrBlank() || db == null) {
            return@withLock kotlin.Result.success(true)
        }

        val docRef = db.collection("users").document(uid)
            .collection("usageQuota").document(PERIOD_DOC_ID)

        try {
            val remoteSnap = docRef.get().await()
            if (!remoteSnap.exists()) {
                val payload = hashMapOf<String, Any>(
                    "userId" to uid,
                    "dateIso" to targetMonthIso,
                    "chatUsed" to 0,
                    "audioUsed" to 0,
                    "visionUsed" to 0,
                    "studioUsed" to 0,
                    "bonusGraceCredits" to 0,
                    "graceClaimed" to false,
                    "ecoLiteMode" to updated.ecoLiteMode,
                    "fallbackCascadeCount" to 0,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                docRef.set(payload).await()
            } else {
                val remoteDateIso = remoteSnap.getString("dateIso") ?: ""
                if (remoteDateIso != targetMonthIso) {
                    // Action 4: Cross-period full rollover reset
                    docRef.update(
                        mapOf(
                            "dateIso" to targetMonthIso,
                            "chatUsed" to 0,
                            "audioUsed" to 0,
                            "visionUsed" to 0,
                            "studioUsed" to 0,
                            "bonusGraceCredits" to 0,
                            "graceClaimed" to false,
                            "fallbackCascadeCount" to 0,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                } else {
                    // Action 1: Same-period daily counter reset
                    docRef.update(
                        mapOf(
                            "chatUsed" to 0,
                            "audioUsed" to 0,
                            "visionUsed" to 0,
                            "studioUsed" to 0,
                            "fallbackCascadeCount" to 0,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                }
            }

            // Also reset legacy 'daily' ledger document if present for existing users
            val legacyDailyRef = db.collection("users").document(uid)
                .collection("usageQuota").document(LEGACY_DAILY_DOC_ID)
            val legacySnap = legacyDailyRef.get().await()
            if (legacySnap.exists()) {
                val legacyDateIso = legacySnap.getString("dateIso") ?: ""
                if (legacyDateIso != targetDayIso) {
                    legacyDailyRef.update(
                        mapOf(
                            "dateIso" to targetDayIso,
                            "chatUsed" to 0,
                            "audioUsed" to 0,
                            "visionUsed" to 0,
                            "studioUsed" to 0,
                            "bonusGraceCredits" to 0,
                            "graceClaimed" to false,
                            "fallbackCascadeCount" to 0,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                } else {
                    legacyDailyRef.update(
                        mapOf(
                            "chatUsed" to 0,
                            "audioUsed" to 0,
                            "visionUsed" to 0,
                            "studioUsed" to 0,
                            "fallbackCascadeCount" to 0,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                }
            }

            _snapshot.value = _snapshot.value.copy(cloudSynced = true)
            kotlin.Result.success(true)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docRef.path)
            kotlin.Result.failure(e)
        }
    }

    private suspend fun ensureMonthlyRolloverLocked(
        targetMonthIso: String = currentMonthIso(),
        forceReset: Boolean = false
    ): Boolean {
        val current = _snapshot.value
        val periodChanged = current.needsMonthlyReset(targetMonthIso)
        if (!periodChanged && !forceReset) return false

        val rolled = current.resetForNewMonth(targetMonthIso = targetMonthIso, preserveEcoLite = true)
        _snapshot.value = rolled
        mirrorToDataStoreLocked(rolled)

        val uid = auth?.currentUser?.uid
        val db = firestoreDb
        if (!uid.isNullOrBlank() && db != null) {
            val docRef = db.collection("users").document(uid)
                .collection("usageQuota").document(PERIOD_DOC_ID)
            try {
                if (periodChanged) {
                    // Matches Action 4 in firestore.rules (cross-period full rollover reset)
                    docRef.update(
                        mapOf(
                            "dateIso" to targetMonthIso,
                            "chatUsed" to 0,
                            "audioUsed" to 0,
                            "visionUsed" to 0,
                            "studioUsed" to 0,
                            "bonusGraceCredits" to 0,
                            "graceClaimed" to false,
                            "fallbackCascadeCount" to 0,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                } else {
                    // Matches Action 1 in firestore.rules (same-period forced counter reset)
                    docRef.update(
                        mapOf(
                            "chatUsed" to 0,
                            "audioUsed" to 0,
                            "visionUsed" to 0,
                            "studioUsed" to 0,
                            "fallbackCascadeCount" to 0,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleFirestoreError(e, OperationType.UPDATE, docRef.path)
            }
        }
        return true
    }

    private suspend fun initializeRemoteDocumentLocked(uid: String, docPath: String) {
        val db = firestoreDb ?: return
        ensureMonthlyRolloverLocked()
        val local = _snapshot.value
        val docRef = db.collection("users").document(uid)
            .collection("usageQuota").document(PERIOD_DOC_ID)

        val payload = hashMapOf<String, Any>(
            "userId" to uid,
            "dateIso" to local.dateIso,
            "chatUsed" to local.chatUsed,
            "audioUsed" to local.audioUsed,
            "visionUsed" to local.visionUsed,
            "studioUsed" to local.studioUsed,
            "bonusGraceCredits" to local.bonusGraceCredits.coerceIn(0, AiModelConfig.MONTHLY_GRACE_CREDIT_GRANT),
            "graceClaimed" to local.graceClaimed,
            "ecoLiteMode" to local.ecoLiteMode,
            "fallbackCascadeCount" to local.fallbackCascadeCount,
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
        )
        try {
            docRef.set(payload).await()
            _snapshot.value = _snapshot.value.copy(cloudSynced = true)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
        }
    }

    private suspend fun reconcileRemoteSnapshotLocked(uid: String, docSnap: DocumentSnapshot) {
        val remote = docSnap.toObject(UsageQuotaDoc::class.java) ?: return
        val currentMonth = currentMonthIso()
        val db = firestoreDb ?: return
        val docRef = db.collection("users").document(uid)
            .collection("usageQuota").document(PERIOD_DOC_ID)

        if (remote.dateIso != currentMonth) {
            val rolled = _snapshot.value.copy(
                dateIso = currentMonth,
                isSignedIn = true,
                userId = uid,
                userEmail = auth?.currentUser?.email,
                userDisplayName = auth?.currentUser?.displayName,
                baseMonthlyAllowance = AiModelConfig.SIGNED_IN_STARTER_MONTHLY_ALLOWANCE,
                chatUsed = 0,
                audioUsed = 0,
                visionUsed = 0,
                studioUsed = 0,
                bonusGraceCredits = 0,
                graceClaimed = false,
                ecoLiteMode = remote.ecoLiteMode,
                fallbackCascadeCount = 0,
                dedupCacheHits = 0,
                localFallbackRuns = 0,
                byokActive = byokKeyStore?.isByokConfigured() ?: false,
                cloudSynced = true
            )
            _snapshot.value = rolled
            mirrorToDataStoreLocked(rolled)
            try {
                // Action 4 monthly rollover reset in Firestore
                docRef.update(
                    mapOf(
                        "dateIso" to currentMonth,
                        "chatUsed" to 0,
                        "audioUsed" to 0,
                        "visionUsed" to 0,
                        "studioUsed" to 0,
                        "bonusGraceCredits" to 0,
                        "graceClaimed" to false,
                        "fallbackCascadeCount" to 0,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleFirestoreError(e, OperationType.UPDATE, docRef.path)
            }
            return
        }

        val merged = _snapshot.value.copy(
            dateIso = remote.dateIso,
            isSignedIn = true,
            userId = uid,
            userEmail = auth?.currentUser?.email,
            userDisplayName = auth?.currentUser?.displayName,
            baseMonthlyAllowance = AiModelConfig.SIGNED_IN_STARTER_MONTHLY_ALLOWANCE,
            chatUsed = remote.chatUsed,
            audioUsed = remote.audioUsed,
            visionUsed = remote.visionUsed,
            studioUsed = remote.studioUsed,
            bonusGraceCredits = remote.bonusGraceCredits,
            graceClaimed = remote.graceClaimed,
            ecoLiteMode = remote.ecoLiteMode,
            fallbackCascadeCount = remote.fallbackCascadeCount,
            byokActive = byokKeyStore?.isByokConfigured() ?: false,
            cloudSynced = true
        )
        _snapshot.value = merged
        mirrorToDataStoreLocked(merged)
    }

    private suspend fun pushAction1CountersToCloudLocked(updated: QuotaSnapshot) {
        val uid = auth?.currentUser?.uid ?: return
        val db = firestoreDb ?: return
        val docRef = db.collection("users").document(uid)
            .collection("usageQuota").document(PERIOD_DOC_ID)
        try {
            // Matches Action 1 in firestore.rules: ['chatUsed', 'audioUsed', 'visionUsed', 'studioUsed', 'fallbackCascadeCount', 'updatedAt']
            docRef.update(
                mapOf(
                    "chatUsed" to updated.chatUsed,
                    "audioUsed" to updated.audioUsed,
                    "visionUsed" to updated.visionUsed,
                    "studioUsed" to updated.studioUsed,
                    "fallbackCascadeCount" to updated.fallbackCascadeCount,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docRef.path)
        }
    }

    private suspend fun mirrorToDataStoreLocked(
        snapshot: QuotaSnapshot,
        lastDailyResetIso: String? = null,
        lastDailyResetAtMs: Long? = null
    ) {
        val ctx = appContext ?: return
        try {
            ctx.quotaMirrorDataStore.edit { prefs ->
                prefs[KEY_PERIOD_ISO] = snapshot.dateIso
                prefs[KEY_CHAT_USED] = snapshot.chatUsed
                prefs[KEY_AUDIO_USED] = snapshot.audioUsed
                prefs[KEY_VISION_USED] = snapshot.visionUsed
                prefs[KEY_STUDIO_USED] = snapshot.studioUsed
                prefs[KEY_BONUS_GRACE] = snapshot.bonusGraceCredits
                prefs[KEY_GRACE_CLAIMED] = snapshot.graceClaimed
                prefs[KEY_ECO_LITE] = snapshot.ecoLiteMode
                prefs[KEY_CASCADE_COUNT] = snapshot.fallbackCascadeCount
                prefs[KEY_DEDUP_HITS] = snapshot.dedupCacheHits
                prefs[KEY_LOCAL_FALLBACKS] = snapshot.localFallbackRuns
                if (!lastDailyResetIso.isNullOrBlank()) {
                    prefs[KEY_LAST_DAILY_RESET_ISO] = lastDailyResetIso
                }
                if (lastDailyResetAtMs != null) {
                    prefs[KEY_LAST_DAILY_RESET_AT_MS] = lastDailyResetAtMs
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "DataStore mirror write failed", e)
        }
    }
}
