package com.example.student_wallet.feature.assistant.domain

import com.example.student_wallet.feature.assistant.data.rules.FoldedText
import com.example.student_wallet.feature.assistant.data.rules.VietnameseAmountParser
import java.text.Normalizer
import java.util.Locale

/**
 * On-device recognizer for explicit "today's daily allowance after recurring bills/rent" questions
 * across all 10 supported display languages (`vi`, `en`, `ja`, `ko`, `zh-CN`, `th`, `fr`, `de`,
 * `es`, `pt`).
 *
 * Ordinary daily allowance questions (without an explicit recurring-bill/rent mention), past
 * spending lookups, recurring bill lists, category budgets, non-today periods, and expense entries
 * with amounts MUST return `false` so existing flows remain unchanged.
 */
internal object AfterBillsAllowanceParser {

    fun isAfterBillsAllowanceQuestion(raw: String): Boolean {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return false
        if (VietnameseAmountParser.findAllAmounts(trimmed).isNotEmpty()) return false
        if (FOREIGN_AMOUNT.containsMatchIn(trimmed)) return false

        // Keep NFC for non-Latin scripts (NFKC decomposes Thai SARA AM 'ำ' into 'ํ'+'า').
        val normalized = Normalizer.normalize(trimmed, Normalizer.Form.NFC)
            .lowercase(Locale.ROOT)
            .replace(WHITESPACE, " ")
        val folded = FoldedText.fold(Normalizer.normalize(trimmed, Normalizer.Form.NFKC).lowercase(Locale.ROOT))
            .replace('\'', ' ')
            .replace('’', ' ')
            .replace('-', ' ')
            .replace(WHITESPACE, " ")
            .trim()

        if (NON_TODAY_PERIOD_LATIN.containsMatchIn(folded) || NON_TODAY_PERIOD_NATIVE.containsMatchIn(normalized)) {
            return false
        }

        return matchesVietnamese(folded) ||
            matchesEnglish(folded) ||
            matchesFrench(folded) ||
            matchesGerman(folded) ||
            matchesSpanish(folded) ||
            matchesPortuguese(folded) ||
            matchesJapanese(normalized) ||
            matchesKorean(normalized) ||
            matchesChinese(normalized) ||
            matchesThai(normalized)
    }

    private fun matchesVietnamese(s: String): Boolean {
        if (!VI_BILLS.containsMatchIn(s)) return false
        if (!VI_ALLOWANCE.containsMatchIn(s)) return false
        if (!VI_TODAY_OR_DAILY.containsMatchIn(s)) return false
        if (VI_PAST_ONLY.containsMatchIn(s) && !VI_CAN_SPEND_STRICT.containsMatchIn(s)) return false
        return VI_AFTER_OR_RESERVE.containsMatchIn(s) || VI_CAN_SPEND_STRICT.containsMatchIn(s)
    }

    private fun matchesEnglish(s: String): Boolean {
        if (!EN_BILLS.containsMatchIn(s)) return false
        if (!EN_ALLOWANCE.containsMatchIn(s)) return false
        if (!EN_TODAY_OR_DAILY.containsMatchIn(s)) return false
        if (EN_PAST_ONLY.containsMatchIn(s) && !EN_CAN_SPEND_STRICT.containsMatchIn(s)) return false
        return EN_AFTER_OR_RESERVE.containsMatchIn(s) || EN_ALLOWANCE_STRICT.containsMatchIn(s)
    }

    private fun matchesFrench(s: String): Boolean {
        if (!FR_BILLS.containsMatchIn(s)) return false
        if (!FR_ALLOWANCE.containsMatchIn(s)) return false
        if (!FR_TODAY_OR_DAILY.containsMatchIn(s)) return false
        if (FR_PAST_ONLY.containsMatchIn(s) && !FR_CAN_SPEND_STRICT.containsMatchIn(s)) return false
        return FR_AFTER_OR_RESERVE.containsMatchIn(s) || FR_ALLOWANCE_STRICT.containsMatchIn(s)
    }

    private fun matchesGerman(s: String): Boolean {
        if (!DE_BILLS.containsMatchIn(s)) return false
        if (!DE_ALLOWANCE.containsMatchIn(s)) return false
        if (!DE_TODAY_OR_DAILY.containsMatchIn(s)) return false
        if (DE_PAST_ONLY.containsMatchIn(s) && !DE_CAN_SPEND_STRICT.containsMatchIn(s)) return false
        return DE_AFTER_OR_RESERVE.containsMatchIn(s) || DE_ALLOWANCE_STRICT.containsMatchIn(s)
    }

