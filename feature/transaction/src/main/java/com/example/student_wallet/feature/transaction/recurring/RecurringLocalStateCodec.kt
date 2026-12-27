package com.example.student_wallet.feature.transaction.recurring

import org.json.JSONObject

/**
 * Private, versioned form of the raw schedule store (preference key -> JSON string, including the
 * local posting journal). Used only for the app-private restore recovery copy; never exported.
 */
internal object RecurringLocalStateCodec {
    const val VERSION = 1

    fun encode(entries: Map<String, String>): String {
        val raw = JSONObject()
        for ((key, value) in entries) raw.put(key, value)
        val json = JSONObject().put("version", VERSION).put("entries", raw).toString()
        check(decode(json) == entries) { "Recurring local state did not round-trip" }
        return json
    }

    fun decode(state: String): Map<String, String> {
        val root = JSONObject(state)
        require(root.getInt("version") == VERSION) { "Unsupported recurring local state version" }
        val raw = root.getJSONObject("entries")
        return buildMap {
            for (key in raw.keys()) {
                put(key, raw.opt(key) as? String ?: throw IllegalArgumentException("Non-string recurring entry"))
            }
        }
    }
}
