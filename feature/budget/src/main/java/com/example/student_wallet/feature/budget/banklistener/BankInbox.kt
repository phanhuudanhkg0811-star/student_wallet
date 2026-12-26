package com.example.student_wallet.feature.budget.banklistener

import com.example.student_wallet.core.domain.payment.DebitNotice
import com.example.student_wallet.core.domain.payment.PaymentNotice
import com.example.student_wallet.core.domain.payment.PaymentInboxState
import com.example.student_wallet.core.domain.payment.PaymentNoticeInbox
import com.example.student_wallet.core.domain.payment.PaymentCodes
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import android.content.Context
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

private val Context.bankDataStore by preferencesDataStore("bank_notification_inbox")

internal data class BankInboxItem(val draft: BankDraft, val source: String, val at: Long)

internal object BankInboxCodec {
    fun decodePending(raw: String?): List<BankInboxItem> {
        val rows = runCatching { JSONArray(raw ?: "[]") }.getOrNull() ?: return emptyList()
        return (0 until rows.length()).mapNotNull { index ->
            runCatching {
                val row = rows.getJSONObject(index)
                val draft = BankDraft(
                    row.getLong("amount"),
                    BankDirection.valueOf(row.getString("type")),
                    row.getString("note"),
                    row.getString("id"),
                    row.optString("mentions").split(' ').filter { it.isNotEmpty() }.toSet(),
                )
                BankInboxItem(draft, row.getString("source"), row.getLong("at"))
            }.getOrNull()
        }
    }

    fun encodePending(rows: List<BankInboxItem>): String = JSONArray().apply {
        rows.forEach { item ->
            put(
                JSONObject()
                    .put("id", item.draft.fingerprint)
                    .put("amount", item.draft.amount)
                    .put("type", item.draft.direction.name)
                    .put("note", item.draft.note)
                    .put("mentions", item.draft.mentions.joinToString(" "))
                    .put("source", item.source)
                    .put("at", item.at),
            )
        }
    }.toString()

    fun decodeReviewed(raw: String?): List<String> {
        val rows = runCatching { JSONArray(raw ?: "[]") }.getOrNull() ?: return emptyList()
        return (0 until rows.length()).mapNotNull { index ->
            runCatching { rows.getString(index) }.getOrNull()
        }
    }

    fun encodeReviewed(ids: List<String>): String = JSONArray().apply {
        ids.forEach { put(it) }
    }.toString()

    fun appendReviewed(existing: List<String>, id: String, maxSize: Int = 500): List<String> =
        if (maxSize <= 0) emptyList()
        else (existing.filterNot { it == id } + id).takeLast(maxSize)
}

internal class BankInbox(context: Context) : PaymentNoticeInbox {
    private val app = context.applicationContext
    private val store = app.bankDataStore
    private val enabledKey = stringSetPreferencesKey("enabled_packages")
    private val autoKey = booleanPreferencesKey("auto_record")
    private val pendingKey = stringPreferencesKey("pending")
    private val legacyReviewedKey = stringSetPreferencesKey("reviewed")
    private val reviewedOrderedKey = stringPreferencesKey("reviewed_ordered")
    val enabled = store.data.map { it[enabledKey].orEmpty() }.catch { emit(emptySet()) }
    val pending = store.data.map { BankInboxCodec.decodePending(it[pendingKey]) }.catch { emit(emptyList()) }

    override val state = combine(store.data, BankListenerConnection.connected) { prefs, connected ->
        val sources = prefs[enabledKey].orEmpty()
        val (income, expenses) = BankInboxCodec.decodePending(prefs[pendingKey]).filter { it.source in sources }
            .partition { it.draft.direction == BankDirection.INCOME }
        val credits = income.mapNotNull { item ->
            val code = PaymentCodes.extract(item.draft.note) ?: return@mapNotNull null
            PaymentNotice(code, item.draft.amount, item.at, item.draft.fingerprint, item.source)
        }
        val debits = expenses.map { item ->
            DebitNotice(PaymentCodes.extractExpense(item.draft.note), item.draft.amount, item.at, item.draft.fingerprint, item.source, item.draft.mentions)
        }
        PaymentInboxState(
            sources.isNotEmpty(), credits, debits,
            sources = sources, connected = connected, autoRecord = prefs[autoKey] == true,
        )
    }.catch { emit(PaymentInboxState(unavailable = true)) }

    override suspend fun setAutoRecord(enabled: Boolean) {
        store.edit { it[autoKey] = enabled }
    }

    override fun reconnect() = BankListenerConnection.ensure(app)

    override suspend fun select(source: String, enabled: Boolean) {
        store.edit { prefs ->
            val packages = prefs[enabledKey].orEmpty()
            prefs[enabledKey] = if (enabled) packages + source else packages - source
        }
    }

    suspend fun add(item: BankInboxItem) {
        store.edit { prefs ->
            if (item.source !in prefs[enabledKey].orEmpty()) return@edit
            val drafts = BankInboxCodec.decodePending(prefs[pendingKey])
            val id = item.draft.fingerprint
            val reviewedOrdered = BankInboxCodec.decodeReviewed(prefs[reviewedOrderedKey])
            val reviewedLegacy = prefs[legacyReviewedKey].orEmpty()
            if (id !in reviewedOrdered && id !in reviewedLegacy && drafts.none { it.draft.fingerprint == id }) {
                prefs[pendingKey] = BankInboxCodec.encodePending((listOf(item) + drafts).take(50))
            }
        }
    }

    override suspend fun finish(fingerprint: String) {
        val id = fingerprint
        store.edit { prefs ->
            val ordered = BankInboxCodec.decodeReviewed(prefs[reviewedOrderedKey])
            val legacy = prefs[legacyReviewedKey].orEmpty().filterNot { it in ordered }
            val seed = legacy + ordered
            prefs[pendingKey] = BankInboxCodec.encodePending(BankInboxCodec.decodePending(prefs[pendingKey]).filterNot { it.draft.fingerprint == id })
            prefs[reviewedOrderedKey] = BankInboxCodec.encodeReviewed(BankInboxCodec.appendReviewed(seed, id, maxSize = 500))
            prefs.remove(legacyReviewedKey)
        }
    }
}
