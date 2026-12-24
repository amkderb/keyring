package com.ace.keyring

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.provider.MediaStore
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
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
    val attachDir: File get() = File(appCtx.filesDir, "attachments")

    var hasVault by mutableStateOf(file.exists())
    var unlocked by mutableStateOf(false)
    var items by mutableStateOf<List<VItem>>(emptyList())
    var rev by mutableStateOf(0)
    var lastMsg by mutableStateOf("")

    var autoLockSecs by mutableStateOf(prefs.getInt("auto_lock", 60))
    var biometricOn by mutableStateOf(prefs.getBoolean("bio_on", false))
    val clipSecs: Int = 30

    // AUTO-SAVE settings (all off by default: logins always ask, Wi-Fi and clipboard are opt-in)
    var autoWifi by mutableStateOf(prefs.getBoolean("auto_wifi", false))
    var autoClipboard by mutableStateOf(prefs.getBoolean("auto_clip", false))
    var autoLogins by mutableStateOf(prefs.getBoolean("auto_logins", false))
    var secureOn by mutableStateOf(prefs.getBoolean("secure_on", true))
    var shufflePad by mutableStateOf(prefs.getBoolean("shuffle_pad", false))

    private var vaultKey: ByteArray? = null
    private var rootCache: JSONObject? = null
    private var rawBodies: JSONObject = JSONObject()
    private val loaded = HashSet<String>()

    // ---------- settings ----------
    fun setAutoLock(sec: Int) {
        autoLockSecs = sec
        prefs.edit().putInt("auto_lock", sec).apply()
    }

    fun setBiometric(on: Boolean) {
        biometricOn = on
        prefs.edit().putBoolean("bio_on", on).apply()
    }

    fun setAutoWifiEnabled(on: Boolean) {
        autoWifi = on
        prefs.edit().putBoolean("auto_wifi", on).apply()
        if (on) autoScanWifi()
    }

    fun setAutoClipboardEnabled(on: Boolean) {
        autoClipboard = on
        prefs.edit().putBoolean("auto_clip", on).apply()
    }

    fun setAutoLoginsEnabled(on: Boolean) {
        autoLogins = on
        prefs.edit().putBoolean("auto_logins", on).apply()
    }

    fun setSecure(on: Boolean) {
        secureOn = on
        prefs.edit().putBoolean("secure_on", on).apply()
    }

    fun changeShufflePad(on: Boolean) {
        shufflePad = on
        prefs.edit().putBoolean("shuffle_pad", on).apply()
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
        val idx = Crypto.encrypt(key, JSONObject().put("items", JSONArray()).toString().toByteArray())
        val o = JSONObject()
            .put("v", 2)
            .put("salt", B64.enc(salt))
            .put("iter", Crypto.PBKDF2_ITER)
            .put("verifier", verifier.toJson())
            .put("recSalt", B64.enc(recSalt))
            .put("recHash", B64.enc(recHash))
            .put("wrapped", wrapped.toJson())
            .put("idx", idx.toJson())
            .put("bodies", JSONObject())
        file.writeText(o.toString())
        vaultKey = key
        rootCache = o
        rawBodies = JSONObject()
        loaded.clear()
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

    private class UnlockCalc(
        val ok: Boolean,
        val key: ByteArray? = null,
        val items: List<VItem>? = null,
        val loadedIds: Set<String> = emptySet(),
        val root: JSONObject? = null,
        val deriveMs: Long = 0L,
        val totalMs: Long = 0L
    )

    private fun decryptVerifier(o: JSONObject, pinKey: ByteArray): Boolean {
        val ver = Crypto.blobFrom(o.getJSONObject("verifier"))
        val plain = Crypto.decrypt(pinKey, ver)
        return String(plain).startsWith("KEYRING-VAULT-OK")
    }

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

    private fun decryptIndex(o: JSONObject, key: ByteArray): List<VItem> {
        val blob = Crypto.blobFrom(o.getJSONObject("idx"))
        val plain = Crypto.decrypt(key, blob)
        val root = JSONObject(String(plain))
        val arr = root.optJSONArray("items") ?: JSONArray()
        val out = ArrayList<VItem>()
        for (i in 0 until arr.length()) {
            try {
                out.add(VItem.fromIndex(arr.getJSONObject(i)))
            } catch (_: Throwable) {
            }
        }
        return out
    }

    private fun decryptBody(o: JSONObject, key: ByteArray, id: String): VItem? {
        val blob = o.optJSONObject("bodies")?.optJSONObject(id) ?: return null
        val plain = Crypto.decrypt(key, Crypto.blobFrom(blob))
        return VItem.fromJson(JSONObject(String(plain)))
    }

    private fun decryptLegacy(o: JSONObject, key: ByteArray): List<VItem> {
        val data = Crypto.blobFrom(o.getJSONObject("data"))
        val plain = Crypto.decrypt(key, data)
        return parseItems(JSONObject(String(plain)))
    }

    // Writes a v2 root (index + one encrypted body per item) into o. Items not in `loadedIds` keep their old body blob.
    private fun buildV2(o: JSONObject, key: ByteArray, list: List<VItem>, loadedIds: Set<String>, oldBodies: JSONObject): JSONObject {
        val idxArr = JSONArray()
        val bodies = JSONObject()
        val ids = HashSet<String>()
        for (it in list) {
            ids.add(it.id)
            idxArr.put(it.indexJson())
            if (loadedIds.contains(it.id)) {
                val blob = Crypto.encrypt(key, it.toJson().toString().toByteArray())
                bodies.put(it.id, blob.toJson())
            } else if (oldBodies.has(it.id)) {
                bodies.put(it.id, oldBodies.getJSONObject(it.id))
            } else {
                val blob = Crypto.encrypt(key, it.toJson().toString().toByteArray())
                bodies.put(it.id, blob.toJson())
            }
        }
        val idxBlob = Crypto.encrypt(key, JSONObject().put("items", idxArr).toString().toByteArray())
        o.put("v", 2)
        o.remove("data")
        o.put("idx", idxBlob.toJson())
        o.put("bodies", bodies)
        return o
    }

    private fun persist(o: JSONObject) {
        try {
            file.writeText(o.toString())
        } catch (_: Throwable) {
        }
    }

    // All the heavy crypto (PBKDF2, Keystore, AES) runs here, off the main thread.
    private fun calcUnlockPin(pin: String): UnlockCalc {
        val t0 = SystemClock.elapsedRealtime()
        val o = JSONObject(file.readText())
        val salt = B64.dec(o.getString("salt"))
        val iter = o.optInt("iter", Crypto.PBKDF2_ITER)
        val d0 = SystemClock.elapsedRealtime()
        val pinKey = Crypto.deriveKey(pin, salt, iter)
        val deriveMs = SystemClock.elapsedRealtime() - d0
        if (!decryptVerifier(o, pinKey)) return UnlockCalc(false, deriveMs = deriveMs, totalMs = SystemClock.elapsedRealtime() - t0)
        // Lower an old vault's iteration count the first time it is unlocked with this build.
        if (iter > Crypto.PBKDF2_ITER) {
            try {
                val newSalt = Crypto.randomBytes(16)
                val newKey = Crypto.deriveKey(pin, newSalt, Crypto.PBKDF2_ITER)
                o.put("salt", B64.enc(newSalt))
                o.put("iter", Crypto.PBKDF2_ITER)
                o.put("verifier", Crypto.encrypt(newKey, "KEYRING-VAULT-OK-v1".toByteArray()).toJson())
            } catch (_: Throwable) {
            }
        }
        val key = unwrapKey(o)
        return if (o.optInt("v", 1) >= 2) {
            val list = decryptIndex(o, key)
            persist(o)
            UnlockCalc(true, key, list, emptySet(), o, deriveMs, SystemClock.elapsedRealtime() - t0)
        } else {
            val list = decryptLegacy(o, key)
            val migrated = buildV2(o, key, list, list.map { it.id }.toSet(), JSONObject())
            persist(migrated)
            UnlockCalc(true, key, list, list.map { it.id }.toSet(), migrated, deriveMs, SystemClock.elapsedRealtime() - t0)
        }
    }

    private fun calcUnlockBio(): UnlockCalc {
        val t0 = SystemClock.elapsedRealtime()
        val o = JSONObject(file.readText())
        val key = unwrapKey(o)
        return if (o.optInt("v", 1) >= 2) {
            val list = decryptIndex(o, key)
            UnlockCalc(true, key, list, emptySet(), o, 0L, SystemClock.elapsedRealtime() - t0)
        } else {
            val list = decryptLegacy(o, key)
            val migrated = buildV2(o, key, list, list.map { it.id }.toSet(), JSONObject())
            persist(migrated)
            UnlockCalc(true, key, list, list.map { it.id }.toSet(), migrated, 0L, SystemClock.elapsedRealtime() - t0)
        }
    }

    private fun applyCalc(c: UnlockCalc) {
        vaultKey = c.key
        items = c.items ?: emptyList()
        loaded.clear()
        loaded.addAll(c.loadedIds)
        rootCache = c.root
        rawBodies = c.root?.optJSONObject("bodies") ?: JSONObject()
        unlocked = true
        clearFailures()
        // Anything left in Trash for 30 days is cleared for good on the next unlock.
        val cutoff = System.currentTimeMillis() - TRASH_KEEP_DAYS * 24L * 3600L * 1000L
        val kept = items.filter { it.deletedAt == 0L || it.deletedAt > cutoff }
        if (kept.size != items.size) {
            items = kept
            save()
        }
        rev += 1
    }

    suspend fun unlockWithPinAsync(pin: String): Boolean {
        if (lockoutRemaining() > 0) return false
        val t0 = SystemClock.elapsedRealtime()
        val c = withContext(Dispatchers.Default) {
            try {
                calcUnlockPin(pin)
            } catch (_: Throwable) {
                UnlockCalc(false)
            }
        }
        if (!c.ok) {
            registerFailure()
            Log.i(TAG, "unlock_fail ms=${SystemClock.elapsedRealtime() - t0}")
            return false
        }
        applyCalc(c)
        Log.i(TAG, "unlock_ok derive_ms=${c.deriveMs} unlock_total_ms=${SystemClock.elapsedRealtime() - t0} crypto_ms=${c.totalMs}")
        return true
    }

    suspend fun unlockWithBiometricAsync(): Boolean {
        val t0 = SystemClock.elapsedRealtime()
        val c = withContext(Dispatchers.Default) {
            try {
                calcUnlockBio()
            } catch (_: Throwable) {
                UnlockCalc(false)
            }
        }
        if (!c.ok) return false
        applyCalc(c)
        Log.i(TAG, "unlock_ok bio unlock_total_ms=${SystemClock.elapsedRealtime() - t0}")
        return true
    }

    fun lock() {
        unlocked = false
        vaultKey = null
        rootCache = null
        rawBodies = JSONObject()
        loaded.clear()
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
            o.put("iter", Crypto.PBKDF2_ITER)
            o.put("verifier", Crypto.encrypt(pinKey, "KEYRING-VAULT-OK-v1".toByteArray()).toJson())
            val key = unwrapKey(o)
            vaultKey = key
            rootCache = o
            rawBodies = o.optJSONObject("bodies") ?: JSONObject()
            loaded.clear()
            if (o.optInt("v", 1) >= 2) {
                items = decryptIndex(o, key)
                file.writeText(o.toString())
            } else {
                val list = decryptLegacy(o, key)
                items = list
                loaded.addAll(list.map { it.id })
                val migrated = buildV2(o, key, list, list.map { it.id }.toSet(), JSONObject())
                rootCache = migrated
                rawBodies = migrated.optJSONObject("bodies") ?: JSONObject()
                file.writeText(migrated.toString())
            }
            unlocked = true
            clearFailures()
            rev += 1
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
            o.put("iter", Crypto.PBKDF2_ITER)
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

    // ---------- lazy item bodies ----------
    fun isLoaded(id: String): Boolean = loaded.contains(id)
    fun allLoaded(): Boolean = items.all { loaded.contains(it.id) }

    suspend fun ensureLoadedAsync(id: String) {
        if (loaded.contains(id)) return
        val key = vaultKey ?: return
        val root = rootCache ?: return
        val got = withContext(Dispatchers.Default) {
            try {
                decryptBody(root, key, id)
            } catch (_: Throwable) {
                null
            }
        } ?: return
        if (!loaded.contains(id)) {
            items = items.map { if (it.id == id) got else it }
            loaded.add(id)
            rev += 1
        }
    }

    suspend fun ensureAllLoadedAsync() {
        if (allLoaded()) return
        val key = vaultKey ?: return
        val root = rootCache ?: return
        val need = items.filter { !loaded.contains(it.id) }.map { it.id }
        if (need.isEmpty()) return
        val got = withContext(Dispatchers.Default) {
            val m = HashMap<String, VItem>()
            for (id in need) {
                try {
                    decryptBody(root, key, id)?.let { m[id] = it }
                } catch (_: Throwable) {
                }
            }
            m
        }
        items = items.map { if (got.containsKey(it.id)) got.getValue(it.id) else it }
        loaded.addAll(need)
        rev += 1
    }

    fun loadAllNow() {
        if (allLoaded()) return
        val key = vaultKey ?: return
        val root = rootCache ?: return
        val need = items.filter { !loaded.contains(it.id) }.map { it.id }
        if (need.isEmpty()) return
        var changed = false
        items = items.map {
            if (!loaded.contains(it.id)) {
                try {
                    val b = decryptBody(root, key, it.id)
                    if (b != null) {
                        loaded.add(it.id)
                        changed = true
                        return@map b
                    }
                } catch (_: Throwable) {
                }
            }
            it
        }
        if (changed) rev += 1
    }

    // ---------- data ----------
    private fun itemsJson(): JSONArray {
        val arr = JSONArray()
        for (it in items) arr.put(it.toJson())
        return arr
    }

    fun save() {
        val key = vaultKey ?: return
        try {
            val root = rootCache ?: JSONObject(file.readText())
            buildV2(root, key, items, loaded, rawBodies)
            rawBodies = root.optJSONObject("bodies") ?: JSONObject()
            rootCache = root
            file.writeText(root.toString())
        } catch (_: Throwable) {
        }
        rev += 1
    }

    fun addItem(item: VItem) {
        loaded.add(item.id)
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
        loaded.add(updated.id)
        items = items.map { if (it.id == item.id) updated else it }
        save()
    }

    fun liveItems(): List<VItem> = items.filter { it.deletedAt == 0L }
    fun trashItems(): List<VItem> = items.filter { it.deletedAt > 0L }

    // Delete moves the item into Trash; nothing is lost until it is deleted forever or 30 days pass.
    fun deleteItem(id: String) {
        val cur = items.firstOrNull { it.id == id } ?: return
        if (cur.deletedAt > 0L) return
        items = items.map { if (it.id == id) it.copy(deletedAt = System.currentTimeMillis()) else it }
        lastMsg = "Moved to Trash"
        save()
    }

    fun restoreFromTrash(id: String) {
        val cur = items.firstOrNull { it.id == id } ?: return
        if (cur.deletedAt == 0L) return
        items = items.map { if (it.id == id) it.copy(deletedAt = 0L) else it }
        lastMsg = "Restored ${cur.displayTitle()}"
        save()
    }

    fun deleteForever(id: String) {
        loadAllNow()
        items.firstOrNull { it.id == id }?.attachments?.forEach { removeAttachmentFile(it) }
        loaded.remove(id)
        items = items.filter { it.id != id }
        lastMsg = "Deleted forever"
        save()
    }

    fun emptyTrash() {
        loadAllNow()
        val gone = items.filter { it.deletedAt > 0L }
        for (it in gone) {
            it.attachments.forEach { n -> removeAttachmentFile(n) }
            loaded.remove(it.id)
        }
        items = items.filter { it.deletedAt == 0L }
        lastMsg = "Trash emptied"
        save()
    }

    // ---------- encrypted photo attachments ----------
    // Photos live as their own AES-256-GCM files next to the vault, encrypted with the vault key,
    // so they are unreadable while the vault is locked and never leave the phone.
    private fun addAttachment(itemId: String, bytes: ByteArray): String? {
        val key = vaultKey ?: return null
        return try {
            attachDir.mkdirs()
            val name = itemId.take(8) + "_" + UUID.randomUUID().toString().take(8) + ".enc"
            val blob = Crypto.encrypt(key, bytes)
            File(attachDir, name).writeText(blob.toJson().toString())
            name
        } catch (_: Throwable) {
            null
        }
    }

    fun readAttachment(name: String): ByteArray? {
        val key = vaultKey ?: return null
        return try {
            val f = File(attachDir, name)
            if (!f.exists()) return null
            val o = JSONObject(f.readText())
            Crypto.decrypt(key, Crypto.blobFrom(o))
        } catch (_: Throwable) {
            null
        }
    }

    private fun removeAttachmentFile(name: String) {
        try {
            File(attachDir, name).delete()
        } catch (_: Throwable) {
        }
    }

    fun addPhotoToItem(id: String, bytes: ByteArray): Boolean {
        loadAllNow()
        val cur = items.firstOrNull { it.id == id } ?: return false
        val name = addAttachment(id, bytes) ?: return false
        updateItem(cur.copy(attachments = cur.attachments + name))
        lastMsg = "Photo attached"
        return true
    }

    fun removePhotoFromItem(id: String, name: String) {
        loadAllNow()
        val cur = items.firstOrNull { it.id == id } ?: return
        removeAttachmentFile(name)
        updateItem(cur.copy(attachments = cur.attachments - name))
        lastMsg = "Photo removed"
    }

    // Copy an item: same fields and tags, a " (copy)" title and its own id, no history.
    // Attached photos are copied into their own encrypted files so deleting one copy spares the other.
    fun duplicateItem(id: String): String? {
        loadAllNow()
        val old = items.firstOrNull { it.id == id && it.deletedAt == 0L } ?: return null
        val now = System.currentTimeMillis()
        val newId = UUID.randomUUID().toString()
        val newAtts = ArrayList<String>()
        for (n in old.attachments) {
            val bytes = readAttachment(n)
            if (bytes != null) {
                val copied = addAttachment(newId, bytes)
                if (copied != null) newAtts.add(copied)
            }
        }
        val copy = old.copy(
            id = newId,
            title = (old.displayTitle() + " (copy)").take(80),
            createdAt = now,
            updatedAt = now,
            history = emptyList(),
            autoSaved = false,
            attachments = newAtts
        )
        addItem(copy)
        lastMsg = "Duplicated ${old.displayTitle()}"
        return copy.id
    }

    fun itemsWithTwoFactor(): List<VItem> = items.filter { it.deletedAt == 0L && it.value("totp").isNotBlank() }

    fun undoAutoItem(id: String) {
        val it = items.firstOrNull { it.id == id } ?: return
        if (it.type == ItemType.WIFI) {
            val cur = prefs.getStringSet("wifi_skip", emptySet()) ?: emptySet()
            prefs.edit().putStringSet("wifi_skip", cur + it.title).apply()
        }
        deleteForever(id)
    }

    fun toggleFav(id: String) {
        items = items.map { if (it.id == id) it.copy(favorite = !it.favorite) else it }
        save()
    }

    fun restoreHistory(itemId: String, entry: HistoryEntry) {
        loadAllNow()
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
        val withPw = items.filter { it.deletedAt == 0L && it.password().isNotEmpty() }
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

    // ---------- expiry watch ----------
    // Cards, IDs and passports whose saved expiry date has passed or is within the next 60 days.
    fun expiringItems(): List<Pair<VItem, ExpiryInfo>> {
        loadAllNow()
        val out = ArrayList<Pair<VItem, ExpiryInfo>>()
        for (it in items) {
            if (it.deletedAt != 0L) continue
            val raw = it.value("expiry")
            if (raw.isBlank()) continue
            val info = ExpiryUtil.parse(raw) ?: continue
            if (info.expired || info.soon) out.add(it to info)
        }
        return out.sortedBy { it.second.daysLeft }
    }

    // One tap on a weak password: replace it with a fresh 20-character password, keep the old one in history.
    fun replaceWithGeneratedPassword(id: String): String? {
        loadAllNow()
        val cur = items.firstOrNull { it.id == id && it.deletedAt == 0L } ?: return null
        val pw = PassUtil.generatePassword(20, true, true, true, true, true)
        val fs = cur.fields.map { f -> if (f.key == "password") f.copy(value = pw) else f }
        updateItem(cur.copy(fields = fs))
        copyText(pw, "New password copied")
        lastMsg = "New password for ${cur.displayTitle()} generated and copied"
        return pw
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

    // ---------- AUTO-SAVE ----------
    private fun looksLikeSecret(text: String): Boolean {
        val t = text.trim()
        if (t.length < 8 || t.length > 72) return false
        if (t.contains(' ') || t.contains('\n') || t.contains('\t')) return false
        if (t.startsWith("http://") || t.startsWith("https://") || t.startsWith("content://")) return false
        var classes = 0
        if (t.any { it.isLowerCase() }) classes++
        if (t.any { it.isUpperCase() }) classes++
        if (t.any { it.isDigit() }) classes++
        if (t.any { !it.isLetterOrDigit() }) classes++
        return classes >= 3 || (classes == 2 && t.length >= 12)
    }

    private fun sha256(s: String): String {
        return try {
            val d = MessageDigest.getInstance("SHA-256").digest(s.toByteArray())
            d.joinToString("") { "%02x".format(it) }
        } catch (_: Throwable) {
            s
        }
    }

    fun currentWifiSsid(): String? {
        return try {
            if (Build.VERSION.SDK_INT >= 23 &&
                appCtx.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED
            ) return null
            val cm = appCtx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val net = cm.activeNetwork ?: return null
            val caps = cm.getNetworkCapabilities(net) ?: return null
            if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) return null
            @Suppress("DEPRECATION")
            val wm = appCtx.getSystemService(Context.WIFI_SERVICE) as WifiManager
            @Suppress("DEPRECATION")
            val raw = wm.connectionInfo?.ssid ?: return null
            val s = raw.trim('"')
            if (s.isEmpty() || s == "<unknown ssid>" || s == "0x") null else s
        } catch (_: Throwable) {
            null
        }
    }

    fun autoSaveWifiIfNeeded(ssid: String): Boolean {
        if (ssid.isBlank() || ssid == "<unknown ssid>") return false
        loadAllNow()
        val skip = prefs.getStringSet("wifi_skip", emptySet()) ?: emptySet()
        if (skip.contains(ssid)) return false
        if (items.any { it.type == ItemType.WIFI && it.title.equals(ssid, ignoreCase = true) }) return false
        val fs = fieldDefs(ItemType.WIFI).map { d ->
            val v = when (d.key) {
                "security" -> "WPA2/WPA3"
                "notes" -> "Auto-saved when this phone joined the network. Android doesn't share Wi-Fi passwords with apps, so add the password here once."
                else -> ""
            }
            VField(d.key, d.label, v, d.kind)
        }
        val now = System.currentTimeMillis()
        addItem(
            VItem(
                id = UUID.randomUUID().toString(), type = ItemType.WIFI, title = ssid, fields = fs,
                tags = listOf("AUTO"), favorite = false, createdAt = now, updatedAt = now,
                history = emptyList(), autoSaved = true
            )
        )
        lastMsg = "Auto-saved Wi-Fi: $ssid"
        return true
    }

    fun autoScanWifi() {
        if (!autoWifi || !unlocked) return
        try {
            val ssid = currentWifiSsid() ?: return
            autoSaveWifiIfNeeded(ssid)
        } catch (_: Throwable) {
        }
    }

    fun autoSaveClipboardIfNeeded(text: String?, label: String? = null): Boolean {
        if (!autoClipboard || !unlocked) return false
        val t = text?.trim() ?: return false
        if (label == "Keyring secret") return false
        if (!looksLikeSecret(t)) return false
        val h = sha256(t)
        if (prefs.getString("clip_last_hash", "") == h) return false
        loadAllNow()
        if (items.any { it.value("body") == t }) return false
        prefs.edit().putString("clip_last_hash", h).apply()
        val fs = fieldDefs(ItemType.NOTE).map { d -> VField(d.key, d.label, if (d.key == "body") t else "", d.kind) }
        val now = System.currentTimeMillis()
        val title = "Copied password " + SimpleDateFormat("HH:mm", Locale.US).format(Date(now))
        addItem(
            VItem(
                id = UUID.randomUUID().toString(), type = ItemType.NOTE, title = title, fields = fs,
                tags = listOf("AUTO"), favorite = false, createdAt = now, updatedAt = now,
                history = emptyList(), autoSaved = true
            )
        )
        lastMsg = "Auto-saved copied text"
        return true
    }

    fun autoScanClipboard() {
        if (!autoClipboard || !unlocked) return
        try {
            val cm = appCtx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val clip = cm.primaryClip ?: return
            val label = clip.description?.label?.toString()
            if (clip.itemCount <= 0) return
            val item = clip.getItemAt(0)
            val t = item?.text?.toString() ?: item?.htmlText ?: item?.uri?.toString()
            autoSaveClipboardIfNeeded(t, label)
        } catch (_: Throwable) {
        }
    }

    // Demo for the TRY CLIPBOARD DETECT button: runs the same detector on a sample copied password.
    fun tryClipSample() {
        if (!autoClipboard) {
            lastMsg = "Turn on Clipboard passwords first"
            return
        }
        val sample = "Ace#Sample9876"
        loadAllNow()
        if (items.any { it.value("body") == sample }) {
            lastMsg = "Sample already saved"
            return
        }
        val fs = fieldDefs(ItemType.NOTE).map { d -> VField(d.key, d.label, if (d.key == "body") sample else "", d.kind) }
        val now = System.currentTimeMillis()
        addItem(
            VItem(
                id = UUID.randomUUID().toString(), type = ItemType.NOTE, title = "Copied password (sample)",
                fields = fs, tags = listOf("AUTO"), favorite = false, createdAt = now, updatedAt = now,
                history = emptyList(), autoSaved = true
            )
        )
        lastMsg = "Auto-saved copied text"
    }

    // ---------- autofill save ----------
    fun loginForSave(appLabel: String, domain: String?, username: String): VItem? {
        val u = username.trim()
        if (u.isEmpty()) return null
        val label = appLabel.lowercase().trim()
        val dom = domain?.lowercase()?.removePrefix("www.")?.substringBefore("/") ?: ""
        val domBase = dom.substringBefore(".")
        return items.firstOrNull {
            it.deletedAt == 0L && it.type == ItemType.LOGIN && it.username().equals(u, ignoreCase = true) &&
                ((dom.isNotEmpty() && (it.value("url").lowercase().contains(dom) || (domBase.length >= 3 && it.title.lowercase().contains(domBase)))) ||
                    (label.isNotEmpty() && (it.title.lowercase() == label || it.title.lowercase().contains(label))))
        }
    }

    fun saveLoginFromPrompt(
        appLabel: String,
        domain: String?,
        username: String,
        password: String,
        updateId: String? = null,
        auto: Boolean = false
    ): VItem {
        loadAllNow()
        val url = if (!domain.isNullOrEmpty()) "https://${domain.removePrefix("www.")}" else ""
        if (updateId != null) {
            val old = items.firstOrNull { it.id == updateId }
            if (old != null) {
                val fs = old.fields.map { f ->
                    when (f.key) {
                        "password" -> f.copy(value = password)
                        "username" -> if (username.isNotEmpty()) f.copy(value = username) else f
                        "url" -> if (url.isNotEmpty() && f.value.isEmpty()) f.copy(value = url) else f
                        else -> f
                    }
                }
                updateItem(old.copy(fields = fs))
                return old.copy(fields = fs)
            }
        }
        val title = appLabel.ifBlank { domain?.removePrefix("www.") ?: "Saved login" }
        val vals = mapOf("username" to username, "password" to password, "url" to url, "notes" to "")
        val fs = fieldDefs(ItemType.LOGIN).map { d -> VField(d.key, d.label, vals[d.key] ?: "", d.kind) }
        val now = System.currentTimeMillis()
        val item = VItem(
            id = UUID.randomUUID().toString(), type = ItemType.LOGIN, title = title, fields = fs,
            tags = if (auto) listOf("AUTO") else emptyList(), favorite = false,
            createdAt = now, updatedAt = now, history = emptyList(), autoSaved = auto
        )
        addItem(item)
        return item
    }

    // ---------- encrypted single-item share ----------
    // One item sealed into a text block: PBKDF2(passphrase) + AES-256-GCM. The passphrase is never
    // inside the text, so it has to be sent another way (or said out loud).
    fun exportShareText(item: VItem, passphrase: String): String? {
        return try {
            val salt = Crypto.randomBytes(16)
            val key = Crypto.deriveKey(passphrase, salt, 100_000)
            val payload = JSONObject().put("v", 1).put("item", item.toJson()).toString()
            val blob = Crypto.encrypt(key, payload.toByteArray())
            val o = JSONObject().put("s", B64.enc(salt)).put("i", B64.enc(blob.iv)).put("c", B64.enc(blob.ct))
            SHARE_PREFIX + B64.enc(o.toString().toByteArray())
        } catch (_: Throwable) {
            null
        }
    }

    fun importShareText(text: String, passphrase: String): Int {
        return try {
            val t = text.trim()
            if (!t.startsWith(SHARE_PREFIX)) return 0
            val raw = String(B64.dec(t.removePrefix(SHARE_PREFIX).trim()))
            val o = JSONObject(raw)
            val salt = B64.dec(o.getString("s"))
            val key = Crypto.deriveKey(passphrase, salt, 100_000)
            val blob = Crypto.Blob(B64.dec(o.getString("i")), B64.dec(o.getString("c")))
            val plain = Crypto.decrypt(key, blob)
            val src = JSONObject(String(plain)).optJSONObject("item") ?: return 0
            val item = VItem.fromJson(src)
            val now = System.currentTimeMillis()
            val copy = item.copy(
                id = UUID.randomUUID().toString(), createdAt = now, updatedAt = now,
                history = emptyList(), deletedAt = 0L, autoSaved = false, attachments = emptyList()
            )
            addItem(copy)
            lastMsg = "Imported shared item: ${copy.displayTitle()}"
            1
        } catch (_: Throwable) {
            0
        }
    }

    // ---------- HOTP counters (for otpauth://hotp/ keys) ----------
    fun hotpCounter(id: String, start: Long): Long = prefs.getLong("hotp_$id", start)

    fun bumpHotpCounter(id: String, start: Long): Long {
        val next = prefs.getLong("hotp_$id", start) + 1
        prefs.edit().putLong("hotp_$id", next).apply()
        rev += 1
        return next
    }

    // ---------- backup ----------
    // Plain, unencrypted CSV of every item (wallets, spreadsheets, another manager).
    // Written into the app's export folder; the screen warns before sharing it.
    fun exportCsv(): String? {
        loadAllNow()
        return try {
            val sb = StringBuilder()
            sb.append("name,type,username,password,url,notes,tags\n")
            for (it in items.filter { it.deletedAt == 0L }) {
                val row = listOf(
                    it.displayTitle(), it.type.label, it.username(), it.password(),
                    it.value("url").ifEmpty { it.value("website") }, it.value("notes"),
                    it.tags.joinToString("; ")
                )
                sb.append(row.joinToString(",") { c -> csvCell(c) }).append("\n")
            }
            backupDir.mkdirs()
            val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date())
            val f = File(backupDir, "keyring-plain-$stamp.csv")
            f.writeText(sb.toString())
            lastMsg = "CSV export written"
            f.absolutePath
        } catch (_: Throwable) {
            null
        }
    }

    private fun csvCell(v: String): String {
        val needs = v.contains(',') || v.contains('"') || v.contains('\n') || v.contains('\r')
        val body = v.replace("\"", "\"\"")
        return if (needs) "\"$body\"" else body
    }

    // Copies a file the app wrote into the phone's own Downloads folder so it survives
    // clearing app data and shows up in any file manager. Returns the name it was saved as.
    fun saveToDownloads(path: String): String? {
        return try {
            val src = File(path)
            if (!src.exists()) return null
            val name = src.name
            if (Build.VERSION.SDK_INT >= 29) {
                val cv = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                    put(MediaStore.MediaColumns.MIME_TYPE, "application/octet-stream")
                    put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Keyring")
                }
                val uri = appCtx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv) ?: return null
                appCtx.contentResolver.openOutputStream(uri)?.use { out -> src.inputStream().use { it.copyTo(out) } } ?: return null
                lastMsg = "Saved to Downloads/Keyring"
                name
            } else {
                @Suppress("DEPRECATION")
                val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "Keyring")
                dir.mkdirs()
                val dst = File(dir, name)
                src.inputStream().use { inp -> dst.outputStream().use { out -> inp.copyTo(out) } }
                lastMsg = "Saved to Downloads/Keyring"
                dst.absolutePath
            }
        } catch (_: Throwable) {
            null
        }
    }

    // Bitwarden's "export vault" JSON (unencrypted .json). Only login items are imported.
    fun importBitwardenJson(text: String): Int {
        loadAllNow()
        return try {
            val root = JSONObject(text)
            val arr = root.optJSONArray("items") ?: return 0
            val cur = items.toMutableList()
            val now = System.currentTimeMillis()
            var added = 0
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                if (o.optString("type").equals("login", ignoreCase = true).not()) {
                    val numericType = o.optInt("type", -1)
                    if (numericType != 1) continue
                }
                val login = o.optJSONObject("login") ?: continue
                val user = login.optString("username")
                val pass = login.optString("password")
                if (user.isBlank() && pass.isBlank()) continue
                var url = ""
                val uris = login.optJSONArray("uris")
                if (uris != null && uris.length() > 0) {
                    url = uris.optJSONObject(0)?.optString("uri") ?: ""
                }
                val title = o.optString("name").ifBlank {
                    url.removePrefix("https://").removePrefix("http://").substringBefore("/").ifEmpty { "Imported login" }
                }
                val notes = o.optString("notes")
                val vals = mapOf("username" to user, "password" to pass, "url" to url, "notes" to notes)
                val fs = fieldDefs(ItemType.LOGIN).map { d -> VField(d.key, d.label, vals[d.key] ?: "", d.kind) }
                val tags = ArrayList<String>()
                val folders = o.optString("folderId")
                if (folders.isNotBlank()) tags.add("imported")
                cur.add(VItem(UUID.randomUUID().toString(), ItemType.LOGIN, title, fs, tags, false, now, now, emptyList()))
                loaded.add(cur.last().id)
                added++
            }
            if (added > 0) {
                items = cur
                save()
                lastMsg = "Imported $added logins"
            }
            added
        } catch (_: Throwable) {
            0
        }
    }

    fun exportBackup(password: String): String? {
        loadAllNow()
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
            prefs.edit().putLong("last_backup_at", System.currentTimeMillis()).apply()
            rev += 1
            f.absolutePath
        } catch (_: Throwable) {
            null
        }
    }

    fun lastBackupAt(): Long = prefs.getLong("last_backup_at", 0L)

    fun importBackup(raw: String, password: String): Int? {
        loadAllNow()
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
                // Photos are not inside a backup file, so drop any attachment names from another vault.
                val copy = if (cur.any { c -> c.id == it.id }) it.copy(id = UUID.randomUUID().toString(), attachments = emptyList())
                else it.copy(attachments = emptyList())
                cur.add(copy)
                loaded.add(copy.id)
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
        loadAllNow()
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
            val item = VItem(UUID.randomUUID().toString(), ItemType.LOGIN, title, fs, tags, false, now, now, emptyList())
            cur.add(item)
            loaded.add(item.id)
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
        loadAllNow()
        val live = items.filter { it.deletedAt == 0L }
        val sb = StringBuilder()
        sb.appendLine("Keyring vault summary (redacted, no passwords shown)")
        sb.appendLine("Items: ${live.size}")
        for (t in ItemType.values()) {
            val list = live.filter { it.type == t }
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

    companion object {
        const val TAG = "KeyringTiming"
        const val SHARE_PREFIX = "KEYRING-SHARE-1:"
        const val TRASH_KEEP_DAYS = 30
    }
}
