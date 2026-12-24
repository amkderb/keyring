package com.ace.keyring

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
private fun HealthCount(label: String, n: Int, color: Color, modifier: Modifier = Modifier) {
    Column(
        modifier.background(C.Bg2, RoundedCornerShape(14.dp)).border(1.dp, C.Border, RoundedCornerShape(14.dp)).padding(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(label, color = C.Muted, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
        Text("$n", color = color, fontSize = 26.sp, fontWeight = FontWeight.Bold, fontFamily = C.Serif)
    }
}

@Composable
fun HealthScreen(store: VaultStore, onOpen: (String) -> Unit) {
    val rev = store.rev
    LaunchedEffect(Unit) { store.ensureAllLoadedAsync() }
    val loaded = store.allLoaded()
    val h = store.health()
    val expiring = if (loaded) store.expiringItems() else emptyList()
    Column(Modifier.fillMaxSize().padding(start = 16.dp, end = 16.dp, top = 14.dp)) {
        ScreenHeader("PASSWORD HEALTH")
        if (!loaded) {
            Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                Spacer(Modifier.height(30.dp))
                CircularProgressIndicator(color = C.Mint, strokeWidth = 2.dp, modifier = Modifier.size(22.dp))
                Spacer(Modifier.height(10.dp))
                Text("CHECKING PASSWORDS…", color = C.Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
            }
            return@Column
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
            KCard(accent = if (h.score >= 80) C.Emerald else if (h.score >= 50) C.Gold else C.Danger) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("VAULT SCORE", color = C.Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                        Text("${h.score}/100", color = C.Gold, fontFamily = C.Serif, fontWeight = FontWeight.Bold, fontSize = 36.sp)
                        Text(
                            when {
                                h.totalPasswords == 0 -> "Add a login to check its password"
                                h.score >= 80 -> "Looking good - keep it up"
                                h.score >= 50 -> "Some passwords need attention"
                                else -> "Fix the weak ones first"
                            },
                            color = C.Muted, fontSize = 12.sp
                        )
                    }
                    KeyIcon(64, glow = true)
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth()) {
                HealthCount("WEAK", h.weak.size, C.Danger, Modifier.weight(1f))
                Spacer(Modifier.width(8.dp))
                HealthCount("REUSED", h.reused.size, C.Orange, Modifier.weight(1f))
                Spacer(Modifier.width(8.dp))
                HealthCount("OLD", h.old.size, C.Gold, Modifier.weight(1f))
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "${h.totalPasswords} passwords checked. WEAK = under 40 bits of entropy. REUSED = the same password on more than one login. OLD = not changed in 6+ months.",
                color = C.Dim, fontSize = 10.sp
            )
            Spacer(Modifier.height(14.dp))
            // 1.4: expiry watch - cards, IDs and passports that have expired or run out within 60 days.
            if (expiring.isNotEmpty()) {
                SectionTitle("EXPIRING SOON", "${expiring.size}")
                Text("Items with a saved expiry date that has passed or is within 60 days.", color = C.Muted, fontSize = 11.sp)
                Spacer(Modifier.height(6.dp))
                for ((item, info) in expiring) {
                    KCard(accent = if (info.expired) C.Danger.copy(alpha = 0.5f) else C.Orange.copy(alpha = 0.5f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TypeBadge(item.type, 34)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(item.displayTitle(), color = C.Text, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                                Text("${item.type.label} · ${info.raw}", color = C.Muted, fontSize = 11.sp)
                            }
                            Text(info.label(), color = if (info.expired) C.Danger else C.Orange, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(info.detail(), color = if (info.expired) C.Danger else C.Orange, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(6.dp))
                        PGhostButton("OPEN", modifier = Modifier.fillMaxWidth()) { onOpen(item.id) }
                    }
                    Spacer(Modifier.height(8.dp))
                }
                Spacer(Modifier.height(6.dp))
            }
            if (h.totalPasswords == 0) {
                KCard {
                    Text("No passwords saved yet", color = C.Text, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    Spacer(Modifier.height(4.dp))
                    Text("Add a login with a password and Keyring will score it, flag weak or reused passwords, and estimate how long it would take to crack.", color = C.Muted, fontSize = 12.sp)
                }
            }
            if (h.weak.isNotEmpty()) {
                SectionTitle("WEAK PASSWORDS", "${h.weak.size}")
                Text("NEW PASSWORD swaps the weak one for a fresh 20-character password, keeps the old one in history and copies the new one (clears in 30s).", color = C.Muted, fontSize = 10.sp)
                Spacer(Modifier.height(6.dp))
                for (entry in h.weak) {
                    KCard(accent = C.Danger.copy(alpha = 0.4f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TypeBadge(entry.type, 34)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(entry.displayTitle(), color = C.Text, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                                Text("${entry.username().ifEmpty { entry.type.label }} · ${entry.type.label}", color = C.Muted, fontSize = 11.sp, maxLines = 1)
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        StrengthMeter(PassUtil.strength(entry.password()))
                        Spacer(Modifier.height(8.dp))
                        Row(Modifier.fillMaxWidth()) {
                            PGhostButton("OPEN", modifier = Modifier.weight(1f)) { onOpen(entry.id) }
                            Spacer(Modifier.width(8.dp))
                            PButton("NEW PASSWORD", modifier = Modifier.weight(1f)) { store.replaceWithGeneratedPassword(entry.id) }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
                Spacer(Modifier.height(6.dp))
            }
            if (h.reused.isNotEmpty()) {
                SectionTitle("REUSED PASSWORDS", "${h.reused.size}")
                for (it in h.reused) ItemRow(it, onClick = { onOpen(it.id) }, onFav = { store.toggleFav(it.id) })
                Spacer(Modifier.height(6.dp))
            }
            if (h.old.isNotEmpty()) {
                SectionTitle("OLD PASSWORDS", "${h.old.size}")
                for (it in h.old) ItemRow(it, onClick = { onOpen(it.id) }, onFav = { store.toggleFav(it.id) })
                Spacer(Modifier.height(6.dp))
            }
        }
    }
}