    private fun matchesSpanish(s: String): Boolean {
        if (!ES_BILLS.containsMatchIn(s)) return false
        if (!ES_ALLOWANCE.containsMatchIn(s)) return false
        if (!ES_TODAY_OR_DAILY.containsMatchIn(s)) return false
        if (ES_PAST_ONLY.containsMatchIn(s) && !ES_CAN_SPEND_STRICT.containsMatchIn(s)) return false
        return ES_AFTER_OR_RESERVE.containsMatchIn(s) || ES_ALLOWANCE_STRICT.containsMatchIn(s)
    }

    private fun matchesPortuguese(s: String): Boolean {
        if (!PT_BILLS.containsMatchIn(s)) return false
        if (!PT_ALLOWANCE.containsMatchIn(s)) return false
        if (!PT_TODAY_OR_DAILY.containsMatchIn(s)) return false
        if (PT_PAST_ONLY.containsMatchIn(s) && !PT_CAN_SPEND_STRICT.containsMatchIn(s)) return false
        return PT_AFTER_OR_RESERVE.containsMatchIn(s) || PT_ALLOWANCE_STRICT.containsMatchIn(s)
    }

    private fun matchesJapanese(s: String): Boolean {
        if (!JA_BILLS.containsMatchIn(s)) return false
        if (!JA_ALLOWANCE.containsMatchIn(s)) return false
        if (!JA_TODAY_OR_DAILY.containsMatchIn(s)) return false
        if (JA_PAST_ONLY.containsMatchIn(s) && !JA_CAN_SPEND_STRICT.containsMatchIn(s)) return false
        return true
    }

    private fun matchesKorean(s: String): Boolean {
        if (!KO_BILLS.containsMatchIn(s)) return false
        if (!KO_ALLOWANCE.containsMatchIn(s)) return false
        if (!KO_TODAY_OR_DAILY.containsMatchIn(s)) return false
        if (KO_PAST_ONLY.containsMatchIn(s) && !KO_CAN_SPEND_STRICT.containsMatchIn(s)) return false
        return true
    }

    private fun matchesChinese(s: String): Boolean {
        if (!ZH_BILLS.containsMatchIn(s)) return false
        if (!ZH_ALLOWANCE.containsMatchIn(s)) return false
        if (!ZH_TODAY_OR_DAILY.containsMatchIn(s)) return false
        if (ZH_PAST_ONLY.containsMatchIn(s) && !ZH_CAN_SPEND_STRICT.containsMatchIn(s)) return false
        return true
    }

    private fun matchesThai(s: String): Boolean {
        if (!TH_BILLS.containsMatchIn(s)) return false
        if (!TH_ALLOWANCE.containsMatchIn(s)) return false
        if (!TH_TODAY_OR_DAILY.containsMatchIn(s)) return false
        if (TH_PAST_ONLY.containsMatchIn(s) && !TH_CAN_SPEND_STRICT.containsMatchIn(s)) return false
        return true
    }

    private val WHITESPACE = Regex("""\s+""")

    // Monetary amounts in non-Vietnamese currencies or plain numeric amounts that indicate logging/hypothetical spend.
    private val FOREIGN_AMOUNT = Regex(
        """(?i)(?:[$€£¥₩฿₫]\s*\d|\d[\d.,]*\s*(?:usd|eur|jpy|krw|cny|thb|baht|yen|won|euros?|dollars?|reais|pesos?|円|원|元|块|บาท))""",
    )

    private val NON_TODAY_PERIOD_LATIN = Regex(
        """\b(?:hom qua|ngay mai|thang truoc|thang sau|thang toi|tuan truoc|tuan sau|nam ngoai|nam truoc|yesterday|tomorrow|last month|next month|last week|next week|hier|demain|mois dernier|mois prochain|semaine derniere|gestern|morgen|letzten monat|naechsten monat|nachsten monat|letzte woche|ayer|manana|mes pasado|proximo mes|semana pasada|ontem|amanha|mes passado|proximo mes|semana passada)\b""",
    )
    private val NON_TODAY_PERIOD_NATIVE = Regex(
        """昨日|きのう|明日|あした|先月|来月|先週|来週|어제|내일|지난달|다음달|지난주|다음주|昨天|明天|上个月|下个月|上周|下周|เมื่อวาน|พรุ่งนี้|เดือนที่แล้ว|เดือนหน้า|สัปดาห์ที่แล้ว|สัปดาห์หน้า""",
    )

