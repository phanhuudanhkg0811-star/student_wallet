package com.example.student_wallet.feature.scanner.qr.pay

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** The file lives outside Android backups: it holds account numbers and only matters on this phone. */
internal class DataStorePayStore(private val store: DataStore<Preferences>) : PayStore {

    override val data = store.data.map { read(it).data }

    override suspend fun update(transform: (PayData) -> PayData) {
        store.edit { prefs ->
            val current = read(prefs)
            val next = transform(current.data)
            prefs[SESSIONS] = PayCodec.encode(next.sessions, current.unreadable)
            next.lastBank?.let { prefs[LAST_BANK] = it } ?: prefs.remove(LAST_BANK)
            prefs[AUTO_RECORD] = next.autoRecord
        }
    }

    private class Read(val data: PayData, val unreadable: List<JSONObject>)

    private fun read(prefs: Preferences): Read {
        val decoded = PayCodec.decode(prefs[SESSIONS])
        return Read(
            PayData(decoded.sessions, prefs[LAST_BANK], prefs[AUTO_RECORD] ?: false),
            decoded.unreadable,
        )
    }

    private companion object {
        val SESSIONS = stringPreferencesKey("sessions")
        val LAST_BANK = stringPreferencesKey("last_bank")
        val AUTO_RECORD = booleanPreferencesKey("auto_record")
    }
}

internal object PayCodec {
    class Decoded(val sessions: List<PaySession>, val unreadable: List<JSONObject>)

    /** Rows written by a newer version are kept as they are instead of being dropped. */
    fun decode(text: String?): Decoded {
        val rows = try {
            JSONArray(text ?: "[]")
        } catch (_: JSONException) {
            return Decoded(emptyList(), emptyList())
        }
        val sessions = mutableListOf<PaySession>()
        val unreadable = mutableListOf<JSONObject>()
        for (index in 0 until rows.length()) {
            val row = rows.optJSONObject(index) ?: continue
            try {
                sessions += session(row)
            } catch (_: JSONException) {
                unreadable += row
            } catch (_: IllegalArgumentException) {
                unreadable += row
            }
        }
        return Decoded(sessions, unreadable)
    }

    fun encode(sessions: List<PaySession>, unreadable: List<JSONObject> = emptyList()): String =
        JSONArray().apply {
            sessions.forEach { put(row(it)) }
            unreadable.forEach { put(it) }
        }.toString()

    private fun row(s: PaySession) = JSONObject()
        .put("id", s.id).put("bin", s.bankBin).put("account", s.accountNumber)
        .putOpt("recipient", s.recipientName).put("amount", s.amount).putOpt("content", s.content)
        .put("codeAllowed", s.codeAllowed)
        .put("categoryId", s.categoryId).put("category", s.categoryName).put("emoji", s.categoryEmoji)
        .put("note", s.note).put("createdAt", s.createdAt)
        .putOpt("bank", s.bankId).putOpt("code", s.code).putOpt("launch", s.launch?.name)
        .put("registered", s.registered).put("auto", s.autoRecord).put("status", s.status.name)
        .putOpt("transactionId", s.transactionId).putOpt("recordedBy", s.recordedBy?.name)
        .putOpt("closedAt", s.closedAt).putOpt("original", s.original).put("imageOnly", s.imageOnly)

    private fun session(row: JSONObject) = PaySession(
        id = row.getString("id"),
        bankBin = row.getString("bin"),
        accountNumber = row.getString("account"),
        recipientName = row.text("recipient"),
        amount = row.getLong("amount"),
        content = row.text("content"),
        codeAllowed = row.getBoolean("codeAllowed"),
        categoryId = row.getLong("categoryId"),
        categoryName = row.getString("category"),
        categoryEmoji = row.getString("emoji"),
        note = row.getString("note"),
        createdAt = row.getLong("createdAt"),
        bankId = row.text("bank"),
        code = row.text("code"),
        launch = row.text("launch")?.let(LaunchKind::valueOf),
        registered = row.getBoolean("registered"),
        autoRecord = row.getBoolean("auto"),
        status = PayStatus.valueOf(row.getString("status")),
        transactionId = if (row.has("transactionId")) row.getLong("transactionId") else null,
        recordedBy = row.text("recordedBy")?.let(RecordSource::valueOf),
        closedAt = if (row.has("closedAt")) row.getLong("closedAt") else null,
        original = row.text("original"),
        imageOnly = row.optBoolean("imageOnly"),
    )

    private fun JSONObject.text(key: String): String? = if (has(key)) getString(key) else null
}
