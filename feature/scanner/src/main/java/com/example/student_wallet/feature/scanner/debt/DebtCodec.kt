package com.example.student_wallet.feature.scanner.debt

import com.example.student_wallet.core.domain.payment.PaymentCodes
import com.example.student_wallet.core.domain.payment.VietQrBuilder

/** Requests read from storage, plus the raw records that could not be understood. */
data class DecodedRequests(
    val requests: List<RepaymentRequest>,
    val unreadable: List<String>,
)

/**
 * Plain text format: one record per line, fields separated by '|', the first field being the
 * format version. Separators and line breaks inside values are escaped with a backslash.
 */
object DebtCodec {

    private const val VERSION = "1"
    private const val CODE_VERSION = "3"
    private const val SERVER_VERSION = "4"
    private const val LINKED_VERSION = "2"
    private const val ASKED_VERSION = "5"
    private const val GROUP_VERSION = "6"
    private const val FIELD_SEPARATOR = '|'
    private const val RECORD_SEPARATOR = '\n'
    private const val ESCAPE = '\\'
    private const val ACCOUNT_FIELD_COUNT = 4
    private const val REQUEST_FIELD_COUNT = 11

    fun encodeAccount(account: ReceivingAccount): String = encodeRecord(
        listOf(VERSION, account.bankBin, account.accountNumber, account.holderName),
    )

    fun decodeAccount(text: String): ReceivingAccount? {
        val fields = decodeRecord(text, ACCOUNT_FIELD_COUNT) ?: return null
        return accountOf(bankBin = fields[1], accountNumber = fields[2], holderName = fields[3])
    }

    /** [unreadable] records are written back untouched so that saving never destroys them. */
    fun encodeRequests(
        requests: List<RepaymentRequest>,
        unreadable: List<String> = emptyList(),
    ): String = (requests.map(::encodeRequest) + unreadable)
        .joinToString(RECORD_SEPARATOR.toString())

    fun decodeRequests(text: String): DecodedRequests {
        val requests = LinkedHashMap<String, RepaymentRequest>()
        val unreadable = mutableListOf<String>()
        text.split(RECORD_SEPARATOR)
            .filter { it.isNotEmpty() }
            .forEach { record ->
                val request = decodeRequest(record)
                if (request == null || request.id in requests) {
                    unreadable += record
                } else {
                    requests[request.id] = request
                }
            }
        return DecodedRequests(requests.values.toList(), unreadable)
    }

    private fun encodeRequest(request: RepaymentRequest): String = encodeRecord(
        listOf(
            when {
                request.isGrouped -> GROUP_VERSION
                request.askedAtEpochMillis != null && request.paymentCode != null -> ASKED_VERSION
                request.serverVersion != null -> SERVER_VERSION
                request.paymentCode != null -> CODE_VERSION
                request.walletTransactionId != null -> LINKED_VERSION
                else -> VERSION
            },
            request.id,
            request.debtorName,
            request.amount.toString(),
            request.content,
            request.account.bankBin,
            request.account.accountNumber,
            request.account.holderName,
            request.createdAtEpochMillis.toString(),
            request.paidAtEpochMillis?.toString().orEmpty(),
            request.receiptPath.orEmpty(),
        ) + if (request.isGrouped) {
            listOf(
                request.walletTransactionId?.toString().orEmpty(),
                request.paymentCode.orEmpty(),
                request.recordInWallet.toString(),
                request.notificationId.orEmpty(),
                request.serverVersion?.toString().orEmpty(),
                request.askedAtEpochMillis?.toString().orEmpty(),
                request.askedVia.orEmpty(),
                request.groupId.orEmpty(),
                request.changed.toString(),
                request.byCash.toString(),
            )
        } else if (request.paymentCode != null) {
            listOfNotNull(
                request.walletTransactionId?.toString().orEmpty(),
                request.paymentCode,
                request.recordInWallet.toString(),
                request.notificationId.orEmpty(),
                request.serverVersion?.toString() ?: "".takeIf { request.askedAtEpochMillis != null },
                request.askedAtEpochMillis?.toString(),
                request.askedVia.orEmpty().takeIf { request.askedAtEpochMillis != null },
            )
        } else listOfNotNull(request.walletTransactionId?.toString()),
    )

    /** Only these need the newest format. Every other record is written as before. */
    private val RepaymentRequest.isGrouped get() = paymentCode != null && (groupId != null || changed || byCash)

