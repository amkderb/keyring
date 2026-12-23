package com.ace.keyring

import java.nio.ByteBuffer
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

// Offline TOTP (RFC 6238) / HOTP (RFC 4226): what an authenticator app does, without any network.
object Totp {
    private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"

    // TOTP secrets are almost always given as base32. Spaces, dashes and the
    // "otpauth://totp/...?secret=XXXX" wrapper are tolerated.
    fun normalise(raw: String): String {
        var s = raw.trim()
        val marker = s.indexOf("secret=", ignoreCase = true)
        if (s.startsWith("otpauth://", ignoreCase = true) && marker >= 0) {
            s = s.substring(marker + 7)
            val amp = s.indexOf('&')
            if (amp >= 0) s = s.substring(0, amp)
        }
        return s.uppercase().filter { it in ALPHABET || it == '=' || it == ' ' || it == '-' }
            .replace(" ", "").replace("-", "").replace("=", "")
    }

    fun decodeBase32(input: String): ByteArray? {
        val s = normalise(input)
        if (s.isEmpty()) return null
        var buffer = 0
        var bitsLeft = 0
        val out = ArrayList<Byte>(s.length * 5 / 8)
        for (c in s) {
            val v = ALPHABET.indexOf(c)
            if (v < 0) return null
            buffer = (buffer shl 5) or v
            bitsLeft += 5
            if (bitsLeft >= 8) {
                out.add(((buffer shr (bitsLeft - 8)) and 0xFF).toByte())
                bitsLeft -= 8
            }
        }
        if (out.isEmpty()) return null
        return out.toByteArray()
    }

    fun hotp(secret: ByteArray, counter: Long, digits: Int = 6): String {
        val msg = ByteBuffer.allocate(8).putLong(counter).array()
        val mac = Mac.getInstance("HmacSHA1")
        mac.init(SecretKeySpec(secret, "HmacSHA1"))
        val hash = mac.doFinal(msg)
        val offset = hash[hash.size - 1].toInt() and 0x0F
        val bin = ((hash[offset].toInt() and 0x7F) shl 24) or
            ((hash[offset + 1].toInt() and 0xFF) shl 16) or
            ((hash[offset + 2].toInt() and 0xFF) shl 8) or
            (hash[offset + 3].toInt() and 0xFF)
        var code = bin.toLong() % pow10(digits)
        val sb = StringBuilder()
        while (sb.length < digits) {
            sb.append(code % 10)
            code /= 10
        }
        return sb.reverse().toString()
    }

    private fun pow10(d: Int): Long {
        var p = 1L
        for (i in 0 until d) p *= 10
        return p
    }

    fun period(seconds: Int): Int = if (seconds in 10..120) seconds else 30

    fun stepAt(nowMs: Long, periodSec: Int = 30): Long = (nowMs / 1000L) / period(periodSec)

    fun secondsLeft(nowMs: Long, periodSec: Int = 30): Int {
        val p = period(periodSec)
        return (p - ((nowMs / 1000L) % p)).toInt()
    }

    // Returns the 6-digit code for a stored secret, or "" when the secret is not valid base32.
    fun code(secretRaw: String, nowMs: Long, periodSec: Int = 30, digits: Int = 6): String {
        val key = decodeBase32(secretRaw) ?: return ""
        return try {
            hotp(key, stepAt(nowMs, periodSec), digits)
        } catch (_: Throwable) {
            ""
        }
    }

    fun isSecret(raw: String): Boolean {
        val s = normalise(raw)
        return s.length >= 8 && decodeBase32(s) != null
    }
}
