package com.example.student_wallet.feature.assistant.domain

import com.example.student_wallet.feature.assistant.domain.answer.ReplyStatus

/** Why a sentence stays on the device, or why Gemini could add something. */
enum class CloudNeed {
    /** Understood, and the ledger has the figures. */
    LOCAL_ANSWER,

    /** Something is missing from the sentence. A model could only guess it, so the user is asked. */
    LOCAL_CLARIFY,

    /** Understood, but the ledger has nothing to compute from. */
    LOCAL_DATA_GAP,

    /** An open question about the user's money that no rule here answers. */
    CLOUD_CANDIDATE,

    /** Commands, secrets, spam and everything that is not about the wallet. Never sent. */
    LOCAL_BLOCK,
    ;

    companion object {
        /**
         * Decides for a sentence no local rule answered. There is no confidence score here: "the device did not understand"
         * is not enough. Either the sentence asks for a judgement, a reason or advice, or it uses words the rules do not know,
         * which a language model may. When every word is known and still no calculation fits, something is missing, and only
         * the user can say what. All of this can be read off the sentence, see [SemanticFrame].
         */
        internal fun ofUnanswered(text: String, frame: SemanticFrame, inScope: Boolean, isEntry: Boolean, worded: Boolean): CloudNeed = when {
            !inScope || DialogueControl.isCommand(text) && !frame.advice -> LOCAL_BLOCK
            // Entries hold a real amount and a note, and only a confirmed draft may become a transaction.
            isEntry || SemanticRequest.aboutSomethingElse(text) -> LOCAL_CLARIFY
            frame.needsModel || frame.judgement || frame.unexplained.isNotEmpty() || worded -> CLOUD_CANDIDATE
            else -> LOCAL_CLARIFY
        }

        /**
         * The same classes for a reply given on the device, for tracing and tests. A question for an opinion ([wantsOpinion])
         * that the device could only answer with a choice of figures is marked as a candidate too, although it is not sent yet.
         */
        fun of(status: ReplyStatus, wantsOpinion: Boolean = false): CloudNeed = when (status) {
            ReplyStatus.ANSWERED -> LOCAL_ANSWER
            ReplyStatus.ASKED -> if (wantsOpinion) CLOUD_CANDIDATE else LOCAL_CLARIFY
            ReplyStatus.NOT_UNDERSTOOD, ReplyStatus.FAILED -> LOCAL_CLARIFY
            ReplyStatus.NO_DATA -> LOCAL_DATA_GAP
            ReplyStatus.CLOUD_UNAVAILABLE -> CLOUD_CANDIDATE
            ReplyStatus.NOT_SUPPORTED, ReplyStatus.BLOCKED -> LOCAL_BLOCK
        }
    }
}
