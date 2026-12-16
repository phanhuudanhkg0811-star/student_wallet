package com.example.student_wallet.feature.scanner.receipt

import com.example.student_wallet.feature.scanner.common.form.TransactionDrafts

/** A value on the receipt that may be an amount of money. */
internal data class MoneyValue(
    val amount: Long,
    /** Printed with thousands separators or followed by a currency. */
    val looksLikeMoney: Boolean,
)

internal object ReceiptTotalFinder {

    private const val MIN_AMOUNT = 1_000L

    private val moneyPattern = Regex(
        """(?<!\d)(?<!\d[.,/:\-])""" +
            """(\d{1,3}(?:(?:\. ?|, ?)\d{3})+(?:[.,]\d{1,2})?""" +
            """|\d{1,3}(?: \d{3})+(?:[.,]\d{1,2})?""" +
            """|\d{4,9}(?:[.,]\d{1,2})?)""" +
            """(?!\d)(?![.,/:\-]\d)(?! ?%)""" +
            """( ?(?:vnđ|vnd|đồng|đ|₫|d)(?!\p{L}))?""",
        RegexOption.IGNORE_CASE,
    )
    private val decimals = Regex("""[.,]\d{1,2}$""")
    private val phoneNumber = Regex("""(?<![\d.,])(?<!\d )(?:\+84|0)(?:[ .\-]?\d){8,10}(?!\d)""")
    private val serviceNumber = Regex("""(?<![\d.,])1[89]00[ .]?\d{4}(?!\d)""")

    /** Zeros are often recognised as the letter O inside grouped numbers. */
    private val misreadGroup = Regex("""(?<![\p{L}\d])\d[\dOo]{0,2}(?:[.,][\dOo]{3})+""")
    private val currencyWords = Regex(
        """(?<!\p{L})(?:vnđ|vnd|đồng|đ|₫|d)(?!\p{L})""",
        RegexOption.IGNORE_CASE,
    )

    private enum class Label(val rank: Int) {
        /** The amount the customer has to pay. */
        PAYABLE(3),
        TOTAL(2),

        /** Also used as a column title and on single items. */
        LINE_AMOUNT(1),
        NONE(0),

        /** Money that is certainly not the total. */
        REJECTED(-1),
    }

    private val changeLabels = listOf("tra lai", "thoi lai", "tien thoi", "tien thua", "hoan lai")
    private val payableLabels = listOf(
        "tong thanh toan", "tien thanh toan", "can thanh toan", "phai thanh toan",
        "grand total", "amount due", "total due",
    )
    private val payableExactLabels = listOf("phai tra", "can tra")
    private val totalLabels = listOf(
        "tong cong", "tong tien", "tong so tien", "thanh toan", "total", "tong bill", "tong don",
    )
    private val afterAdjustmentLabels = listOf(
        "sau giam", "sau chiet khau", "sau ck", "sau thue", "sau khuyen mai",
    )
    private val rejectedLabels = listOf(
        // Cash handed over
        "khach dua", "tien khach", "khach tra", "khach thanh toan", "da tra", "tien nhan",
        "da nhan", "nhan cua khach", "tien mat", "cash", "change", "tendered",
        // Discounts and loyalty points
        "giam gia", "giam", "chiet khau", "khuyen mai", "uu dai", "tiet kiem", "discount",
        "voucher", "coupon", "diem",
        // Subtotals
        "tam tinh", "tam tong", "sub total", "subtotal", "tien hang", "truoc thue", "chua thue",
        "truoc giam",
        // Phone, tax, invoice and account numbers
        "dien thoai", "dt", "sdt", "tel", "hotline", "phone", "fax", "mst", "ma so thue",
        "so hd", "ma hd", "so hoa don", "ma hoa don", "hoa don so", "so phieu", "ma gd",
        "ma giao dich", "so tai khoan", "stk", "ma kh", "invoice no", "receipt no", "order no",
    )
    private val taxLabels = listOf("vat", "thue", "gtgt", "tax")
    private val taxIncludedLabels = listOf("gom", "bao gom", "incl", "included", "including")
    private val tableHeaderLabels = listOf("don gia", "so luong", "ten hang", "mat hang", "dvt")
    private val paymentMethodLabels = listOf("phuong thuc", "hinh thuc")

    /** Rows that only matter when no labelled total exists. */
    private val addressLabels = listOf("dia chi", "d c", "duong", "phuong")

    private class ScannedRow(
        val key: ReceiptLabelKey,
        val values: List<MoneyValue>,
        val label: Label,
        val isAmountOnly: Boolean,
    )

    data class Match(val amount: Long, val row: Int, val estimated: Boolean = false)

