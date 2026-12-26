package com.example.student_wallet.feature.assistant.domain

import com.example.student_wallet.feature.assistant.data.rules.CategoryKeywordMatcher
import com.example.student_wallet.feature.assistant.data.rules.FoldedText
import java.time.ZoneId

object LocalAssistantHelp {
    fun answer(
        text: String,
        categoryNames: List<String> = STANDARD_CATEGORIES,
        nowEpochMillis: Long? = null,
        zoneId: ZoneId = ZoneId.of("Asia/Ho_Chi_Minh"),
    ): String? {
        val folded = FoldedText.fold(text).trim().replace(Regex("""\s+"""), " ")
        val question = folded.trimEnd('.', ',', '?', '!', '…', ' ')
        if (greeting.matches(question)) return "Chào bạn! Bạn có thể thử hỏi “Hôm nay mình tiêu bao nhiêu?”"
        if (thanks.matches(question)) return "Không có gì! Khi cần xem lại chi tiêu, cứ hỏi mình nhé."
        if (nowEpochMillis != null) whatDay.matchEntire(question)?.let { asked ->
            val today = java.time.Instant.ofEpochMilli(nowEpochMillis).atZone(zoneId).toLocalDate()
            val (day, name) = when (asked.groupValues[1]) {
                "hom qua" -> today.minusDays(1) to "Hôm qua"
                "ngay mai", "mai" -> today.plusDays(1) to "Ngày mai"
                else -> today to "Hôm nay"
            }
            return "$name là ${NamedDays.weekday(day)}, ngày ${day.dayOfMonth}/${day.monthValue}/${day.year}."
        }
        if (farewell.matches(question)) return "Hẹn gặp lại bạn nhé!"

        val request = question.replaceFirst(greetingPrefix, "")
        // Anything the ledger can answer is not a help question, even if it shares words with one.
        val frame = SemanticFrame(text, categoryNames, nowEpochMillis, zoneId)
        if (LedgerDecision.decide(frame) != null || frame.hypothetical && frame.finance || frame.hasAmount && goal.containsMatchIn(request)) return null
        return when {
            localAnalysis.containsMatchIn(request) -> null
            savings.containsMatchIn(request) ->
                "Bạn mở Ngân sách → Tiết kiệm để xem số tiền đã góp và tiến độ từng mục tiêu nhé."
            budgetBalance.containsMatchIn(request) ->
                "Bạn mở mục Ngân sách để xem hạn mức và khoản còn lại. Để xem khoản đã chi, bạn có thể hỏi “Tháng này ăn uống hết bao nhiêu?”"
            frame.budget && !frame.planning && !frame.hasAmount && (frame.asksAmount || frame.balance || dailyLimit.containsMatchIn(request)) ->
                "Mức chi an toàn mỗi ngày nằm ở tab Ngân sách. Trợ lý chưa đọc được con số này nên mình không đoán."
            balance.containsMatchIn(request) ->
                "Bạn mở tab Ví để xem tổng số dư trong sổ. Số dư tài khoản ngân hàng có thể xem trong ứng dụng ngân hàng của bạn."
            (nowEpochMillis == null || frame.unsupportedPeriod) && unsupportedPeriod.containsMatchIn(request) && financeQuestion.containsMatchIn(request) ->
                "Mình xem được hôm nay, hôm qua, tuần hoặc tháng này và trước, hoặc một số ngày gần đây. Bạn có thể mở tab Giao dịch để tìm theo ngày cụ thể."
            privacy.containsMatchIn(request) ->
                "Giao dịch và số liệu được xử lý trên máy. Nếu bạn đồng ý, câu hỏi khó có thể được gửi đến Gemini để hiểu ý. Chỉ khi bạn bấm “Hỏi Gemini”, tổng thu chi theo nhóm mới được gửi kèm, không có từng giao dịch hay ghi chú."
            voice.matches(request) ->
                "Chạm nút micrô cạnh ô nhập rồi nói câu hỏi hoặc khoản chi. Nếu máy thiếu nút này, bạn vẫn có thể gõ."
            qr.matches(request) ->
                "Từ tab Ví, mở Quét hóa đơn & QR rồi chọn Quét QR thanh toán. Kiểm tra thông tin trên màn hình kết quả trước khi dùng."
            edit.matches(request) ->
                "Mở tab Giao dịch rồi chọn khoản cần sửa. Với khoản vừa lưu trong trợ lý, bạn có thể chạm “Mở giao dịch”."
            entry.matches(request) ->
                "Thử gõ “Bún bò 35k”. Mình sẽ tạo bản nháp để bạn kiểm tra số tiền, danh mục và ghi chú trước khi lưu."
            budgetHelp.matches(request) ->
                "Bạn có thể hỏi “Tháng này ăn uống hết bao nhiêu?” để xem số đã chi. Hạn mức và khoản còn lại nằm ở tab Ngân sách."
            examples.matches(request) ->
                "Bạn thử “Bún bò 35k”, “Tháng này ăn uống hết bao nhiêu?” hoặc “5 giao dịch gần đây” nhé."
            help.matches(request) ->
                "Mình giúp bạn ghi thu chi nhiều khoản, xem giao dịch gần đây, tính tổng theo kỳ hoặc danh mục, so sánh hai kỳ, dự báo cuối tháng và lập ngân sách tháng tới."
            else -> null
        }
    }

