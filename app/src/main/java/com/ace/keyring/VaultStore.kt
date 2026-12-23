package com.ace.keyring

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

object Keyring {
    @Volatile
    private var inst: VaultStore? = null

    fun store(ctx: Context): VaultStore = inst ?: synchronized(this) {
        inst ?: VaultStore(ctx.applicationContext).also { inst = it }
    }
}

data class HealthInfo(val score: Int, val weak: List<VItem>, val reused: List<VItem>, val old: List<VItem>, val totalPasswords: Int)

class VaultStore(ctx: Context) {
    val appCtx: Context = ctx.applicationContext
    private val prefs: SharedPreferences = appCtx.getSharedPreferences("keyring_prefs", Context.MODE_PRIVATE)
    private val file = File(appCtx.filesDir, "vault.enc")
    val backupDir: File get() = File(appCtx.getExternalFilesDir(null) ?: appCtx.filesDir, "export")

    var hasVault by mutableStateOf(file.exists())
    var unlocked by mutableStateOf(false)
    var items by mutableStateOf<List<VItem>>(emptyList())
    var rev by mutableStateOf(0)
    var lastMsg by mutableStateOf("")

    var autoLockSecs by mutableStateOf(prefs.getInt("auto_lock", 60))
    var biometricOn by mutableStateOf(prefs.getBoolean("bio_on", false))
    val clipSecs: Int = 30

    private var vaultKey: ByteArray? = null

    // ---------- settings ----------
    fun setAutoLock(sec: Int) {
        autoLockSecs = sec
        prefs.edit().putInt("auto_lock", sec).apply()
    }

    fun setBiometric(on: Boolean) {
        biometricOn = on
        prefs.edit().putBoolean("bio_on", on).apply()
    }

    // ---------- lockout ----------
    fun lockoutRemaining(): Long = (prefs.getLong("lockout_until", 0L) - System.currentTimeMillis()).coerceAtLeast(0L)
    fun failCount(): Int = prefs.getInt("fail_count", 0)

    private fun registerFailure() {
        val n = prefs.getInt("fail_count", 0) + 1
        prefs.edit().putInt("fail_count", n).apply()
        val delayMs = when {
            n >= 8 -> 300_000L
            n >= 6 -> 120_000L
            n >= 4 -> 30_000L
            n >= 3 -> 10_000L
            else -> 0L
        }
        if (delayMs > 0) prefs.edit().putLong("lockout_until", System.currentTimeMillis() + delayMs).apply()
    }

    private fun clearFailures() {
        prefs.edit().putInt("fail_count", 0).putLong("lockout_until", 0L).apply()
    }

    // ---------- vault lifecycle ----------
    fun createVault(pin: String): String {
        val salt = Crypto.randomBytes(16)
        val recSalt = Crypto.randomBytes(16)
        val recCode = Crypto.newRecoveryCode()
        val recHash = Crypto.deriveKey(Crypto.normalizeRecovery(recCode), recSalt)
        val pinKey = Crypto.deriveKey(pin, salt)
        val key = Crypto.randomBytes(32)
        val wrapped = Crypto.keystoreEncrypt(key)
        val verifier = Crypto.encrypt(pinKey, "KEYRING-VAULT-OK-v1".toByteArray())
        val data = Crypto.encrypt(key, "{\"items\":[]}".toByteArray())
        val o = JSONObject()
            .put("v", 1)
            .put("salt", B64.enc(salt))
            .put("iter", Crypto.PBKDF2_ITER)
            .put("verifier", verifier.toJson())
            .put("recSalt", B64.enc(recSalt))
            .put("recHash", B64.enc(recHash))
            .put("wrapped", wrapped.toJson())
            .put("data", data.toJson())
        file.writeText(o.toString())
        vaultKey = key
        items = emptyList()
        unlocked = true
        hasVault = true
        clearFailures()
        rev += 1
        return recCode
    }

    private fun unwrapKey(o: JSONObject): ByteArray {
        val wrapped = Crypto.blobFrom(o.getJSONObject("wrapped"))
        return Crypto.keystoreDecrypt(wrapped)
    }

    private fun finishUnlock(o: JSONObject, key: ByteArray) {
        val data = Crypto.blobFrom(o.getJSONObject("data"))
        val plain = Crypto.decrypt(key, data)
        items = parseItems(JSONObject(String(plain)))
        vaultKey = key
        unlocked = true
        clearFailures()
        rev += 1
    }

    private fun decryptVerifier(o: JSONObject, pinKey: ByteArray): Boolean {
        val ver = Crypto.blobFrom(o.getJSONObject("verifier"))
        val plain = Crypto.decrypt(pinKey, ver)
        return String(plain).startsWith("KEYRING-VAULT-OK")
    }

