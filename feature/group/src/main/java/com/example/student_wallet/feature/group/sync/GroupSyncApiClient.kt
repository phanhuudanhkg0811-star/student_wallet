package com.example.student_wallet.feature.group.sync

import com.example.student_wallet.core.account.AccountAuthApiClient
import com.example.student_wallet.core.account.AccountSessionStore
import com.example.student_wallet.core.network.WalletHttpClient
import com.example.student_wallet.core.network.WalletHttpException
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

class GroupSyncApiException(
    val statusCode: Int,
    override val message: String,
    val code: String? = null,
) : IOException(message) {
    val isHistoryRevisionChanged: Boolean
        get() = statusCode == 409 && code == HISTORY_REVISION_CHANGED_CODE

    companion object {
        const val HISTORY_REVISION_CHANGED_CODE = "HISTORY_REVISION_CHANGED"
    }
}

/**
 * Lightweight zero-dependency REST client for Linked Groups, Hybrid Offline Guest members,
 * 2-way VietQR settlements, and optional Offline Gmail receipts.
 */
class GroupSyncApiClient(
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val allowCleartext: Boolean = false,
) {

    private val httpClient = WalletHttpClient(allowCleartext = allowCleartext)

    suspend fun listGroups(
        serverUrl: String,
        token: String,
    ): List<LinkedGroupSummary> = withContext(ioDispatcher) {
        val obj = requestJson(serverUrl, "GET", "/api/groups", token = token)
        val arr = obj.optJSONArray("groups") ?: JSONArray()
        List(arr.length()) { index -> parseGroupSummary(arr.getJSONObject(index)) }
    }

    suspend fun createGroup(
        serverUrl: String,
        token: String,
        name: String,
        groupType: String = "GENERAL",
        description: String = "",
    ): LinkedGroupDetail = withContext(ioDispatcher) {
        val body = JSONObject().apply {
            put("name", name.trim())
            put("groupType", groupType)
            put("description", description.trim())
        }
        val obj = requestJson(serverUrl, "POST", withHistoryPaged("/api/groups"), token = token, body = body)
        parseGroupDetail(obj)
    }

    suspend fun joinGroup(
        serverUrl: String,
        token: String,
        inviteCodeOrQr: String,
    ): LinkedGroupDetail = withContext(ioDispatcher) {
        val body = JSONObject().apply {
            put("inviteCode", parseInviteCode(inviteCodeOrQr))
        }
        val obj = requestJson(serverUrl, "POST", withHistoryPaged("/api/groups/join"), token = token, body = body)
        parseGroupDetail(obj)
    }

    suspend fun addGuestMember(
        serverUrl: String,
        token: String,
        groupId: Long,
        displayName: String,
        contactEmail: String = "",
    ): LinkedGroupDetail = withContext(ioDispatcher) {
        val body = JSONObject().apply {
            put("displayName", displayName.trim())
            put("contactEmail", contactEmail.trim())
        }
        val obj = requestJson(
            serverUrl,
            "POST",
            withHistoryPaged("/api/groups/$groupId/guests"),
            token = token,
            body = body,
        )
        parseGroupDetail(obj)
    }

    suspend fun getGroupDetail(
        serverUrl: String,
        token: String,
        groupId: Long,
    ): LinkedGroupDetail = withContext(ioDispatcher) {
        val obj = requestJson(serverUrl, "GET", withHistoryPaged("/api/groups/$groupId"), token = token)
        parseGroupDetail(obj)
    }

    suspend fun getGroupDetailPage(
        serverUrl: String,
        token: String,
        groupId: Long,
        collection: LinkedHistoryCollection,
        cursor: String,
        revision: String,
    ): LinkedGroupDetail = withContext(ioDispatcher) {
        val encodedCursor = URLEncoder.encode(cursor, StandardCharsets.UTF_8.name())
        val encodedRevision = URLEncoder.encode(revision, StandardCharsets.UTF_8.name())
        val path = "/api/groups/$groupId?history=paged&collection=${collection.wireName}" +
            "&cursor=$encodedCursor&revision=$encodedRevision"
        val obj = requestJsonWithCode(serverUrl, "GET", path, token = token)
        val detail = parseGroupDetail(obj)
        requireNotNull(detail.historyPaging) { "Missing historyPaging metadata for paged history request" }
        detail
    }

    suspend fun addExpense(
        serverUrl: String,
        token: String,
        groupId: Long,
        title: String,
        totalAmount: Long,
        payerUserId: Long? = null,
        participantUserIds: List<Long> = emptyList(),
        note: String = "",
        clientMutationId: String? = null,
    ): LinkedGroupDetail = withContext(ioDispatcher) {
        val body = JSONObject().apply {
            put("title", title.trim())
            put("totalAmount", totalAmount)
            put("splitMode", "EQUAL")
            if (payerUserId != null) put("payerUserId", payerUserId)
            if (participantUserIds.isNotEmpty()) {
                put("participantUserIds", JSONArray(participantUserIds))
            }
            put("note", note.trim())
            if (!clientMutationId.isNullOrBlank()) put("clientMutationId", clientMutationId.trim())
        }
        val obj = requestJson(
            serverUrl,
            "POST",
            withHistoryPaged("/api/groups/$groupId/expenses"),
            token = token,
            body = body,
        )
        parseGroupDetail(obj)
    }

    suspend fun sendPaymentReminder(
        serverUrl: String,
        token: String,
        groupId: Long,
        toUserId: Long,
        amount: Long,
        message: String = "",
    ): PushNoticeResult = withContext(ioDispatcher) {
        val body = JSONObject().apply {
            put("toUserId", toUserId)
            put("amount", amount)
            if (message.isNotBlank()) put("message", message.trim())
        }
        val obj = requestJson(
            serverUrl,
            "POST",
            "/api/groups/$groupId/remind",
            token = token,
            body = body,
        )
        parsePushNotice(obj.optJSONObject("pushNotice") ?: JSONObject())
    }

    suspend fun submitSettlement(
        serverUrl: String,
        token: String,
        groupId: Long,
        toUserId: Long,
        amount: Long,
        transferMemo: String,
        transactionRef: String,
        note: String,
        proofImageBase64: String,
        clientMutationId: String? = null,
    ): SettlementSubmitResponse = withContext(ioDispatcher) {
        val body = JSONObject().apply {
            put("toUserId", toUserId)
            put("amount", amount)
            put("transferMemo", transferMemo.trim())
            put("transactionRef", transactionRef.trim())
            put("note", note.trim())
            put("proofImageBase64", proofImageBase64)
            if (!clientMutationId.isNullOrBlank()) put("clientMutationId", clientMutationId.trim())
        }
        val obj = requestJson(
            serverUrl,
            "POST",
            withHistoryPaged("/api/groups/$groupId/settlements"),
            token = token,
            body = body,
        )
        SettlementSubmitResponse(
            settlementId = obj.getLong("settlementId"),
            verificationHash = obj.optString("verificationHash"),
            pushNotice = obj.optJSONObject("pushNotice")?.let(::parsePushNotice),
            detail = parseGroupDetail(obj.getJSONObject("detail")),
        )
    }

    suspend fun confirmOfflineMemberSettlement(
        serverUrl: String,
        token: String,
        groupId: Long,
        fromUserId: Long,
        toUserId: Long,
        amount: Long,
        transferMemo: String,
        transactionRef: String,
        note: String,
        proofImageBase64: String,
        notifyEmail: String,
        clientMutationId: String? = null,
    ): OfflineConfirmSettlementResponse = withContext(ioDispatcher) {
        val body = JSONObject().apply {
            put("fromUserId", fromUserId)
            put("toUserId", toUserId)
            put("amount", amount)
            put("transferMemo", transferMemo.trim())
            put("transactionRef", transactionRef.trim())
            put("note", note.trim())
            put("proofImageBase64", proofImageBase64)
            put("notifyEmail", notifyEmail.trim())
            if (!clientMutationId.isNullOrBlank()) put("clientMutationId", clientMutationId.trim())
        }
        val obj = requestJson(
            serverUrl,
            "POST",
            withHistoryPaged("/api/groups/$groupId/settlements/offline-confirm"),
            token = token,
            body = body,
        )
        OfflineConfirmSettlementResponse(
            settlementId = obj.getLong("settlementId"),
            verificationHash = obj.optString("verificationHash"),
            emailNotice = obj.optJSONObject("emailNotice")?.let { parseEmailNotice(it, obj.optString("verificationHash")) },
            pushNotice = obj.optJSONObject("pushNotice")?.let(::parsePushNotice),
            detail = parseGroupDetail(obj.getJSONObject("detail")),
        )
    }

    suspend fun confirmSettlement(
        serverUrl: String,
        token: String,
        groupId: Long,
        settlementId: Long,
    ): LinkedGroupDetail = withContext(ioDispatcher) {
        val obj = requestJson(
            serverUrl,
            "POST",
            withHistoryPaged("/api/groups/$groupId/settlements/$settlementId/confirm"),
            token = token,
            body = JSONObject(),
        )
        parseGroupDetail(obj.getJSONObject("detail"))
    }

    suspend fun rejectSettlement(
        serverUrl: String,
        token: String,
        groupId: Long,
        settlementId: Long,
        reason: String,
    ): LinkedGroupDetail = withContext(ioDispatcher) {
        val body = JSONObject().apply { put("reason", reason.trim()) }
        val obj = requestJson(
            serverUrl,
            "POST",
            withHistoryPaged("/api/groups/$groupId/settlements/$settlementId/reject"),
            token = token,
            body = body,
        )
        parseGroupDetail(obj.getJSONObject("detail"))
    }

    suspend fun getSettlementProof(
        serverUrl: String,
        token: String,
        groupId: Long,
        settlementId: Long,
    ): LinkedSettlementProof = withContext(ioDispatcher) {
        val obj = requestJson(
            serverUrl,
            "GET",
            "/api/groups/$groupId/settlements/$settlementId/proof",
            token = token,
        )
        LinkedSettlementProof(
            id = obj.getLong("id"),
            amount = obj.getLong("amount"),
            transferMemo = obj.optString("transferMemo"),
            transactionRef = obj.optString("transactionRef"),
            note = obj.optString("note"),
            proofImageBase64 = obj.optString("proofImageBase64"),
            status = LinkedSettlementStatus.parse(obj.optString("status")),
            submittedAt = obj.optLong("submittedAt"),
            confirmedAt = if (obj.isNull("confirmedAt")) null else obj.optLong("confirmedAt"),
            rejectedAt = if (obj.isNull("rejectedAt")) null else obj.optLong("rejectedAt"),
            rejectReason = obj.optString("rejectReason"),
            verificationHash = obj.optString("verificationHash"),
        )
    }

    suspend fun sendOfflineSettlementEmail(
        serverUrl: String,
        token: String,
        recipientEmail: String,
        groupName: String,
        fromName: String,
        toName: String,
        amount: Long,
        currency: String,
        note: String,
    ): EmailNoticeResult = withContext(ioDispatcher) {
        val body = JSONObject().apply {
            put("recipientEmail", recipientEmail.trim())
            put("groupName", groupName)
            put("fromName", fromName)
            put("toName", toName)
            put("amount", amount)
            put("currency", currency)
            put("note", note)
        }
        val obj = requestJson(
            serverUrl = serverUrl,
            method = "POST",
            path = "/api/notifications/settlement-email",
            token = token,
            body = body,
        )
        val notice = obj.getJSONObject("emailNotice")
        parseEmailNotice(notice, obj.optString("verificationHash"))
    }

    private fun requestJson(
        serverUrl: String,
        method: String,
        path: String,
        token: String? = null,
        body: JSONObject? = null,
    ): JSONObject = try {
        httpClient.requestJson(serverUrl, method, path, token, body)
    } catch (e: WalletHttpException) {
        throw GroupSyncApiException(e.statusCode, e.message ?: "Server error")
    }

    /**
     * Same hardening as [WalletHttpClient] (no redirects, 8 MiB response cap), while preserving
     * the server JSON error `code` field needed to detect `HISTORY_REVISION_CHANGED` on HTTP 409.
     */
    private fun requestJsonWithCode(
        serverUrl: String,
        method: String,
        path: String,
        token: String? = null,
    ): JSONObject {
        val base = try {
            AccountSessionStore.requireAllowedServerUrl(serverUrl, allowCleartext)
        } catch (e: IllegalArgumentException) {
            throw GroupSyncApiException(0, e.message ?: "HTTPS required")
        }
        val connection = (URL("$base$path").openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = WalletHttpClient.DEFAULT_CONNECT_TIMEOUT_MS
            readTimeout = WalletHttpClient.DEFAULT_READ_TIMEOUT_MS
            instanceFollowRedirects = false
            useCaches = false
            setRequestProperty("Accept", "application/json")
            if (!token.isNullOrBlank()) {
                setRequestProperty("Authorization", "Bearer $token")
            }
        }
        try {
            val code = connection.responseCode
            if (code in 300..399) {
                throw GroupSyncApiException(code, "Unexpected redirect ($code)")
            }
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val raw = stream?.use { readBoundedUtf8(it, code) }.orEmpty()
            val json = runCatching { JSONObject(raw) }.getOrNull()
            if (code !in 200..299) {
                val msg = json?.optString("error")?.takeIf { it.isNotBlank() }
                    ?: "Server error ($code)"
                val errorCode = json?.optString("code")?.takeIf { it.isNotBlank() }
                throw GroupSyncApiException(code, msg, code = errorCode)
            }
            return json ?: JSONObject()
        } finally {
            connection.disconnect()
        }
    }

    private fun readBoundedUtf8(stream: InputStream, statusCode: Int): String {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        var total = 0
        while (true) {
            val read = stream.read(buffer)
            if (read == -1) break
            total += read
            if (total > WalletHttpClient.DEFAULT_MAX_RESPONSE_BYTES) {
                throw GroupSyncApiException(statusCode, "Response too large")
            }
            out.write(buffer, 0, read)
        }
        return String(out.toByteArray(), Charsets.UTF_8)
    }

    companion object {
        private const val MAX_HISTORY_PAGE_SIZE = 50L
        private val inviteUriRegex = Regex("""[?&]code=([A-Za-z0-9-]+)""", RegexOption.IGNORE_CASE)

        private fun withHistoryPaged(path: String): String =
            if (path.contains('?')) "$path&history=paged" else "$path?history=paged"

        fun parseInviteCode(raw: String): String {
            val trimmed = raw.trim()
            val extracted = inviteUriRegex.find(trimmed)?.groupValues?.getOrNull(1) ?: trimmed
            return extracted.uppercase()
        }

        internal fun parsePushNotice(obj: JSONObject): PushNoticeResult = PushNoticeResult(
            status = obj.optString("status"),
            targetedUsers = obj.optInt("targetedUsers"),
            deliveredTokens = obj.optInt("deliveredTokens"),
            detail = obj.optString("detail"),
        )

        internal fun parseGroupSummary(obj: JSONObject): LinkedGroupSummary = LinkedGroupSummary(
            id = obj.getLong("id"),
            name = obj.getString("name"),
            groupType = obj.optString("groupType", "GENERAL"),
            description = obj.optString("description"),
            inviteCode = obj.getString("inviteCode"),
            inviteQrPayload = obj.optString("inviteQrPayload", "studentwallet://join?code=${obj.getString("inviteCode")}"),
            totalSpend = obj.optLong("totalSpend"),
            currentUserNetBalance = obj.optLong("currentUserNetBalance"),
            memberCount = obj.optInt("memberCount"),
            expenseCount = obj.optInt("expenseCount"),
            pendingConfirmationsForMe = obj.optInt("pendingConfirmationsForMe"),
            suggestedTransferCount = obj.optInt("suggestedTransferCount"),
            confirmedSettlementTotal = if (obj.has("confirmedSettlementTotal") && !obj.isNull("confirmedSettlementTotal")) {
                obj.getLong("confirmedSettlementTotal")
            } else {
                null
            },
        )

        internal fun parseGroupDetail(obj: JSONObject): LinkedGroupDetail {
            val gObj = obj.getJSONObject("group")
            val membersArr = obj.optJSONArray("members") ?: JSONArray()
            val members = List(membersArr.length()) { i ->
                val m = membersArr.getJSONObject(i)
                LinkedGroupMember(
                    userId = m.getLong("userId"),
                    email = m.optString("email"),
                    displayName = m.getString("displayName"),
                    role = m.optString("role", "MEMBER"),
                    isCurrentUser = m.optBoolean("isCurrentUser"),
                    netBalance = m.optLong("netBalance"),
                    bankProfile = AccountAuthApiClient.parseBankProfile(m.optJSONObject("bankProfile")),
                    isGuest = m.optBoolean("isGuest"),
                    contactEmail = m.optString("contactEmail"),
                )
            }
            val expensesArr = obj.optJSONArray("expenses") ?: JSONArray()
            val expenses = List(expensesArr.length()) { i ->
                val e = expensesArr.getJSONObject(i)
                val splitsArr = e.optJSONArray("splits") ?: JSONArray()
                val splits = List(splitsArr.length()) { j ->
                    val s = splitsArr.getJSONObject(j)
                    LinkedExpenseSplit(
                        userId = s.getLong("userId"),
                        displayName = s.optString("displayName"),
                        shareAmount = s.getLong("shareAmount"),
                    )
                }
                LinkedExpense(
                    id = e.getLong("id"),
                    title = e.getString("title"),
                    payerUserId = e.getLong("payerUserId"),
                    payerName = e.optString("payerName"),
                    totalAmount = e.getLong("totalAmount"),
                    splitMode = e.optString("splitMode", "EQUAL"),
                    note = e.optString("note"),
                    createdAt = e.optLong("createdAt"),
                    splits = splits,
                )
            }
            val transfersArr = obj.optJSONArray("suggestedTransfers") ?: JSONArray()
            val transfers = List(transfersArr.length()) { i ->
                val t = transfersArr.getJSONObject(i)
                LinkedTransferSuggestion(
                    fromUserId = t.getLong("fromUserId"),
                    fromDisplayName = t.getString("fromDisplayName"),
                    toUserId = t.getLong("toUserId"),
                    toDisplayName = t.getString("toDisplayName"),
                    amount = t.getLong("amount"),
                    suggestedMemo = t.optString("suggestedMemo"),
                    recipientBankProfile = AccountAuthApiClient.parseBankProfile(t.optJSONObject("recipientBankProfile")),
                    isCurrentUserDebtor = t.optBoolean("isCurrentUserDebtor"),
                    isCurrentUserCreditor = t.optBoolean("isCurrentUserCreditor"),
                    fromIsGuest = t.optBoolean("fromIsGuest"),
                    toIsGuest = t.optBoolean("toIsGuest"),
                    guestContactEmail = t.optString("guestContactEmail"),
                    hasPendingSettlement = t.optBoolean("hasPendingSettlement", false),
                )
            }
            val settlementsArr = obj.optJSONArray("settlements") ?: JSONArray()
            val settlements = List(settlementsArr.length()) { i ->
                parseSettlement(settlementsArr.getJSONObject(i))
            }
            val historyPaging = if (obj.has("historyPaging") && !obj.isNull("historyPaging")) {
                val pagingObj = obj.optJSONObject("historyPaging")
                    ?: throw IllegalArgumentException("Invalid historyPaging object")
                parseValidatedHistoryPaging(pagingObj)
            } else {
                null
            }
            val pendingSettlementsForMe = if (historyPaging != null) {
                require(obj.has("pendingSettlementsForMe") && !obj.isNull("pendingSettlementsForMe")) {
                    "Missing pendingSettlementsForMe for paged history response"
                }
                val pendingArr = obj.optJSONArray("pendingSettlementsForMe")
                    ?: throw IllegalArgumentException("Invalid pendingSettlementsForMe array")
                List(pendingArr.length()) { i ->
                    parseSettlement(pendingArr.getJSONObject(i))
                }
            } else {
                val explicitPending = obj.optJSONArray("pendingSettlementsForMe")
                if (explicitPending != null) {
                    List(explicitPending.length()) { i ->
                        parseSettlement(explicitPending.getJSONObject(i))
                    }
                } else {
                    settlements.filter {
                        it.canConfirm && it.status == LinkedSettlementStatus.PENDING_CONFIRMATION
                    }
                }
            }
            val expenseCount = if (historyPaging != null) {
                val rawCount = parseRequiredNonNegativeLong(gObj, "expenseCount")
                require(rawCount <= Int.MAX_VALUE.toLong()) { "expenseCount overflow: $rawCount" }
                rawCount.toInt()
            } else {
                expenses.size
            }
            val confirmedSettlementTotal = if (historyPaging != null) {
                parseRequiredNonNegativeLong(gObj, "confirmedSettlementTotal")
            } else {
                null
            }
            val auditArr = obj.optJSONArray("auditLogs") ?: JSONArray()
            val auditLogs = List(auditArr.length()) { i ->
                val a = auditArr.getJSONObject(i)
                LinkedAuditItem(
                    id = a.getLong("id"),
                    eventType = a.optString("eventType"),
                    actorName = a.optString("actorName"),
                    summary = a.optString("summary"),
                    verificationHash = a.optString("verificationHash"),
                    createdAt = a.optLong("createdAt"),
                )
            }
            val summary = LinkedGroupSummary(
                id = gObj.getLong("id"),
                name = gObj.getString("name"),
                groupType = gObj.optString("groupType", "GENERAL"),
                description = gObj.optString("description"),
                inviteCode = gObj.getString("inviteCode"),
                inviteQrPayload = gObj.optString("inviteQrPayload"),
                totalSpend = gObj.optLong("totalSpend"),
                currentUserNetBalance = gObj.optLong("currentUserNetBalance"),
                memberCount = members.size,
                expenseCount = expenseCount,
                pendingConfirmationsForMe = gObj.optInt("pendingConfirmationsForMe"),
                suggestedTransferCount = transfers.size,
                confirmedSettlementTotal = confirmedSettlementTotal,
            )
            return LinkedGroupDetail(
                group = summary,
                members = members,
                expenses = expenses,
                suggestedTransfers = transfers,
                settlements = settlements,
                auditLogs = auditLogs,
                pendingSettlementsForMe = pendingSettlementsForMe,
                historyPaging = historyPaging,
            )
        }

        private fun parseSettlement(s: JSONObject): LinkedSettlement = LinkedSettlement(
            id = s.getLong("id"),
            fromUserId = s.getLong("fromUserId"),
            fromDisplayName = s.optString("fromDisplayName"),
            toUserId = s.getLong("toUserId"),
            toDisplayName = s.optString("toDisplayName"),
            amount = s.getLong("amount"),
            transferMemo = s.optString("transferMemo"),
            transactionRef = s.optString("transactionRef"),
            note = s.optString("note"),
            hasProofImage = s.optBoolean("hasProofImage"),
            status = LinkedSettlementStatus.parse(s.optString("status")),
            submittedAt = s.optLong("submittedAt"),
            confirmedAt = if (s.isNull("confirmedAt")) null else s.optLong("confirmedAt"),
            rejectedAt = if (s.isNull("rejectedAt")) null else s.optLong("rejectedAt"),
            rejectReason = s.optString("rejectReason"),
            verificationHash = s.optString("verificationHash"),
            notifyEmail = s.optString("notifyEmail"),
            canConfirm = s.optBoolean("canConfirm"),
        )

        private fun parseValidatedHistoryPaging(pagingObj: JSONObject): LinkedHistoryPaging {
            require(pagingObj.has("mode") && !pagingObj.isNull("mode")) { "Missing historyPaging.mode" }
            val mode = pagingObj.get("mode")
            require(mode == "paged") { "Unsupported historyPaging.mode: $mode" }

            require(pagingObj.has("revision") && !pagingObj.isNull("revision")) { "Missing historyPaging.revision" }
            val revision = pagingObj.get("revision")
            require(revision is String && revision.isNotBlank()) { "Invalid historyPaging.revision" }

            val pageSizeLong = parseRequiredNonNegativeLong(pagingObj, "pageSize")
            require(pageSizeLong in 1L..MAX_HISTORY_PAGE_SIZE) { "Invalid historyPaging.pageSize: $pageSizeLong" }

            return LinkedHistoryPaging(
                revision = revision,
                pageSize = pageSizeLong.toInt(),
                expensesNextCursor = parseRequiredCursor(pagingObj, "expensesNextCursor"),
                settlementsNextCursor = parseRequiredCursor(pagingObj, "settlementsNextCursor"),
                pendingForMeNextCursor = parseRequiredCursor(pagingObj, "pendingForMeNextCursor"),
            )
        }

        private fun parseRequiredNonNegativeLong(obj: JSONObject, key: String): Long {
            require(obj.has(key) && !obj.isNull(key)) { "Missing required paged field: $key" }
            val value = when (val raw = obj.get(key)) {
                is Int -> raw.toLong()
                is Long -> raw
                else -> throw IllegalArgumentException("Invalid integer field: $key")
            }
            require(value >= 0L) { "Negative value for field: $key" }
            return value
        }

        private fun parseRequiredCursor(obj: JSONObject, key: String): String? {
            require(obj.has(key)) { "Missing required cursor field: $key" }
            if (obj.isNull(key)) return null
            val raw = obj.get(key)
            require(raw is String && raw.isNotBlank()) { "Invalid cursor field: $key" }
            return raw
        }

        private fun parseEmailNotice(obj: JSONObject, hash: String = ""): EmailNoticeResult =
            EmailNoticeResult(
                status = obj.optString("status"),
                recipient = obj.optString("recipient"),
                detail = obj.optString("detail"),
                verificationHash = hash,
            )
    }
}