    private val STANDARD_CATEGORIES = with(CategoryKeywordMatcher) { listOf(FOOD, HOUSING, TRANSPORT, SHOPPING, ENTERTAINMENT, STUDY, ALLOWANCE) }
    private val greeting = Regex("""(?:xin chao|chao|hello|hi|hey|alo)(?: (?:ban|tro ly|nha|nhe|a|oi))*""")
    private val thanks = Regex("""(?:cam on|thanks|thank you|thank kiu)(?: (?:ban|nhieu|lam|nha|nhe|a|tro ly))*""")
    private val farewell = Regex("""(?:tam biet|hen gap lai|bye|bye bye|goodbye)(?: (?:ban|nha|nhe|a|tro ly))*""")
    /** "nay ngày mấy" asks for the date, not for what was spent today. */
    private val whatDay = Regex("""(?:(?:cho (?:minh |toi |tui )?hoi |the |vay )?(hom nay|bua nay|hnay|nay|hom qua|ngay mai|mai)(?: la)? (?:ngay|thu)(?: (?:may|gi|bao nhieu|nao))|(?:ngay|thu) may(?: (?:roi|hom nay|nay))+)(?: (?:roi|vay|the|ta|nhi|a|ha|ban|nha|nhe))*""")
    private val greetingPrefix = Regex("""^(?:xin chao|chao|hello|hi|hey|alo)(?: (?:ban|tro ly|a|oi))*\s*[,!.:]+\s*""")

