package com.ace.keyring

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun RecoveryCodeBox(code: String) {
    KCard(accent = C.Gold) {
        Text(
            code, color = C.Gold, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold,
            fontSize = 23.sp, letterSpacing = 2.sp, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center
        )
    }
}

@Composable
fun PinEntry(
    title: String,
    sub: String,
    pin: String,
    error: String,
    disabled: Boolean = false,
    shuffle: Boolean = false,
    onDigit: (Char) -> Unit,
    onBackspace: () -> Unit,
    onBack: (() -> Unit)? = null
) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (onBack != null) {
            Box(Modifier.fillMaxWidth()) {
                PGhostButton("← BACK", onClick = onBack)
            }
            Spacer(Modifier.height(12.dp))
        }
        KeyIcon(78, glow = true)
        Spacer(Modifier.height(10.dp))
        Text(title, color = C.Gold, fontFamily = C.Serif, fontWeight = FontWeight.Bold, fontSize = 22.sp, textAlign = TextAlign.Center)
        Spacer(Modifier.height(4.dp))
        Text(sub, color = C.Muted, fontSize = 12.sp, textAlign = TextAlign.Center)
        Spacer(Modifier.height(18.dp))
        PinDots(pin.length)
        Spacer(Modifier.height(10.dp))
        if (error.isNotEmpty()) {
            Text(error, color = C.Danger, fontSize = 12.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            Spacer(Modifier.height(8.dp))
        }
        PinPad(onDigit = onDigit, onBack = onBackspace, disabled = disabled, shuffle = shuffle)
    }
}

@Composable
fun SetupFlow(store: VaultStore, onDone: () -> Unit) {
    val ctx = LocalContext.current
    var stage by remember { mutableStateOf("welcome") }
    var pin1 by remember { mutableStateOf("") }
    var pin2 by remember { mutableStateOf("") }
    var recoveryCode by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }

    LaunchedEffect(pin1) {
        if (stage == "pin1" && pin1.length == 6) {
            pin2 = ""
            error = ""
            stage = "pin2"
        }
    }
    LaunchedEffect(pin2) {
        if (stage == "pin2" && pin2.length == 6) {
            if (pin2 == pin1) {
                recoveryCode = store.createVault(pin1)
                stage = "recovery"
            } else {
                pin1 = ""
                pin2 = ""
                error = "PINs didn't match - try again"
                stage = "pin1"
            }
        }
    }

    when (stage) {
        "welcome" -> {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Spacer(Modifier.height(26.dp))
                KeyIcon(104, glow = true)
                Spacer(Modifier.height(12.dp))
                Text("KEYRING", color = C.Gold, fontFamily = C.Serif, fontWeight = FontWeight.Bold, fontSize = 36.sp, letterSpacing = 2.sp)
                Text("Your secrets, locked tight", color = C.Mint, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.5.sp)
                Spacer(Modifier.height(22.dp))
                KCard(accent = C.Gold.copy(alpha = 0.5f)) {
                    Text("WHAT YOU GET", color = C.Gold, fontFamily = C.Serif, fontWeight = FontWeight.Bold, fontSize = 13.sp, letterSpacing = 1.sp)
                    Spacer(Modifier.height(8.dp))
                    for (line in listOf(
                        "PIN + fingerprint unlock",
                        "AES-256-GCM vault: PIN key (PBKDF2) + Android Keystore",
                        "Autofill in other apps that always asks first",
                        "Logins, Wi-Fi, cards, bank, IDs, notes and more",
                        "Strong password generator + strength checker",
                        "Encrypted backup, CSV import, password health",
                        "Phone only: no account, no cloud, no Google Play"
                    )) {
                        Text("•  $line", color = C.Text, fontSize = 12.sp, modifier = Modifier.padding(vertical = 3.dp))
                    }
                }
                Spacer(Modifier.height(18.dp))
                PButton("CREATE MY VAULT", modifier = Modifier.fillMaxWidth()) {
                    pin1 = ""
                    pin2 = ""
                    error = ""
                    stage = "pin1"
                }
                Spacer(Modifier.height(8.dp))
                Text("Everything is encrypted on this phone. Nobody, not even Pally, can recover your vault without the PIN or the recovery code.", color = C.Dim, fontSize = 10.sp, textAlign = TextAlign.Center)
            }
        }
        "pin1" -> PinEntry(
            title = "CHOOSE A 6-DIGIT PIN",
            sub = "This unlocks your vault on this phone",
            pin = pin1,
            error = error,
            onDigit = { if (pin1.length < 6) pin1 += it },
            onBackspace = { pin1 = pin1.dropLast(1) },
            onBack = { stage = "welcome"; error = ""; pin1 = "" }
        )
        "pin2" -> PinEntry(
            title = "CONFIRM YOUR PIN",
            sub = "Type the same 6 digits again",
            pin = pin2,
            error = error,
            onDigit = { if (pin2.length < 6) pin2 += it },
            onBackspace = { pin2 = pin2.dropLast(1) },
            onBack = { stage = "pin1"; pin2 = ""; pin1 = ""; error = "" }
        )
        "recovery" -> {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                KeyIcon(64)
                Spacer(Modifier.height(8.dp))
                Text("YOUR RECOVERY CODE", color = C.Gold, fontFamily = C.Serif, fontWeight = FontWeight.Bold, fontSize = 24.sp, textAlign = TextAlign.Center)
                Spacer(Modifier.height(6.dp))
                Text("Shown once. Save it somewhere safe - it is the only way to reset your PIN if you forget it.", color = C.Muted, fontSize = 12.sp, textAlign = TextAlign.Center)
                Spacer(Modifier.height(16.dp))
                RecoveryCodeBox(recoveryCode)
                Spacer(Modifier.height(12.dp))
                PGhostButton("COPY CODE", modifier = Modifier.fillMaxWidth(), fg = C.Gold) {
                    store.copyText(recoveryCode, "Recovery code copied", clearAfter = false)
                }
                Spacer(Modifier.height(10.dp))
                PButton("I SAVED IT - CONTINUE", modifier = Modifier.fillMaxWidth()) {
                    if (hasBiometric(ctx)) stage = "bio" else onDone()
                }
                Spacer(Modifier.height(10.dp))
                Text("Only a hash of this code is kept inside the vault. Write it down now: your PIN cannot be reset without it.", color = C.Dim, fontSize = 10.sp, textAlign = TextAlign.Center)
            }
        }
        "bio" -> {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Spacer(Modifier.height(30.dp))
                KeyIcon(84, glow = true)
                Spacer(Modifier.height(12.dp))
                Text("ADD FINGERPRINT UNLOCK?", color = C.Gold, fontFamily = C.Serif, fontWeight = FontWeight.Bold, fontSize = 24.sp, textAlign = TextAlign.Center)
                Spacer(Modifier.height(8.dp))
                Text("Unlock Keyring with your fingerprint instead of typing the PIN. Your PIN still works, and you can turn this off later.", color = C.Muted, fontSize = 13.sp, textAlign = TextAlign.Center)
                Spacer(Modifier.height(22.dp))
                PButton("ENABLE FINGERPRINT", modifier = Modifier.fillMaxWidth()) {
                    store.setBiometric(true)
                    onDone()
                }
                Spacer(Modifier.height(10.dp))
                PGhostButton("NOT NOW", modifier = Modifier.fillMaxWidth()) {
                    store.setBiometric(false)
                    onDone()
                }
            }
        }
        else -> {
            Box(Modifier.fillMaxSize().background(C.Bg))
        }
    }
}
