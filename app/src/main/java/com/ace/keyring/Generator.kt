package com.ace.keyring

import androidx.compose.ui.graphics.Color
import java.security.SecureRandom
import kotlin.math.ln

data class PwStrength(val bits: Double, val label: String, val crack: String, val level: Int, val pct: Float)

object PassUtil {
    private val rnd = SecureRandom()
    private const val AMBIG = "Il1O0o"

    val WORDS = listOf(
        "amber", "anchor", "apple", "arrow", "atlas", "autumn", "baker", "balcony", "banana", "basket",
        "beacon", "beetle", "bench", "berry", "bicycle", "bishop", "blanket", "blossom", "bottle", "breeze",
        "bridge", "bronze", "bubble", "bucket", "butter", "cabin", "cactus", "camera", "candle", "canyon",
        "caramel", "carpet", "castle", "cedar", "cello", "chalk", "cherry", "chimney", "cinnamon", "cobalt",
        "coconut", "comet", "compass", "cookie", "copper", "coral", "cotton", "crater", "crayon", "crystal",
        "daisy", "dolphin", "donut", "dragon", "drum", "eagle", "ember", "emerald", "engine", "falcon",
        "feather", "fiddle", "forest", "fossil", "fountain", "fox", "galaxy", "garden", "garlic", "ginger",
        "giraffe", "glacier", "globe", "gold", "granite", "grape", "gravel", "guitar", "harbor", "hazel",
        "helmet", "heron", "hickory", "honey", "horizon", "island", "ivory", "jacket", "jaguar", "jasmine",
        "jelly", "jewel", "jungle", "kayak", "kettle", "keyboard", "kingdom", "kiwi", "koala", "lagoon",
        "lantern", "laptop", "lavender", "lemon", "leopard", "library", "lily", "linen", "lion", "lizard",
        "lobster", "locket", "lotus", "lumber", "magnet", "mango", "maple", "marble", "meadow", "melon",
        "meteor", "mint", "mirror", "monkey", "moon", "mosaic", "mountain", "muffin", "nectar", "needle",
        "nickel", "noodle", "north", "nutmeg", "oak", "oasis", "ocean", "olive", "onyx", "opal",
        "orange", "orbit", "orchid", "otter", "owl", "oyster", "paddle", "palace", "panda", "paper",
        "parrot", "peach", "pearl", "pebble", "pelican", "pencil", "penguin", "pepper", "petal", "piano",
        "pillow", "pine", "planet", "plum", "pocket", "pollen", "potion", "prairie", "prism", "puddle",
        "pumpkin", "puzzle", "quartz", "quill", "rabbit", "raccoon", "radish", "rainbow", "raven", "ribbon",
        "river", "robin", "rocket", "rose", "ruby", "saddle", "saffron", "sailor", "salmon", "sapphire",
        "scarlet", "shadow", "shell", "sherbet", "shore", "signal", "silver", "sketch", "sloth", "snow",
        "socket", "sorbet", "sparrow", "spider", "spiral", "sponge", "spruce", "square", "stamp", "star",
        "statue", "stone", "storm", "stream", "summit", "sunset", "swallow", "sweater", "table", "tango",
        "teapot", "temple", "thistle", "thunder", "tiger", "timber", "tissue", "toffee", "tomato", "topaz",
        "torch", "toucan", "tower", "trail", "train", "treasure", "tulip", "tundra", "turtle", "umbrella",
        "unicorn", "valley", "velvet", "violet", "violin", "voyage", "walnut", "walrus", "water", "weasel",
        "whale", "wheat", "willow", "window", "winter", "wizard", "wombat", "yacht", "yarn", "yellow", "zenith"
    )

    private fun clean(s: String, noAmbiguous: Boolean): String = if (noAmbiguous) s.filter { it !in AMBIG } else s