    fun find(rows: List<ReceiptRow>): Match? {
        val scanned = rows.map(::scan)
        return labelledTotal(scanned) ?: largestValue(scanned)
    }

    fun moneyValues(text: String): List<MoneyValue> {
        val cleaned = clean(text)
        return moneyPattern.findAll(cleaned).mapNotNull { match ->
            val token = match.groupValues[1]
            val before = cleaned.getOrNull(match.range.first - 1)
            if (token.startsWith('0') || before == '-' || before == '−') return@mapNotNull null
            val whole = token.replace(decimals, "")
            val amount = whole.filter { it.isDigit() }.toLongOrNull() ?: return@mapNotNull null
            if (amount !in MIN_AMOUNT..TransactionDrafts.MAX_AMOUNT) return@mapNotNull null
            val grouped = whole.any { !it.isDigit() }
            val hasCurrency = match.groupValues[2].isNotEmpty()
            val partOfCode = before != null && (before.isLetter() || before == '#')
            if (partOfCode && !grouped && !hasCurrency) return@mapNotNull null
            MoneyValue(amount, looksLikeMoney = grouped || hasCurrency)
        }.toList()
    }

    private fun clean(text: String): String {
        val repaired = misreadGroup.replace(text) { it.value.replace('O', '0').replace('o', '0') }
        return ReceiptDateParser.removeDates(repaired)
            .replace(phoneNumber, " ")
            .replace(serviceNumber, " ")
    }

    private fun scan(row: ReceiptRow): ScannedRow {
        val key = ReceiptLabelKey(row.text)
        val values = moneyValues(row.text)
        val leftover = moneyPattern.replace(clean(row.text), " ").replace(currencyWords, " ")
        return ScannedRow(
            key = key,
            values = values,
            label = classify(key, hasMoney = values.isNotEmpty()),
            isAmountOnly = values.isNotEmpty() && leftover.none { it.isLetter() },
        )
    }

    private fun classify(key: ReceiptLabelKey, hasMoney: Boolean): Label = when {
        key.hasAny(changeLabels) -> Label.REJECTED
        key.hasAnyRoughly(payableLabels) || key.hasAny(payableExactLabels) -> Label.PAYABLE
        key.hasAny(afterAdjustmentLabels) && key.hasAnyRoughly(totalLabels) -> Label.PAYABLE
        !hasMoney && key.hasAny(tableHeaderLabels + paymentMethodLabels) -> Label.NONE
        key.hasAny(rejectedLabels) -> Label.REJECTED
        key.hasAny(taxLabels) && !key.hasAny(taxIncludedLabels) -> Label.REJECTED
        key.hasAnyRoughly(totalLabels) || isBareTotal(key) -> Label.TOTAL
        key.hasRoughly("thanh tien") -> Label.LINE_AMOUNT
        else -> Label.NONE
    }

    /** A row such as "Cộng: 45.000". */
    private fun isBareTotal(key: ReceiptLabelKey): Boolean {
        val words = key.words.filter { word -> word.all { it.isLetter() } && word !in setOf("d", "vnd") }
        return words == listOf("tong") || words == listOf("cong")
    }

    private fun labelledTotal(rows: List<ScannedRow>): Match? {
        val candidates = rows.indices.mapNotNull { index ->
            val row = rows[index]
            if (row.label.rank <= 0) return@mapNotNull null
            val source = if (row.values.isNotEmpty()) index else index + 1
            val printed = rows.getOrNull(source) ?: return@mapNotNull null
            if (source != index && !printed.isAmountOnly) return@mapNotNull null
            printed.values.lastOrNull()?.let { row.label to Match(it.amount, source, estimated = row.label == Label.LINE_AMOUNT) }
        }
        val best = candidates.maxOfOrNull { it.first.rank } ?: return null
        val strongest = candidates.filter { it.first.rank == best }
        return if (best == Label.LINE_AMOUNT.rank) {
            strongest.maxBy { it.second.amount }.second
        } else {
            // Later totals already include the adjustments printed above them.
            strongest.last().second
        }
    }

    private fun largestValue(rows: List<ScannedRow>): Match? {
        val usable = rows.flatMapIndexed { index, row ->
            val above = rows.getOrNull(index - 1)
            val rejected = row.isAmountOnly && above?.label == Label.REJECTED && above.values.isEmpty()
            if (row.label == Label.REJECTED || row.key.hasAny(addressLabels) || rejected) emptyList()
            else row.values.map { it to index }
        }
        val best = usable.filter { it.first.looksLikeMoney }.maxByOrNull { it.first.amount }
            ?: usable.filter { it.first.amount % 100 == 0L }.maxByOrNull { it.first.amount }
        return best?.let { Match(it.first.amount, it.second, estimated = true) }
    }
}
