package com.ace.keyring

import java.net.URLDecoder
import java.nio.ByteBuffer
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

// What a 2FA key is: the secret plus the settings an otpauth:// link can carry.
data class TotpSpec(
    val secret: String,
    val digits: Int = 6,
    val algorithm: String = "SHA1",
    val period: Int = 30,
    val counter: Long = 0L,
    val isHotp: Boolean = false
)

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

    // Reads a plain base32 secret or a whole otpauth:// link (totp or hotp, with digits, algorithm,
    // period and counter when the link has them). Returns null when the secret is not valid base32.
    fun parse(raw: String): TotpSpec? {
        val s = raw.trim()
        if (s.isEmpty()) return null
        if (s.startsWith("otpauth://", ignoreCase = true)) {
            val q = s.substringAfter('?', "")
            val params = HashMap<String, String>()
            for (pair in q.split('&')) {
                val i = pair.indexOf('=')
                if (i > 0) {
                    val k = pair.substring(0, i).lowercase()
                    val v = try {
                        URLDecoder.decode(pair.substring(i + 1), "UTF-8")
                    } catch (_: Throwable) {
                        pair.substring(i + 1)
                    }
                    params[k] = v
                }
            }
            val sec = params["secret"] ?: return null
            val norm = normalise(sec)
            if (decodeBase32(norm) == null) return null
            val isHotp = s.startsWith("otpauth://hotp", ignoreCase = true)
            val digits = when (params["digits"]?.toIntOrNull()) {
                8 -> 8
                7 -> 7
                else -> 6
            }
            val algo = when (params["algorithm"]?.uppercase()?.replace("-", "")) {
                "SHA256" -> "SHA256"
                "SHA512" -> "SHA512"
                else -> "SHA1"
            }
            val per = period(params["period"]?.toIntOrNull() ?: 30)
            val counter = params["counter"]?.toLongOrNull() ?: 0L
            return TotpSpec(norm, digits, algo, per, counter, isHotp)
        }
        val n = normalise(s)
        if (n.length < 8 || decodeBase32(n) == null) return null
        return TotpSpec(n)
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

    fun hotp(secret: ByteArray, counter: Long, digits: Int = 6, algorithm: String = "SHA1"): String {
        val macName = when (algorithm.uppercase()) {
            "SHA256" -> "HmacSHA256"
            "SHA512" -> "HmacSHA512"
            else -> "HmacSHA1"
        }
        val msg = ByteBuffer.allocate(8).putLong(counter).array()
        val mac = Mac.getInstance(macName)
        mac.init(SecretKeySpec(secret, macName))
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

    // 6, 7 or 8 digit code for a parsed key. TOTP uses the clock; HOTP uses counterOverride (or the link's counter).
    fun code(spec: TotpSpec, nowMs: Long, counterOverride: Long? = null): String {
        val key = decodeBase32(spec.secret) ?: return ""
        return try {
            val c = if (spec.isHotp) (counterOverride ?: spec.counter) else stepAt(nowMs, spec.period)
            hotp(key, c, spec.digits, spec.algorithm)
        } catch (_: Throwable) {
            ""
        }
    }

    // Returns the code for a stored secret, or "" when the secret is not valid base32.
    fun code(secretRaw: String, nowMs: Long, periodSec: Int = 30, digits: Int = 6): String {
        val spec = parse(secretRaw) ?: return ""
        val adjusted = if (spec.secret == normalise(secretRaw)) spec.copy(digits = if (digits == 6) spec.digits else digits, period = if (periodSec == 30) spec.period else period(periodSec)) else spec
        return code(adjusted, nowMs)
    }

    fun isSecret(raw: String): Boolean = parse(raw) != null

    // Groups the digits the way authenticator apps show them: 123 456 or 1234 5678.
    fun format(code: String): String = when (code.length) {
        6 -> code.substring(0, 3) + " " + code.substring(3)
        7 -> code.substring(0, 3) + " " + code.substring(3)
        8 -> code.substring(0, 4) + " " + code.substring(4)
        else -> code
    }
}
