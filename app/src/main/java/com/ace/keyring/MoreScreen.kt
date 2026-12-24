package com.ace.keyring

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.view.WindowManager
import android.view.autofill.AutofillManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import java.io.File

private fun autofillEnabled(ctx: Context): Boolean = try {
    val am = ctx.getSystemService(AutofillManager::class.java)
    am?.hasEnabledAutofillServices() == true
} catch (_: Throwable) {
    false
}

private fun fmtBackupTime(at: Long): String = try {
    java.text.SimpleDateFormat("d MMM yyyy, HH:mm", java.util.Locale.US).format(java.util.Date(at))
} catch (_: Throwable) {
    ""
}

private fun openAutofillSettings(ctx: Context) {
    try {
        ctx.startActivity(Intent(Settings.ACTION_REQUEST_SET_AUTOFILL_SERVICE, Uri.parse("package:${ctx.packageName}")))
    } catch (_: Throwable) {
        try {
            ctx.startActivity(Intent(Settings.ACTION_SETTINGS))
        } catch (_: Throwable) {
        }
    }
}

@Composable
fun MoreScreen(store: VaultStore, resumeTick: Int, onNav: (Route) -> Unit) {
    val ctx = LocalContext.current
    val rev = store.rev
    val afOn = remember(resumeTick, rev) { autofillEnabled(ctx) }
    val bioAvail = remember { hasBiometric(ctx) }
    val lockOpts = listOf(15 to "15 SEC", 30 to "30 SEC", 60 to "1 MIN", 120 to "2 MIN", 300 to "5 MIN", 900 to "15 MIN", 0 to "NEVER")

    Column(Modifier.fillMaxSize().padding(start = 16.dp, end = 16.dp, top = 14.dp)) {
        ScreenHeader("MORE")
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 20.dp)) {
            SectionTitle("SECURITY")
            KCard {
                PButton("LOCK NOW", modifier = Modifier.fillMaxWidth()) { store.lock() }
                Spacer(Modifier.height(12.dp))
                Text("AUTO-LOCK AFTER", color = C.Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                Spacer(Modifier.height(6.dp))
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                    for ((sec, label) in lockOpts) {
                        PChip(label, store.autoLockSecs == sec) { store.setAutoLock(sec) }
                    }
                }
                Spacer(Modifier.height(8.dp))
                SwitchRow("Block screenshots", "Hide the vault from screenshots and the recent-apps preview", store.secureOn) { on ->
                    store.setSecure(on)
                    try {
                        val w = ctx.findActivity()?.window
                        if (w != null) {
                            if (on) w.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
                            else w.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                        }
                    } catch (_: Throwable) {
                    }
                }
                SwitchRow("Shuffle PIN pad", "Digits land in a new random order each time the pad opens", store.shufflePad) { store.changeShufflePad(it) }
                Spacer(Modifier.height(8.dp))
                if (bioAvail) {
                    SwitchRow("Fingerprint unlock", "Use the sensor instead of your PIN", store.biometricOn) { store.setBiometric(it) }
                } else {
                    Text("Fingerprint unlock is not available on this phone (no enrolled fingerprint).", color = C.Dim, fontSize = 11.sp)
                }
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth()) {
                    PGhostButton("CHANGE PIN", modifier = Modifier.weight(1f)) { onNav(Route.ChangePin) }
                    Spacer(Modifier.width(8.dp))
                    PGhostButton("NEW RECOVERY CODE", modifier = Modifier.weight(1f), fg = C.Gold) { onNav(Route.Recovery) }
                }
                Spacer(Modifier.height(8.dp))
                PGhostButton("2FA CODES", modifier = Modifier.fillMaxWidth(), fg = C.Gold) { onNav(Route.TwoFa) }
                Spacer(Modifier.height(8.dp))
                PGhostButton("TRASH (${store.trashItems().size})", modifier = Modifier.fillMaxWidth(), fg = C.Danger) { onNav(Route.Trash) }
            }
            Spacer(Modifier.height(14.dp))
            SectionTitle("BACKUP & TRANSFER")
            KCard {
                PGhostButton("ENCRYPTED BACKUP", modifier = Modifier.fillMaxWidth(), fg = C.Gold) { onNav(Route.Backup) }
                Spacer(Modifier.height(8.dp))
                PGhostButton("IMPORT FROM CSV", modifier = Modifier.fillMaxWidth()) { onNav(Route.CsvImport) }
                Spacer(Modifier.height(6.dp))
                Text("Backups are AES-256-GCM encrypted with your own backup password. CSV import takes Bitwarden / Chrome style exports.", color = C.Dim, fontSize = 10.sp)
            }
            Spacer(Modifier.height(14.dp))
            SectionTitle("AUTOFILL")
            KCard(accent = if (afOn) C.Emerald else C.Border) {
                Text(
                    if (afOn) "Autofill service: ON" else "Autofill service: OFF",
                    color = if (afOn) C.Mint else C.Orange, fontSize = 14.sp, fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(4.dp))
                Text("Keyring fills logins in other apps and browsers, always asks \"Fill this login in <app>?\" before filling, and asks \"Save this login?\" before saving a new one.", color = C.Muted, fontSize = 11.sp)
                Spacer(Modifier.height(10.dp))
                PButton("OPEN AUTOFILL SETTINGS", modifier = Modifier.fillMaxWidth()) { openAutofillSettings(ctx) }
                Spacer(Modifier.height(8.dp))
                PGhostButton("AUTOFILL GUIDE", modifier = Modifier.fillMaxWidth(), fg = C.Gold) { onNav(Route.AutofillGuide) }
            }
            Spacer(Modifier.height(14.dp))
            SectionTitle("AUTO-SAVE")
            KCard(accent = if (store.autoWifi || store.autoClipboard || store.autoLogins) C.Emerald else C.Border) {
                SwitchRow("Wi-Fi networks", "When you join a Wi-Fi, save its name automatically", store.autoWifi) { store.setAutoWifiEnabled(it) }
                SwitchRow("Clipboard passwords", "Text you copy that looks like a password or code, saved when you open Keyring", store.autoClipboard) { store.setAutoClipboardEnabled(it) }
                SwitchRow("Logins from autofill", "OFF = always ask before saving. ON = save logins without asking", store.autoLogins) { store.setAutoLoginsEnabled(it) }
                Spacer(Modifier.height(4.dp))
                Text("Auto-saved items get an AUTO tag. Android does not share Wi-Fi passwords with apps, so a saved network keeps its name and you add the password once. Logins stay OFF by default and always ask.", color = C.Muted, fontSize = 10.sp)
                Spacer(Modifier.height(8.dp))
                PGhostButton("REVIEW AUTO-SAVED", modifier = Modifier.fillMaxWidth(), fg = C.Gold) { onNav(Route.AutoSaved) }
                Spacer(Modifier.height(8.dp))
                PGhostButton("TRY SAVE PROMPT (DEMO)", modifier = Modifier.fillMaxWidth()) {
                    AutofillHub.launchSavePrompt(ctx, AutofillHub.previewPayload())
                }
                Spacer(Modifier.height(8.dp))
                PGhostButton("TRY CLIPBOARD DETECT (DEMO)", modifier = Modifier.fillMaxWidth()) {
                    store.tryClipSample()
                }
            }
            Spacer(Modifier.height(14.dp))
            SectionTitle("PALLY")
            KCard {
                Text("Share a redacted summary of this vault with Pally: item names and counts only, never a password, card number or key.", color = C.Muted, fontSize = 11.sp)
                Spacer(Modifier.height(8.dp))
                PGhostButton("ASK PALLY - REDACTED SHARE", modifier = Modifier.fillMaxWidth(), fg = C.Gold) { onNav(Route.AskPally) }
            }
            Spacer(Modifier.height(14.dp))
            SectionTitle("ABOUT")
            KCard {
                Text("KEYRING v${BuildConfig.VERSION_NAME}", color = C.Gold, fontFamily = C.Serif, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Spacer(Modifier.height(4.dp))
                Text("Offline password vault. Everything is encrypted on this phone with AES-256-GCM: a key derived from your PIN (PBKDF2) wraps the vault key, which is also wrapped by the Android Keystore. No account, no cloud, no Google Play services.", color = C.Muted, fontSize = 11.sp)
                Spacer(Modifier.height(6.dp))
                Text("Pally never keeps your PIN, recovery code or backups. Screenshots are blocked on vault screens. Build ${BuildConfig.GIT_SHA.take(7)}", color = C.Dim, fontSize = 10.sp)
            }
        }
    }
}

