package com.ace.keyring

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

// Every item that carries a 2FA secret ("totp" field) shows its live code here.
// Nothing leaves the phone and nothing is stored twice: the secret lives in the item.
// A plain base32 secret gives the usual 6-digit 30 s TOTP; a whole otpauth:// link can ask
// for 8 digits, SHA-256 / SHA-512, a different period, or a counter-based HOTP code.
@Composable
fun TwoFaScreen(store: VaultStore, onBack: () -> Unit, onOpen: (String) -> Unit, onAdd: () -> Unit) {
    val rev = store.rev
    LaunchedEffect(Unit) { store.ensureAllLoadedAsync() }
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(500)
            now = System.currentTimeMillis()
        }
    }
    val entries = store.items.filter { it.deletedAt == 0L && it.value("totp").isNotBlank() }
    val valid = entries.filter { Totp.isSecret(it.value("totp")) }

    Column(Modifier.fillMaxSize().padding(start = 16.dp, end = 16.dp, top = 14.dp)) {
        ScreenHeader("2FA CODES", onBack = onBack, right = "ADD", onRight = onAdd)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
            KCard(accent = C.Mint.copy(alpha = 0.45f)) {
                Text(
                    if (valid.isEmpty()) "No 2FA keys yet" else "${valid.size} codes · offline",
                    color = C.Text, fontSize = 14.sp, fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "Two-factor codes work with no internet and no account. Paste a site's 2FA secret key (the letters and numbers it shows under the QR code, or the whole otpauth:// link) into a login's 2FA SECRET field and its code shows here. An otpauth:// link can ask for 8 digits, SHA-256 or SHA-512, a longer period, or a counter (HOTP).",
                    color = C.Muted, fontSize = 11.sp
                )
            }
            Spacer(Modifier.height(12.dp))
            if (entries.isEmpty()) {
                PButton("ADD A LOGIN WITH A 2FA KEY", modifier = Modifier.fillMaxWidth()) { onAdd() }
                Spacer(Modifier.height(8.dp))
                Text("Keyring never fills a 2FA code automatically: copy it and paste it where the site asks.", color = C.Dim, fontSize = 10.sp, textAlign = TextAlign.Center)
            }
            for (item in entries) {
                val raw = item.value("totp")
                val spec = Totp.parse(raw)
                val ok = spec != null
                val hotp = spec?.isHotp == true
                val counter = if (hotp && spec != null) store.hotpCounter(item.id, spec.counter) else 0L
                val code = if (spec != null) Totp.code(spec, now, counterOverride = if (hotp) counter else null) else ""
                val left = if (spec != null) Totp.secondsLeft(now, spec.period) else 0
                val frac = if (spec != null) left / spec.period.toFloat() else 0f
                KCard(accent = if (ok) C.Mint.copy(alpha = 0.45f) else C.Danger.copy(alpha = 0.5f)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(item.displayTitle(), color = C.Text, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                            Text(
                                if (spec != null)
                                    "${spec.digits} digits · ${spec.algorithm} · " +
                                        (if (hotp) "HOTP counter $counter" else "changes every ${spec.period}s")
                                else "This key isn't valid base32 - edit the item",
                                color = if (ok) C.Muted else C.Danger, fontSize = 10.sp
                            )
                        }
                        SmallBtn("OPEN", C.Muted) { onOpen(item.id) }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            if (ok) Totp.format(code) else "------",
                            color = if (ok) C.Gold else C.Dim,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 30.sp,
                            letterSpacing = 3.sp,
                            modifier = Modifier.weight(1f)
                        )
                        if (spec != null && !hotp) CountdownRing(frac)
                    }
                    if (ok) {
                        Spacer(Modifier.height(8.dp))
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            PGhostButton("COPY CODE", modifier = Modifier.weight(1f), fg = C.Gold) {
                                store.copyText(code, "2FA code copied", clearAfter = true)
                            }
                            Spacer(Modifier.width(8.dp))
                            if (hotp) {
                                PGhostButton("NEXT CODE", modifier = Modifier.weight(1f)) {
                                    if (spec != null) store.bumpHotpCounter(item.id, spec.counter)
                                }
                            } else {
                                Text("$left s", color = C.Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
            }
        }
    }
}

@Composable
private fun CountdownRing(frac: Float) {
    Canvas(Modifier.size(38.dp)) {
        val stroke = size.width * 0.11f
        drawCircle(color = C.Border, radius = size.width / 2 - stroke, style = androidx.compose.ui.graphics.drawscope.Stroke(width = stroke))
        drawArc(
            color = if (frac < 0.25f) C.Orange else C.Mint,
            startAngle = -90f,
            sweepAngle = 360f * frac.coerceIn(0f, 1f),
            useCenter = false,
            topLeft = Offset(stroke, stroke),
            size = androidx.compose.ui.geometry.Size(size.width - stroke * 2, size.height - stroke * 2),
            style = androidx.compose.ui.graphics.drawscope.Stroke(width = stroke, cap = androidx.compose.ui.graphics.StrokeCap.Round)
        )
    }
}
