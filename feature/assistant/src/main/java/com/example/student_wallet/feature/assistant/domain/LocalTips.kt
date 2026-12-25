package com.example.student_wallet.feature.assistant.domain

/**
 * One plain suggestion of the app's own for each kind of advice, for when Gemini is off, out of reach or used up. They go through
 * the same choice as Gemini's ([AdviceFit]), so they keep to what the user wants to keep, and are labelled as the device's.
 * No figures, nothing about this user.
 */
internal object LocalTips {
    private val all = listOf(
        Strategy.CHEAPER_CHOICE to "Giữ thói quen cũ nhưng đổi sang chỗ bình dân hơn vài lần, vẫn vui mà nhẹ ví.",
        Strategy.WEEKLY_LIMIT to "Bạn chia tiền tiêu theo từng tuần, tuần nào lỡ tay thì tuần sau bù lại, không cần tính từng ngày.",
        Strategy.SEPARATE_POT to "Bạn để riêng một khoản nhỏ cho mấy thứ mua vì thích, dùng hết thì thôi.",
        Strategy.SPLIT_BY_PURPOSE to "Bạn chia tiền theo việc, trả khoản bắt buộc trước, rồi mới tới tiêu hằng ngày và phần để dành.",
        Strategy.SET_ASIDE_FIRST to "Khi có tiền vào, bạn cất phần để dành ra chỗ khác trước rồi mới tiêu phần còn lại.",
        Strategy.PAUSE_BEFORE_BUYING to "Món không gấp thì cứ để trong giỏ tới hôm sau rồi hãy quyết, nhiều khi ngủ dậy là hết muốn mua.",
        Strategy.BUY_FROM_LIST to "Trước khi mở app mua sắm, bạn viết sẵn món cần mua. Món nào ngoài danh sách thì để dịp khác.",
        Strategy.LIMIT_PER_TIME to "Trước mỗi buổi đi, bạn chốt luôn mình sẽ tiêu tới mức nào rồi gọi món theo mức đó.",
        Strategy.SWAP_ACTIVITY to "Thỉnh thoảng bạn đổi sang đi dạo hoặc chơi thứ miễn phí, xen kẽ thôi cho đỡ chán.",
        Strategy.COOK_AT_HOME to "Vài bữa trong tuần bạn thử tự nấu, phần còn lại vẫn ăn ngoài như cũ.",
        Strategy.SKIP_SOMETIMES to "Bạn thử bỏ bớt vài lần trong tuần, chọn lần nào thấy không tiếc nhất.",
        Strategy.LOG_DAILY to "Cuối ngày bạn ghi lại các khoản đã chi, vài hôm là thấy tiền hay đi vào đâu.",
    ).map { (kind, text) -> Tip(Signal.ANY, text, kind) }

    /** Only for a question that asks for a way, about something the device recognises. Anything else gets no advice at all. */
    fun of(question: SemanticRequest): List<Tip> =
        if (question.figuresOnly || question.concepts.none { !it.keep && it != Concept.INCOME } || question.asks.none { it == Ask.IMPROVE || it == Ask.CHOOSE_FIRST || it == Ask.PLAN } || Ask.EVALUATE in question.asks) emptyList() else all
}
