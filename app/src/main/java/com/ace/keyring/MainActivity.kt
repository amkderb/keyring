package com.ace.keyring

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.os.SystemClock
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.core.content.ContextCompat
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

sealed interface Route {
    data object AddPick : Route
    data class Detail(val id: String) : Route
    data class Edit(val type: ItemType, val id: String?, val draft: VItem? = null) : Route
    data class History(val id: String) : Route
    data object AutofillGuide : Route
    data object Backup : Route
    data object CsvImport : Route
    data object AskPally : Route
    data object ChangePin : Route
    data object Recovery : Route
    data object AutoSaved : Route
    data object TwoFa : Route
    data object Trash : Route
}

class MainActivity : ComponentActivity() {
    private var resumeTick by mutableStateOf(0)
    private lateinit var vault: VaultStore
    private var bgAt = 0L
    // Lock the moment the screen goes off, whatever the auto-lock delay says.
    private val screenOff = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_SCREEN_OFF && ::vault.isInitialized && vault.unlocked) {
                vault.lock()
            }
        }
    }
    private var screenOffRegistered = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        vault = Keyring.store(applicationContext)
        applySecure()
        setContent { KeyringRoot(vault, resumeTick) }
    }

    // Screenshot blocking follows the BLOCK SCREENSHOTS switch in More (on by default).
    private fun applySecure() {
        if (vault.secureOn) {
            window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }

    override fun onResume() {
        super.onResume()
        if (::vault.isInitialized) applySecure()
        resumeTick += 1
    }

    override fun onStart() {
        super.onStart()
        if (!screenOffRegistered) {
            try {
                ContextCompat.registerReceiver(this, screenOff, IntentFilter(Intent.ACTION_SCREEN_OFF), ContextCompat.RECEIVER_NOT_EXPORTED)
                screenOffRegistered = true
            } catch (_: Throwable) {
            }
        }
        if (::vault.isInitialized && bgAt > 0L && vault.unlocked && vault.autoLockSecs > 0 &&
            SystemClock.elapsedRealtime() - bgAt > vault.autoLockSecs * 1000L
        ) {
            vault.lock()
        }
    }

    override fun onStop() {
        super.onStop()
        bgAt = SystemClock.elapsedRealtime()
    }

    override fun onDestroy() {
        if (screenOffRegistered) {
            try {
                unregisterReceiver(screenOff)
            } catch (_: Throwable) {
            }
            screenOffRegistered = false
        }
        super.onDestroy()
    }
}

@Composable
fun KeyringRoot(store: VaultStore, resumeTick: Int) {
    var setupDone by remember { mutableStateOf(store.hasVault) }
    Box(Modifier.fillMaxSize().background(C.Bg)) {
        when {
            !setupDone -> SetupFlow(store) { setupDone = true }
            !store.unlocked -> LockScreen(store)
            else -> VaultShell(store, resumeTick)
        }
    }
}

@Composable
fun VaultShell(store: VaultStore, resumeTick: Int) {
    var tab by remember { mutableStateOf(0) }
    var stack by remember { mutableStateOf(listOf<Route>()) }
    val current = stack.lastOrNull()

    fun push(r: Route) {
        stack = stack + r
    }

    fun pop() {
        if (stack.isNotEmpty()) stack = stack.dropLast(1)
    }

    BackHandler(enabled = stack.isNotEmpty()) { pop() }

    LaunchedEffect(store.lastMsg) {
        val m = store.lastMsg
        if (m.isNotEmpty()) {
            delay(6000)
            if (store.lastMsg == m) store.lastMsg = ""
        }
    }

    // A login edited from the autofill save prompt opens straight in the editor.
    LaunchedEffect(resumeTick, store.unlocked) {
        if (!store.unlocked) return@LaunchedEffect
        val d = AutofillHub.pendingDraft
        if (d != null) {
            AutofillHub.pendingDraft = null
            stack = stack + Route.Edit(d.type, null, draft = d)
        }
        store.autoScanWifi()
        store.autoScanClipboard()
    }

    Box(Modifier.fillMaxSize().systemBarsPadding().imePadding()) {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (current == null) {
                    Crossfade(targetState = tab, animationSpec = tween(180), label = "tabs") { t ->
                        when (t) {
                            0 -> VaultHome(
                                store,
                                onOpen = { push(Route.Detail(it)) },
                                onAdd = { push(Route.AddPick) },
                                onTwoFa = { push(Route.TwoFa) }
                            )
                            1 -> HealthScreen(store, onOpen = { push(Route.Detail(it)) })
                            2 -> GeneratorScreen(store)
                            else -> MoreScreen(store, resumeTick) { push(it) }
                        }
                    }
                } else {
                    when (current) {
                        is Route.AddPick -> AddPickScreen(onBack = { pop() }, onPick = { t ->
                            stack = stack.dropLast(1) + Route.Edit(t, null)
                        })
                        is Route.Detail -> DetailScreen(
                            store, current.id,
                            onBack = { pop() },
                            onEdit = {
                                val item = store.items.firstOrNull { it.id == current.id }
                                if (item != null) push(Route.Edit(item.type, item.id))
                            },
                            onHistory = { push(Route.History(current.id)) }
                        )
                        is Route.Edit -> EditScreen(store, current.type, current.id, current.draft, onDone = { pop() })
                        is Route.History -> HistoryScreen(store, current.id, onBack = { pop() })
                        is Route.AutofillGuide -> AutofillGuideScreen(onBack = { pop() })
                        is Route.Backup -> BackupScreen(store, onBack = { pop() })
                        is Route.CsvImport -> CsvImportScreen(store, onBack = { pop() })
                        is Route.AskPally -> AskPallyScreen(store, onBack = { pop() })
                        is Route.ChangePin -> ChangePinScreen(store, onBack = { pop() })
                        is Route.Recovery -> RecoveryScreen(store, onBack = { pop() })
                        is Route.AutoSaved -> AutoSavedScreen(store, onBack = { pop() })
                        is Route.TwoFa -> TwoFaScreen(
                            store,
                            onBack = { pop() },
                            onOpen = { id -> stack = stack.dropLast(1) + Route.Detail(id) },
                            onAdd = { stack = stack.dropLast(1) + Route.Edit(ItemType.LOGIN, null) }
                        )
                        is Route.Trash -> TrashScreen(store, onBack = { pop() })
                    }
                }
            }
            if (stack.isEmpty()) BottomNav(tab) { tab = it }
        }
        if (store.lastMsg.isNotEmpty()) {
            Box(
                Modifier.align(Alignment.BottomCenter).padding(start = 16.dp, end = 16.dp, bottom = 86.dp)
                    .clip(RoundedCornerShape(14.dp)).background(C.Emerald).padding(horizontal = 14.dp, vertical = 9.dp)
            ) {
                Text(store.lastMsg, color = C.Ink, fontWeight = FontWeight.Bold, fontSize = 12.sp)
            }
        }
    }
}
