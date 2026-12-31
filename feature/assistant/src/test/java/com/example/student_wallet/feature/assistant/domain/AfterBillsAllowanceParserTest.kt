package com.example.student_wallet.feature.assistant.domain

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AfterBillsAllowanceParserTest {

    @Test
    fun recognizesExplicitAfterBillsAndRentQuestionsAcrossAllTenLocales() {
        val positiveByLocale = mapOf(
            "vi" to listOf(
                "Hôm nay mình còn được tiêu bao nhiêu sau tiền trọ?",
                "Mức chi an toàn hôm nay sau các khoản định kỳ",
                "Sau khi trừ tiền nhà, mỗi ngày mình còn được tiêu bao nhiêu?",
                "Hôm nay có thể chi bao nhiêu sau hóa đơn định kỳ?",
            ),
            "en" to listOf(
                "How much can I spend today after rent?",
                "What's my daily allowance after recurring bills?",
                "Safe to spend today after bills",
                "How much is available per day after fixed expenses?",
            ),
            "ja" to listOf(
                "家賃を差し引くと今日はいくら使えますか？",
                "固定費を引いた1日あたりの予算はいくらですか？",
                "定期支出を除くと今日使える金額は？",
            ),
            "ko" to listOf(
                "월세 빼고 오늘 얼마 쓸 수 있어?",
                "정기 지출 제외하면 하루 예산이 얼마야?",
                "고정비 빼고 일일 한도 얼마야?",
            ),
            "zh-CN" to listOf(
                "扣掉房租今天还能花多少？",
                "扣除定期账单后每天能花多少？",
                "减去固定支出后的今日预算是多少？",
            ),
            "th" to listOf(
                "หักค่าเช่าแล้ววันนี้ใช้ได้เท่าไหร่",
                "งบรายวันหลังหักค่าใช้จ่ายประจำเท่าไหร่",
                "หลังหักบิลประจำวันนี้เหลือใช้เท่าไหร่",
            ),
            "fr" to listOf(
                "Combien puis-je dépenser aujourd'hui après le loyer ?",
                "Quel est mon budget quotidien après les factures récurrentes ?",
                "Combien reste à dépenser aujourd'hui après les charges fixes ?",
            ),
            "de" to listOf(
                "Wie viel kann ich heute nach der Miete ausgeben?",
                "Was ist mein Tagesbudget nach wiederkehrenden Rechnungen?",
                "Wie viel darf ich heute nach Fixkosten ausgeben?",
            ),
            "es" to listOf(
                "¿Cuánto puedo gastar hoy después del alquiler?",
                "¿Cuál es mi presupuesto diario después de las facturas recurrentes?",
                "¿Cuánto me queda para gastar hoy tras los gastos fijos?",
            ),
            "pt" to listOf(
                "Quanto posso gastar hoje depois do aluguel?",
                "Qual é o meu orçamento diário após contas recorrentes?",
                "Quanto sobra para gastar hoje depois das despesas fixas?",
            ),
        )

        for ((locale, queries) in positiveByLocale) {
            for (query in queries) {
                assertTrue("Expected [$locale] to match: $query", AfterBillsAllowanceParser.isAfterBillsAllowanceQuestion(query))
            }
        }
    }

    @Test
    fun rejectsPlainAllowancePastSpendingRecurringListsEntriesAndOtherPeriods() {
        val negatives = listOf(
            // Plain daily allowance across all 10 locales (must keep existing behavior)
            "Hôm nay mình còn được tiêu bao nhiêu?",
            "Mức chi an toàn hôm nay",
            "How much can I spend today?",
            "What is my daily allowance?",
            "今日はいくら使えますか？",
            "오늘 얼마 쓸 수 있어?",
            "今天还能花多少？",
            "วันนี้ใช้ได้เท่าไหร่",
            "Combien puis-je dépenser aujourd'hui ?",
            "Wie viel kann ich heute ausgeben?",
            "¿Cuánto puedo gastar hoy?",
            "Quanto posso gastar hoje?",
            // Past spending questions
            "Hôm nay tiêu bao nhiêu?",
            "Hôm nay tiêu bao nhiêu tiền trọ?",
            "How much did I spend on rent today?",
            "Combien ai-je dépensé en loyer aujourd'hui ?",
            "Wie viel habe ich heute für Miete ausgegeben?",
            "今日は家賃にいくら使った？",
            "오늘 월세 얼마 썼어?",
            "今天房租花了多少？",
            "วันนี้จ่ายค่าเช่าไปเท่าไหร่",
            // Recurring list / category monthly allowance (not today's after-bills allowance)
            "Khoản chi định kỳ",
            "Tiền trọ tháng này còn bao nhiêu?",
            "Recurring bills",
            // Expense entries containing amounts
            "Trả tiền trọ 3tr hôm nay",
            "Paid rent $500 today",
            "家賃50000円払った",
            // Non-today periods
            "Hôm qua sau tiền trọ còn được tiêu bao nhiêu?",
            "How much could I spend yesterday after rent?",
            "How much can I spend next month after rent?",
            "Tháng trước sau tiền trọ còn được tiêu bao nhiêu?",
            "明日は家賃を差し引くと使えますか？",
            "내일 월세 빼고 얼마 쓸 수 있어?",
            "明天扣掉房租能花多少？",
        )

        for (query in negatives) {
            assertFalse("Expected negative query NOT to match: $query", AfterBillsAllowanceParser.isAfterBillsAllowanceQuestion(query))
        }
    }
}
