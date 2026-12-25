package com.example.student_wallet.feature.assistant.domain

import com.example.student_wallet.feature.assistant.data.rules.Word
import com.example.student_wallet.feature.assistant.data.rules.Words

/** A list of words and expressions, matched with marks where the user typed them. */
internal class Lexicon(phrases: List<String>) {
    private val longest = phrases.maxOf { it.count { c -> c == ' ' } + 1 }
    private val byFirst: Map<String, List<List<Word>>> by lazy { phrases.map { Words(it).items }.sortedByDescending { it.size }.groupBy { it.first().folded } }

    /** How many words from [at] on are one of the phrases, the longest one first; 0 when none starts here. */
    private fun length(words: List<Word>, at: Int): Int = byFirst[words[at].folded].orEmpty().firstOrNull { phrase ->
        phrase.size <= words.size - at && phrase.indices.all { words[at + it].clause == words[at].clause && words[at + it].says(phrase[it]) }
    }?.size ?: 0

    fun allows(words: List<Word>, at: Int): Boolean = (maxOf(0, at - longest + 1)..at).any { it + length(words, it) > at }

    /** Whether the word at [at] is part of an expression of several words, so it does not stand for itself. */
    fun insideExpression(words: List<Word>, at: Int): Boolean =
        (maxOf(0, at - longest + 1)..at).any { from -> length(words, from).let { it > 1 && from + it > at } }
}

/**
 * The only words that may go next to the codes of a [CloudPayload] that cannot carry the sentence itself. Everything else in a sentence is left out, because a list of what is private
 * can never be complete while a list of ordinary words can. Syllables that are also common given names ("an", "bình", "hoa")
 * appear only inside a longer expression.
 */
internal object CloudVocabulary {
    private val SINGLE = """
        ai à ạ áp ăn âm ấy bao bán bày báo bắt bằng bên bền bị biết biến bớt bởi bù bữa buộc bụng buồn bừa
        ca cả các cách cái cải cảm cần cắt cân càng cao cày chạm chậm chắc chăm chẳng chặt chênh chi chỉ chia chiếm chính chiều chịu cho chơi chọn chỗ
        chủ chưa chút chuyện chuyển chứ chừng có co coi con còn cỡ cố cơ cơm củ cũng cứ của cuộc cuối cùng cực cưỡng
        là lên ở sớm muộn dạo dành dài dám dần dẫn dậy dễ dịch do dùng dừng dư dự dưới dữ đã đang đáng đánh đánh đau đâu đầu đặt đắt đi điểm đến đề đều để đó đòi đổi đỡ đời đủ đúng đưa đừng được đợt đứng
        gần gấp gì giá giải giảm giờ giữ giữa giúp giùm gọn góc góp gồm gợi ghi ghê hao hay hãy hẳn hầu hết hiểu hiện hỏi hoài hoang học hơn hơi hụt hướng ích ít
        kém kéo kế kể kẹt khá khác khi khiến khiếp khó khoản khoảng không khổ khỏi khuyên kia kiềm kiểm kiểu kiệm kiếm kỳ
        lãng làm lạm lành lại lắm lần lấn lặp lâu lẽ lên lệch liệu lo loại lộn lỡ lỗ lỗi lối lớn luôn lúc lười lượng lương
        mà mạnh mãi mắc mất mấy mặt mẹo mệt mỗi mỏng món mọi mỗi mới mua mục mức muốn nào này nặng nên nếu nằm nắm nay ngày ngắn nghĩ nghèo ngoài ngốn ngược nhanh nhắc nhận nhầm nhất nhẹ nhích nhiều nhiêu nhìn nhịn nhỏ nhóm như nhưng những nhu
        nó nổi nói nợ nới nửa nữa nản ổn oan phá phải phân phần phí phòng phù phung qua quá quản quen quên quỹ rảnh ra rất rẻ riêng rối rồi rỗng rộng rời rõ rút
        sai sao sau sắm sắp sẽ siết sinh soát sống số sổ suốt sửa sức sướng ta tại tăng tay tệ tiêu tiền tích tiết tìm tính tình to tối tôi tốn tốt tới tổng tớ trả trên trong trống trọ trước trừ trường
        tui tuần tùy túng tư túi từ tự tức từng tháng thay thắt thâm thấy thấp thật thế theo thêm thì thiếu thích thiết thói thoải thôi thu thủng thừa thường thực thử trợ
        ước ưu vay vào vẫn vặt vậy về vẻ ví vì việc vô với vơi vọt vòng vung vui vừa vượt xa xài xấu xem xét xin xong xót xuống xử xu ý yếu
        chợ điện nước xăng xe trà cà phê sách vở quần áo phim game du lịch thuốc bill
        gầy teo mập chảy trôi rơi rớt lọt rò tan tuột hơi bốc cạn nuốt hút phình leo đội bay
        bỏ và so lấy gửi lưu người tất nhau nhớ ngay đây vài nghe lập xếp dựa định hộ tách nộp đóng thuê hàng đồ quán quà trưa cộng lượt mở phụ tầm đầy nghỉ cũ
        em mình bạn chẳng hông nhé nha nhỉ hả vầy giúp giùm dùm cảnh báo tệ tật sâu phanh cháy rỗng xẹp lép viêm màng
    """.trim().split(Regex("""\s+"""))

