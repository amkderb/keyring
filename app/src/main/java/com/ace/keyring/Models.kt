package com.ace.keyring

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

enum class FieldKind { TEXT, SECRET, MULTILINE }

data class FieldDef(val key: String, val label: String, val kind: FieldKind)

enum class ItemType(val label: String, val short: String, val glyph: String, val colorIdx: Int, val titleHint: String) {
    LOGIN("Login", "LOGINS", "L", 0, "e.g. GitHub"),
    WIFI("Wi-Fi", "WI-FI", "W", 1, "e.g. Home Wi-Fi"),
    CARD("Card", "CARDS", "C", 2, "e.g. Visa debit"),
    BANK("Bank account", "BANK", "B", 3, "e.g. CIB current account"),
    NOTE("Secure note", "NOTES", "N", 4, "e.g. Locker code"),
    ID("ID document", "IDS", "I", 5, "e.g. National ID"),
    EMAIL("Email recovery", "EMAIL", "E", 6, "e.g. Gmail recovery"),
    SOFTWARE("Software licence", "LICENCES", "S", 7, "e.g. Windows licence"),
    PASSPORT("Passport", "PASSPORT", "P", 0, "e.g. My passport"),
    ADDRESS("Address", "ADDRESS", "A", 1, "e.g. Home address");

    companion object {
        fun byName(n: String?): ItemType = values().firstOrNull { it.name == n } ?: LOGIN
    }
}

fun fieldDefs(type: ItemType): List<FieldDef> = when (type) {
    ItemType.LOGIN -> listOf(
        FieldDef("username", "Username", FieldKind.TEXT),
        FieldDef("password", "Password", FieldKind.SECRET),
        FieldDef("url", "Website", FieldKind.TEXT),
        FieldDef("totp", "2FA secret / key", FieldKind.SECRET),
        FieldDef("notes", "Notes", FieldKind.MULTILINE)
    )
    ItemType.WIFI -> listOf(
        FieldDef("username", "Admin username", FieldKind.TEXT),
        FieldDef("password", "Wi-Fi password", FieldKind.SECRET),
        FieldDef("security", "Security (WPA2/WPA3)", FieldKind.TEXT),
        FieldDef("notes", "Notes", FieldKind.MULTILINE)
    )
    ItemType.CARD -> listOf(
        FieldDef("cardholder", "Cardholder name", FieldKind.TEXT),
        FieldDef("number", "Card number", FieldKind.SECRET),
        FieldDef("expiry", "Expiry (MM/YY)", FieldKind.TEXT),
        FieldDef("cvv", "CVV", FieldKind.SECRET),
        FieldDef("pin", "Card PIN", FieldKind.SECRET),
        FieldDef("notes", "Notes", FieldKind.MULTILINE)
    )
    ItemType.BANK -> listOf(
        FieldDef("holder", "Account holder", FieldKind.TEXT),
        FieldDef("account", "Account number", FieldKind.SECRET),
        FieldDef("iban", "IBAN", FieldKind.SECRET),
        FieldDef("swift", "SWIFT / BIC", FieldKind.TEXT),
        FieldDef("branch", "Branch", FieldKind.TEXT),
        FieldDef("notes", "Notes", FieldKind.MULTILINE)
    )
    ItemType.NOTE -> listOf(
        FieldDef("body", "Note", FieldKind.MULTILINE)
    )
    ItemType.ID -> listOf(
        FieldDef("fullname", "Full name", FieldKind.TEXT),
        FieldDef("number", "ID number", FieldKind.SECRET),
        FieldDef("expiry", "Expiry date", FieldKind.TEXT),
        FieldDef("address", "Address", FieldKind.TEXT),
        FieldDef("notes", "Notes", FieldKind.MULTILINE)
    )
    ItemType.EMAIL -> listOf(
        FieldDef("username", "Email address", FieldKind.TEXT),
        FieldDef("password", "Password", FieldKind.SECRET),
        FieldDef("recovery", "Recovery codes", FieldKind.MULTILINE),
        FieldDef("totp", "2FA secret / key", FieldKind.SECRET),
        FieldDef("notes", "Notes", FieldKind.MULTILINE)
    )
    ItemType.SOFTWARE -> listOf(
        FieldDef("key", "Licence key", FieldKind.SECRET),
        FieldDef("licensed", "Licensed to", FieldKind.TEXT),
        FieldDef("username", "Account email", FieldKind.TEXT),
        FieldDef("notes", "Notes", FieldKind.MULTILINE)
    )
    ItemType.PASSPORT -> listOf(
        FieldDef("fullname", "Full name", FieldKind.TEXT),
        FieldDef("number", "Passport number", FieldKind.SECRET),
        FieldDef("country", "Country", FieldKind.TEXT),
        FieldDef("expiry", "Expiry date", FieldKind.TEXT),
        FieldDef("notes", "Notes", FieldKind.MULTILINE)
    )
    ItemType.ADDRESS -> listOf(
        FieldDef("street", "Street", FieldKind.TEXT),
        FieldDef("city", "City", FieldKind.TEXT),
        FieldDef("region", "Region / governorate", FieldKind.TEXT),
        FieldDef("postal", "Postal code", FieldKind.TEXT),
        FieldDef("country", "Country", FieldKind.TEXT),
        FieldDef("phone", "Phone", FieldKind.TEXT),
        FieldDef("notes", "Notes", FieldKind.MULTILINE)
    )
}

