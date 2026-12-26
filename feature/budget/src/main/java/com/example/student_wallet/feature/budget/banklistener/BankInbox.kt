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

internal class BankInbox(context: Context) : PaymentNoticeInbox {
    private val app = context.applicationContext
    private val store = app.bankDataStore
    private val enabledKey = stringSetPreferencesKey("enabled_packages")
    private val autoKey = booleanPreferencesKey("auto_record")
    private val pendingKey = stringPreferencesKey("pending")
    private val reviewedKey = stringSetPreferencesKey("reviewed")
    val enabled = store.data.map { it[enabledKey].orEmpty() }
    val pending = store.data.map { decode(it[pendingKey]) }

    override val state = combine(store.data, BankListenerConnection.connected) { prefs, connected ->
        val sources = prefs[enabledKey].orEmpty()
        val (income, expenses) = decode(prefs[pendingKey]).filter { it.source in sources }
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
            val drafts = decode(prefs[pendingKey])
            val id = item.draft.fingerprint
            if (id !in prefs[reviewedKey].orEmpty() && drafts.none { it.draft.fingerprint == id }) {
                prefs[pendingKey] = encode((listOf(item) + drafts).take(50))
            }
        }
    }

    override suspend fun finish(fingerprint: String) {
        val id = fingerprint
        store.edit { prefs ->
            prefs[pendingKey] = encode(decode(prefs[pendingKey]).filterNot { it.draft.fingerprint == id })
            prefs[reviewedKey] = (prefs[reviewedKey].orEmpty().take(499) + id).toSet()
        }
    }

    private fun decode(raw: String?): List<BankInboxItem> {
        val rows = JSONArray(raw ?: "[]")
        return (0 until rows.length()).map { index ->
            val row = rows.getJSONObject(index)
            val draft = BankDraft(row.getLong("amount"), BankDirection.valueOf(row.getString("type")), row.getString("note"), row.getString("id"),
                row.optString("mentions").split(' ').filter { it.isNotEmpty() }.toSet())
            BankInboxItem(draft, row.getString("source"), row.getLong("at"))
        }
    }

    private fun encode(rows: List<BankInboxItem>) = JSONArray().apply {
        rows.forEach { item ->
            put(JSONObject().put("id", item.draft.fingerprint).put("amount", item.draft.amount)
                .put("type", item.draft.direction.name).put("note", item.draft.note)
                .put("mentions", item.draft.mentions.joinToString(" "))
                .put("source", item.source).put("at", item.at))
        }
    }.toString()
}