    fun unlockWithPin(pin: String): Boolean {
        if (lockoutRemaining() > 0) return false
        return try {
            val o = JSONObject(file.readText())
            val salt = B64.dec(o.getString("salt"))
            val iter = o.optInt("iter", Crypto.PBKDF2_ITER)
            val pinKey = Crypto.deriveKey(pin, salt, iter)
            if (!decryptVerifier(o, pinKey)) {
                registerFailure()
                return false
            }
            val key = unwrapKey(o)
            finishUnlock(o, key)
            true
        } catch (_: Throwable) {
            registerFailure()
            false
        }
    }

    fun unlockWithBiometric(): Boolean {
        return try {
            val o = JSONObject(file.readText())
            val key = unwrapKey(o)
            finishUnlock(o, key)
            true
        } catch (_: Throwable) {
            false
        }
    }

    fun lock() {
        unlocked = false
        vaultKey = null
        items = emptyList()
        rev += 1
    }

    fun verifyRecovery(code: String): Boolean {
        return try {
            val o = JSONObject(file.readText())
            val recSalt = B64.dec(o.getString("recSalt"))
            val iter = o.optInt("iter", Crypto.PBKDF2_ITER)
            val expected = B64.dec(o.getString("recHash"))
            val got = Crypto.deriveKey(Crypto.normalizeRecovery(code), recSalt, iter)
            got.contentEquals(expected)
        } catch (_: Throwable) {
            false
        }
    }

    fun resetPinWithRecovery(code: String, newPin: String): Boolean {
        if (!verifyRecovery(code)) return false
        return try {
            val o = JSONObject(file.readText())
            val salt = Crypto.randomBytes(16)
            val pinKey = Crypto.deriveKey(newPin, salt)
            o.put("salt", B64.enc(salt))
            o.put("verifier", Crypto.encrypt(pinKey, "KEYRING-VAULT-OK-v1".toByteArray()).toJson())
            val key = unwrapKey(o)
            file.writeText(o.toString())
            finishUnlock(o, key)
            clearFailures()
            true
        } catch (_: Throwable) {
            false
        }
    }

    fun verifyPin(pin: String): Boolean {
        return try {
            val o = JSONObject(file.readText())
            val salt = B64.dec(o.getString("salt"))
            val iter = o.optInt("iter", Crypto.PBKDF2_ITER)
            decryptVerifier(o, Crypto.deriveKey(pin, salt, iter))
        } catch (_: Throwable) {
            false
        }
    }

    fun changePin(oldPin: String, newPin: String): Boolean {
        if (!verifyPin(oldPin)) return false
        return try {
            val o = JSONObject(file.readText())
            val salt = Crypto.randomBytes(16)
            val pinKey = Crypto.deriveKey(newPin, salt)
            o.put("salt", B64.enc(salt))
            o.put("verifier", Crypto.encrypt(pinKey, "KEYRING-VAULT-OK-v1".toByteArray()).toJson())
            file.writeText(o.toString())
            clearFailures()
            true
        } catch (_: Throwable) {
            false
        }
    }

    fun regenerateRecovery(pin: String): String {
        if (!verifyPin(pin)) return ""
        return try {
            val o = JSONObject(file.readText())
            val recSalt = Crypto.randomBytes(16)
            val code = Crypto.newRecoveryCode()
            val recHash = Crypto.deriveKey(Crypto.normalizeRecovery(code), recSalt)
            o.put("recSalt", B64.enc(recSalt))
            o.put("recHash", B64.enc(recHash))
            file.writeText(o.toString())
            code
        } catch (_: Throwable) {
            ""
        }
    }

    // ---------- data ----------
    private fun parseItems(root: JSONObject): List<VItem> {
        val arr = root.optJSONArray("items") ?: JSONArray()
        val out = ArrayList<VItem>()
        for (i in 0 until arr.length()) {
            try {
                out.add(VItem.fromJson(arr.getJSONObject(i)))
            } catch (_: Throwable) {
            }
        }
        return out
    }

    private fun itemsJson(): JSONArray {
        val arr = JSONArray()
        for (it in items) arr.put(it.toJson())
        return arr
    }

    fun save() {
        val key = vaultKey ?: return
        try {
            val o = JSONObject(file.readText())
            val payload = JSONObject().put("items", itemsJson()).toString()
            val data = Crypto.encrypt(key, payload.toByteArray())
            o.put("data", data.toJson())
            file.writeText(o.toString())
        } catch (_: Throwable) {
        }
        rev += 1
    }

    fun addItem(item: VItem) {
        items = items + item
        save()
    }

