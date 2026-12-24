package com.ace.keyring

import java.util.Calendar

data class ExpiryInfo(val raw: String, val endAt: Long, val daysLeft: Int) {
    val expired: Boolean get() = daysLeft < 0
    val soon: Boolean get() = daysLeft in 0..60

    fun label(): String = when {
        expired -> "EXPIRED"
        soon -> "EXPIRING SOON"
        else -> "OK"
    }

    fun detail(): String = when {
        expired -> {
            val d = -daysLeft
            if (d == 1) "expired 1 day ago" else "expired $d days ago"
        }
        daysLeft == 0 -> "expires today"
        daysLeft == 1 -> "expires in 1 day"
        else -> "expires in $daysLeft days"
    }
}

// Reads the expiry text people actually type on cards, IDs and passports:
// MM/YY or MM/YYYY (whole month, like a card), YYYY-MM-DD / YYYY/MM/DD, and DD/MM/YYYY or DD-MM-YYYY.
object ExpiryUtil {
    fun parse(raw: String, now: Long = System.currentTimeMillis()): ExpiryInfo? {
        val s = raw.trim()
        if (s.isEmpty()) return null
        val cal = Calendar.getInstance()
        cal.timeInMillis = now
        cal.set(Calendar.HOUR_OF_DAY, 23)
        cal.set(Calendar.MINUTE, 59)
        cal.set(Calendar.SECOND, 59)
        cal.set(Calendar.MILLISECOND, 0)
        val m1 = Regex("""^(\d{1,2})\s*/\s*(\d{2}|\d{4})$""").find(s)
        if (m1 != null) {
            val m = m1.groupValues[1].toInt()
            val yy = m1.groupValues[2].toInt()
            if (m !in 1..12) return null
            val y = if (yy < 100) 2000 + yy else yy
            cal.set(Calendar.YEAR, y)
            cal.set(Calendar.MONTH, m - 1)
            cal.set(Calendar.DAY_OF_MONTH, cal.getActualMaximum(Calendar.DAY_OF_MONTH))
        } else {
            val m2 = Regex("""^(\d{4})[-/](\d{1,2})[-/](\d{1,2})$""").find(s)
            if (m2 != null) {
                val y = m2.groupValues[1].toInt()
                val m = m2.groupValues[2].toInt()
                val d = m2.groupValues[3].toInt()
                if (m !in 1..12) return null
                cal.set(Calendar.YEAR, y)
                cal.set(Calendar.MONTH, m - 1)
                cal.set(Calendar.DAY_OF_MONTH, d.coerceIn(1, cal.getActualMaximum(Calendar.DAY_OF_MONTH)))
            } else {
                val m3 = Regex("""^(\d{1,2})[-/](\d{1,2})[-/](\d{4})$""").find(s)
                if (m3 == null) return null
                val d = m3.groupValues[1].toInt()
                val m = m3.groupValues[2].toInt()
                val y = m3.groupValues[3].toInt()
                if (m !in 1..12) return null
                cal.set(Calendar.YEAR, y)
                cal.set(Calendar.MONTH, m - 1)
                cal.set(Calendar.DAY_OF_MONTH, d.coerceIn(1, cal.getActualMaximum(Calendar.DAY_OF_MONTH)))
            }
        }
        val end = cal.timeInMillis
        val today = Calendar.getInstance().apply {
            timeInMillis = now
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val days = Math.floorDiv(end - today, 24L * 3600L * 1000L).toInt()
        return ExpiryInfo(s, end, days)
    }
}