    // --- Vietnamese (folded) ---
    private val VI_BILLS = Regex(
        """\b(?:tien tro|tien nha|tien phong|thue nha|thue phong|khoan dinh ky|cac khoan dinh ky|chi dinh ky|hoa don dinh ky|hoa don co dinh|chi phi co dinh|khoan co dinh|tien dinh ky|hoa don|tien dien nuoc|dien nuoc)\b""",
    )
    private val VI_ALLOWANCE = Regex(
        """\b(?:(?:con )?duoc (?:tieu|chi|xai)|co the (?:tieu|chi|xai)|(?:tieu|chi|xai) duoc|nen (?:tieu|chi|xai)|muc chi(?: an toan)?|chi an toan|an toan moi ngay|han muc|ngan sach|con bao nhieu|con lai bao nhieu)\b""",
    )
    private val VI_CAN_SPEND_STRICT = Regex(
        """\b(?:(?:con )?duoc (?:tieu|chi|xai)|co the (?:tieu|chi|xai)|(?:tieu|chi|xai) duoc|muc chi an toan|chi an toan|an toan moi ngay|moi ngay (?:nen|duoc|con duoc|co the) (?:chi|tieu|xai))\b""",
    )
    private val VI_TODAY_OR_DAILY = Regex("""\b(?:hom nay|bua nay|hnay|moi ngay|hang ngay|ngay hom nay|trong ngay)\b""")
    private val VI_AFTER_OR_RESERVE = Regex("""\b(?:sau|sau khi|tru|tru di|da tru|bo ra|danh ra|de danh|tinh ca|tinh luon|ke ca|chua tinh)\b""")
    private val VI_PAST_ONLY = Regex("""\b(?:da chi|da tieu|het bao nhieu|chi bao nhieu|tieu bao nhieu)\b""")

    // --- English ---
    private val EN_BILLS = Regex(
        """\b(?:recurring bills?|recurring expenses?|recurring payments?|recurring commitments?|recurring|rent|fixed bills?|fixed expenses?|fixed costs?|upcoming bills?|unposted bills?|monthly bills?|bills?|commitments?)\b""",
    )
    private val EN_ALLOWANCE = Regex(
        """\b(?:daily allowance|safe to spend|daily budget|spendable|allowance|can i spend|could i spend|left to spend|available to spend|available per day|spend today|spend per day|budget today|budget per day|afford)\b""",
    )
    private val EN_ALLOWANCE_STRICT = Regex("""\b(?:daily allowance|safe to spend|daily budget|available per day|spendable)\b""")
    private val EN_CAN_SPEND_STRICT = Regex("""\b(?:daily allowance|safe to spend|daily budget|can i spend|could i spend|left to spend|available to spend|available per day|afford)\b""")
    private val EN_TODAY_OR_DAILY = Regex("""\b(?:today|daily|per day|a day|each day)\b""")
    private val EN_AFTER_OR_RESERVE = Regex("""\b(?:after|minus|excluding|accounting for|setting aside|reserving|with|including)\b""")
    private val EN_PAST_ONLY = Regex("""\b(?:did i spend|have i spent|spent on|paid for)\b""")

    // --- French (folded) ---
    private val FR_BILLS = Regex(
        """\b(?:loyer|factures? recurrentes?|depenses? recurrentes?|frais fixes?|charges? fixes?|charges?|factures?|paiements? recurrents?|abonnements?)\b""",
    )
    private val FR_ALLOWANCE = Regex(
        """\b(?:puis je depenser|je peux depenser|peut on depenser|combien depenser|budget journalier|budget quotidien|budget par jour|budget d aujourd hui|budget aujourd hui|allocation quotidienne|disponible par jour|disponible aujourd hui|reste a depenser|marge par jour|depenser aujourd hui|depenser par jour)\b""",
    )
    private val FR_ALLOWANCE_STRICT = Regex("""\b(?:budget journalier|budget quotidien|budget par jour|allocation quotidienne|disponible par jour|marge par jour)\b""")
    private val FR_CAN_SPEND_STRICT = Regex("""\b(?:puis je depenser|je peux depenser|peut on depenser|budget journalier|budget quotidien|disponible par jour|reste a depenser)\b""")
    private val FR_TODAY_OR_DAILY = Regex("""\b(?:aujourd hui|par jour|journalier|quotidien|quotidienne|chaque jour)\b""")
    private val FR_AFTER_OR_RESERVE = Regex("""\b(?:apres|moins|hors|en deduisant|en mettant de cote|en tenant compte|avec)\b""")
    private val FR_PAST_ONLY = Regex("""\b(?:ai je depense|ai depense|j ai depense)\b""")