    fun generatePassword(
        length: Int,
        upper: Boolean,
        lower: Boolean,
        digits: Boolean,
        symbols: Boolean,
        noAmbiguous: Boolean
    ): String {
        val sets = ArrayList<String>()
        if (lower) sets.add(clean("abcdefghijklmnopqrstuvwxyz", noAmbiguous))
        if (upper) sets.add(clean("ABCDEFGHIJKLMNOPQRSTUVWXYZ", noAmbiguous))
        if (digits) sets.add(clean("0123456789", noAmbiguous))
        if (symbols) sets.add(clean("!@#$%^&*()-_=+[]{};:,.?/", noAmbiguous))
        if (sets.isEmpty()) sets.add(clean("abcdefghijklmnopqrstuvwxyz", noAmbiguous))
        val all = sets.joinToString("")
        val len = length.coerceIn(4, 128)
        val chars = ArrayList<Char>()
        if (len >= sets.size) {
            for (s in sets) chars.add(s[rnd.nextInt(s.length)])
        }
        while (chars.size < len) chars.add(all[rnd.nextInt(all.length)])
        for (i in chars.indices.reversed()) {
            val j = rnd.nextInt(i + 1)
            val t = chars[i]
            chars[i] = chars[j]
            chars[j] = t
        }
        return chars.joinToString("")
    }

    fun generatePassphrase(wordCount: Int, sep: String, capitalise: Boolean, addNumber: Boolean): String {
        val n = wordCount.coerceIn(2, 12)
        val parts = ArrayList<String>()
        for (i in 0 until n) {
            val w = WORDS[rnd.nextInt(WORDS.size)]
            parts.add(if (capitalise) w[0].uppercaseChar() + w.substring(1) else w)
        }
        var s = parts.joinToString(sep)
        if (addNumber) s = s + sep + rnd.nextInt(100).toString()
        return s
    }

    fun charsetSize(pw: String): Int {
        var pool = 0
        if (pw.any { it in 'a'..'z' }) pool += 26
        if (pw.any { it in 'A'..'Z' }) pool += 26
        if (pw.any { it in '0'..'9' }) pool += 10
        if (pw.any { !it.isLetterOrDigit() }) pool += 33
        return if (pool == 0) 1 else pool
    }

    fun entropyBits(pw: String): Double = if (pw.isEmpty()) 0.0 else pw.length * (ln(charsetSize(pw).toDouble()) / ln(2.0))

    fun strength(pw: String): PwStrength {
        if (pw.isEmpty()) return PwStrength(0.0, "Empty", "", 0, 0f)
        val bits = entropyBits(pw)
        val seconds = if (bits - 1.0 > 1000.0) Double.POSITIVE_INFINITY else Math.pow(2.0, bits - 1.0) / 1e10
        val crack = when {
            seconds < 1.0 -> "instantly"
            seconds < 60.0 -> "under a minute"
            seconds < 3600.0 -> "${(seconds / 60).toLong()} minutes"
            seconds < 86400.0 -> "${(seconds / 3600).toLong()} hours"
            seconds < 86400.0 * 30 -> "${(seconds / 86400).toLong()} days"
            seconds < 86400.0 * 365 -> "${(seconds / (86400.0 * 30)).toLong()} months"
            seconds < 86400.0 * 365 * 100 -> "${(seconds / (86400.0 * 365)).toLong()} years"
            else -> "centuries"
        }
        val label = when {
            bits < 28.0 -> "Very weak"
            bits < 40.0 -> "Weak"
            bits < 60.0 -> "Fair"
            bits < 80.0 -> "Strong"
            else -> "Very strong"
        }
        val level = when {
            bits < 28.0 -> 1
            bits < 40.0 -> 2
            bits < 60.0 -> 3
            bits < 80.0 -> 4
            else -> 5
        }
        val pct = (bits / 100.0).coerceIn(0.03, 1.0).toFloat()
        return PwStrength(bits, label, crack, level, pct)
    }

    fun levelColor(level: Int): Color = when (level) {
        0, 1 -> C.Danger
        2 -> C.Orange
        3 -> C.Gold
        4 -> C.Mint
        else -> C.Emerald
    }
}
