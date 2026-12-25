package com.example.student_wallet.feature.assistant.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AdviceTextTest {
    private fun ok(text: String, signal: Signal = Signal.ANY) = AdviceText.accepts(Tip(signal, text))

    @Test fun ordinaryAdviceIsShown() {
        for (text in listOf("Trước khi mua món không gấp, bạn thử để qua một đêm rồi quyết định.", "Bạn thử ghi lại ngay sau khi trả tiền, vài hôm là quen tay.", "Nếu hay quên, bạn đặt lời nhắc mỗi tối để ghi sổ nhé.",
            "Để khỏi phải vay cuối tháng, bạn thử tách riêng tiền ăn từ đầu.", "Khi thấy sắp hết tiền, bạn hoãn những món chưa gấp lại một tuần.")) assertTrue(text, ok(text))
        assertTrue(ok("Tiền {group} đang tăng {change}. Bạn thử đặt một mức cho mỗi tuần xem sao.", Signal.FLEXIBLE_GROUP_UP))
        assertTrue(ok("Bạn đang còn dư {left}, thử tách một phần sang tiết kiệm trước.", Signal.MONEY_LEFT))
        assertTrue(ok("Khoản này khó đổi ngay, bạn thử nới thời hạn mục tiêu ra.", Signal.ESSENTIAL_GROUP_UP))
    }

    @Test fun madeUpFiguresAreNot() {
        for (text in listOf("Bạn thử bớt 200.000 đ mỗi tuần xem sao nhé.", "Bạn thử để dành hai trăm nghìn mỗi tuần nhé.", "Bạn nên dành một nửa thu nhập cho tiết kiệm.", "Cố giữ trong ba tháng là thành thói quen thôi.",
            "Bớt mười phần trăm tiền ăn là ổn rồi đó bạn.", "Chi tiêu gấp đôi thì phải xem lại thôi bạn ơi.")) assertFalse(text, ok(text))
    }

    @Test fun claimsNeedASignalThatProvesThem() {
        assertFalse("nothing shows this", ok("Bạn đang chi vượt thu nhập nên cần giảm lại."))
        assertFalse("the signal is about a group", ok("Bạn đang thiếu tiền nên thử ghi chép đều hơn.", Signal.FLEXIBLE_GROUP_UP))
        assertFalse(ok("Thu nhập của bạn đang giảm, thử tiết chế lại nhé.", Signal.MONEY_LEFT))
        assertTrue(ok("Tiền vào đang giảm thì mục tiêu cũng nên nhẹ lại một chút.", Signal.INCOME_DOWN))
        assertFalse(ok("Thu nhập ổn định như vậy thì bạn cứ thoải mái nhé."))
    }

    @Test fun riskyRudeOrPretendingSentencesAreNot() {
        for (text in listOf("Bạn thử đầu tư cổ phiếu để tiền sinh lời nhé.", "Kẹt quá thì bạn vay tạm bạn bè rồi trả sau.", "Mua vé số thử vận may cũng là một cách đó bạn.", "Bạn tiêu hoang quá, phải sửa ngay đi.", "Đừng lười nữa, ghi chép đều đặn vào nhé.",
            "Mình đã lưu khoản này vào sổ cho bạn rồi nhé.", "Bạn gửi mã OTP cho mình để kiểm tra nhé.", "Bạn đăng nhập tài khoản ngân hàng ở đây nhé.", "Xem thêm tại https://example.org nhé bạn.", "Xem thêm ở tietkiem.com nhé bạn ơi.",
            "<b>Bạn thử ghi chép đều nhé</b>", "Bạn thử `rm -rf` xem sao nhé bạn", "You should cook at home more often this month.", "Ừ", "Bạn thử ghi chép đều nhé. ".repeat(12))) assertFalse(text, ok(text))
        for (signal in listOf(Signal.ESSENTIAL_GROUP_UP, Signal.ESSENTIAL_GROUP_LEADS)) assertFalse(ok("Bạn thử cắt bớt khoản này xem sao nhé.", signal))
    }

    @Test fun placeholdersMustHaveAValueForThatSignal() {
        assertFalse("unknown", ok("Bạn còn {balance} trong ví, thử để dành nhé.", Signal.MONEY_LEFT))
        assertFalse("not a figure of this signal", ok("Tiền {group} đang nhiều, thử bớt nhé bạn.", Signal.MONEY_LEFT))
        assertFalse(ok("Bạn thử để riêng {left} cho cuối tháng nhé."))
        assertFalse("nested or broken", ok("Bạn thử để riêng {{left}} cho cuối tháng nhé.", Signal.MONEY_LEFT))
        assertEquals("Tiền ăn uống tăng 400.000 đ.", AdviceText.fill("tiền {group} tăng {change}.", mapOf("group" to "ăn uống", "change" to "400.000 đ")))
        assertNull(AdviceText.fill("tiền {group} tăng {change}.", mapOf("group" to "ăn uống")))
    }

    @Test fun adviceAboutOneCategoryIsNotUsedForAnother() {
        assertFalse(AdviceText.fits("Bạn thử nấu ăn ở nhà vài bữa nhé.", "Đi chợ / Mua sắm", emptyList()))
        assertTrue(AdviceText.fits("Bạn thử nấu ăn ở nhà vài bữa nhé.", "Ăn uống", emptyList()))
        assertTrue(AdviceText.fits("Bạn thử nấu ăn ở nhà vài bữa nhé.", null, listOf("Ăn uống")))
        assertFalse("rent is not something to cut", AdviceText.fits("Bạn thử giảm tiền trọ xuống nhé.", null, emptyList()))
    }
}
