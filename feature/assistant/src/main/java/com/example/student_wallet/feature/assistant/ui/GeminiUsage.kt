package com.example.student_wallet.feature.assistant.ui

import com.example.student_wallet.feature.assistant.data.AssistantPreferences
import com.example.student_wallet.feature.assistant.domain.CloudAccess
import com.example.student_wallet.feature.assistant.domain.CloudLimits
import com.example.student_wallet.feature.assistant.domain.QuotaPolicy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update

/** Whether Gemini may be asked, and how many questions are left today. */
internal class GeminiUsage(
    private val session: ChatSession,
    private val preferences: AssistantPreferences,
    private val limits: () -> CloudLimits,
    private val cloudConfigured: () -> Boolean,
    private val online: () -> Boolean,
) {
    suspend fun access(): CloudAccess = try {
        when (preferences.cloudConsent.first()) {
            null -> CloudAccess.NEEDS_CONSENT
            false -> CloudAccess.DECLINED
            true -> CloudAccess.ALLOWED
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        CloudAccess.DECLINED
    }

    suspend fun refresh() {
        val policy = QuotaPolicy(runCatching(limits).getOrDefault(CloudLimits()), clock = session.clock)
        val stored = try {
            preferences.quotaState()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
        val consent = runCatching { preferences.cloudConsent.first() }.getOrNull()
        session.state.update {
            it.copy(cloudCallsToday = stored?.let(policy::usedToday), cloudCallsLeft = stored?.let { state -> policy.check(state, runCatching { preferences.recentCloudTokens() }.getOrDefault(emptyList())).remaining },
                dailyCloudLimit = policy.limits.requestsPerDay, cloudConsent = consent)
        }
        val left = session.state.value.cloudCallsLeft
        val status = when {
            !runCatching(cloudConfigured).getOrDefault(false) -> CloudStatus.NOT_CONFIGURED
            consent != true -> CloudStatus.OFF
            left == 0 -> CloudStatus.USED_UP
            !runCatching(online).getOrDefault(true) -> CloudStatus.OFFLINE
            else -> CloudStatus.READY
        }
        session.state.update { it.copy(cloudStatus = status) }
    }
}
