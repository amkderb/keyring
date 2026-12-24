package com.ace.keyring

import android.content.Intent
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun VaultHome(store: VaultStore, onOpen: (String) -> Unit, onAdd: () -> Unit, onTwoFa: () -> Unit) {
    val rev = store.rev
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf("ALL") }
    var sort by remember { mutableStateOf("A-Z") }
    var tag by remember { mutableStateOf("") }
    // 1.4: sorting by strength needs the item bodies loaded so it can score each password.
    LaunchedEffect(sort) { if (sort == "STRENGTH") store.ensureAllLoadedAsync() }
    val q = query.trim().lowercase()
    val live = store.items.filter { it.deletedAt == 0L }
    val allTags = remember(rev) { live.flatMap { it.tags }.distinct().sorted().take(12) }
    val filtered = live.filter { it ->
        val okQ = q.isEmpty() || it.displayTitle().lowercase().contains(q) ||
            it.preview.lowercase().contains(q) ||
            it.fields.any { f -> f.value.lowercase().contains(q) } ||
            it.tags.any { t -> t.lowercase().contains(q) } ||
            it.type.label.lowercase().contains(q)
        val okF = when (filter) {
            "ALL" -> true
            "FAV" -> it.favorite
            else -> ItemType.values().firstOrNull { t -> t.short == filter }?.let { t -> it.type == t } ?: true
        }
        val okTag = tag.isEmpty() || it.tags.any { t -> t.equals(tag, ignoreCase = true) }
        okQ && okF && okTag
    }
    val sorted = when (sort) {
        "NEWEST" -> filtered.sortedByDescending { it.createdAt }
        "UPDATED" -> filtered.sortedByDescending { it.updatedAt }
        "TYPE" -> filtered.sortedWith(compareBy<VItem> { it.type.label }.thenBy { it.displayTitle().lowercase() })
        "STRENGTH" -> filtered.sortedWith(compareBy<VItem> { item ->
            val pw = item.password()
            if (pw.isEmpty()) Double.MAX_VALUE else PassUtil.strength(pw).bits
        }.thenBy { it.displayTitle().lowercase() })
        else -> filtered.sortedWith(compareByDescending<VItem> { it.favorite }.thenBy { it.displayTitle().lowercase() })
    }

    Column(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                KeyIcon(42, glow = true)
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text("KEYRING", color = C.Gold, fontFamily = C.Serif, fontWeight = FontWeight.Bold, fontSize = 26.sp, letterSpacing = 1.5.sp)
                    Text("${live.size} items · ${live.count { it.favorite }} favourites", color = C.Muted, fontSize = 11.sp)
                }
                SmallBtn("LOCK", C.Gold) { store.lock() }
            }
            Spacer(Modifier.height(10.dp))
            KField(query, { query = it }, "Search vault", "Search field")
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                PChip("ALL", filter == "ALL") { filter = "ALL" }
                PChip("★ FAV", filter == "FAV") { filter = "FAV" }
                for (t in ItemType.values()) PChip(t.short, filter == t.short) { filter = t.short }
            }
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                PChip("A-Z", sort == "A-Z") { sort = "A-Z" }
                PChip("NEWEST", sort == "NEWEST") { sort = "NEWEST" }
                PChip("UPDATED", sort == "UPDATED") { sort = "UPDATED" }
                PChip("BY TYPE", sort == "TYPE") { sort = "TYPE" }
                PChip("STRENGTH", sort == "STRENGTH") { sort = "STRENGTH" }
            }
            if (sort == "STRENGTH") {
                Text("Weakest passwords first", color = C.Muted, fontSize = 10.sp, modifier = Modifier.padding(top = 2.dp))
            }
            if (allTags.isNotEmpty()) {
                Spacer(Modifier.height(2.dp))
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                    PChip("TAGS: ALL", tag.isEmpty()) { tag = "" }
                    for (t in allTags) PChip("#$t", tag.equals(t, ignoreCase = true)) { tag = t }
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth()) {
                PButton("+ ADD ITEM", modifier = Modifier.weight(1f)) { onAdd() }
                Spacer(Modifier.width(8.dp))
                PGhostButton("2FA", fg = C.Gold) { onTwoFa() }
            }
            Spacer(Modifier.height(8.dp))
            SectionTitle("YOUR VAULT", "${sorted.size} shown")
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 16.dp)) {
            if (live.isEmpty()) {
                KCard {
                    Text("Your vault is empty", color = C.Text, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    Spacer(Modifier.height(4.dp))
                    Text("Tap + ADD ITEM and pick what you want to save: a login, Wi-Fi password, card, ID, secure note and more.", color = C.Muted, fontSize = 12.sp)
                }
            } else if (sorted.isEmpty()) {
                KCard {
                    Text("Nothing matches that search.", color = C.Muted, fontSize = 13.sp)
                }
            } else {
                for (it in sorted) {
                    ItemRow(it, onClick = { onOpen(it.id) }, onFav = { store.toggleFav(it.id) })
                }
            }
        }
    }
}

