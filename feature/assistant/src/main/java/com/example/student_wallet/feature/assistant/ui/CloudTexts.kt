package com.example.student_wallet.feature.assistant.ui

import com.example.student_wallet.feature.assistant.domain.AssistantIntent
import com.example.student_wallet.feature.assistant.domain.IntentSource
import com.example.student_wallet.feature.assistant.domain.RouteResult
import com.example.student_wallet.feature.assistant.domain.UnavailableReason
import com.example.student_wallet.feature.assistant.domain.answer.AssistantAnswer
import com.example.student_wallet.feature.assistant.domain.answer.ReplyStatus
import com.example.student_wallet.feature.assistant.domain.label

/** Says that Gemini could not be reached instead of pretending the sentence itself was unclear. */
internal fun cloudProblem(result: RouteResult): AssistantAnswer? {
    if (result.intent !is AssistantIntent.Unknown) return null
    val text = when (result.cloudFallbackReason) {
        UnavailableReason.OFFLINE -> "Hiện chưa có kết nối mạng. Mình vẫn có thể hỗ trợ các thao tác trên máy."
        UnavailableReason.QUOTA_EXCEEDED, UnavailableReason.TOKEN_BUDGET -> "Bạn đã dùng hết lượt Gemini hôm nay. Mình vẫn có thể giúp bạn ghi chép và xem thống kê."
        UnavailableReason.DUPLICATE -> "Bạn vừa hỏi câu này. Bạn đợi một chút, hoặc đổi câu hỏi rồi gửi lại nhé."
        UnavailableReason.RATE_LIMITED -> "Mình cần nghỉ vài giây giữa các câu hỏi Gemini. Bạn đợi một chút rồi gửi lại nhé."
        UnavailableReason.INJECTION -> "Câu này có phần ra lệnh cho trợ lý nên mình không gửi cho Gemini. Bạn hỏi lại riêng phần chi tiêu nhé."
        UnavailableReason.UNFAITHFUL -> "Mình chưa chắc hiểu đúng điều kiện trong câu này nên chưa trả lời. Bạn nói rõ phần muốn giữ hoặc muốn tránh thành một câu ngắn nhé."
        UnavailableReason.NO_SAFE_PAYLOAD -> "Câu này có nhiều chi tiết riêng nên mình không gửi cho Gemini. Bạn thử hỏi chung hơn, ví dụ “Mình nên bớt nhóm chi nào trước?”."
        UnavailableReason.SERVICE_BUSY, UnavailableReason.TIMEOUT, UnavailableReason.SERVICE_DOWN, UnavailableReason.NOT_VERIFIED, UnavailableReason.NOT_CONFIGURED,
        UnavailableReason.MODEL_UNAVAILABLE, UnavailableReason.INVALID_REPLY, UnavailableReason.ERROR ->
            "Gemini đang tạm thời không khả dụng. Bạn có thể thử lại sau hoặc tiếp tục dùng trên máy."
        UnavailableReason.DISABLED, UnavailableReason.NOT_CONSENTED, UnavailableReason.SENSITIVE, UnavailableReason.INVALID_INPUT, null -> return null
    }
    return AssistantAnswer(text, status = if (result.cloudFallbackReason == UnavailableReason.UNFAITHFUL) ReplyStatus.ASKED else ReplyStatus.CLOUD_UNAVAILABLE)
}

/** Shown when the user taps the label under a reply. Says what went wrong without technical wording. */
internal fun routingDetail(result: RouteResult): String = when {
    result.source == IntentSource.CLOUD_SAVED -> "Dùng lại gợi ý Gemini đã viết trước đó, không tốn thêm lượt. Số liệu vừa được tính lại trên máy."
    result.cloudUsed && result.intent is AssistantIntent.Unknown -> "Gemini đã phản hồi nhưng dữ kiện chưa đủ để thực hiện. Hãy ghi rõ kỳ, số tiền hoặc danh mục."
    result.source == IntentSource.CLOUD_AND_LEDGER -> "Gemini chọn cách phân tích và gợi ý lời khuyên. Số liệu được tính từ dữ liệu trên thiết bị, không gửi cho Gemini."
    result.cloudUsed -> "Gemini hỗ trợ hiểu câu hỏi. Số liệu được tính từ dữ liệu trên thiết bị."
    else -> when (result.cloudFallbackReason) {
        UnavailableReason.OFFLINE -> "Máy đang ngoại tuyến. Chưa gọi Gemini."
        UnavailableReason.QUOTA_EXCEEDED -> "Đã hết lượt Gemini trong ngày. Lượt mới có lúc 0 giờ, giờ Việt Nam."
        UnavailableReason.TOKEN_BUDGET -> "Đã hết lượt Gemini trong ngày vì các câu trước khá dài. Lượt mới có lúc 0 giờ, giờ Việt Nam."
        UnavailableReason.DUPLICATE -> "Câu giống hệt vừa được gửi nên không gọi Gemini lần nữa."
        UnavailableReason.RATE_LIMITED -> "Bạn hỏi Gemini hơi nhanh. Chưa gọi Gemini cho câu này."
        UnavailableReason.SERVICE_BUSY -> "Gemini đang quá tải hoặc hết lượt chung của ứng dụng. Đây không phải lượt riêng của bạn."
        UnavailableReason.INJECTION -> "Chưa gọi Gemini và không tính lượt."
        UnavailableReason.UNFAITHFUL -> "Chưa gọi Gemini vì một điều kiện trong câu chưa chuyển được đúng nghĩa."
        UnavailableReason.NO_SAFE_PAYLOAD -> "Chưa gọi Gemini. Phần còn lại sau khi bỏ chi tiết riêng quá ít để hiểu câu hỏi."
        UnavailableReason.TIMEOUT -> "Gemini trả lời quá lâu nên mình đã dừng. Câu này vẫn được tính một lượt."
        UnavailableReason.INVALID_REPLY -> "Câu trả lời của Gemini không dùng được nên mình bỏ qua và tự xem trên máy. Câu này vẫn được tính một lượt."
        UnavailableReason.NOT_VERIFIED -> "Gemini chưa xác nhận được bản cài này của ứng dụng."
        UnavailableReason.NOT_CONFIGURED, UnavailableReason.MODEL_UNAVAILABLE -> "Bản này chưa được cài đặt đúng để dùng Gemini."
        UnavailableReason.SERVICE_DOWN, UnavailableReason.ERROR -> "Không nhận được kết quả từ Gemini. Có thể câu này đã được tính một lượt."
        UnavailableReason.NOT_CONSENTED -> "Bạn đang tắt quyền dùng Gemini."
        UnavailableReason.DISABLED -> "Bản này đang tắt kết nối Gemini."
        UnavailableReason.SENSITIVE, UnavailableReason.INVALID_INPUT, null -> "Câu hỏi này được xử lý trực tiếp trên thiết bị và không sử dụng lượt Gemini."
    }
}
