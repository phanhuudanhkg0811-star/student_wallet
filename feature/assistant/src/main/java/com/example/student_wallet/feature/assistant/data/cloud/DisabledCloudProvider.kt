package com.example.student_wallet.feature.assistant.data.cloud

import com.example.student_wallet.feature.assistant.domain.AiProvider
import com.example.student_wallet.feature.assistant.domain.IntentSource
import com.example.student_wallet.feature.assistant.domain.ParseContext
import com.example.student_wallet.feature.assistant.domain.ProviderResult
import com.example.student_wallet.feature.assistant.domain.UnavailableReason

/** Placeholder cloud provider until Gemini (via Firebase) is wired in; never sends anything. */
class DisabledCloudProvider : AiProvider {
    override val source: IntentSource = IntentSource.CLOUD

    override suspend fun parse(text: String, context: ParseContext): ProviderResult =
        ProviderResult.Unavailable(UnavailableReason.DISABLED)
}