    fun updateItem(item: VItem) {
        val old = items.firstOrNull { it.id == item.id } ?: return
        val changedSecrets = old.title != item.title || old.fields != item.fields
        val hist = if (changedSecrets) {
            (listOf(HistoryEntry(System.currentTimeMillis(), old.title, old.fields)) + old.history).take(10)
        } else old.history
        val updated = item.copy(updatedAt = System.currentTimeMillis(), history = hist)
        items = items.map { if (it.id == item.id) updated else it }
        save()
    }

    fun deleteItem(id: String) {
        items = items.filter { it.id != id }
        save()
    }

    fun toggleFav(id: String) {
        items = items.map { if (it.id == id) it.copy(favorite = !it.favorite) else it }
        save()
    }

    fun restoreHistory(itemId: String, entry: HistoryEntry) {
        val cur = items.firstOrNull { it.id == itemId } ?: return
        val defs = fieldDefs(cur.type)
        val byKey = entry.fields.associateBy { it.key }
        val fs = defs.map { d ->
            val s = byKey[d.key]
            VField(d.key, d.label, s?.value ?: "", d.kind)
        }
        updateItem(cur.copy(title = entry.title, fields = fs))
    }

    // ---------- health ----------
    fun health(): HealthInfo {
        val withPw = items.filter { it.password().isNotEmpty() }
        val weak = withPw.filter { PassUtil.strength(it.password()).bits < 40.0 }
        val byPw = withPw.groupBy { it.password() }
        val reused = withPw.filter { (byPw[it.password()]?.size ?: 0) > 1 }
        val cutoff = System.currentTimeMillis() - 180L * 24 * 3600 * 1000
        val old = withPw.filter { it.updatedAt > 0 && it.updatedAt < cutoff }
        var score = 100
        score -= minOf(60, weak.size * 12)
        score -= minOf(40, reused.size * 10)
        score -= minOf(20, old.size * 8)
        if (withPw.isEmpty()) score = 100
        score = score.coerceIn(0, 100)
        return HealthInfo(score, weak, reused, old, withPw.size)
    }

    // ---------- clipboard ----------
    fun copyText(text: String, label: String = "Copied", clearAfter: Boolean = true) {
        try {
            val cm = appCtx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val clip = ClipData.newPlainText("Keyring secret", text)
            try {
                clip.description.extras?.putBoolean("android.content.extra.IS_SENSITIVE", true)
            } catch (_: Throwable) {
            }
            cm.setPrimaryClip(clip)
            lastMsg = if (clearAfter) "$label - clears in ${clipSecs}s" else label
            rev += 1
            if (clearAfter) {
                Handler(Looper.getMainLooper()).postDelayed({
                    try {
                        val cur = cm.primaryClip?.getItemAt(0)?.text?.toString()
                        if (cur == text) {
                            if (Build.VERSION.SDK_INT >= 28) {
                                cm.clearPrimaryClip()
                            } else {
                                cm.setPrimaryClip(ClipData.newPlainText("", ""))
                            }
                        }
                    } catch (_: Throwable) {
                    }
                }, clipSecs * 1000L)
            }
        } catch (_: Throwable) {
            lastMsg = "Couldn't copy"
        }
    }

