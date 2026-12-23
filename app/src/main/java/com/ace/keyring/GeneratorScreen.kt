package com.ace.keyring

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

@Composable
fun GeneratorScreen(store: VaultStore) {
    var mode by remember { mutableStateOf(0) }
    var length by remember { mutableStateOf(20) }
    var upper by remember { mutableStateOf(true) }
    var lower by remember { mutableStateOf(true) }
    var digits by remember { mutableStateOf(true) }
    var symbols by remember { mutableStateOf(true) }
    var noAmb by remember { mutableStateOf(true) }
    var words by remember { mutableStateOf(5) }
    var sep by remember { mutableStateOf("-") }
    var cap by remember { mutableStateOf(true) }
    var addNum by remember { mutableStateOf(true) }
    var pw by remember { mutableStateOf(PassUtil.generatePassword(20, true, true, true, true, true)) }
    var phrase by remember { mutableStateOf(PassUtil.generatePassphrase(5, "-", true, true)) }
    var check by remember { mutableStateOf("") }

    fun regenPassword() {
        pw = PassUtil.generatePassword(length, upper, lower, digits, symbols, noAmb)
    }

    fun regenPhrase() {
        phrase = PassUtil.generatePassphrase(words, sep, cap, addNum)
    }

    Column(Modifier.fillMaxSize().padding(start = 16.dp, end = 16.dp, top = 14.dp)) {
        ScreenHeader("GENERATOR")
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
            Row(Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
                PChip("PASSWORD", mode == 0) { mode = 0 }
                PChip("PASSPHRASE", mode == 1) { mode = 1 }
            }
            if (mode == 0) {
                KCard(accent = C.Mint.copy(alpha = 0.5f)) {
                    Text(
                        pw, color = C.Text, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold,
                        fontSize = 19.sp, letterSpacing = 0.5.sp
                    )
                    Spacer(Modifier.height(10.dp))
                    StrengthMeter(PassUtil.strength(pw))
                    Spacer(Modifier.height(12.dp))
                    Row(Modifier.fillMaxWidth()) {
                        PButton("NEW PASSWORD", modifier = Modifier.weight(1f)) { regenPassword() }
                        Spacer(Modifier.width(8.dp))
                        PGhostButton("COPY", fg = C.Gold) { store.copyText(pw, "Password copied") }
                    }
                }
                Spacer(Modifier.height(12.dp))
                KCard {
                    SectionTitle("OPTIONS", "LENGTH $length")
                    Slider(
                        value = length.toFloat(),
                        onValueChange = {
                            length = it.roundToInt().coerceIn(12, 40)
                            regenPassword()
                        },
                        valueRange = 12f..40f,
                        steps = 27,
                        colors = SliderDefaults.colors(thumbColor = C.Gold, activeTrackColor = C.Emerald, inactiveTrackColor = C.Border),
                        modifier = Modifier.fillMaxWidth()
                    )
                    SwitchRow("UPPERCASE", "A-Z", upper) { upper = it; regenPassword() }
                    SwitchRow("LOWERCASE", "a-z", lower) { lower = it; regenPassword() }
                    SwitchRow("DIGITS", "0-9", digits) { digits = it; regenPassword() }
                    SwitchRow("SYMBOLS", "!@#$% and more", symbols) { symbols = it; regenPassword() }
                    SwitchRow("NO AMBIGUOUS (0O1lI)", "Skips characters that look alike", noAmb) { noAmb = it; regenPassword() }
                }
            } else {
                KCard(accent = C.Mint.copy(alpha = 0.5f)) {
                    Text(
                        phrase, color = C.Text, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold,
                        fontSize = 18.sp, letterSpacing = 0.4.sp
                    )
                    Spacer(Modifier.height(10.dp))
                    StrengthMeter(PassUtil.strength(phrase))
                    Spacer(Modifier.height(12.dp))
                    Row(Modifier.fillMaxWidth()) {
                        PButton("NEW PASSPHRASE", modifier = Modifier.weight(1f)) { regenPhrase() }
                        Spacer(Modifier.width(8.dp))
                        PGhostButton("COPY", fg = C.Gold) { store.copyText(phrase, "Passphrase copied") }
                    }
                }
                Spacer(Modifier.height(12.dp))
                KCard {
                    SectionTitle("OPTIONS", "WORDS $words")
                    Slider(
                        value = words.toFloat(),
                        onValueChange = {
                            words = it.roundToInt().coerceIn(3, 8)
                            regenPhrase()
                        },
                        valueRange = 3f..8f,
                        steps = 4,
                        colors = SliderDefaults.colors(thumbColor = C.Gold, activeTrackColor = C.Emerald, inactiveTrackColor = C.Border),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                        PChip("SEP -", sep == "-") { sep = "-"; regenPhrase() }
                        PChip("SEP .", sep == ".") { sep = "."; regenPhrase() }
                        PChip("SEP _", sep == "_") { sep = "_"; regenPhrase() }
                    }
                    SwitchRow("CAPITALISE", "Starts each word with a capital", cap) { cap = it; regenPhrase() }
                    SwitchRow("ADD NUMBER (0-99)", "Adds a random number at the end", addNum) { addNum = it; regenPhrase() }
                }
            }
            Spacer(Modifier.height(16.dp))
            SectionTitle("CHECK A PASSWORD", "entropy + crack time")
            KCard {
                KField(check, { check = it }, "Type a password to test", "Check password field")
                if (check.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    val st = PassUtil.strength(check)
                    StrengthMeter(st)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Estimated crack time: ${st.crack} with a fast offline attack (10 billion guesses per second on a fast GPU).",
                        color = C.Dim, fontSize = 10.sp
                    )
                }
            }
        }
    }
}