@Composable
fun AutofillGuideScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    Column(Modifier.fillMaxSize().padding(start = 16.dp, end = 16.dp, top = 14.dp)) {
        ScreenHeader("AUTOFILL GUIDE", onBack = onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
            KCard(accent = C.Mint.copy(alpha = 0.4f)) {
                SectionTitle("HOW IT WORKS")
                for (line in listOf(
                    "1. Turn Keyring on: Settings → Passwords & autofill → Autofill service → Keyring. Or tap OPEN AUTOFILL SETTINGS below.",
                    "2. Open the app or browser where you want to log in (Aurora, Chrome, any app).",
                    "3. Tap the username or password box, then pick Keyring when the autofill strip appears.",
                    "4. Keyring asks: \"Fill this login in <app>?\" - check the app, tap the right login, and it fills.",
                    "5. If no strip appears: long-press the text box → Autofill → Keyring. Some apps block autofill; use COPY in Keyring instead."
                )) {
                    Text(line, color = C.Text, fontSize = 12.sp, modifier = Modifier.padding(vertical = 4.dp))
                }
            }
            Spacer(Modifier.height(12.dp))
            KCard(accent = C.Gold.copy(alpha = 0.5f)) {
                SectionTitle("WHY IT ALWAYS ASKS FIRST")
                Text("Keyring never fills silently. Every fill shows a prompt with the specific login, and only logins whose site or app matches are suggested first. That way a wrong password can never land in the wrong app.", color = C.Muted, fontSize = 12.sp)
                Spacer(Modifier.height(8.dp))
                Text("Troubleshooting:", color = C.Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                for (line in listOf(
                    "• Autofill off after a restart? Open this screen and check the service is still Keyring.",
                    "• Browser pages: wait for the page to finish loading, then tap the field once.",
                    "• Apps that hide their fields: copy the username and password from the item screen instead.",
                    "• The prompt opened but the vault was locked: enter your PIN on the prompt, then pick the login."
                )) {
                    Text(line, color = C.Muted, fontSize = 11.sp, modifier = Modifier.padding(vertical = 2.dp))
                }
            }
            Spacer(Modifier.height(12.dp))
            PButton("OPEN AUTOFILL SETTINGS", modifier = Modifier.fillMaxWidth()) { openAutofillSettings(ctx) }
        }
    }
}