    // ---------- backup ----------
    fun exportBackup(password: String): String? {
        return try {
            val salt = Crypto.randomBytes(16)
            val key = Crypto.deriveKey(password, salt, 160_000)
            val payload = JSONObject()
                .put("app", "keyring").put("v", 1)
                .put("createdAt", System.currentTimeMillis())
                .put("items", itemsJson())
                .toString()
            val blob = Crypto.encrypt(key, payload.toByteArray())
            val o = JSONObject()
                .put("format", "keyring-backup").put("v", 1)
                .put("salt", B64.enc(salt)).put("iter", 160_000)
                .put("iv", B64.enc(blob.iv)).put("ct", B64.enc(blob.ct))
            backupDir.mkdirs()
            val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date())
            val f = File(backupDir, "keyring-backup-$stamp.keyring")
            f.writeText(o.toString())
            f.absolutePath
        } catch (_: Throwable) {
            null
        }
    }

    fun importBackup(raw: String, password: String): Int? {
        return try {
            val o = JSONObject(raw)
            val salt = B64.dec(o.getString("salt"))
            val iter = o.optInt("iter", 160_000)
            val key = Crypto.deriveKey(password, salt, iter)
            val blob = Crypto.Blob(B64.dec(o.getString("iv")), B64.dec(o.getString("ct")))
            val plain = Crypto.decrypt(key, blob)
            val root = JSONObject(String(plain))
            val arr = root.optJSONArray("items") ?: JSONArray()
            val cur = items.toMutableList()
            var added = 0
            for (i in 0 until arr.length()) {
                val it = VItem.fromJson(arr.getJSONObject(i))
                val copy = if (cur.any { c -> c.id == it.id }) it.copy(id = UUID.randomUUID().toString()) else it
                cur.add(copy)
                added++
            }
            items = cur
            save()
            added
        } catch (_: Throwable) {
            null
        }
    }

    // ---------- CSV import ----------
    fun importCsv(text: String): Int {
        val rows = parseCsv(text)
        if (rows.isEmpty()) return 0
        val head = rows.first().map { it.trim().lowercase() }
        fun idxOf(vararg names: String): Int {
            for (n in names) {
                val i = head.indexOf(n)
                if (i >= 0) return i
            }
            for (n in names) {
                val i = head.indexOfFirst { it.contains(n) }
                if (i >= 0) return i
            }
            return -1
        }
        val hasHeader = head.any { it == "password" || it == "pass" || it == "pwd" || it.contains("password") }
        val iTitle = if (hasHeader) idxOf("name", "title", "account", "site", "app", "service") else 0
        val iUser = if (hasHeader) idxOf("username", "login", "user", "email", "login_username") else 1
        val iPass = if (hasHeader) idxOf("password", "pass", "pwd", "login_password") else 2
        val iUrl = if (hasHeader) idxOf("url", "website", "site", "web", "uri") else 3
        val iNotes = if (hasHeader) idxOf("notes", "note", "comment", "extra") else 4
        val iTags = if (hasHeader) idxOf("tags", "tag", "folder", "group") else -1
        var imported = 0
        val start = if (hasHeader) 1 else 0
        val cur = items.toMutableList()
        val now = System.currentTimeMillis()
        for (r in start until rows.size) {
            val row = rows[r]
            if (row.all { it.isBlank() }) continue
            fun cell(i: Int): String = if (i >= 0 && i in row.indices) row[i].trim() else ""
            val user = cell(iUser)
            val pass = cell(iPass)
            val url = cell(iUrl)
            val notes = cell(iNotes)
            if (user.isEmpty() && pass.isEmpty() && url.isEmpty()) continue
            var title = cell(iTitle)
            if (title.isEmpty()) {
                title = url.removePrefix("https://").removePrefix("http://").substringBefore("/").ifEmpty { "Imported login" }
            }
            val vals = mapOf("username" to user, "password" to pass, "url" to url, "notes" to notes)
            val fs = fieldDefs(ItemType.LOGIN).map { d -> VField(d.key, d.label, vals[d.key] ?: "", d.kind) }
            val tags = cell(iTags).split(";", ",", " ").map { it.trim() }.filter { it.isNotEmpty() }
            cur.add(VItem(UUID.randomUUID().toString(), ItemType.LOGIN, title, fs, tags, false, now, now, emptyList()))
            imported++
        }
        if (imported > 0) {
            items = cur
            save()
        }
        return imported
    }

    private fun parseCsv(text: String): List<List<String>> {
        val rows = ArrayList<List<String>>()
        var row = ArrayList<String>()
        val cur = StringBuilder()
        var inQ = false
        val s = text.removePrefix("\uFEFF")
        var i = 0
        while (i < s.length) {
            val ch = s[i]
            if (inQ) {
                if (ch == '"') {
                    if (i + 1 < s.length && s[i + 1] == '"') {
                        cur.append('"')
                        i++
                    } else {
                        inQ = false
                    }
                } else {
                    cur.append(ch)
                }
            } else {
                when (ch) {
                    '"' -> inQ = true
                    ',' -> {
                        row.add(cur.toString())
                        cur.setLength(0)
                    }
                    '\r' -> {}
                    '\n' -> {
                        row.add(cur.toString())
                        cur.setLength(0)
                        if (row.any { it.isNotBlank() }) rows.add(row)
                        row = ArrayList()
                    }
                    else -> cur.append(ch)
                }
            }
            i++
        }
        if (cur.isNotEmpty() || row.isNotEmpty()) {
            row.add(cur.toString())
            if (row.any { it.isNotBlank() }) rows.add(row)
        }
        return rows
    }

    // ---------- redacted share ----------
    fun redactedSummary(): String {
        val sb = StringBuilder()
        sb.appendLine("Keyring vault summary (redacted, no passwords shown)")
        sb.appendLine("Items: ${items.size}")
        for (t in ItemType.values()) {
            val list = items.filter { it.type == t }
            if (list.isNotEmpty()) {
                val names = list.take(8).joinToString(", ") { it.displayTitle() }
                sb.appendLine("- ${t.label} (${list.size}): $names${if (list.size > 8) ", …" else ""}")
            }
        }
        val h = health()
        sb.appendLine("Health: ${h.score}/100 · weak ${h.weak.size} · reused ${h.reused.size} · old ${h.old.size}")
        sb.appendLine("No passwords, card numbers, recovery codes or keys are included.")
        return sb.toString().trim()
    }
}
