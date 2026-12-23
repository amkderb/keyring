package com.ace.keyring

import android.app.PendingIntent
import android.app.assist.AssistStructure
import android.content.Context
import android.content.Intent
import android.os.CancellationSignal
import android.service.autofill.AutofillService
import android.service.autofill.FillCallback
import android.service.autofill.FillRequest
import android.service.autofill.FillResponse
import android.service.autofill.SaveCallback
import android.service.autofill.SaveRequest
import android.view.autofill.AutofillId
import android.widget.RemoteViews

data class FillField(val id: AutofillId, val role: Int) // 1 = username hint, 2 = password, 3 = other text field

data class FillPick(val packageName: String, val appLabel: String, val fields: List<FillField>, val webDomain: String?)

data class SavePayload(
    val packageName: String,
    val appLabel: String,
    val webDomain: String?,
    val username: String,
    val password: String
)

object AutofillHub {
    @Volatile
    var pending: FillPick? = null

    @Volatile
    var savePending: SavePayload? = null

    @Volatile
    var pendingDraft: VItem? = null

    fun previewPayload(): SavePayload = SavePayload(
        "com.demo.app", "Demo App", null, "ace@example.com", "Demo#Pass123"
    )

    fun launchSavePrompt(ctx: Context, payload: SavePayload) {
        try {
            savePending = payload
            val i = Intent(ctx, AutofillAuthActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                putExtra("mode", "save")
            }
            ctx.startActivity(i)
        } catch (_: Throwable) {
        }
    }
}

class KeyringAutofillService : AutofillService() {

