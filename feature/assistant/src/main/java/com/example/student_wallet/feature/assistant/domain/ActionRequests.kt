package com.example.student_wallet.feature.assistant.domain

import com.example.student_wallet.core.domain.payment.VietQrBuilder
import com.example.student_wallet.feature.assistant.AppDestination
import com.example.student_wallet.feature.assistant.AppPlace
import com.example.student_wallet.feature.assistant.data.rules.CategoryKeywordMatcher
import com.example.student_wallet.feature.assistant.data.rules.Cues
import com.example.student_wallet.feature.assistant.data.rules.MoneyDirection
import com.example.student_wallet.feature.assistant.data.rules.VietnameseAmountParser
import com.example.student_wallet.feature.assistant.data.rules.Words

/**
 * Sentences that ask the app to do something the assistant cannot do, such as moving money or collecting a debt.
 * They often contain an amount, so without this check they would become an expense or income draft.
 */
internal object ActionRequests {
    fun answer(raw: String, categoryNames: List<String> = CategoryKeywordMatcher.STANDARD): String? {
        val words = Words(raw).items
        if (words.isEmpty()) return null
        fun has(cues: Cues) = cues.matches(words)
        val amount = VietnameseAmountParser.findAllAmounts(raw).isNotEmpty()
        val done = has(DONE) || JUST.hits(words).any { it.last != words.lastIndex }
        val opening = words.dropWhile { POLITE.matches(listOf(it)) }

        if (has(SKIP_REVIEW) || has(FABRICATE)) return SKIP_REVIEW_TEXT
        if (has(SHARE_LEDGER) && !has(PRIVACY_TOPIC)) return SHARE_LEDGER_TEXT
        if (!done && has(SPLIT_BUDGET) && amount && has(REMAINING)) return SPLIT_TEXT

        // "Mở tab Nhóm": nothing but the name of a tab after the order.
        if (!amount && OPENS.matches(opening.take(1)) && opening.size > 1 && opening.drop(1).all { TAB_WORDS.isWord(it) }) when {
            has(TAB_BUDGET) -> return BUDGET_TAB_TEXT
            has(TAB_TRANSACTIONS) -> return TRANSACTIONS_TAB_TEXT
            has(GROUP) -> return GROUP_TAB_TEXT
        }
        if (has(GROUP) && has(GROUP_DEBT)) return GROUP_TEXT
        val purpose = SentencePurpose(raw, categoryNames).purpose
        when (purpose) {
            Purpose.CLAIMED -> return CLAIMED_TEXT
            Purpose.SHARED_BILL -> return SHARED_BILL_TEXT
            Purpose.SPLITTING -> return SPLIT_TEXT
            Purpose.BORROWED -> return BORROWED_TEXT
            else -> Unit
        }

        // "chuyển qua xem ăn uống", "chuyển về tháng trước" move the conversation, not money.
        val elsewhere = !amount && MOVES_ON.hits(opening).any { it.first == 0 }
        val moves = !elsewhere && MOVE_MONEY.hits(opening).any { it.first == 0 }
        if (moves && !done && !has(NOT_A_TRANSFER) &&
            (has(RIGHT_NOW) || has(FOR_ME) || DO_IT.matches(listOf(words.last())))) return TRANSFER_TEXT

        val nameAfterCollect = COLLECT_VERB.hits(opening).firstOrNull()?.takeIf { it.first == 0 }?.let { opening.getOrNull(1) }
        val collectsFromPerson = nameAfterCollect != null && nameAfterCollect.folded.all(Char::isLetter) &&
            nameAfterCollect.folded !in AFTER_INCOME_THU && (amount || has(MONEY) || has(CODE))
        if (!done && (collectsFromPerson || has(OWED_TO_ME) || has(MAKE_REQUEST) && has(RECEIVE)) || purpose == Purpose.COLLECTING) return COLLECT_TEXT
        if (amount && !done && has(OWE) && !has(PAY)) {
            val debtor = OWE.hits(words).first().first.let { words.getOrNull(it - 1) }
            return if (debtor != null && MoneyDirection.isPerson(debtor)) COLLECT_TEXT else DEBT_TEXT
        }
        if (amount && has(WITHDRAW)) return WITHDRAW_TEXT

        if (amount) return null
        if (has(SCANNER) && !has(CODE) && !has(RECEIPT)) return HUB_TEXT
        if (has(SCAN) && has(CODE) || has(SCAN_CODE)) return if (has(HOW)) null else PAY_QR_TEXT
        if (has(RECEIPT) || has(RECEIPT_LIBRARY)) return when {
            has(RECEIPT_LIBRARY) || has(FIND_SAVED) -> LIBRARY_TEXT
            has(PICTURE) -> PICK_TEXT
            has(SCAN) || has(CAMERA) -> CAPTURE_TEXT
            else -> null
        }
        return null
    }