    private fun decodeRequest(record: String): RepaymentRequest? {
        val grouped = record.startsWith("$GROUP_VERSION$FIELD_SEPARATOR")
        val linked = record.startsWith("$LINKED_VERSION$FIELD_SEPARATOR")
        val asked = record.startsWith("$ASKED_VERSION$FIELD_SEPARATOR")
        val served = record.startsWith("$SERVER_VERSION$FIELD_SEPARATOR")
        val coded = grouped || asked || served || record.startsWith("$CODE_VERSION$FIELD_SEPARATOR")
        val fields = when {
            grouped -> decodeRecord(record, REQUEST_FIELD_COUNT + 10, GROUP_VERSION)
            asked -> decodeRecord(record, REQUEST_FIELD_COUNT + 7, ASKED_VERSION)
            served -> decodeRecord(record, REQUEST_FIELD_COUNT + 5, SERVER_VERSION)
            coded -> decodeRecord(record, REQUEST_FIELD_COUNT + 4, CODE_VERSION)
            linked -> decodeRecord(record, REQUEST_FIELD_COUNT + 1, LINKED_VERSION)
            else -> decodeRecord(record, REQUEST_FIELD_COUNT)
        } ?: return null
        val id = fields[1].takeIf { it.isNotBlank() } ?: return null
        val amount = fields[3].toLongOrNull()
            ?.takeIf { it in 1..VietQrBuilder.MAX_AMOUNT }
            ?: return null
        val account = accountOf(
            bankBin = fields[5],
            accountNumber = fields[6],
            holderName = fields[7],
        ) ?: return null
        val createdAt = fields[8].toLongOrNull() ?: return null
        val paidAt = if (fields[9].isEmpty()) null else fields[9].toLongOrNull() ?: return null
        val code = if (coded) fields[12].takeIf(PaymentCodes::valid) ?: return null else null
        val recordInWallet = if (coded) fields[13].toBooleanStrictOrNull() ?: return null else true
        val notificationId = if (coded) fields[14].ifBlank { null } else null
        val serverVersion = if (served || ((asked || grouped) && fields[15].isNotEmpty())) {
            fields[15].toIntOrNull()?.takeIf { it > 0 } ?: return null
        } else null
        val askedAt = if (asked || (grouped && fields[16].isNotEmpty())) fields[16].toLongOrNull() ?: return null else null
        val changed = if (grouped) fields[19].toBooleanStrictOrNull() ?: return null else false
        val byCash = if (grouped) fields[20].toBooleanStrictOrNull() ?: return null else false
        if ((notificationId != null || serverVersion != null) && paidAt == null) return null
        val transactionId = if (linked || (coded && fields[11].isNotEmpty())) {
            if (paidAt == null) return null
            fields[11].toLongOrNull()?.takeIf { it > 0 } ?: return null
        } else null
        return RepaymentRequest(
            id = id,
            debtorName = fields[2],
            amount = amount,
            content = fields[4],
            account = account,
            createdAtEpochMillis = createdAt,
            paidAtEpochMillis = paidAt,
            receiptPath = fields[10].ifEmpty { null },
            walletTransactionId = transactionId,
            paymentCode = code,
            recordInWallet = recordInWallet,
            notificationId = notificationId,
            serverVersion = serverVersion,
            askedAtEpochMillis = askedAt,
            askedVia = if (asked || grouped) fields[17].ifEmpty { null } else null,
            groupId = if (grouped) fields[18].ifEmpty { null } else null,
            changed = changed,
            byCash = byCash,
        )
    }

    private fun accountOf(
        bankBin: String,
        accountNumber: String,
        holderName: String,
    ): ReceivingAccount? {
        val valid = VietQrBuilder.isValidBankBin(bankBin) &&
            VietQrBuilder.isValidAccountNumber(accountNumber)
        return if (valid) ReceivingAccount(bankBin, accountNumber, holderName) else null
    }

    private fun encodeRecord(fields: List<String>): String =
        fields.joinToString(FIELD_SEPARATOR.toString(), transform = ::escape)

    private fun decodeRecord(record: String, fieldCount: Int, version: String = VERSION): List<String>? {
        val raw = record.split(FIELD_SEPARATOR)
        if (raw.size != fieldCount || raw.first() != version) return null
        return raw.map { unescape(it) ?: return null }
    }

    private fun escape(value: String): String = buildString {
        value.forEach { char ->
            when (char) {
                ESCAPE -> append(ESCAPE).append(ESCAPE)
                FIELD_SEPARATOR -> append(ESCAPE).append('p')
                '\n' -> append(ESCAPE).append('n')
                '\r' -> append(ESCAPE).append('r')
                else -> append(char)
            }
        }
    }

    private fun unescape(value: String): String? {
        val result = StringBuilder(value.length)
        var index = 0
        while (index < value.length) {
            val char = value[index]
            if (char != ESCAPE) {
                result.append(char)
                index++
                continue
            }
            val decoded = when (value.getOrNull(index + 1)) {
                ESCAPE -> ESCAPE
                'p' -> FIELD_SEPARATOR
                'n' -> '\n'
                'r' -> '\r'
                else -> return null
            }
            result.append(decoded)
            index += 2
        }
        return result.toString()
    }
}
