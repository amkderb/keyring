package com.ace.keyring

import android.content.Intent
import android.os.Bundle
import android.service.autofill.Dataset
import android.service.autofill.FillResponse
import android.view.WindowManager
import android.view.autofill.AutofillManager
import android.view.autofill.AutofillValue
import android.widget.RemoteViews
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

class AutofillAuthActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        val saveMode = intent?.getStringExtra("mode") == "save"
        setContent {
            val store = Keyring.store(applicationContext)
            Box(Modifier.fillMaxSize().background(C.Bg).systemBarsPadding()) {
                if (saveMode) {
                    val payload = AutofillHub.savePending
                    if (payload == null) {
                        Column(Modifier.fillMaxSize().padding(18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            KeyIcon(64)
                            Spacer(Modifier.height(8.dp))
                            Text("NOTHING TO SAVE", color = C.Gold, fontFamily = C.Serif, fontWeight = FontWeight.Bold, fontSize = 22.sp)
                            Spacer(Modifier.height(14.dp))
                            PGhostButton("CLOSE", modifier = Modifier.fillMaxWidth()) { cancel() }
                        }
                    } else {
                        SavePrompt(store, payload, onDone = { msg ->
                            store.lastMsg = msg
                            cancel()
                        }, onEdit = { onEditSave(payload) }, onCancel = { cancel() })
                    }
                } else {
                    AutofillPrompt(store, onCancel = { cancel() }, onFill = { item, pick -> fill(item, pick) })
                }
            }
        }
    }

    private fun cancel() {
        AutofillHub.pending = null
        AutofillHub.savePending = null
        setResult(RESULT_CANCELED)
        finish()
    }

    private fun onEditSave(payload: SavePayload) {
        try {
            val fs = fieldDefs(ItemType.LOGIN).map { d ->
                val v = when (d.key) {
                    "username" -> payload.username
                    "password" -> payload.password
                    "url" -> if (!payload.webDomain.isNullOrEmpty()) "https://${payload.webDomain.removePrefix("www.")}" else ""
                    else -> ""
                }
                VField(d.key, d.label, v, d.kind)
            }
            val now = System.currentTimeMillis()
            AutofillHub.pendingDraft = VItem(
                id = java.util.UUID.randomUUID().toString(), type = ItemType.LOGIN,
                title = payload.appLabel, fields = fs, tags = emptyList(), favorite = false,
                createdAt = now, updatedAt = now, history = emptyList()
            )
            AutofillHub.savePending = null
            val i = Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                putExtra("open_draft", true)
            }
            startActivity(i)
        } catch (_: Throwable) {
        }
        setResult(RESULT_CANCELED)
        finish()
    }

    private fun fill(item: VItem, pick: FillPick) {
        try {
            val pres = RemoteViews(packageName, R.layout.autofill_dataset)
            pres.setTextViewText(R.id.autofill_text, "Keyring · ${item.displayTitle()}")
            val db = Dataset.Builder(pres)
            var any = false
            for (f in pick.fields) {
                val v = if (f.role == 2) item.password() else item.username()
                if (v.isNotEmpty()) {
                    db.setValue(f.id, AutofillValue.forText(v))
                    any = true
                }
            }
            if (!any) {
                cancel()
                return
            }
            val resp = FillResponse.Builder().addDataset(db.build()).build()
            val data = Intent().putExtra(AutofillManager.EXTRA_AUTHENTICATION_RESULT, resp)
            setResult(RESULT_OK, data)
            finish()
        } catch (_: Throwable) {
            cancel()
        }
    }
}

fun matchesApp(it: VItem, p: FillPick): Boolean {
    val hay = (it.title + " " + it.value("url")).lowercase()
    val dom = p.webDomain?.lowercase()?.removePrefix("www.")?.substringBefore("/") ?: ""
    if (dom.isNotEmpty()) {
        if (hay.contains(dom)) return true
        val parts = dom.split(".")
        if (parts.size >= 2) {
            val base = parts[parts.size - 2]
            if (base.length >= 4 && hay.contains(base)) return true
        }
    }
    val label = p.appLabel.lowercase()
    if (label.length >= 3 && label != "android" && hay.contains(label)) return true
    val pkgWord = p.packageName.substringAfterLast('.').lowercase()
    if (pkgWord.length >= 4 && hay.contains(pkgWord)) return true
    return false
}