    override fun onFillRequest(request: FillRequest, cancellationSignal: CancellationSignal, callback: FillCallback) {
        try {
            val structure = request.fillContexts.lastOrNull()?.structure
            if (structure == null) {
                callback.onSuccess(null)
                return
            }
            val pkg = structure.activityComponent?.packageName ?: ""
            if (pkg == packageName) {
                callback.onSuccess(null)
                return
            }
            val all = ArrayList<FillField>()
            var domain: String? = null
            for (w in 0 until structure.windowNodeCount) {
                val root = structure.getWindowNodeAt(w).rootViewNode ?: continue
                walk(root, all) { d -> if (domain == null) domain = d }
            }
            val pwIndex = all.indexOfFirst { it.role == 2 }
            if (pwIndex < 0) {
                callback.onSuccess(null)
                return
            }
            val pw = all[pwIndex]
            val strongUser = all.firstOrNull { it.role == 1 }
            val fallbackUser = all.subList(0, pwIndex).lastOrNull { it.role == 3 }
            val user = strongUser ?: fallbackUser
            val fields = ArrayList<FillField>()
            if (user != null) fields.add(user)
            fields.add(pw)
            val label = try {
                val pm = packageManager
                pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
            } catch (_: Throwable) {
                if (pkg.isEmpty()) "this app" else pkg
            }
            AutofillHub.pending = FillPick(if (pkg.isEmpty()) "unknown" else pkg, label, fields, domain)
            val intent = Intent(this, AutofillAuthActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
            val pi = PendingIntent.getActivity(
                this, 1001, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            )
            val pres = RemoteViews(packageName, R.layout.autofill_dataset)
            pres.setTextViewText(R.id.autofill_text, "Keyring · tap to pick a login")
            val ids: Array<AutofillId> = fields.map { it.id }.toTypedArray()
            val response = FillResponse.Builder().setAuthentication(ids, pi.intentSender, pres).build()
            callback.onSuccess(response)
        } catch (_: Throwable) {
            callback.onSuccess(null)
        }
    }

    // Save prompts: when a username/password is submitted in another app or browser, Keyring checks the form,
    // asks before saving anything (unless the Logins auto-save switch is on), and offers UPDATE for an existing login.
    override fun onSaveRequest(request: SaveRequest, callback: SaveCallback) {
        try {
            val structure = request.fillContexts.lastOrNull()?.structure
            if (structure != null) {
                val pkg = structure.activityComponent?.packageName ?: ""
                if (pkg != packageName) {
                    val found = ArrayList<Pair<Int, String>>()
                    var domain: String? = null
                    for (w in 0 until structure.windowNodeCount) {
                        val root = structure.getWindowNodeAt(w).rootViewNode ?: continue
                        walkSave(root, found) { d -> if (domain == null) domain = d }
                    }
                    val pass = found.lastOrNull { it.first == 2 }?.second ?: ""
                    val pwIndex = found.indexOfLast { it.first == 2 }
                    val user = found.lastOrNull { it.first == 1 }?.second
                        ?: (if (pwIndex > 0) found.subList(0, pwIndex).lastOrNull { it.first == 3 && it.second != pass }?.second else null)
                        ?: found.firstOrNull { it.first == 3 && it.second != pass }?.second
                        ?: ""
                    if (pass.isNotEmpty()) {
                        val label = try {
                            val pm = packageManager
                            pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
                        } catch (_: Throwable) {
                            if (pkg.isEmpty()) "this app" else pkg
                        }
                        val payload = SavePayload(if (pkg.isEmpty()) "unknown" else pkg, label, domain, user.trim(), pass)
                        val store = Keyring.store(applicationContext)
                        if (store.autoLogins && store.unlocked) {
                            try {
                                store.loadAllNow()
                                val ex = store.loginForSave(payload.appLabel, payload.webDomain, payload.username)
                                store.saveLoginFromPrompt(
                                    payload.appLabel, payload.webDomain, payload.username, payload.password,
                                    updateId = ex?.id, auto = true
                                )
                                store.lastMsg = if (ex != null) "Auto-updated ${ex.displayTitle()}" else "Auto-saved ${payload.appLabel}"
                            } catch (_: Throwable) {
                            }
                        } else {
                            AutofillHub.launchSavePrompt(this, payload)
                        }
                    }
                }
            }
            callback.onSuccess()
        } catch (_: Throwable) {
            try {
                callback.onSuccess()
            } catch (_: Throwable) {
            }
        }
    }

    private fun walk(node: AssistStructure.ViewNode, out: MutableList<FillField>, onDomain: (String) -> Unit) {
        val dom = node.webDomain
        if (!dom.isNullOrEmpty()) onDomain(dom)
        val id = node.autofillId
        if (id != null) {
            val hints: Array<String> = node.autofillHints ?: emptyArray()
            val hintStr = (hints.joinToString("|") + "|" + (node.idEntry ?: "") + "|" + (node.hint ?: "")).lowercase()
            val itype = node.inputType
            val variation = itype and 0x00000ff0
            val classText = (itype and 0x0000000f) == 0x00000001
            val isPw = hintStr.contains("password") || hintStr.contains("passwd") ||
                variation == 0x00000080 || variation == 0x000000e0 || variation == 0x00000090
            val userHint = hintStr.contains("username") || hintStr.contains("email") || hintStr.contains("user") ||
                hintStr.contains("login") || hintStr.contains("phone") || hintStr.contains("mail") ||
                variation == 0x00000020 || variation == 0x000000d0
            when {
                isPw -> out.add(FillField(id, 2))
                classText && userHint -> out.add(FillField(id, 1))
                classText -> out.add(FillField(id, 3))
                else -> {}
            }
        }
        for (i in 0 until node.childCount) {
            val c = node.getChildAt(i)
            if (c != null) walk(c, out, onDomain)
        }
    }

    private fun walkSave(node: AssistStructure.ViewNode, out: MutableList<Pair<Int, String>>, onDomain: (String) -> Unit) {
        val dom = node.webDomain
        if (!dom.isNullOrEmpty()) onDomain(dom)
        var text = ""
        try {
            val v = node.autofillValue
            if (v != null && v.isText) text = v.textValue?.toString() ?: ""
            if (text.isEmpty()) text = node.text?.toString() ?: ""
        } catch (_: Throwable) {
        }
        if (text.isNotEmpty() && node.autofillId != null) {
            val hints: Array<String> = node.autofillHints ?: emptyArray()
            val hintStr = (hints.joinToString("|") + "|" + (node.idEntry ?: "") + "|" + (node.hint ?: "")).lowercase()
            val itype = node.inputType
            val variation = itype and 0x00000ff0
            val classText = (itype and 0x0000000f) == 0x00000001
            val isPw = hintStr.contains("password") || hintStr.contains("passwd") ||
                variation == 0x00000080 || variation == 0x000000e0 || variation == 0x00000090
            val userHint = hintStr.contains("username") || hintStr.contains("email") || hintStr.contains("user") ||
                hintStr.contains("login") || hintStr.contains("phone") || hintStr.contains("mail") ||
                variation == 0x00000020 || variation == 0x000000d0
            when {
                isPw -> out.add(2 to text)
                classText && userHint -> out.add(1 to text)
                classText -> out.add(3 to text)
                else -> {}
            }
        }
        for (i in 0 until node.childCount) {
            val c = node.getChildAt(i)
            if (c != null) walkSave(c, out, onDomain)
        }
    }
}
