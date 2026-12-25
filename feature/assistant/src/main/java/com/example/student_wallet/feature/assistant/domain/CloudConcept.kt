package com.example.student_wallet.feature.assistant.domain

import com.example.student_wallet.feature.assistant.data.rules.Cues

/** What the user wants to get out of the answer. */
internal enum class Ask(val cues: Cues) {
    CHOOSE_FIRST(Cues("nào trước", "gì trước", "đâu trước", "nên giảm", "nên bớt", "nên cắt", "nên bỏ", "nên hạn chế", "nên thay", "nên thay đổi", "nên đổi", "ưu tiên", "=hay .. trước", "ít đau nhất", "đổi vài", "thay trước", "co lại")),
    EVALUATE(Cues("quá tay", "có ổn", "ổn không", "ổn chưa", "nhiều quá", "quá nhiều", "có nhiều", "có cao", "cao không", "ít không", "đánh giá", "nhận xét", "đáng lo", "đáng ngại", "hoang không", "phí không", "có hoang", "có phí", "chấm điểm", "hợp lý",
        "bất hợp lý", "điểm yếu", "ngu", "tệ không", "có tệ", "kiểu người", "bình thường không")),
    FIND_CAUSE(Cues("vì sao", "tại sao", "nguyên nhân", "lý do", "lí do", "do đâu", "thủ phạm", "sao vẫn", "sao cứ", "sao lại", "sao vậy", "mà sao", "vì đâu", "tìm ra", "khiến", "phân tích")),
    LOCATE(Cues("đi đâu", "ở đâu", "vào đâu", "chỗ nào", "bớt đâu", "giảm đâu", "cắt đâu", "khoản nào", "nhóm nào", "mục nào", "cái nào", "bên nào", "lấn át", "âm thầm", "chảy đi")),
    FEASIBILITY(Cues("khả thi", "có nổi", "nổi không", "kịp không", "có kịp", "đủ không", "có đủ", "được không", "có được", "có nên")),
    PLAN(Cues("kế hoạch", "lập", "phân bổ", "chia", "sắp xếp", "chiến lược", "lộ trình", "phương án", "hai hướng", "vài hướng", "tháng tới", "tháng sau")),
    COMPARE(Cues("so sánh", "so với", "đối chiếu", "so cùng")),
    IMPROVE(Cues("làm sao", "làm gì", "=cách", "nên", "mẹo", "gợi ý", "tư vấn", "khuyên", "góp ý", "bày", "chỉ mình", "cải thiện", "hướng cải thiện", "kiềm chế", "hạn chế", "đề xuất", "bí quyết", "muốn bớt", "muốn giảm", "muốn cắt", "một việc", "sao cho", "sao được", "sao đây", "sao giờ", "tính sao", "bắt đầu từ đâu", "không biết bắt đầu", "sửa")),
}

