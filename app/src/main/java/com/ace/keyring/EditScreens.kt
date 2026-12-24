package com.ace.keyring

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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun EditScreen(store: VaultStore, type: ItemType, itemId: String?, draft: VItem? = null, onDone: () -> Unit) {
    val rev = store.rev
    val ready = itemId == null || store.isLoaded(itemId)
    LaunchedEffect(itemId) {
        if (itemId != null) store.ensureLoadedAsync(itemId)
    }
    if (!ready) {
        Column(Modifier.fillMaxSize().padding(start = 16.dp, end = 16.dp, top = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            ScreenHeader(if (type == ItemType.LOGIN) "EDIT LOGIN" else "EDIT ${type.label.uppercase()}", onBack = onDone)
            Spacer(Modifier.height(24.dp))
            CircularProgressIndicator(color = C.Mint, strokeWidth = 2.dp, modifier = Modifier.size(22.dp))
            Spacer(Modifier.height(10.dp))
            Text("OPENING ITEM…", color = C.Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
        }
        return
    }
    val existing = if (itemId != null) store.items.firstOrNull { it.id == itemId } else null
    val initialTitle = existing?.title ?: draft?.title ?: ""
    val initialFields = existing?.fields ?: draft?.fields ?: fieldDefs(type).map { VField(it.key, it.label, "", it.kind) }
    var title by remember(itemId, draft?.id) { mutableStateOf(initialTitle) }
    var fields by remember(itemId, draft?.id) { mutableStateOf(initialFields) }
    var tagsText by remember(itemId, draft?.id) { mutableStateOf(existing?.tags?.joinToString(", ") ?: draft?.tags?.joinToString(", ") ?: "") }
    var fav by remember(itemId, draft?.id) { mutableStateOf(existing?.favorite ?: draft?.favorite ?: false) }
    var reveal by remember(itemId, draft?.id) { mutableStateOf(setOf<String>()) }

    fun setField(key: String, v: String) {
        fields = fields.map { if (it.key == key) it.copy(value = v) else it }
    }

    Column(Modifier.fillMaxSize().padding(start = 16.dp, end = 16.dp, top = 14.dp)) {
        ScreenHeader(
            if (existing == null) "NEW ${type.label.uppercase()}" else "EDIT ${type.label.uppercase()}",
            onBack = onDone
        )
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
            KField(title, { title = it }, "Name", "Title field")
            Spacer(Modifier.height(10.dp))
            for (f in fields.filter { !it.key.startsWith("custom_") }) {
                Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(f.label.uppercase(), color = C.Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp, modifier = Modifier.weight(1f))
                    if (f.kind == FieldKind.SECRET) {
                        SmallBtn(if (reveal.contains(f.key)) "HIDE" else "SHOW", C.Muted) {
                            reveal = if (reveal.contains(f.key)) reveal - f.key else reveal + f.key
                        }
                        Spacer(Modifier.width(6.dp))
                    }
                    if (f.key == "password") {
                        SmallBtn("GENERATE", C.Gold) {
                            setField("password", PassUtil.generatePassword(20, true, true, true, true, true))
                            reveal = reveal + "password"
                        }
                    }
                }
                Spacer(Modifier.height(4.dp))
                KField(
                    value = f.value,
                    onChange = { v -> setField(f.key, v) },
                    label = f.label,
                    desc = "${f.label} field",
                    secret = f.kind == FieldKind.SECRET && !reveal.contains(f.key),
                    multiline = f.kind == FieldKind.MULTILINE
                )
                if (f.key == "password" && f.value.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    StrengthMeter(PassUtil.strength(f.value))
                }
                Spacer(Modifier.height(8.dp))
            }
            // 1.4: custom fields - add your own name/value pair to any item (an extra PIN, a recovery email, a note about the card...).
            Spacer(Modifier.height(4.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("CUSTOM FIELDS", color = C.Gold, fontFamily = C.Serif, fontWeight = FontWeight.Bold, fontSize = 14.sp, letterSpacing = 1.sp, modifier = Modifier.weight(1f))
                SmallBtn("+ ADD CUSTOM FIELD", C.Gold) {
                    fields = fields + VField("custom_" + java.util.UUID.randomUUID().toString().take(8), "", "", FieldKind.TEXT)
                }
            }
            Spacer(Modifier.height(4.dp))
            if (fields.none { it.key.startsWith("custom_") }) {
                Text("No custom fields yet. Add one for anything the built-in fields don't cover.", color = C.Dim, fontSize = 11.sp)
            }
            for (f in fields.filter { it.key.startsWith("custom_") }) {
                Spacer(Modifier.height(6.dp))
                KField(
                    value = f.label,
                    onChange = { v -> fields = fields.map { if (it.key == f.key) it.copy(label = v) else it } },
                    label = "Field name",
                    desc = "Custom field name"
                )
                Spacer(Modifier.height(4.dp))
                Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text((if (f.label.isBlank()) "CUSTOM VALUE" else f.label.uppercase()), color = C.Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp, modifier = Modifier.weight(1f))
                    if (f.kind == FieldKind.SECRET) {
                        SmallBtn(if (reveal.contains(f.key)) "HIDE" else "SHOW", C.Muted) {
                            reveal = if (reveal.contains(f.key)) reveal - f.key else reveal + f.key
                        }
                        Spacer(Modifier.width(6.dp))
                    }
                    SmallBtn(if (f.kind == FieldKind.SECRET) "SECRET ON" else "SECRET OFF", C.Gold) {
                        fields = fields.map { if (it.key == f.key) it.copy(kind = if (it.kind == FieldKind.SECRET) FieldKind.TEXT else FieldKind.SECRET) else it }
                    }
                    Spacer(Modifier.width(6.dp))
                    SmallBtn("REMOVE", C.Danger) {
                        fields = fields.filter { it.key != f.key }
                    }
                }
                Spacer(Modifier.height(4.dp))
                KField(
                    value = f.value,
                    onChange = { v -> setField(f.key, v) },
                    label = "Value",
                    desc = "Custom value field",
                    secret = f.kind == FieldKind.SECRET && !reveal.contains(f.key)
                )
                Spacer(Modifier.height(8.dp))
            }
            Spacer(Modifier.height(4.dp))
            KField(tagsText, { tagsText = it }, "Tags (comma separated)", "Tags field")
            Spacer(Modifier.height(6.dp))
            SwitchRow("Favourite", "Pin to the top of your vault", fav) { fav = it }
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth()) {
                PButton("SAVE ITEM", modifier = Modifier.weight(1f)) {
                    val tags = tagsText.split(",").map { it.trim() }.filter { it.isNotEmpty() }
                    if (existing == null) {
                        val fallback = fields.firstOrNull { it.value.isNotBlank() }?.value?.take(24) ?: type.label
                        val finalTitle = title.trim().ifEmpty { fallback }
                        val now = System.currentTimeMillis()
                        store.addItem(
                            VItem(
                                id = java.util.UUID.randomUUID().toString(),
                                type = type, title = finalTitle, fields = fields, tags = tags,
                                favorite = fav, createdAt = now, updatedAt = now, history = emptyList()
                            )
                        )
                        store.lastMsg = "Saved ${type.label.lowercase()}"
                    } else {
                        val finalTitle = title.trim().ifEmpty { existing.title.ifEmpty { type.label } }
                        store.updateItem(existing.copy(title = finalTitle, fields = fields, tags = tags, favorite = fav))
                        store.lastMsg = "Updated ${type.label.lowercase()}"
                    }
                    onDone()
                }
                Spacer(Modifier.width(8.dp))
                PGhostButton("CANCEL", modifier = Modifier.weight(1f)) { onDone() }
            }
        }
    }
}