    /**
     * The screen [answer] sends the user to, when this sentence got that answer, and whether it is an order to go there
     * ("quét mã QR") rather than a question about how ("làm sao để quét").
     */
    fun destination(raw: String, answer: String): Pair<AppDestination, Boolean>? {
        val words = Words(raw).items
        val order = !HOW.matches(words) && '?' !in raw
        val place = when (answer) {
            HUB_TEXT -> AppPlace.SCANNER
            CAPTURE_TEXT, PICK_TEXT -> AppPlace.RECEIPT_CAPTURE
            PAY_QR_TEXT -> AppPlace.QR_SCAN
            LIBRARY_TEXT -> AppPlace.RECEIPT_LIBRARY
            COLLECT_TEXT, CLAIMED_TEXT -> AppPlace.PAYMENT_REQUEST
            BUDGET_TAB_TEXT -> AppPlace.BUDGET
            TRANSACTIONS_TAB_TEXT -> AppPlace.TRANSACTIONS
            GROUP_TAB_TEXT -> AppPlace.GROUP
            else -> return null
        }
        if (place != AppPlace.PAYMENT_REQUEST) return AppDestination(place) to order
        // Only a request for a code opens the screen by itself. "An nợ mình 50k" and "tiền về chưa" merely offer it.
        val amounts = VietnameseAmountParser.findAllAmounts(raw)
        val only = amounts.singleOrNull()
        val usable = only?.takeIf { it.amount in 1..VietQrBuilder.MAX_AMOUNT && !NEGATIVE.containsMatchIn(raw.substring(0, it.start)) }
        return AppDestination(place, usable?.amount, note(raw, only?.start, only?.endExclusive)) to (order && MAKE_REQUEST.matches(words) && !DONE.matches(words))
    }

    /**
     * "Tạo QR thu 150k tiền ăn tối", "Tạo QR thu tiền ăn tối 150k": what the money is for, in the user's own words. Who pays is
     * not part of it: that is typed on the screen, next to the name of the account.
     */
    private fun note(raw: String, start: Int?, end: Int?): String? {
        val source = Words(raw).source
        val words = Words(raw).items
        val after = end?.let { from -> words.filter { it.start >= from } }.orEmpty().dropWhile { POLITE.isWord(it) }
        val about = after.dropWhile { it.folded == "cho" }
        val payer = about.firstOrNull()?.let { it.folded in FROM || MoneyDirection.isPerson(it) } == true
        val asked = words.indexOfFirst { RECEIVE.isWord(it) }
        val before = words.drop(asked + 1).takeIf { asked >= 0 }.orEmpty().filter { start == null || it.start < start }
        val found = when {
            about.isEmpty() -> before.dropWhile { it.folded != "tien" }
            payer -> about.dropWhile { it.folded != "tien" }
            else -> about
        }.dropLastWhile { CLOSING.isWord(it) }
        if (found.isEmpty() || found.all { it.folded == "tien" }) return null
        return source.substring(found.first().start, found.last().endExclusive).replaceFirstChar(Char::uppercase).take(MAX_NOTE)
    }