    // --- German (folded) ---
    private val DE_BILLS = Regex(
        """\b(?:miete|wiederkehrenden? rechnungen?|wiederkehrenden? ausgaben?|wiederkehrenden? kosten|fixkosten|festen? ausgaben?|rechnungen?|dauerauftrae?ge?)\b""",
    )
    private val DE_ALLOWANCE = Regex(
        """\b(?:kann ich\b.*\bausgeben|darf ich\b.*\bausgeben|wie ?viel\b.*\bausgeben|tagesbudget|tae?gliches budget|budget pro tag|budget heute|pro tag ausgeben|heute ausgeben|verfue?gbar pro tag|verfue?gbar heute|ue?brig\b.*\bausgeben|tageslimit)\b""",
    )
    private val DE_ALLOWANCE_STRICT = Regex("""\b(?:tagesbudget|tae?gliches budget|budget pro tag|verfue?gbar pro tag|tageslimit)\b""")
    private val DE_CAN_SPEND_STRICT = Regex("""\b(?:kann ich\b.*\bausgeben|darf ich\b.*\bausgeben|tagesbudget|tae?gliches budget|budget pro tag|verfue?gbar pro tag|tageslimit)\b""")
    private val DE_TODAY_OR_DAILY = Regex("""\b(?:heute|pro tag|am tag|tae?glich|tae?gliches|tagesbudget|tageslimit|jeden tag)\b""")
    private val DE_AFTER_OR_RESERVE = Regex("""\b(?:nach|abzue?glich|minus|ohne|mit|fuer|fur)\b""")
    private val DE_PAST_ONLY = Regex("""\b(?:habe ich\b.*\bausgegeben|ausgegeben)\b""")

    // --- Spanish (folded) ---
    private val ES_BILLS = Regex(
        """\b(?:alquiler|renta|facturas? recurrentes?|gastos? recurrentes?|gastos? fijos?|pagos? recurrentes?|facturas? fijas?|facturas?|cuentas? fijas?|cuentas? recurrentes?)\b""",
    )
    private val ES_ALLOWANCE = Regex(
        """\b(?:puedo gastar|cuanto gastar|presupuesto diario|presupuesto de hoy|presupuesto hoy|presupuesto por dia|disponible por dia|disponible hoy|margen diario|me queda para gastar|gastar hoy|gastar al dia|gastar por dia|limite diario)\b""",
    )
    private val ES_ALLOWANCE_STRICT = Regex("""\b(?:presupuesto diario|presupuesto por dia|disponible por dia|margen diario|limite diario)\b""")
    private val ES_CAN_SPEND_STRICT = Regex("""\b(?:puedo gastar|presupuesto diario|disponible por dia|me queda para gastar|limite diario)\b""")
    private val ES_TODAY_OR_DAILY = Regex("""\b(?:hoy|diario|diaria|por dia|al dia|cada dia)\b""")
    private val ES_AFTER_OR_RESERVE = Regex("""\b(?:despues|tras|menos|descontando|reservando|apartando|sin contar|con)\b""")
    private val ES_PAST_ONLY = Regex("""\b(?:gaste|he gastado)\b""")

    // --- Portuguese (folded) ---
    private val PT_BILLS = Regex(
        """\b(?:aluguel|renda|contas? recorrentes?|despesas? recorrentes?|gastos? recorrentes?|despesas? fixas?|gastos? fixos?|contas? fixas?|pagamentos? recorrentes?|contas?)\b""",
    )
    private val PT_ALLOWANCE = Regex(
        """\b(?:posso gastar|quanto gastar|orcamento diario|orcamento de hoje|orcamento hoje|orcamento por dia|disponivel por dia|disponivel hoje|margem diaria|sobra para gastar|gastar hoje|gastar por dia|limite diario)\b""",
    )
    private val PT_ALLOWANCE_STRICT = Regex("""\b(?:orcamento diario|orcamento por dia|disponivel por dia|margem diaria|limite diario)\b""")
    private val PT_CAN_SPEND_STRICT = Regex("""\b(?:posso gastar|orcamento diario|disponivel por dia|sobra para gastar|limite diario)\b""")
    private val PT_TODAY_OR_DAILY = Regex("""\b(?:hoje|diario|diaria|por dia|ao dia|cada dia)\b""")
    private val PT_AFTER_OR_RESERVE = Regex("""\b(?:depois|apos|menos|descontando|reservando|separando|com)\b""")
    private val PT_PAST_ONLY = Regex("""\b(?:gastei|tenho gasto)\b""")