@Composable
private fun TypeCard(t: ItemType, onClick: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(4.dp).clip(RoundedCornerShape(16.dp)).background(C.Card)
            .border(1.dp, C.Border, RoundedCornerShape(16.dp)).clickable { onClick() }.padding(12.dp)
    ) {
        TypeBadge(t, 34)
        Spacer(Modifier.height(8.dp))
        Text(t.label, color = C.Text, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        Text(t.titleHint, color = C.Dim, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun AddPickScreen(onBack: () -> Unit, onPick: (ItemType) -> Unit) {
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 14.dp)) {
            ScreenHeader("ADD TO KEYRING", onBack = onBack)
            Text("Pick what you want to save", color = C.Muted, fontSize = 12.sp, modifier = Modifier.padding(bottom = 6.dp))
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(start = 12.dp, end = 12.dp, bottom = 16.dp)) {
            val types = ItemType.values().toList()
            for (row in types.chunked(2)) {
                Row(Modifier.fillMaxWidth()) {
                    for (t in row) {
                        Box(Modifier.weight(1f)) { TypeCard(t) { onPick(t) } }
                    }
                    if (row.size == 1) Box(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun FieldRow(f: VField, revealed: Boolean, onToggle: () -> Unit, onCopy: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 7.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(f.label.ifBlank { "Custom field" }.uppercase(), color = C.Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp, modifier = Modifier.weight(1f))
            if (f.kind == FieldKind.SECRET && f.value.isNotEmpty()) {
                SmallBtn(if (revealed) "HIDE" else "SHOW", onClick = onToggle)
                Spacer(Modifier.width(6.dp))
            }
            if (f.value.isNotEmpty()) {
                SmallBtn("COPY", onClick = onCopy)
            }
        }
        Spacer(Modifier.height(3.dp))
        val shown = if (f.kind == FieldKind.SECRET && !revealed) "••••••••••" else f.value
        Text(
            if (f.value.isEmpty()) "—" else shown,
            color = if (f.value.isEmpty()) C.Dim else C.Text,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            fontFamily = if (f.kind == FieldKind.MULTILINE) FontFamily.Default else FontFamily.Monospace
        )
    }
}

@Composable
fun DetailScreen(store: VaultStore, id: String, onBack: () -> Unit, onEdit: () -> Unit, onHistory: () -> Unit) {
    val rev = store.rev
    val item = store.items.firstOrNull { it.id == id }
    LaunchedEffect(id) { store.ensureLoadedAsync(id) }
    if (item == null) {
        Column(Modifier.fillMaxSize().padding(16.dp)) {
            ScreenHeader("ITEM NOT FOUND", onBack = onBack)
            Text("This item was deleted.", color = C.Muted, fontSize = 13.sp)
        }
        return
    }
    if (!store.isLoaded(id)) {
        Column(Modifier.fillMaxSize().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            ScreenHeader(item.displayTitle(), onBack = onBack)
            Spacer(Modifier.height(24.dp))
            CircularProgressIndicator(color = C.Mint, strokeWidth = 2.dp, modifier = Modifier.size(22.dp))
            Spacer(Modifier.height(10.dp))
            Text("OPENING ITEM…", color = C.Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
        }
        return
    }
    var revealed by remember(id) { mutableStateOf(setOf<String>()) }
    var confirmDelete by remember(id) { mutableStateOf(false) }
    var shareOpen by remember(id) { mutableStateOf(false) }
    var sharePw by remember(id) { mutableStateOf("") }
    var shareText by remember(id) { mutableStateOf("") }
    var shareErr by remember(id) { mutableStateOf("") }
    val ctx = LocalContext.current
    // 1.4: encrypted photo attachment (photo of a card, ID or passport), stored as its own encrypted file.
    var photoBytes by remember(id) { mutableStateOf<ByteArray?>(null) }
    LaunchedEffect(id, item.attachments.size, rev) {
        val name = item.attachments.firstOrNull()
        photoBytes = if (name == null) null else withContext(Dispatchers.Default) { store.readAttachment(name) }
    }
    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            try {
                val bmp = ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
                if (bmp == null) {
                    store.lastMsg = "Couldn't read that photo"
                } else {
                    val maxDim = 1024
                    val scale = minOf(1f, maxDim.toFloat() / maxOf(bmp.width, bmp.height).toFloat())
                    val small = if (scale < 1f) android.graphics.Bitmap.createScaledBitmap(bmp, (bmp.width * scale).toInt().coerceAtLeast(1), (bmp.height * scale).toInt().coerceAtLeast(1), true) else bmp
                    val out = ByteArrayOutputStream()
                    small.compress(android.graphics.Bitmap.CompressFormat.JPEG, 82, out)
                    val bytes = out.toByteArray()
                    if (store.addPhotoToItem(item.id, bytes)) {
                        photoBytes = bytes
                    } else {
                        store.lastMsg = "Couldn't attach that photo"
                    }
                }
            } catch (_: Throwable) {
                store.lastMsg = "Couldn't attach that photo"
            }
        }
    }

    Column(Modifier.fillMaxSize().padding(start = 16.dp, end = 16.dp, top = 14.dp)) {
        ScreenHeader(
            item.displayTitle(), onBack = onBack,
            right = if (item.favorite) "★ FAVOURITE" else "☆ FAVOURITE",
            onRight = { store.toggleFav(item.id) }
        )
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TypeBadge(item.type, 34)
                Spacer(Modifier.width(8.dp))
                Text(item.type.label.uppercase(), color = C.Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                if (item.tags.isNotEmpty()) {
                    Spacer(Modifier.width(8.dp))
                    Text(item.tags.joinToString("  ") { "#$it" }, color = C.Mint, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Spacer(Modifier.height(10.dp))
            KCard {
                SectionTitle("DETAILS")
                for (f in item.fields) {
                    if (f.kind == FieldKind.MULTILINE && f.value.isEmpty()) continue
                    FieldRow(
                        f,
                        revealed = revealed.contains(f.key),
                        onToggle = { revealed = if (revealed.contains(f.key)) revealed - f.key else revealed + f.key },
                        onCopy = { store.copyText(f.value, "${f.label} copied") }
                    )
                }
            }
            val exp = ExpiryUtil.parse(item.value("expiry"))
            if (exp != null) {
                Spacer(Modifier.height(10.dp))
                KCard(accent = if (exp.expired) C.Danger else if (exp.soon) C.Orange else C.Border) {
                    SectionTitle("EXPIRY", exp.label())
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(exp.raw, color = C.Text, fontSize = 15.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
                        Spacer(Modifier.weight(1f))
                        Text(exp.detail(), color = if (exp.expired) C.Danger else if (exp.soon) C.Orange else C.Mint, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
            val pw = item.password()
            if (pw.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                KCard(accent = C.Mint.copy(alpha = 0.45f)) {
                    SectionTitle("PASSWORD STRENGTH")
                    StrengthMeter(PassUtil.strength(pw))
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth()) {
                PButton("EDIT", modifier = Modifier.weight(1f)) { onEdit() }
                Spacer(Modifier.width(8.dp))
                PGhostButton("HISTORY (${item.history.size})", modifier = Modifier.weight(1f)) { onHistory() }
            }
            Spacer(Modifier.height(10.dp))
            KCard(accent = C.Cyan.copy(alpha = 0.45f)) {
                SectionTitle("PHOTO ATTACHMENT", if (item.attachments.isEmpty()) "ENCRYPTED" else "${item.attachments.size} ENCRYPTED")
                Text("Attach a photo of the card, ID or passport. The picture is encrypted with your vault key and stays on this phone.", color = C.Muted, fontSize = 11.sp)
                val pb = photoBytes
                if (pb != null) {
                    val bmp = remember(pb) {
                        try {
                            BitmapFactory.decodeByteArray(pb, 0, pb.size)
                        } catch (_: Throwable) {
                            null
                        }
                    }
                    if (bmp != null) {
                        Spacer(Modifier.height(8.dp))
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = "Attached photo",
                            modifier = Modifier.fillMaxWidth().height(190.dp).clip(RoundedCornerShape(12.dp)),
                            contentScale = ContentScale.Crop
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth()) {
                    PButton(if (item.attachments.isEmpty()) "ADD PHOTO" else "REPLACE PHOTO", modifier = Modifier.weight(1f)) { photoPicker.launch("image/*") }
                    if (item.attachments.isNotEmpty()) {
                        Spacer(Modifier.width(8.dp))
                        PGhostButton("REMOVE PHOTO", modifier = Modifier.weight(1f), fg = C.Danger) {
                            item.attachments.firstOrNull()?.let { store.removePhotoFromItem(item.id, it) }
                            photoBytes = null
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            PGhostButton("DUPLICATE", modifier = Modifier.fillMaxWidth(), fg = C.Muted) {
                val newId = store.duplicateItem(item.id)
                if (newId != null) onBack()
            }
            Spacer(Modifier.height(8.dp))
            PGhostButton("SHARE ENCRYPTED", modifier = Modifier.fillMaxWidth(), fg = C.Cyan) { shareOpen = !shareOpen }
            if (shareOpen) {
                Spacer(Modifier.height(8.dp))
                KCard(accent = C.Cyan.copy(alpha = 0.45f)) {
                    SectionTitle("SHARE ENCRYPTED", "AES-256-GCM")
                    Text("Locks this one item into a scrambled text block with a passphrase you choose. Send the text and tell the other person the passphrase separately. Only this item is shared; the rest of your vault stays private.", color = C.Muted, fontSize = 11.sp)
                    Spacer(Modifier.height(8.dp))
                    KField(sharePw, { sharePw = it; shareErr = "" }, "Share passphrase (min 4)", "Share passphrase field", secret = true)
                    if (shareErr.isNotEmpty()) {
                        Spacer(Modifier.height(4.dp))
                        Text(shareErr, color = C.Danger, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.height(8.dp))
                    PButton("CREATE ENCRYPTED TEXT", modifier = Modifier.fillMaxWidth()) {
                        if (sharePw.length < 4) {
                            shareErr = "Use at least 4 characters"
                        } else {
                            val t = store.exportShareText(item, sharePw)
                            if (t == null) shareErr = "Couldn't create the share text" else { shareText = t; shareErr = "" }
                        }
                    }
                    if (shareText.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        Text("ENCRYPTED TEXT READY", color = C.Mint, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                        Spacer(Modifier.height(3.dp))
                        Text(
                            shareText, color = C.Text, fontFamily = FontFamily.Monospace, fontSize = 10.sp,
                            maxLines = 4, overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(8.dp))
                        Row(Modifier.fillMaxWidth()) {
                            PButton("COPY TEXT", modifier = Modifier.weight(1f)) {
                                store.copyText(shareText, "Encrypted text copied", clearAfter = false)
                            }
                            Spacer(Modifier.width(8.dp))
                            PGhostButton("SHARE TEXT", fg = C.Gold) {
                                try {
                                    val i = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_TEXT, shareText)
                                    }
                                    ctx.startActivity(Intent.createChooser(i, "Share encrypted item"))
                                } catch (_: Throwable) {
                                    store.lastMsg = "Couldn't share"
                                }
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        Text("The passphrase is not inside this text. Anyone who gets both the text and the passphrase can open the item.", color = C.Dim, fontSize = 10.sp)
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            if (!confirmDelete) {
                PGhostButton("DELETE", modifier = Modifier.fillMaxWidth(), fg = C.Danger) { confirmDelete = true }
            } else {
                KCard(accent = C.Danger) {
                    Text("Move \"${item.displayTitle()}\" to Trash?", color = C.Text, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(4.dp))
                    Text("It stays in Trash for 30 days so you can restore it. Delete it forever from MORE -> TRASH.", color = C.Muted, fontSize = 11.sp)
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.fillMaxWidth()) {
                        PButton("MOVE TO TRASH", modifier = Modifier.weight(1f), bg = C.Danger, fg = C.Text) {
                            store.deleteItem(item.id)
                            onBack()
                        }
                        Spacer(Modifier.width(8.dp))
                        PGhostButton("CANCEL", modifier = Modifier.weight(1f)) { confirmDelete = false }
                    }
                }
            }
        }
    }
}

private fun fmtTime(at: Long): String = try {
    SimpleDateFormat("d MMM yyyy, HH:mm", Locale.US).format(Date(at))
} catch (_: Throwable) {
    ""
}

@Composable
fun HistoryScreen(store: VaultStore, id: String, onBack: () -> Unit) {
    val rev = store.rev
    val item = store.items.firstOrNull { it.id == id }
    LaunchedEffect(id) { store.ensureLoadedAsync(id) }
    Column(Modifier.fillMaxSize().padding(start = 16.dp, end = 16.dp, top = 14.dp)) {
        ScreenHeader("VERSION HISTORY", onBack = onBack)
        if (item == null) {
            Text("This item was deleted.", color = C.Muted, fontSize = 13.sp)
        } else {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
            if (item.history.isEmpty()) {
                KCard {
                    Text("No history yet", color = C.Text, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    Spacer(Modifier.height(4.dp))
                    Text("Older versions of this item show up here after you edit it.", color = C.Muted, fontSize = 12.sp)
                }
            } else {
                for (h in item.history) {
                    KCard(accent = C.Border) {
                        Text(h.title.ifBlank { "Untitled" }, color = C.Text, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        Text(fmtTime(h.at), color = C.Muted, fontSize = 11.sp)
                        Spacer(Modifier.height(6.dp))
                        for (f in h.fields) {
                            if (f.value.isBlank()) continue
                            val v = if (f.kind == FieldKind.SECRET) "••••••" else f.value.take(60)
                            Text("${f.label}: $v", color = C.Muted, fontSize = 11.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        Spacer(Modifier.height(8.dp))
                        PGhostButton("RESTORE THIS VERSION", fg = C.Gold) {
                            store.restoreHistory(item.id, h)
                            onBack()
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
            }
        }
        }
    }
}


@Composable
fun TrashScreen(store: VaultStore, onBack: () -> Unit) {
    val rev = store.rev
    val list = store.items.filter { it.deletedAt > 0L }
    var confirmEmpty by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().padding(start = 16.dp, end = 16.dp, top = 14.dp)) {
        ScreenHeader("TRASH", onBack = onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
            if (list.isEmpty()) {
                KCard {
                    Text("Trash is empty", color = C.Text, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    Spacer(Modifier.height(4.dp))
                    Text("Items you delete land here first. They stay until you restore them or delete them forever, and anything left here for 30 days is cleared automatically.", color = C.Muted, fontSize = 12.sp)
                }
            } else {
                SectionTitle("IN TRASH", "${list.size}")
                Text("Trashed items are hidden from your vault, health check and 2FA codes. Restore one to put it back; anything left for 30 days is cleared automatically.", color = C.Muted, fontSize = 11.sp)
                Spacer(Modifier.height(8.dp))
                for (it in list) {
                    KCard(accent = C.Danger.copy(alpha = 0.4f)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            TypeBadge(it.type, 34)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(it.displayTitle(), color = C.Text, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("Deleted ${fmtTime(it.deletedAt)} · ${it.type.label}", color = C.Muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(Modifier.fillMaxWidth()) {
                            PGhostButton("RESTORE", modifier = Modifier.weight(1f), fg = C.Mint) { store.restoreFromTrash(it.id) }
                            Spacer(Modifier.width(8.dp))
                            PGhostButton("DELETE FOREVER", modifier = Modifier.weight(1f), fg = C.Danger) { store.deleteForever(it.id) }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
                if (!confirmEmpty) {
                    PGhostButton("EMPTY TRASH", modifier = Modifier.fillMaxWidth(), fg = C.Danger) { confirmEmpty = true }
                } else {
                    KCard(accent = C.Danger) {
                        Text("Delete all ${list.size} items in Trash forever? This cannot be undone.", color = C.Text, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(8.dp))
                        Row(Modifier.fillMaxWidth()) {
                            PButton("YES, EMPTY TRASH", modifier = Modifier.weight(1f), bg = C.Danger, fg = C.Text) {
                                store.emptyTrash()
                                confirmEmpty = false
                            }
                            Spacer(Modifier.width(8.dp))
                            PGhostButton("CANCEL", modifier = Modifier.weight(1f)) { confirmEmpty = false }
                        }
                    }
                }
            }
        }
    }
}