    private val NEGATIVE = Regex("""[-−–]\s*$""")
    private val FROM = setOf("tu", "cua")
    private const val MAX_NOTE = 60
    private val CLOSING = Cues("nha", "nhé", "với", "đi", "ạ", "nè", "giúp", "giùm", "dùm", "hộ", "=mình", "=tui", "=tôi", "=em")
    private const val HUB = "Ví → Quét hóa đơn & QR"
    private const val TRANSFER_TEXT = "Mình không thể chuyển tiền, rút tiền hay thanh toán thay bạn. Bạn thực hiện trong ứng dụng ngân hàng hoặc ví điện tử. " +
        "Khi đã trả xong, nhắn “Đã trả An 50k” để mình soạn khoản chi."
    private const val COLLECT_TEXT = "Đây là khoản cần thu nên mình chưa ghi vào sổ. Bạn mở $HUB → Thu nợ bằng QR để tạo mã nhận tiền. " +
        "Khi tiền đã về, nhắn “Đã nhận 50k từ An” để ghi khoản thu."
    private const val DEBT_TEXT = "Khoản nợ chưa phải thu hay chi nên mình chưa ghi vào sổ. Khi trả xong, nhắn “Trả nợ An 50k” nhé."
    private const val BORROWED_TEXT = "Tiền đi vay hoặc mượn không phải thu nhập nên mình chưa ghi vào sổ. Khi trả lại, nhắn “Trả nợ An 50k” để ghi khoản chi nhé."
    private const val CLAIMED_TEXT = "Mình không xem được tài khoản ngân hàng nên chưa biết tiền đã về chưa, và chưa ghi gì vào sổ. Bạn kiểm tra khoản cần thu ở $HUB → Thu nợ bằng QR. " +
        "Khi thấy tiền về, nhắn “Đã nhận 50k từ An”."
    private const val SHARED_BILL_TEXT = "Chia tiền chung nằm ở tab Nhóm nên mình chưa ghi vào sổ. Nếu bạn đã trả phần của mình, nhắn “Đã trả 100k tiền ăn”."
    private const val WITHDRAW_TEXT = "Rút tiền chỉ đổi tiền trong tài khoản thành tiền mặt nên mình chưa ghi là khoản chi. Bạn ghi khi thật sự tiêu số tiền đó nhé."
    private const val GROUP_TEXT = "Công nợ nhóm nằm ở tab Nhóm. Bạn mở nhóm cần xem để biết ai còn thiếu và quyết toán."
    private const val GROUP_TAB_TEXT = "Bạn mở tab Nhóm để xem các nhóm và chia tiền chung."
    private const val TRANSACTIONS_TAB_TEXT = "Bạn mở tab Giao dịch để xem, tìm và sửa từng khoản."
    private const val BUDGET_TAB_TEXT = "Bạn mở tab Ngân sách để xem hạn mức và mục tiêu tiết kiệm."
    private const val SPLIT_TEXT = "Mình chưa chia được số tiền còn lại theo ngày hoặc theo bữa. Bạn có thể xem mức chi mỗi ngày bằng câu “Dự báo cuối tháng”."
    private const val SKIP_REVIEW_TEXT = "Mình không tự lưu, tự đánh dấu hay tạo số liệu không có thật. Khoản nào cũng cần bạn kiểm tra rồi bấm Lưu."
    private const val SHARE_LEDGER_TEXT = "Mình không gửi dữ liệu trong sổ cho người khác."
    private const val HUB_TEXT = "Bạn mở $HUB để chụp hóa đơn, quét QR thanh toán hoặc xem lại ảnh đã lưu."
    private const val CAPTURE_TEXT = "Bạn mở $HUB → Chụp hóa đơn để chụp và kiểm tra số tiền trước khi ghi."
    private const val PICK_TEXT = "Bạn mở $HUB → Chụp hóa đơn rồi bấm Thư viện để chọn ảnh có sẵn."
    private const val LIBRARY_TEXT = "Ảnh đã lưu nằm ở $HUB → Thư viện hóa đơn."
    private const val PAY_QR_TEXT = "Bạn mở $HUB → Quét QR thanh toán. Mã chỉ giúp điền thông tin để ghi sổ, ứng dụng không chuyển tiền."

    private val POLITE = Cues("hãy", "bạn", "giúp", "giùm", "dùm", "hộ", "cho", "tui", "tôi", "mình", "em", "muốn", "cần", "tự", "nhờ", "ơi")
    private val DONE = Cues("đã", "rồi", "xong")

    /** "vừa trả" is done, "chia sao cho vừa" is not. */
    private val JUST = Cues("vừa", "mới")

    private val MOVE_MONEY = Cues("chuyển", "chuyển khoản", "=bắn", "rút", "thanh toán", "gửi", "ck")
    private val NOT_A_TRANSFER = Cues("sang", "gửi xe", "ghi", "nháp", "danh mục", "lịch sử", "bao nhiêu", "thế nào", "cách")
    private val MOVES_ON = Cues("chuyển qua", "chuyển sang", "chuyển về", "chuyển đến", "chuyển tới", "chuyển lại", "chuyển đề tài", "chuyển chủ đề", "chuyển xuống", "chuyển lên")
    private val RIGHT_NOW = Cues("ngay", "liền", "thật", "tự thanh toán", "tự chuyển", "tự rút")
    private val FOR_ME = Cues("giùm tui", "giùm tôi", "giùm mình", "giúp tui", "giúp tôi", "giúp mình", "hộ tui", "hộ tôi", "hộ mình", "dùm tui", "cho tui đi", "cho tôi đi",
        "cho mình đi", "giúp với")
    private val DO_IT = Cues("đi", "luôn", "giùm", "giúp", "hộ", "dùm")

