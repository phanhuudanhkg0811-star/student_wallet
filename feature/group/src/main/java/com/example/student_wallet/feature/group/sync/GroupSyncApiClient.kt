package com.example.student_wallet.feature.group.sync

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

class GroupSyncApiException(
    val statusCode: Int,
    override val message: String,
) : IOException(message)

/**
 * Lightweight zero-dependency REST client for the Student Wallet Node.js Linked Groups server.
 */
class GroupSyncApiClient(
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {

    suspend fun checkHealth(serverUrl: String): Boolean = withContext(ioDispatcher) {
        val obj = requestJson(serverUrl, "GET", "/health")
        obj.optString("status") == "ok"
    }

    suspend fun getAuthConfig(serverUrl: String): ServerAuthConfig = withContext(ioDispatcher) {
        val obj = requestJson(serverUrl, "GET", "/api/auth/config")
        parseAuthConfig(obj)
    }

    suspend fun loginWithGoogle(
        serverUrl: String,
        idToken: String,
    ): AuthResponse = withContext(ioDispatcher) {
        val body = JSONObject().apply {
            put("idToken", idToken.trim())
        }
        val obj = requestJson(serverUrl, "POST", "/api/auth/google", body = body)
        AuthResponse(
            token = obj.getString("token"),
            user = parseUser(obj.getJSONObject("user")),
        )
    }

    suspend fun registerPushToken(
        serverUrl: String,
        token: String,
        fcmToken: String,
        deviceLabel: String = "",
    ) = withContext(ioDispatcher) {
        val body = JSONObject().apply {
            put("fcmToken", fcmToken.trim())
            put("platform", "android")
            put("deviceLabel", deviceLabel.trim())
        }
        requestJson(serverUrl, "POST", "/api/auth/me/push-token", token = token, body = body)
    }

    suspend fun unregisterPushToken(
        serverUrl: String,
        token: String,
        fcmToken: String,
    ) = withContext(ioDispatcher) {
        val body = JSONObject().apply {
            put("fcmToken", fcmToken.trim())
        }
        requestJson(serverUrl, "DELETE", "/api/auth/me/push-token", token = token, body = body)
    }

    suspend fun register(
        serverUrl: String,
        email: String,
        password: String,
        displayName: String,
        bankProfile: BankProfile = BankProfile(),
    ): AuthResponse = withContext(ioDispatcher) {
        val body = JSONObject().apply {
            put("email", email.trim())
            put("password", password)
            put("displayName", displayName.trim())
            put("bankBin", bankProfile.bankBin.trim())
            put("bankName", bankProfile.bankName.trim())
            put("accountNumber", bankProfile.accountNumber.trim())
            put("accountName", bankProfile.accountName.trim())
        }
        val obj = requestJson(serverUrl, "POST", "/api/auth/register", body = body)
        AuthResponse(
            token = obj.getString("token"),
            user = parseUser(obj.getJSONObject("user")),
        )
    }

    suspend fun login(
        serverUrl: String,
        email: String,
        password: String,
    ): AuthResponse = withContext(ioDispatcher) {
        val body = JSONObject().apply {
            put("email", email.trim())
            put("password", password)
        }
        val obj = requestJson(serverUrl, "POST", "/api/auth/login", body = body)
        AuthResponse(
            token = obj.getString("token"),
            user = parseUser(obj.getJSONObject("user")),
        )
    }

    suspend fun updateBankProfile(
        serverUrl: String,
        token: String,
        displayName: String,
        bankProfile: BankProfile,
    ): LinkedUser = withContext(ioDispatcher) {
        val body = JSONObject().apply {
            if (displayName.isNotBlank()) put("displayName", displayName.trim())
            put("bankBin", bankProfile.bankBin.trim())
            put("bankName", bankProfile.bankName.trim())
            put("accountNumber", bankProfile.accountNumber.trim())
            put("accountName", bankProfile.accountName.trim())
        }
        val obj = requestJson(serverUrl, "PUT", "/api/auth/me/bank-profile", token = token, body = body)
        parseUser(obj.getJSONObject("user"))
    }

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
        val obj = requestJson(serverUrl, "POST", "/api/groups", token = token, body = body)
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
        val obj = requestJson(serverUrl, "POST", "/api/groups/join", token = token, body = body)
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
        val obj = requestJson(serverUrl, "POST", "/api/groups/$groupId/guests", token = token, body = body)
        parseGroupDetail(obj)
    }

    suspend fun getGroupDetail(
        serverUrl: String,
        token: String,
        groupId: Long,
    ): LinkedGroupDetail = withContext(ioDispatcher) {
        val obj = requestJson(serverUrl, "GET", "/api/groups/$groupId", token = token)
        parseGroupDetail(obj)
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
        }
        val obj = requestJson(serverUrl, "POST", "/api/groups/$groupId/expenses", token = token, body = body)
        parseGroupDetail(obj)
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
    ): SettlementSubmitResponse = withContext(ioDispatcher) {
        val body = JSONObject().apply {
            put("toUserId", toUserId)
            put("amount", amount)
            put("transferMemo", transferMemo.trim())
            put("transactionRef", transactionRef.trim())
            put("note", note.trim())
            put("proofImageBase64", proofImageBase64)
        }
        val obj = requestJson(serverUrl, "POST", "/api/groups/$groupId/settlements", token = token, body = body)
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
        }
        val obj = requestJson(
            serverUrl,
            "POST",
            "/api/groups/$groupId/settlements/offline-confirm",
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
            "/api/groups/$groupId/settlements/$settlementId/confirm",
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
            "/api/groups/$groupId/settlements/$settlementId/reject",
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
        val obj = requestJson(serverUrl, "POST", "/api/notifications/settlement-email", body = body)
        val notice = obj.getJSONObject("emailNotice")
        parseEmailNotice(notice, obj.optString("verificationHash"))
    }

    private fun requestJson(
        serverUrl: String,
        method: String,
        path: String,
        token: String? = null,
        body: JSONObject? = null,
    ): JSONObject {
        val base = GroupSyncSessionStore.normalizeServerUrl(serverUrl)
        val connection = (URL("$base$path").openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            setRequestProperty("Accept", "application/json")
            if (!token.isNullOrBlank()) {
                setRequestProperty("Authorization", "Bearer $token")
            }
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            }
        }
        try {
            if (body != null) {
                connection.outputStream.bufferedWriter(Charsets.UTF_8).use { writer ->
                    writer.write(body.toString())
                }
            }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val raw = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            val json = runCatching { JSONObject(raw) }.getOrNull()
            if (code !in 200..299) {
                val msg = json?.optString("error")?.takeIf { it.isNotBlank() }
                    ?: "Server error ($code)"
                throw GroupSyncApiException(code, msg)
            }
            return json ?: JSONObject()
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        private const val CONNECT_TIMEOUT_MS = 10_000
        private const val READ_TIMEOUT_MS = 15_000
        private val inviteUriRegex = Regex("""[?&]code=([A-Za-z0-9-]+)""", RegexOption.IGNORE_CASE)

        fun parseInviteCode(raw: String): String {
            val trimmed = raw.trim()
            val extracted = inviteUriRegex.find(trimmed)?.groupValues?.getOrNull(1) ?: trimmed
            return extracted.uppercase()
        }

        internal fun parseBankProfile(obj: JSONObject?): BankProfile {
            if (obj == null) return BankProfile()
            return BankProfile(
                bankBin = obj.optString("bankBin"),
                bankName = obj.optString("bankName"),
                accountNumber = obj.optString("accountNumber"),
                accountName = obj.optString("accountName"),
            )
        }

        internal fun parseAuthConfig(obj: JSONObject): ServerAuthConfig = ServerAuthConfig(
            googleOidcEnabled = obj.optBoolean("googleOidcEnabled"),
            googleWebClientId = obj.optString("googleWebClientId"),
            fcmEnabled = obj.optBoolean("fcmEnabled"),
        )

        internal fun parsePushNotice(obj: JSONObject): PushNoticeResult = PushNoticeResult(
            status = obj.optString("status"),
            targetedUsers = obj.optInt("targetedUsers"),
            deliveredTokens = obj.optInt("deliveredTokens"),
            detail = obj.optString("detail"),
        )

        internal fun parseUser(obj: JSONObject): LinkedUser = LinkedUser(
            id = obj.getLong("id"),
            email = obj.getString("email"),
            displayName = obj.getString("displayName"),
            bankProfile = parseBankProfile(obj.optJSONObject("bankProfile")),
            authProvider = obj.optString("authProvider", "local"),
            avatarUrl = obj.optString("avatarUrl"),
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
                    bankProfile = parseBankProfile(m.optJSONObject("bankProfile")),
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
                    recipientBankProfile = parseBankProfile(t.optJSONObject("recipientBankProfile")),
                    isCurrentUserDebtor = t.optBoolean("isCurrentUserDebtor"),
                    isCurrentUserCreditor = t.optBoolean("isCurrentUserCreditor"),
                    fromIsGuest = t.optBoolean("fromIsGuest"),
                    toIsGuest = t.optBoolean("toIsGuest"),
                    guestContactEmail = t.optString("guestContactEmail"),
                )
            }
            val settlementsArr = obj.optJSONArray("settlements") ?: JSONArray()
            val settlements = List(settlementsArr.length()) { i ->
                val s = settlementsArr.getJSONObject(i)
                LinkedSettlement(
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
                expenseCount = expenses.size,
                pendingConfirmationsForMe = gObj.optInt("pendingConfirmationsForMe"),
                suggestedTransferCount = transfers.size,
            )
            return LinkedGroupDetail(
                group = summary,
                members = members,
                expenses = expenses,
                suggestedTransfers = transfers,
                settlements = settlements,
                auditLogs = auditLogs,
            )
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