    private val EXPRESSIONS = listOf(
        "số dư", "tiền dư", "thu nhập", "trung bình", "bình quân", "bình thường", "an toàn", "toàn bộ", "hoàn toàn", "tài chính", "lý do", "lí do", "hợp lý", "bất hợp lý", "vô lý", "quản lý", "tâm lý", "xử lý",
        "nguyên nhân", "thủ phạm", "thiết yếu", "nhu cầu", "phân tích", "đánh giá", "nhận xét", "tư vấn", "gợi ý", "góp ý", "đề xuất", "phương án", "phương pháp", "kế hoạch", "mục tiêu", "ngân sách", "hạn mức",
        "chi tiêu", "chi phí", "tiết kiệm", "để dành", "tích lũy", "sinh hoạt", "sinh viên", "cảm hứng", "tùy hứng", "ngẫu hứng", "thói quen", "lối sống", "cuộc sống", "áp lực", "khả thi", "khả năng", "điều chỉnh",
        "danh mục", "giao dịch", "hóa đơn", "mua sắm", "giải trí", "ăn uống", "đi lại", "di chuyển", "tiền trọ", "tiền nhà", "tiền điện", "tiền nước", "học tập", "học phí", "học bổng", "trợ cấp", "lương bổng",
        "linh tinh", "tháng này", "tháng trước", "tháng sau", "tháng tới", "cuối tháng", "đầu tháng", "tuần này", "tuần trước", "hôm nay", "hôm qua", "gần đây", "dạo này", "năm nay", "hiện tại", "thời gian",
        "so sánh", "so với", "xu hướng", "dòng tiền", "thay đổi", "cải thiện", "kiểm soát", "kiềm chế", "cân bằng", "cân đối", "cân nhắc", "ưu tiên", "duy trì", "bắt buộc", "không cần thiết", "cần thiết", "hoang phí", "lãng phí", "phung phí",
        "một nửa", "một chút", "một ít", "một phần", "một số", "vay mượn", "trả góp", "dự báo", "dự phòng", "đột xuất", "bất thường", "chú ý", "quan trọng", "ảnh hưởng", "lạm phát",
        "điểm yếu", "điểm mạnh", "tại sao", "vì sao", "làm sao", "thế nào", "như thế nào", "ra sao", "đi chơi", "về quê", "máy tính", "điện thoại", "laptop", "xe máy", "vừa rồi", "ít đau",
    )

    private val lexicon = Lexicon(SINGLE + EXPRESSIONS)

    /** Whether the word at [at] is on the list, on its own or inside a longer expression around it. */
    fun allows(words: List<Word>, at: Int): Boolean = lexicon.allows(words, at)

    fun insideExpression(words: List<Word>, at: Int): Boolean = lexicon.insideExpression(words, at)

    /** Every spelling this list can produce, with and without marks. */
    val spellings: Set<String> by lazy {
        (SINGLE + EXPRESSIONS).flatMap { it.split(' ') }.flatMap { listOf(it, Words(it).items.first().folded) }.toSet()
    }
}