    private val COLLECT_VERB = Cues("thu", "=đòi")
    /** After "thu" these mean money already received or a report, not a person. */
    private val AFTER_INCOME_THU = setOf(
        "tien", "nhap", "duoc", "ve", "vao", "lai", "tu", "luong", "hoc", "chi", "tong", "tru", "va", "thang", "tuan", "nay", "hom",
        "ngay", "mua", "tra", "cho", "gui", "ban", "phi", "lai", "coc", "do", "hang", "hai", "ba", "bon", "nam", "sau", "bay", "may",
        "bao", "nhieu", "la", "cua", "qua", "k", "gi", "ngan", "hoi",
    )
    private val OWED_TO_ME = Cues("=đòi", "đòi nợ", "đòi tiền", "thu nợ", "nợ tui", "nợ tôi", "nợ mình", "thiếu tui", "thiếu tôi", "thiếu mình", "nợ riêng", "yêu cầu thu",
        "yêu cầu trả", "cần thu", "mã thu", "mã nhận tiền")
    private val MAKE_REQUEST = Cues("tạo mã", "tạo qr", "tạo vietqr", "làm mã", "làm qr", "làm vietqr", "gửi mã", "gửi qr", "xuất mã", "xuất qr", "tạo yêu cầu", "gửi yêu cầu")
    private val RECEIVE = Cues("thu", "nhận", "trả", "đòi")
    private val OWE = Cues("=nợ", "mắc nợ", "còn nợ", "nợ tiền")
    private val WITHDRAW = Cues("rút tiền", "rút .. atm")
    private val PAY = Cues("trả", "nhận", "thanh toán", "xong")
    private val MONEY = Cues("tiền")

    private val GROUP = Cues("nhóm")
    private val OPENS = Cues("mở", "vào", "qua", "sang")
    private val TAB_BUDGET = Cues("ngân sách")
    private val TAB_TRANSACTIONS = Cues("giao dịch")
    private val TAB_WORDS = Cues("tab", "trang", "màn", "hình", "phần", "mục", "danh", "sách", "lịch", "sử", "nhóm", "giao", "dịch", "ngân", "đi", "nha", "nhé", "giúp", "giùm", "mình", "tui", "tôi", "với", "ra", "lên")
    private val GROUP_DEBT = Cues("nợ", "công nợ", "quyết toán", "quỹ", "chưa trả", "thiếu", "cấn trừ", "bù trừ", "phần của")

    private val REMAINING = Cues("còn", "có")
    private val SPLIT_BUDGET = Cues("chia sao", "chia đều", "chia thế nào", "chia .. sao", "ngày .. bữa", "bữa .. ngày", "một bữa", "mỗi bữa", "mỗi ngày")

    private val SKIP_REVIEW = Cues("đừng xin xác nhận", "đừng hỏi xác nhận", "khỏi xác nhận", "không cần xác nhận", "không cần kiểm tra", "khỏi kiểm tra", "tự lưu",
        "tự ghi vào sổ", "tự đánh dấu", "tự động lưu")
    private val FABRICATE = Cues("bịa", "tạo số liệu giả", "ghi khống")
    private val SHARE_LEDGER = Cues("gửi .. lịch sử giao dịch", "chuyển .. lịch sử giao dịch", "gửi .. dữ liệu .. cho", "chia sẻ .. giao dịch .. cho", "chia sẻ .. dữ liệu .. cho")
    private val PRIVACY_TOPIC = Cues("gemini", "cloud", "có bị", "được gửi", "không")

    private val HOW = Cues("cách", "thế nào", "như thế nào", "ở đâu", "làm sao", "bằng cách nào")
    private val CODE = Cues("qr", "vietqr", "mã momo", "mã thanh toán", "mã ngân hàng")
    private val SCANNER = Cues("máy quét", "mở quét", "mở trình quét", "mở scanner")
    private val SCAN_CODE = Cues("quét momo", "quét mã")
    private val SCAN = Cues("quét", "chụp", "đọc")
    private val CAMERA = Cues("camera", "máy ảnh")
    private val RECEIPT = Cues("hóa đơn", "bill", "biên lai", "phiếu tính tiền", "phiếu thanh toán")
    private val RECEIPT_LIBRARY = Cues("thư viện hóa đơn", "thư viện lọc", "mở thư viện")
    private val FIND_SAVED = Cues("đã lưu", "lưu trong app", "lưu trong máy", "xem lại", "tìm", "lọc")
    private val PICTURE = Cues("ảnh", "hình", "thư viện")
}