@Composable
fun AutoSavedScreen(store: VaultStore, onBack: () -> Unit) {
    val rev = store.rev
    val list = store.items.filter { it.autoSaved && it.deletedAt == 0L }
    Column(Modifier.fillMaxSize().padding(start = 16.dp, end = 16.dp, top = 14.dp)) {
        ScreenHeader("AUTO-SAVED", onBack = onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
            SectionTitle("AUTO-SAVED ITEMS", "${list.size}")
            if (list.isEmpty()) {
                KCard {
                    Text("Nothing auto-saved yet", color = C.Text, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    Spacer(Modifier.height(4.dp))
                    Text("Turn on Wi-Fi networks or Clipboard passwords above, and what Keyring saves automatically shows up here with an AUTO tag.", color = C.Muted, fontSize = 12.sp)
                }
            } else {
                Text("UNDO deletes the auto-saved item. Tap it to open it and add the password or edit it instead.", color = C.Muted, fontSize = 11.sp)
                Spacer(Modifier.height(8.dp))
                for (it in list) {
                    KCard(accent = C.Orange.copy(alpha = 0.5f)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            TypeBadge(it.type, 34)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(it.displayTitle(), color = C.Text, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                                Text("AUTO · ${it.type.label}", color = C.Orange, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            }
                            SmallBtn("UNDO", C.Danger) { store.undoAutoItem(it.id) }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
            }
        }
    }
}

@Composable
fun BackupScreen(store: VaultStore, onBack: () -> Unit) {
    val ctx = LocalContext.current
    var expPw by remember { mutableStateOf("") }
    var expPath by remember { mutableStateOf("") }
    var expErr by remember { mutableStateOf("") }
    var importRaw by remember { mutableStateOf("") }
    var importName by remember { mutableStateOf("") }
    var impPw by remember { mutableStateOf("") }
    var impErr by remember { mutableStateOf("") }
    var impMsg by remember { mutableStateOf("") }
    var csvPath by remember { mutableStateOf("") }
    var csvMsg by remember { mutableStateOf("") }
    var savedTo by remember { mutableStateOf("") }
    var bwMsg by remember { mutableStateOf("") }
    var bwErr by remember { mutableStateOf("") }
    var shareIn by remember { mutableStateOf("") }
    var sharePw2 by remember { mutableStateOf("") }
    var shareMsg by remember { mutableStateOf("") }
    var shareErr by remember { mutableStateOf("") }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try {
                importRaw = ctx.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: ""
                importName = uri.lastPathSegment ?: "backup file"
                impErr = if (importRaw.isEmpty()) "That file is empty" else ""
                impMsg = ""
            } catch (_: Throwable) {
                impErr = "Couldn't read that file"
            }
        }
    }
    val bwPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try {
                val text = ctx.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: ""
                val n = store.importBitwardenJson(text)
                if (n > 0) {
                    bwMsg = "Imported $n logins from Bitwarden JSON"
                    bwErr = ""
                } else {
                    bwErr = "No login items found in that JSON"
                    bwMsg = ""
                }
            } catch (_: Throwable) {
                bwErr = "Couldn't read that file"
                bwMsg = ""
            }
        }
    }

    Column(Modifier.fillMaxSize().padding(start = 16.dp, end = 16.dp, top = 14.dp)) {
        ScreenHeader("ENCRYPTED BACKUP", onBack = onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
            KCard(accent = C.Mint.copy(alpha = 0.4f)) {
                SectionTitle("EXPORT")
                // 1.4: when the last encrypted backup was made, so you know if it is overdue.
                val lastAt = store.lastBackupAt()
                Text(
                    "Last backup: " + (if (lastAt == 0L) "never" else fmtBackupTime(lastAt)),
                    color = if (lastAt == 0L) C.Orange else C.Mint, fontSize = 11.sp, fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(4.dp))
                Text("Write an encrypted copy of the whole vault to a file. It opens only with the backup password you type here, so keep that password safe - nobody can reset it.", color = C.Muted, fontSize = 11.sp)
                Spacer(Modifier.height(8.dp))
                KField(expPw, { expPw = it; expErr = "" }, "Backup password (min 4)", "Export password field", secret = true)
                if (expErr.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    Text(expErr, color = C.Danger, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.height(8.dp))
                PButton("EXPORT BACKUP", modifier = Modifier.fillMaxWidth()) {
                    if (expPw.length < 4) {
                        expErr = "Use at least 4 characters"
                    } else {
                        val p = store.exportBackup(expPw)
                        if (p == null) {
                            expErr = "Couldn't write the backup"
                        } else {
                            expPath = p
                            expErr = ""
                            store.lastMsg = "Backup saved"
                        }
                    }
                }
                if (expPath.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text("Saved backup:", color = C.Mint, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    Text(File(expPath).name, color = C.Text, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    Text(expPath, color = C.Dim, fontSize = 9.sp)
                    Spacer(Modifier.height(8.dp))
                    PGhostButton("SHARE BACKUP", modifier = Modifier.fillMaxWidth(), fg = C.Gold) {
                        try {
                            val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", File(expPath))
                            val i = Intent(Intent.ACTION_SEND).apply {
                                type = "application/octet-stream"
                                putExtra(Intent.EXTRA_STREAM, uri)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            ctx.startActivity(Intent.createChooser(i, "Share backup"))
                        } catch (_: Throwable) {
                            store.lastMsg = "Couldn't share"
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    PGhostButton("SAVE TO DOWNLOADS", modifier = Modifier.fillMaxWidth()) {
                        val n = store.saveToDownloads(expPath)
                        if (n == null) {
                            store.lastMsg = "Couldn't save it to Downloads"
                        } else {
                            savedTo = n
                        }
                    }
                    if (savedTo.isNotEmpty()) {
                        Spacer(Modifier.height(4.dp))
                        Text("In Downloads/Keyring: $savedTo", color = C.Mint, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            KCard(accent = C.Orange.copy(alpha = 0.4f)) {
                SectionTitle("PLAIN CSV EXPORT", "NOT encrypted")
                Text("Write every item to a plain CSV file. This one is NOT encrypted: anyone who opens the file can read the passwords, so use it only to move into another manager and delete it after.", color = C.Muted, fontSize = 11.sp)
                Spacer(Modifier.height(8.dp))
                PButton("EXPORT CSV", modifier = Modifier.fillMaxWidth(), bg = C.Orange, fg = C.Ink) {
                    val p = store.exportCsv()
                    csvPath = p ?: ""
                    csvMsg = if (p == null) "Couldn't write the CSV" else "CSV written"
                }
                if (csvMsg.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Text(csvMsg, color = if (csvPath.isEmpty()) C.Danger else C.Mint, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
                if (csvPath.isNotEmpty()) {
                    Text(File(csvPath).name, color = C.Text, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(6.dp))
                    Row(Modifier.fillMaxWidth()) {
                        PGhostButton("SHARE CSV", modifier = Modifier.weight(1f), fg = C.Gold) {
                            try {
                                val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", File(csvPath))
                                val i = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/csv"
                                    putExtra(Intent.EXTRA_STREAM, uri)
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                ctx.startActivity(Intent.createChooser(i, "Share CSV"))
                            } catch (_: Throwable) {
                                store.lastMsg = "Couldn't share"
                            }
                        }
                        Spacer(Modifier.width(8.dp))
                        PGhostButton("SAVE TO DOWNLOADS", modifier = Modifier.weight(1f)) {
                            val n = store.saveToDownloads(csvPath)
                            if (n == null) store.lastMsg = "Couldn't save it to Downloads" else savedTo = n
                        }
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            KCard(accent = C.Gold.copy(alpha = 0.4f)) {
                SectionTitle("IMPORT")
                Text("Pick a Keyring .keyring backup and enter its password. Items are merged into this vault; nothing already here is deleted.", color = C.Muted, fontSize = 11.sp)
                Spacer(Modifier.height(8.dp))
                PGhostButton("CHOOSE BACKUP FILE", modifier = Modifier.fillMaxWidth()) { picker.launch(arrayOf("*/*")) }
                if (importName.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Text("File: $importName", color = C.Mint, fontSize = 11.sp)
                    Spacer(Modifier.height(6.dp))
                    KField(impPw, { impPw = it; impErr = "" }, "Backup password", "Import password field", secret = true)
                    Spacer(Modifier.height(8.dp))
                    PButton("IMPORT & MERGE", modifier = Modifier.fillMaxWidth()) {
                        val n = store.importBackup(importRaw, impPw)
                        if (n == null) {
                            impErr = "Wrong password or not a Keyring backup"
                        } else {
                            impMsg = "Imported $n items"
                            impErr = ""
                            importRaw = ""
                            importName = ""
                            impPw = ""
                            store.lastMsg = "Imported $n items"
                        }
                    }
                }
                if (impErr.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    Text(impErr, color = C.Danger, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
                if (impMsg.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    Text(impMsg, color = C.Mint, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.height(12.dp))
                Text("Bitwarden JSON", color = C.Text, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                Text("Pick the .json file Bitwarden's Export vault button makes (file format .json, not the encrypted one). Every login in it is added here; nothing already in this vault is touched.", color = C.Muted, fontSize = 11.sp)
                Spacer(Modifier.height(8.dp))
                PGhostButton("CHOOSE BITWARDEN JSON", modifier = Modifier.fillMaxWidth()) { bwPicker.launch(arrayOf("*/*")) }
                if (bwMsg.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    Text(bwMsg, color = C.Mint, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
                if (bwErr.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    Text(bwErr, color = C.Danger, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.height(12.dp))
                Text("Encrypted item text", color = C.Text, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                Text("Paste a KEYRING-SHARE text (made with SHARE ENCRYPTED on any item) and type its passphrase. That one item is added here; nothing already in this vault is touched.", color = C.Muted, fontSize = 11.sp)
                Spacer(Modifier.height(6.dp))
                KField(shareIn, { shareIn = it; shareErr = ""; shareMsg = "" }, "Paste KEYRING-SHARE text", "Share text field", multiline = true)
                Spacer(Modifier.height(6.dp))
                KField(sharePw2, { sharePw2 = it; shareErr = ""; shareMsg = "" }, "Share passphrase", "Share passphrase field", secret = true)
                Spacer(Modifier.height(8.dp))
                PButton("IMPORT ENCRYPTED SHARE", modifier = Modifier.fillMaxWidth()) {
                    val n = store.importShareText(shareIn, sharePw2)
                    if (n > 0) {
                        shareMsg = "Imported shared item"
                        shareErr = ""
                        shareIn = ""
                        sharePw2 = ""
                    } else {
                        shareErr = "Wrong passphrase or not a Keyring share text"
                        shareMsg = ""
                    }
                }
                if (shareMsg.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    Text(shareMsg, color = C.Mint, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
                if (shareErr.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    Text(shareErr, color = C.Danger, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
fun CsvImportScreen(store: VaultStore, onBack: () -> Unit) {
    val ctx = LocalContext.current
    var msg by remember { mutableStateOf("") }
    var err by remember { mutableStateOf("") }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try {
                val text = ctx.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: ""
                val n = store.importCsv(text)
                if (n > 0) {
                    msg = "Imported $n logins from CSV"
                    err = ""
                    store.lastMsg = "Imported $n logins"
                } else {
                    err = "No rows with a username or password found"
                    msg = ""
                }
            } catch (_: Throwable) {
                err = "Couldn't read that file"
                msg = ""
            }
        }
    }
    Column(Modifier.fillMaxSize().padding(start = 16.dp, end = 16.dp, top = 14.dp)) {
        ScreenHeader("IMPORT FROM CSV", onBack = onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
            KCard {
                SectionTitle("CSV IMPORT")
                Text("Pick a CSV export of passwords. Each row becomes a Login item.", color = C.Muted, fontSize = 12.sp)
                Spacer(Modifier.height(8.dp))
                Text("Column names it understands: name / title, username / login, password, url / website, notes, tags / folder. Exports from Bitwarden, Chrome and Edge work as they are.", color = C.Dim, fontSize = 11.sp)
                Spacer(Modifier.height(12.dp))
                PButton("CHOOSE CSV FILE", modifier = Modifier.fillMaxWidth()) { picker.launch(arrayOf("*/*")) }
                if (msg.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text(msg, color = C.Mint, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
                if (err.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text(err, color = C.Danger, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
fun AskPallyScreen(store: VaultStore, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val rev = store.rev
    val summary = store.redactedSummary()
    Column(Modifier.fillMaxSize().padding(start = 16.dp, end = 16.dp, top = 14.dp)) {
        ScreenHeader("ASK PALLY", onBack = onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
            KCard(accent = C.Gold.copy(alpha = 0.4f)) {
                SectionTitle("REDACTED SUMMARY")
                Text(summary, color = C.Text, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
            }
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth()) {
                PButton("COPY SUMMARY", modifier = Modifier.weight(1f)) {
                    store.copyText(summary, "Summary copied", clearAfter = false)
                }
                Spacer(Modifier.width(8.dp))
                PGhostButton("SHARE", fg = C.Gold) {
                    try {
                        val i = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, summary)
                        }
                        ctx.startActivity(Intent.createChooser(i, "Share summary"))
                    } catch (_: Throwable) {
                        store.lastMsg = "Couldn't share"
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Text("No passwords, card numbers, recovery codes or keys are included. Paste it to Pally in chat if you want advice on your vault.", color = C.Dim, fontSize = 10.sp)
        }
    }
}

@Composable
fun ChangePinScreen(store: VaultStore, onBack: () -> Unit) {
    var stage by remember { mutableStateOf("old") }
    var oldPin by remember { mutableStateOf("") }
    var newPin1 by remember { mutableStateOf("") }
    var newPin2 by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }

    LaunchedEffect(oldPin) {
        if (stage == "old" && oldPin.length == 6) {
            if (store.verifyPin(oldPin)) {
                newPin1 = ""
                newPin2 = ""
                error = ""
                stage = "new"
            } else {
                error = "Wrong PIN"
                oldPin = ""
            }
        }
    }
    LaunchedEffect(newPin1) {
        if (stage == "new" && newPin1.length == 6) {
            newPin2 = ""
            error = ""
            stage = "confirm"
        }
    }
    LaunchedEffect(newPin2) {
        if (stage == "confirm" && newPin2.length == 6) {
            if (newPin2 == newPin1) {
                if (store.changePin(oldPin, newPin1)) {
                    store.lastMsg = "PIN changed"
                    onBack()
                } else {
                    oldPin = ""
                    newPin1 = ""
                    newPin2 = ""
                    error = "Couldn't change PIN - try again"
                    stage = "old"
                }
            } else {
                newPin1 = ""
                newPin2 = ""
                error = "PINs didn't match - try again"
                stage = "new"
            }
        }
    }

    val curPin = when (stage) {
        "old" -> oldPin
        "new" -> newPin1
        else -> newPin2
    }
    val title = when (stage) {
        "old" -> "ENTER CURRENT PIN"
        "new" -> "CHOOSE A NEW PIN"
        else -> "CONFIRM NEW PIN"
    }
    val sub = when (stage) {
        "old" -> "Confirm the PIN you use now"
        "new" -> "Pick a new 6-digit PIN"
        else -> "Type the same 6 digits again"
    }
    PinEntry(
        title = title,
        sub = sub,
        pin = curPin,
        error = error,
        shuffle = store.shufflePad,
        onDigit = { d ->
            when (stage) {
                "old" -> if (oldPin.length < 6) oldPin += d
                "new" -> if (newPin1.length < 6) newPin1 += d
                else -> if (newPin2.length < 6) newPin2 += d
            }
        },
        onBackspace = {
            when (stage) {
                "old" -> oldPin = oldPin.dropLast(1)
                "new" -> newPin1 = newPin1.dropLast(1)
                else -> newPin2 = newPin2.dropLast(1)
            }
        },
        onBack = onBack
    )
}

@Composable
fun RecoveryScreen(store: VaultStore, onBack: () -> Unit) {
    var stage by remember { mutableStateOf("pin") }
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }

    LaunchedEffect(pin) {
        if (stage == "pin" && pin.length == 6) {
            val c = store.regenerateRecovery(pin)
            if (c.isEmpty()) {
                error = "Wrong PIN"
                pin = ""
            } else {
                code = c
                error = ""
                stage = "show"
            }
        }
    }

    if (stage == "pin") {
        PinEntry(
            title = "ENTER YOUR PIN",
            sub = "Confirm it to create a new recovery code. The old code stops working.",
            pin = pin,
            error = error,
            onDigit = { if (pin.length < 6) pin += it },
            onBackspace = { pin = pin.dropLast(1) },
            onBack = onBack
        )
    } else {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
            horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally
        ) {
            ScreenHeader("NEW RECOVERY CODE", onBack = onBack)
            Spacer(Modifier.height(8.dp))
            KeyIcon(64)
            Spacer(Modifier.height(8.dp))
            Text("Shown once - save it somewhere safe.", color = C.Muted, fontSize = 12.sp, textAlign = TextAlign.Center)
            Spacer(Modifier.height(14.dp))
            RecoveryCodeBox(code)
            Spacer(Modifier.height(12.dp))
            PGhostButton("COPY CODE", modifier = Modifier.fillMaxWidth(), fg = C.Gold) {
                store.copyText(code, "Recovery code copied", clearAfter = false)
            }
            Spacer(Modifier.height(10.dp))
            PButton("I SAVED IT", modifier = Modifier.fillMaxWidth()) {
                store.lastMsg = "Recovery code updated"
                onBack()
            }
        }
    }
}