data class VField(val key: String, val label: String, val value: String, val kind: FieldKind) {
    fun toJson(): JSONObject = JSONObject().put("key", key).put("label", label).put("value", value).put("kind", kind.name)

    companion object {
        fun fromJson(o: JSONObject): VField = VField(
            o.optString("key"),
            o.optString("label"),
            o.optString("value"),
            try { FieldKind.valueOf(o.optString("kind")) } catch (_: Throwable) { FieldKind.TEXT }
        )
    }
}

data class HistoryEntry(val at: Long, val title: String, val fields: List<VField>) {
    fun toJson(): JSONObject {
        val a = JSONArray()
        for (f in fields) a.put(f.toJson())
        return JSONObject().put("at", at).put("title", title).put("fields", a)
    }

    companion object {
        fun fromJson(o: JSONObject): HistoryEntry {
            val a = o.optJSONArray("fields") ?: JSONArray()
            val fs = ArrayList<VField>()
            for (i in 0 until a.length()) fs.add(VField.fromJson(a.getJSONObject(i)))
            return HistoryEntry(o.optLong("at"), o.optString("title"), fs)
        }
    }
}

data class VItem(
    val id: String,
    val type: ItemType,
    val title: String,
    val fields: List<VField>,
    val tags: List<String> = emptyList(),
    val favorite: Boolean = false,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
    val history: List<HistoryEntry> = emptyList(),
    val autoSaved: Boolean = false,
    val preview: String = "",
    val deletedAt: Long = 0L,
    val attachments: List<String> = emptyList()
) {
    fun value(key: String): String = fields.firstOrNull { it.key == key }?.value ?: ""
    fun username(): String = value("username").ifEmpty { value("email") }.ifEmpty { preview }
    fun password(): String = value("password")
    fun displayTitle(): String = title.ifBlank { type.label }
    fun previewText(): String = value("username").ifEmpty { value("email") }.ifEmpty { value("url") }

    fun toJson(): JSONObject {
        val fa = JSONArray()
        for (f in fields) fa.put(f.toJson())
        val ta = JSONArray()
        for (t in tags) ta.put(t)
        val ha = JSONArray()
        for (h in history) ha.put(h.toJson())
        val aa = JSONArray()
        for (a in attachments) aa.put(a)
        return JSONObject()
            .put("id", id).put("type", type.name).put("title", title).put("fields", fa)
            .put("tags", ta).put("favorite", favorite)
            .put("createdAt", createdAt).put("updatedAt", updatedAt).put("history", ha)
            .put("auto", autoSaved).put("deletedAt", deletedAt).put("attachments", aa)
    }

    // Small unencrypted-looking-but-encrypted index entry: enough for the vault list without opening item bodies.
    fun indexJson(): JSONObject {
        val ta = JSONArray()
        for (t in tags) ta.put(t)
        return JSONObject()
            .put("id", id).put("type", type.name).put("title", title).put("tags", ta)
            .put("favorite", favorite).put("createdAt", createdAt).put("updatedAt", updatedAt)
            .put("auto", autoSaved).put("sub", previewText()).put("deleted", deletedAt)
    }

    companion object {
        fun newOf(type: ItemType): VItem {
            val now = System.currentTimeMillis()
            return VItem(
                id = UUID.randomUUID().toString(),
                type = type,
                title = "",
                fields = fieldDefs(type).map { VField(it.key, it.label, "", it.kind) },
                tags = emptyList(),
                favorite = false,
                createdAt = now,
                updatedAt = now,
                history = emptyList()
            )
        }

        fun fromJson(o: JSONObject): VItem {
            val type = ItemType.byName(o.optString("type"))
            val defs = fieldDefs(type)
            val fa = o.optJSONArray("fields") ?: JSONArray()
            val stored = ArrayList<VField>()
            for (i in 0 until fa.length()) stored.add(VField.fromJson(fa.getJSONObject(i)))
            val byKey = stored.associateBy { it.key }
            val defKeys = defs.map { it.key }.toSet()
            // Custom fields the user added are kept after the built-in fields of the type.
            val extras = stored.filter { !defKeys.contains(it.key) }
            val merged = defs.map { d ->
                val s = byKey[d.key]
                if (s != null) VField(d.key, d.label, s.value, d.kind) else VField(d.key, d.label, "", d.kind)
            } + extras
            val ta = o.optJSONArray("tags") ?: JSONArray()
            val tags = ArrayList<String>()
            for (i in 0 until ta.length()) tags.add(ta.optString(i))
            val ha = o.optJSONArray("history") ?: JSONArray()
            val hist = ArrayList<HistoryEntry>()
            for (i in 0 until ha.length()) hist.add(HistoryEntry.fromJson(ha.getJSONObject(i)))
            val aa = o.optJSONArray("attachments") ?: JSONArray()
            val atts = ArrayList<String>()
            for (i in 0 until aa.length()) {
                val n = aa.optString(i)
                if (n.isNotBlank()) atts.add(n)
            }
            return VItem(
                id = o.optString("id").ifEmpty { UUID.randomUUID().toString() },
                type = type,
                title = o.optString("title"),
                fields = merged,
                tags = tags,
                favorite = o.optBoolean("favorite", false),
                createdAt = o.optLong("createdAt", 0L),
                updatedAt = o.optLong("updatedAt", 0L),
                history = hist,
                autoSaved = o.optBoolean("auto", false),
                deletedAt = o.optLong("deletedAt", 0L),
                attachments = atts
            )
        }

        // Stub from the index: title, type, tags and a short preview only; the item body is decrypted on open.
        fun fromIndex(o: JSONObject): VItem {
            val ta = o.optJSONArray("tags") ?: JSONArray()
            val tags = ArrayList<String>()
            for (i in 0 until ta.length()) tags.add(ta.optString(i))
            return VItem(
                id = o.optString("id").ifEmpty { UUID.randomUUID().toString() },
                type = ItemType.byName(o.optString("type")),
                title = o.optString("title"),
                fields = emptyList(),
                tags = tags,
                favorite = o.optBoolean("favorite", false),
                createdAt = o.optLong("createdAt", 0L),
                updatedAt = o.optLong("updatedAt", 0L),
                history = emptyList(),
                autoSaved = o.optBoolean("auto", false),
                preview = o.optString("sub"),
                deletedAt = o.optLong("deleted", 0L)
            )
        }
    }
}