@Composable
private fun FillRow(item: VItem, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(bottom = 8.dp).clip(RoundedCornerShape(16.dp)).background(C.Card)
            .border(1.dp, C.Emerald.copy(alpha = 0.5f), RoundedCornerShape(16.dp)).clickable { onClick() }.padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        TypeBadge(item.type, 34)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(item.displayTitle(), color = C.Text, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(item.username().ifEmpty { "no username saved" }, color = C.Muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text("FILL", color = C.Mint, fontSize = 12.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun UnlockInline(store: VaultStore) {
    var pin by remember { mutableStateOf("") }
    var err by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    LaunchedEffect(pin) {
        if (pin.length == 6 && !busy) {
            busy = true
            val ok = store.unlockWithPinAsync(pin)
            busy = false
            if (!ok) {
                err = "Wrong PIN - try again"
                pin = ""
            }
        }
    }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("UNLOCK KEYRING", color = C.Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
        Spacer(Modifier.height(8.dp))
        PinDots(pin.length)
        if (busy) {
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(color = C.Mint, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(8.dp))
                Text("OPENING VAULT…", color = C.Mint, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
        }
        if (err.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            Text(err, color = C.Danger, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(4.dp))
        PinPad(
            onDigit = { if (pin.length < 6 && !busy) { pin += it; err = "" } },
            onBack = { if (!busy) pin = pin.dropLast(1) },
            disabled = busy
        )
    }
}

@Composable
private fun SavePrompt(store: VaultStore, payload: SavePayload, onDone: (String) -> Unit, onEdit: () -> Unit, onCancel: () -> Unit) {
    val rev = store.rev
    var existing by remember { mutableStateOf<VItem?>(null) }
    LaunchedEffect(store.unlocked, rev) {
        if (store.unlocked) {
            store.ensureAllLoadedAsync()
            existing = store.loginForSave(payload.appLabel, payload.webDomain, payload.username)
        }
    }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        KeyIcon(56)
        Spacer(Modifier.height(6.dp))
        Text(
            "SAVE THIS LOGIN FOR ${payload.appLabel.uppercase()}?",
            color = C.Gold, fontFamily = C.Serif, fontWeight = FontWeight.Bold, fontSize = 20.sp, textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(4.dp))
        Text("Keyring checked the form you just filled in. Nothing is saved until you tap SAVE.", color = C.Muted, fontSize = 11.sp, textAlign = TextAlign.Center)
        Spacer(Modifier.height(12.dp))
        KCard(accent = C.Gold.copy(alpha = 0.5f)) {
            Text("USERNAME", color = C.Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
            Text(payload.username.ifEmpty { "(no username)" }, color = C.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            Text("PASSWORD", color = C.Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
            Text("••••••••  (${payload.password.length} characters, hidden)", color = C.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            Text("From: ${payload.appLabel}${if (!payload.webDomain.isNullOrEmpty()) " · ${payload.webDomain}" else ""}", color = C.Muted, fontSize = 11.sp)
        }
        Spacer(Modifier.height(12.dp))
        if (!store.hasVault) {
            Text("No vault on this phone yet.", color = C.Orange, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            PButton("OPEN KEYRING", modifier = Modifier.fillMaxWidth()) {
                val i = Intent(store.appCtx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                store.appCtx.startActivity(i)
                onCancel()
            }
        } else if (!store.unlocked) {
            UnlockInline(store)
        } else {
            val ex = existing
            if (ex != null) {
                KCard(accent = C.Emerald.copy(alpha = 0.5f)) {
                    Text("ALREADY IN KEYRING", color = C.Mint, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                    Spacer(Modifier.height(4.dp))
                    Text("${ex.displayTitle()} · ${ex.username().ifEmpty { "no username" }}", color = C.Text, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(4.dp))
                    Text("Same app and username. Update it instead of saving a duplicate.", color = C.Muted, fontSize = 11.sp)
                }
                Spacer(Modifier.height(10.dp))
                PButton("UPDATE", modifier = Modifier.fillMaxWidth()) {
                    val exId = ex.id
                    store.saveLoginFromPrompt(payload.appLabel, payload.webDomain, payload.username, payload.password, updateId = exId)
                    onDone("Updated ${ex.displayTitle()}")
                }
                Spacer(Modifier.height(8.dp))
                PGhostButton("SAVE AS NEW", modifier = Modifier.fillMaxWidth()) {
                    val it = store.saveLoginFromPrompt(payload.appLabel, payload.webDomain, payload.username, payload.password)
                    onDone("Saved ${it.displayTitle()}")
                }
            } else {
                PButton("SAVE", modifier = Modifier.fillMaxWidth()) {
                    val it = store.saveLoginFromPrompt(payload.appLabel, payload.webDomain, payload.username, payload.password)
                    onDone("Saved ${it.displayTitle()}")
                }
                Spacer(Modifier.height(8.dp))
                PGhostButton("EDIT", modifier = Modifier.fillMaxWidth(), fg = C.Gold) { onEdit() }
            }
        }
        Spacer(Modifier.height(12.dp))
        PGhostButton("NOT NOW", modifier = Modifier.fillMaxWidth(), fg = C.Danger) { onCancel() }
    }
}

@Composable
fun AutofillPrompt(store: VaultStore, onCancel: () -> Unit, onFill: (VItem, FillPick) -> Unit) {
    val rev = store.rev
    val pick = AutofillHub.pending

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (pick == null) {
            KeyIcon(64)
            Spacer(Modifier.height(8.dp))
            Text("NOTHING TO FILL", color = C.Gold, fontFamily = C.Serif, fontWeight = FontWeight.Bold, fontSize = 22.sp, textAlign = TextAlign.Center)
            Spacer(Modifier.height(6.dp))
            Text("No login request is waiting. Open the app or browser, tap the login box again and pick Keyring.", color = C.Muted, fontSize = 12.sp, textAlign = TextAlign.Center)
            Spacer(Modifier.height(14.dp))
            PGhostButton("CLOSE", modifier = Modifier.fillMaxWidth()) { onCancel() }
        } else {
            KeyIcon(56)
            Spacer(Modifier.height(6.dp))
            Text(
                "FILL THIS LOGIN IN ${pick.appLabel.uppercase()}?",
                color = C.Gold, fontFamily = C.Serif, fontWeight = FontWeight.Bold, fontSize = 20.sp, textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(4.dp))
            Text("Keyring never fills without asking. Pick the login to fill, or cancel.", color = C.Muted, fontSize = 11.sp, textAlign = TextAlign.Center)
            Spacer(Modifier.height(12.dp))
            when {
                !store.hasVault -> {
                    Text("No vault on this phone yet.", color = C.Orange, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(8.dp))
                    PButton("OPEN KEYRING", modifier = Modifier.fillMaxWidth()) {
                        val i = Intent(store.appCtx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        store.appCtx.startActivity(i)
                        onCancel()
                    }
                }
                !store.unlocked -> {
                    UnlockInline(store)
                }
                else -> {
                    LaunchedEffect(pick) { store.ensureAllLoadedAsync() }
                    val logins = store.items.filter { it.type == ItemType.LOGIN && store.isLoaded(it.id) }
                    val matched = logins.filter { matchesApp(it, pick) }
                    val others = logins.filter { !matched.contains(it) }
                    if (matched.isEmpty()) {
                        Text("No saved login matched ${pick.appLabel} - pick one to fill anyway.", color = C.Muted, fontSize = 11.sp)
                        Spacer(Modifier.height(6.dp))
                    }
                    if (matched.isNotEmpty()) {
                        SectionTitle("MATCHED")
                        for (it in matched) FillRow(it) { onFill(it, pick) }
                    }
                    if (others.isNotEmpty()) {
                        SectionTitle(if (matched.isEmpty()) "ALL LOGINS" else "OTHER LOGINS")
                        for (it in others.take(25)) FillRow(it) { onFill(it, pick) }
                    }
                    if (logins.isEmpty()) {
                        Text("No logins saved yet. Close this, open Keyring and add a Login first.", color = C.Muted, fontSize = 12.sp)
                        Spacer(Modifier.height(8.dp))
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            PGhostButton("CANCEL", modifier = Modifier.fillMaxWidth(), fg = C.Danger) { onCancel() }
        }
    }
}
