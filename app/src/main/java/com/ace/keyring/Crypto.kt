package com.ace.keyring

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONObject
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

object B64 {
    fun enc(b: ByteArray): String = Base64.encodeToString(b, Base64.NO_WRAP)
    fun dec(s: String): ByteArray = Base64.decode(s, Base64.NO_WRAP)
}

object Crypto {
    // 40,000 iterations of PBKDF2-HMAC-SHA256: strong for a 6-digit PIN because the vault key is also
    // wrapped by the Android Keystore, and fast enough to unlock in well under a second on a low-end phone
    // (120,000 took several seconds on Ace's Moto Z2 Play). Old vaults re-key to this on the next unlock.
    const val PBKDF2_ITER = 40_000
    private const val GCM_TAG = 128
    private const val KS = "AndroidKeyStore"
    private const val KEY_ALIAS = "keyring_vault_kek"
    private const val REC_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
    private val rnd = SecureRandom()

    data class Blob(val iv: ByteArray, val ct: ByteArray) {
        fun toJson(): JSONObject = JSONObject().put("iv", B64.enc(iv)).put("ct", B64.enc(ct))
    }

    fun blobFrom(o: JSONObject): Blob = Blob(B64.dec(o.getString("iv")), B64.dec(o.getString("ct")))

    fun randomBytes(n: Int): ByteArray {
        val b = ByteArray(n)
        rnd.nextBytes(b)
        return b
    }

    fun deriveKey(pass: String, salt: ByteArray, iter: Int = PBKDF2_ITER): ByteArray {
        val spec = PBEKeySpec(pass.toCharArray(), salt, iter, 256)
        val f = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        return f.generateSecret(spec).encoded
    }

    fun encrypt(key: ByteArray, plain: ByteArray): Blob {
        val iv = randomBytes(12)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(GCM_TAG, iv))
        return Blob(iv, c.doFinal(plain))
    }

    fun decrypt(key: ByteArray, blob: Blob): ByteArray {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(GCM_TAG, blob.iv))
        return c.doFinal(blob.ct)
    }

    private fun getOrCreateKeystoreKey(): SecretKey {
        val ks = KeyStore.getInstance(KS).apply { load(null) }
        val existing = ks.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KS)
        val spec = KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .build()
        gen.init(spec)
        return gen.generateKey()
    }

    fun keystoreEncrypt(plain: ByteArray): Blob {
        val key = getOrCreateKeystoreKey()
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key)
        return Blob(c.iv, c.doFinal(plain))
    }

    fun keystoreDecrypt(blob: Blob): ByteArray {
        val ks = KeyStore.getInstance(KS).apply { load(null) }
        val key = ks.getKey(KEY_ALIAS, null) as? SecretKey ?: throw IllegalStateException("no keystore key")
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG, blob.iv))
        return c.doFinal(blob.ct)
    }

    fun newRecoveryCode(): String {
        val sb = StringBuilder()
        for (g in 0 until 4) {
            if (g > 0) sb.append('-')
            for (i in 0 until 4) sb.append(REC_ALPHABET[rnd.nextInt(REC_ALPHABET.length)])
        }
        return sb.toString()
    }

    fun normalizeRecovery(code: String): String = code.uppercase().filter { it.isLetterOrDigit() }
}