/** What the question is about, and what the user does not want to give up. Never who, how much or where. */
internal enum class Concept(val cues: Cues, val keep: Boolean = false) {
    SAVE_MORE(Cues("tiết kiệm", "để dành", "dành dụm", "dành tiền", "dành được", "dư thêm", "dư nhiều", "dư ra", "dư tiền", "có dư", "để dư", "còn dư", "tích lũy", "dành ra", "để ra", "dự phòng", "phòng thân")),
    REDUCE_SPENDING(Cues("giảm", "bớt", "cắt", "hạn chế", "kiềm chế", "thắt lưng", "thắt chặt", "siết", "co lại", "co giãn", "xoay được", "xoay xở chỗ", "đỡ tiêu", "đỡ tốn", "đỡ hao", "tiêu ít", "chi ít", "xài ít", "bỏ bớt")),
    MONEY_RUNS_OUT(Cues("hết tiền", "cháy túi", "cạn tiền", "cạn ví", "thủng", "rỗng", "hụt", "hết sớm", "hết nhanh", "bay nhanh", "bay sạch", "bay màu", "ví .. mỏng", "ví .. lép", "ví .. xẹp", "ví .. hao", "ví .. cạn", "thấy nghèo", "nghèo", "eo hẹp", "viêm màng túi", "không đủ tiền", "thiếu tiền",
        "thiếu trước", "kẹt tiền", "hụt tiền", "trống rỗng", "hết sạch", "nhẵn túi", "tiền .. bay", "đi đâu hết", "cuối tháng .. đói", "tới cuối tháng")),
    HIDDEN_SPENDING(Cues("âm thầm", "rò rỉ", "ngốn", "ăn tiền", "ăn mất", "lặng lẽ", "không để ý", "nuốt", "hút tiền", "rút cạn", "tiền .. đi đâu", "tiền .. chảy", "tiền .. trôi", "đi đâu hết")),
    IMPULSE_SPENDING(Cues("cảm hứng", "tùy hứng", "ngẫu hứng", "bốc đồng", "vung tay", "lúc buồn", "thấy buồn", "khi buồn", "mỗi lần buồn", "stress", "xả stress", "không kiềm", "không cưỡng", "lỡ mua", "ham mua", "nghiện mua", "săn sale", "mua cho vui", "thấy là mua", "không định mua", "ngoài dự định", "ngoài kế hoạch", "toàn mua", "mua thêm đồ", "săn mã", "săn deal", "mã giảm giá", "flash sale", "chốt đơn", "đặt hàng", "bấm mua", "giỏ hàng")),
    SMALL_EXPENSES(Cues("linh tinh", "lặt vặt", "tiêu vặt", "vặt vãnh", "khoản nhỏ", "mấy khoản nhỏ", "lẻ tẻ", "quà vặt", "ăn vặt")),
    HABITS(Cues("thói quen", "cách tiêu", "cách chi", "cách xài", "lối chi", "lối sống", "kiểu tiêu", "kiểu chi", "hành vi", "cách mình tiêu", "cách mình xài", "nếp chi", "mình hay", "tui hay", "tôi hay", "em hay", "thường xuyên")),
    RISING_SPENDING(Cues("tăng", "nhích lên", "leo thang", "đội lên", "phình", "vọt", "nhiều hơn", "tốn hơn", "cao hơn", "nổi bật hơn")),
    OVERSPENDING(Cues("quá tay", "tiêu hoang", "hoang phí", "lãng phí", "phung phí", "xài sang", "tiêu .. ngu", "tiêu quá", "chi quá", "xài quá", "thiếu hợp lý", "chưa hợp lý", "bất hợp lý", "nhiều quá", "quá nhiều", "lố", "vượt")),
    INCOME_UNCHANGED(Cues("thu nhập .. không đổi", "thu nhập .. không thay đổi", "lương .. không đổi", "thu nhập .. vẫn vậy", "lương .. vẫn vậy", "thu nhập .. như cũ", "lương .. như cũ", "thu nhập .. vẫn thế")),
    INCOME_FELL(Cues("thu nhập .. ít đi", "thu nhập .. giảm", "thu nhập .. ít lại", "thu nhập .. thấp hơn", "lương .. ít đi", "lương .. giảm", "lương .. thấp hơn", "bị giảm lương", "bị cắt lương", "tiền vào ít", "mất việc", "nghỉ làm thêm", "trợ cấp .. giảm", "trợ cấp .. ít đi")),
    LESS_LEFT(Cues("tiền dư .. giảm", "dư ít", "không dư", "chẳng dư", "không còn dư", "tiền dư .. ít", "không để dành được", "không dành được")),
    INCOME(Cues("thu nhập", "lương", "trợ cấp", "học bổng", "tiền ba mẹ", "tiền nhà gửi", "làm thêm")),
    BUDGETING(Cues("ngân sách", "hạn mức", "quản lý tiền", "quản lý chi tiêu", "chia tiền", "chia lương", "chia thu nhập", "chia .. phần", "chia ngân sách", "phân bổ", "kế hoạch chi", "định mức", "đồng lương", "xoay xở")),
    PURCHASE_GOAL(Cues("muốn mua", "tính mua", "định mua", "để mua", "mua được", "mua laptop", "mua điện thoại", "mua xe", "mua máy", "lên đời")),
    AVOID_BORROWING(Cues("không phải vay", "khỏi vay", "khỏi mượn", "không phải mượn", "đỡ vay", "đỡ mượn", "vay bạn", "mượn bạn", "đi vay", "đi mượn", "mắc nợ")),
    NEEDS_VERSUS_WANTS(Cues("thiết yếu", "khoản cần", "khoản muốn", "nhu cầu", "không cần thiết", "không thiết yếu", "tùy thích")),
    OCCASION(Cues("sinh nhật", "đám cưới", "tết", "du lịch", "về quê", "lễ", "đi chơi xa")),
    /** How to keep the ledger itself. Answered on the device, which knows how the app records things. */
    TRACKING(Cues("theo dõi", "ghi chép", "tập ghi", "bắt đầu ghi", "ghi đều", "nhớ ghi", "quên ghi", "ghi thiếu", "ghi sót", "sót khoản", "khoản còn thiếu", "khoản thiếu", "kiểm soát chi tiêu")),
    /** Set from the conversation when an open question follows figures without naming a subject of its own. */
    SPENDING(Cues()),
    KEEP_FUN(Cues("vẫn .. chơi", "vẫn .. cà phê", "vẫn .. vui", "vẫn .. giải trí", "có tiền đi chơi", "có tiền chơi", "đủ tiền đi chơi", "đủ tiền chơi", "thoải mái", "vẫn muốn đi chơi", "tự thưởng", "đỡ khó chịu", "không khổ"), keep = true),
    KEEP_SOCIAL(Cues("vẫn gặp", "gặp bạn", "gặp nhóm bạn", "gặp nhau", "hẹn bạn", "đi với bạn", "với bạn bè", "số buổi gặp", "đi chung", "tụ tập"), keep = true),
    KEEP_FREQUENCY(Cues("đều đặn", "số buổi", "vẫn đều", "như cũ mà", "không bỏ buổi", "mỗi tuần mà"), keep = true),
    KEEP_FOOD(Cues("vẫn ăn", "mì gói", "không đụng .. ăn", "giữ tiền ăn", "ăn ngon", "không phải nhịn ăn", "đủ ăn", "vẫn .. ăn ngon", "ăn đủ", "đủ chất"), keep = true),
    KEEP_ESSENTIALS(Cues("sinh hoạt", "phần bắt buộc", "khoản bắt buộc", "vẫn đủ sống", "vẫn .. đủ sống", "chi phí cố định", "ảnh hưởng cuộc sống", "đủ sống", "lối sống hiện tại"), keep = true),
    KEEP_STUDY(Cues("không đụng .. học", "giữ tiền học", "không đụng học phí", "đủ tiền học", "giữ .. học", "vẫn .. học", "giữ lịch đi học", "tiền học"), keep = true),
    EASY_TO_KEEP_UP(Cues("dễ làm", "dễ theo", "dễ duy trì", "đỡ áp lực", "không áp lực", "từ từ", "ít ảnh hưởng", "đơn giản", "dễ hiểu", "nhẹ nhàng", "không quá khắt khe"), keep = true),
}

/** What Gemini may name as the topic. A closed list on purpose: asked for "a few words", it once wrote until its reply was cut off. */
internal val TOPICS: List<Concept> = Concept.entries.filterNot { it.keep }

/** A figure the user mentioned. Gemini learns that it exists, never what it is. */
internal enum class Given { INCOME, FIXED_COST, TARGET_PRICE, SAVED, MONTHS, PERCENT, AMOUNT }