    private val localAnalysis = Regex("""\b(?:thu tru chi|thu chi chenh lech|du bao|du song|den cuoi thang|lap ke hoach|lap ngan sach|phan bo)\b""")
    private val goal = Regex("""\b(?:muc tieu|gop|de danh|muon mua|muon danh)\b.*\bthang\b|\bthang\b.*\b(?:muc tieu|gop|de danh|tiet kiem)\b""")
    private val dailyLimit = Regex("""\b(?:hom nay|moi ngay|trong ngay|cho phep|la gi)\b""")
    private val savings = Regex(
        """\b(?:muc tieu tiet kiem|quy tiet kiem|tiet kiem cua (?:toi|minh|em)|tiet kiem(?: duoc| them)? bao nhieu|de danh(?: duoc)? bao nhieu)\b""",
    )
    private val budgetBalance = Regex(
        """\b(?:ngan sach|han muc)\b.*\b(?:con lai|con bao nhieu|vuot|phan tram|la bao nhieu|bao nhieu la du|toi da)\b|\b(?:con lai|con bao nhieu|vuot|phan tram) .*?\b(?:ngan sach|han muc)\b|^(?:han muc|ngan sach)(?: (?:thang nay|tuan nay|cua minh))? bao nhieu$""",
    )
    private val balance = Regex(
        """\b(?:so du|tien con lai|con bao nhieu tien|con lai bao nhieu tien|tien con bao nhieu|con may dong|thu tru chi|thu chi chenh lech)\b|\b(?:vi|minh|toi|tai khoan|con lai) (?:minh |toi |cua minh )?con(?: lai)? bao nhieu\b|^con (?:lai )?bao nhieu(?: roi)?$""",
    )
    private val unsupportedPeriod = Regex("""\b(?:nam (?:nay|ngoai|truoc|\d{4})|thang \d{1,2}\b|(?:quy|hoc ky) (?:nay|truoc|\d{1,2})|\d{1,2}[./-]\d{1,2}[./-]\d{4})\b""")
    private val financeQuestion = Regex("""\b(?:bao nhieu|nhieu nhat|chi tieu|tong (?:chi|thu)|thong ke|so sanh|giao dich)\b""")
    private val privacy = Regex(
        """^(?:(?:tro ly|gemini|ung dung|du lieu) )?(?:bao mat|quyen rieng tu)(?: .*)?$|\b(?:du lieu|giao dich|cau hoi)(?: cua (?:toi|minh|em))? (?:co )?(?:duoc gui|bi gui|bi lo|an toan|co bao mat)\b|\b(?:gui gi|gui du lieu gi|gui (?:du lieu|cau hoi)|giao dich co roi khoi may) (?:den gemini|len cloud|len mang|ra ngoai)\b""",
    )
    private val voice = Regex(
        """(?:cach (?:dung|bat|su dung|nhap) (?:giong noi|micro|mic|mic ro)|(?:dung|bat|nhap|su dung) (?:giong noi|micro|mic|mic ro) (?:the nao|nhu the nao|lam sao)|(?:lam sao|lam the nao) de (?:noi|nhap bang giong noi|dung micro)|(?:khong thay|o dau) (?:nut )?(?:mic|micro|mic ro))""",
    )
    private val qr = Regex(
        """(?:cach (?:dung |quet )?(?:ma )?(?:vietqr|qr|momo)|(?:quet|dung) (?:ma )?(?:vietqr|qr|momo)(?: thanh toan)?(?: (?:the nao|nhu the nao|o dau|lam sao|bang cach nao))?|(?:lam sao|lam the nao) de quet (?:ma )?(?:vietqr|qr|momo))""",
    )
    private val edit = Regex(
        """(?:(?:cach |(?:lam sao|lam the nao) de )?(?:sua|chinh sua|doi|cap nhat) (?:khoan (?:chi|thu)|giao dich|ban nhap)(?: (?:da ghi|da luu|vua them))?(?: (?:the nao|nhu the nao|o dau|lam sao))?)""",
    )
    private val entry = Regex(
        """(?:(?:cach |(?:lam sao|lam the nao) de )?(?:ghi|them|nhap|luu|tao) (?:khoan (?:chi|thu)|thu chi|giao dich|chi tieu)(?: (?:the nao|nhu the nao|o dau|lam sao))?)""",
    )
    private val budgetHelp = Regex(
        """(?:(?:cach |(?:lam sao|lam the nao) de )?(?:hoi|xem|kiem tra) (?:ngan sach|han muc)(?: (?:the nao|nhu the nao|o dau|lam sao))?)""",
    )
    private val examples = Regex(
        """(?:(?:cho (?:toi|minh) |goi y (?:cho (?:toi|minh) )?)?(?:vai |may |mot vai )?(?:cau hoi mau|vi du|mau cau hoi)|(?:toi|minh) (?:co the |nen )?hoi gi(?: bay gio)?)""",
    )
    private val help = Regex(
        """(?:giup|tro giup|help|huong dan|huong dan su dung|(?:ban|tro ly) (?:co the )?(?:lam|giup (?:minh|toi)) duoc gi|(?:du lieu|so lieu)(?: (?:hien tai|cua (?:toi|minh)))? (?:xu ly|xem|tra cuu|tra loi) duoc gi|(?:tro ly|ung dung) (?:dung de lam gi|co chuc nang gi)|(?:dung|su dung) tro ly (?:nhu the nao|the nao|lam sao))""",
    )
}