    // --- Japanese ---
    private val JA_BILLS = Regex("""家賃|やちん|固定費|定期支出|定期支払|定期的な支払|毎月の支払|毎月の請求|請求|光熱費|サブスク""")
    private val JA_ALLOWANCE = Regex("""いくら使え|いくらつかえ|使える|つかえる|使ってもいい|使っていい|1日あたり|一日あたり|1日の予算|一日の予算|今日の予算|残りの予算|安全に使え|1日いくら|一日いくら""")
    private val JA_CAN_SPEND_STRICT = Regex("""使える|つかえる|使ってもいい|使っていい|1日あたり|一日あたり|1日の予算|一日の予算|今日の予算|安全に使え""")
    private val JA_TODAY_OR_DAILY = Regex("""今日|きょう|本日|1日|一日|毎日""")
    private val JA_PAST_ONLY = Regex("""いくら使った|いくら払った|使った""")

    // --- Korean ---
    private val KO_BILLS = Regex("""월세|집세|방세|고정비|고정\s*지출|정기\s*지출|정기\s*결제|정기\s*청구|공과금|청구서|매달\s*내는""")
    private val KO_ALLOWANCE = Regex("""얼마나?\s*쓸\s*수|쓸\s*수\s*있|사용할\s*수|지출할\s*수|하루\s*예산|일일\s*예산|오늘\s*예산|하루에\s*얼마|남은\s*예산|안전\s*지출|일일\s*한도|하루\s*한도""")
    private val KO_CAN_SPEND_STRICT = Regex("""쓸\s*수\s*있|사용할\s*수|지출할\s*수|하루\s*예산|일일\s*예산|오늘\s*예산|일일\s*한도|하루\s*한도""")
    private val KO_TODAY_OR_DAILY = Regex("""오늘|하루|일일|매일""")
    private val KO_PAST_ONLY = Regex("""얼마\s*썼|지출했|냈어""")

    // --- Chinese Simplified ---
    private val ZH_BILLS = Regex("""房租|租金|固定支出|固定开销|固定费用|定期账单|定期支出|周期账单|周期支出|每月账单|账单|水电费""")
    private val ZH_ALLOWANCE = Regex("""还能花|可以花|能花多少|能用多少|可用额度|每日额度|每天能花|每天可以花|今天能花|今天可以花|今日预算|每日预算|安全支出|每天预算|剩多少可以花|每天可用""")
    private val ZH_CAN_SPEND_STRICT = Regex("""还能花|可以花|能花多少|能用多少|可用额度|每日额度|今日预算|每日预算|每天预算|每天可用""")
    private val ZH_TODAY_OR_DAILY = Regex("""今天|今日|每天|每日|一天""")
    private val ZH_PAST_ONLY = Regex("""花了多少|已经花了|支出多少""")

    // --- Thai ---
    private val TH_BILLS = Regex("""ค่าเช่า|ค่าห้อง|ค่าหอ|บิลประจำ|ค่าใช้จ่ายประจำ|รายจ่ายประจำ|บิลรายเดือน|รายการประจำ|ค่าน้ำค่าไฟ|ค่าสาธารณูปโภค""")
    private val TH_ALLOWANCE = Regex("""ใช้ได้เท่า|ใช้ได้กี่|ใช้เงินได้|งบวันนี้|งบรายวัน|งบต่อวัน|ใช้จ่ายต่อวัน|ใช้ต่อวันได้|เหลือใช้|วงเงินรายวัน|วงเงินวันนี้""")
    private val TH_CAN_SPEND_STRICT = Regex("""ใช้ได้|เหลือใช้|งบวันนี้|งบรายวัน|งบต่อวัน|วงเงินรายวัน|วงเงินวันนี้""")
    private val TH_TODAY_OR_DAILY = Regex("""วันนี้|ต่อวัน|รายวัน|แต่ละวัน""")
    private val TH_PAST_ONLY = Regex("""ใช้ไปเท่า|จ่ายไปเท่า""")
}
