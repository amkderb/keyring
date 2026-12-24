package com.ace.keyring

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.hardware.fingerprint.FingerprintManager
import android.os.Build
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

fun Context.findActivity(): Activity? {
    var c: Context = this
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}

@Suppress("DEPRECATION")
fun hasBiometric(ctx: Context): Boolean {
    if (Build.VERSION.SDK_INT < 28) return false
    return try {
        val fm = ctx.getSystemService(Context.FINGERPRINT_SERVICE) as? FingerprintManager ?: return false
        fm.isHardwareDetected && fm.hasEnrolledFingerprints()
    } catch (_: Throwable) {
        false
    }
}

@Composable
fun KCard(modifier: Modifier = Modifier, accent: Color = C.Border, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxWidth().background(C.Card, RoundedCornerShape(18.dp))
            .border(1.dp, accent, RoundedCornerShape(18.dp)).padding(14.dp),
        content = content
    )
}

@Composable
fun SectionTitle(text: String, right: String = "") {
    Row(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, color = C.Gold, fontFamily = C.Serif, fontWeight = FontWeight.Bold, fontSize = 14.sp, letterSpacing = 1.sp)
        if (right.isNotEmpty()) {
            Spacer(Modifier.weight(1f))
            Text(right, color = C.Muted, fontSize = 11.sp)
        }
    }
}

@Composable
fun PButton(text: String, modifier: Modifier = Modifier, bg: Color = C.Emerald, fg: Color = C.Ink, onClick: () -> Unit) {
    val brush: Brush = if (bg == C.Emerald) Brush.horizontalGradient(listOf(C.Emerald, C.Mint)) else SolidColor(bg)
    Box(
        modifier.clip(RoundedCornerShape(14.dp)).background(brush).clickable { onClick() }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text, color = fg, fontWeight = FontWeight.Bold, fontSize = 13.sp, letterSpacing = 0.6.sp)
    }
}

@Composable
fun PGhostButton(text: String, modifier: Modifier = Modifier, fg: Color = C.Text, onClick: () -> Unit) {
    Box(
        modifier.clip(RoundedCornerShape(14.dp)).background(C.Card2)
            .border(1.dp, C.Border, RoundedCornerShape(14.dp)).clickable { onClick() }
            .padding(horizontal = 14.dp, vertical = 11.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text, color = fg, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, letterSpacing = 0.4.sp)
    }
}

@Composable
fun PChip(text: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.padding(end = 8.dp).clip(RoundedCornerShape(20.dp))
            .background(if (selected) C.Emerald else C.Card2)
            .border(1.dp, if (selected) C.Mint else C.Border, RoundedCornerShape(20.dp))
            .clickable { onClick() }.padding(horizontal = 13.dp, vertical = 8.dp)
    ) {
        Text(text, color = if (selected) C.Ink else C.Text, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp)
    }
}

@Composable
fun SmallBtn(text: String, color: Color = C.Mint, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(8.dp)).background(C.Card2)
            .border(1.dp, C.Border, RoundedCornerShape(8.dp)).clickable { onClick() }
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Text(text, color = color, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp)
    }
}

@Composable
fun KField(
    value: String,
    onChange: (String) -> Unit,
    label: String,
    desc: String,
    modifier: Modifier = Modifier,
    secret: Boolean = false,
    multiline: Boolean = false,
    numeric: Boolean = false
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label, fontSize = 12.sp) },
        singleLine = !multiline,
        maxLines = if (multiline) 5 else 1,
        visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(keyboardType = if (numeric) KeyboardType.Number else KeyboardType.Text),
        textStyle = TextStyle(color = C.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = C.Mint,
            unfocusedBorderColor = C.Border,
            focusedTextColor = C.Text,
            unfocusedTextColor = C.Text,
            cursorColor = C.Mint,
            focusedLabelColor = C.Mint,
            unfocusedLabelColor = C.Muted,
            focusedContainerColor = C.Bg2,
            unfocusedContainerColor = C.Bg2
        ),
        modifier = modifier.fillMaxWidth().semantics { contentDescription = desc }
    )
}

@Composable
fun PToggle(checked: Boolean, onChange: (Boolean) -> Unit) {
    Box(
        Modifier.width(52.dp).height(30.dp).clip(RoundedCornerShape(15.dp))
            .background(if (checked) C.Emerald else C.Card2)
            .border(1.dp, if (checked) C.Mint else C.Border, RoundedCornerShape(15.dp))
            .clickable { onChange(!checked) }.padding(3.dp)
    ) {
        Box(
            Modifier.size(22.dp).align(if (checked) Alignment.CenterEnd else Alignment.CenterStart)
                .clip(CircleShape).background(if (checked) C.Ink else C.Muted)
        )
    }
}

@Composable
fun SwitchRow(title: String, sub: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = C.Text, fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.4.sp)
            if (sub.isNotEmpty()) Text(sub, color = C.Muted, fontSize = 11.sp)
        }
        Spacer(Modifier.width(8.dp))
        PToggle(checked, onChange)
    }
}

@Composable
fun PinDots(count: Int, total: Int = 6, modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.Center) {
        for (i in 0 until total) {
            Box(
                Modifier.padding(6.dp).size(16.dp).clip(CircleShape)
                    .background(if (i < count) C.Gold else C.Card2)
                    .border(1.dp, if (i < count) C.Gold else C.Border, CircleShape)
            )
        }
    }
}

@Composable
private fun PinKey(label: String, onClick: () -> Unit) {
    Box(
        Modifier.padding(6.dp).width(78.dp).height(62.dp).clip(RoundedCornerShape(16.dp))
            .background(C.Card).border(1.dp, C.Border, RoundedCornerShape(16.dp))
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = C.Text, fontSize = 24.sp, fontWeight = FontWeight.Bold, fontFamily = C.Serif)
    }
}

@Composable
fun PinPad(onDigit: (Char) -> Unit, onBack: () -> Unit, disabled: Boolean = false, shuffle: Boolean = false) {
    // Shuffle puts the ten digits in a fresh random order each time the pad appears,
    // so anyone watching over your shoulder cannot learn the positions.
    val order = remember(shuffle) {
        val d = "0123456789".toMutableList()
        if (shuffle) {
            val rnd = java.util.Random()
            for (i in d.indices.reversed()) {
                val j = rnd.nextInt(i + 1)
                val t = d[i]; d[i] = d[j]; d[j] = t
            }
        }
        d
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        for (row in 0..2) {
            Row(horizontalArrangement = Arrangement.Center) {
                for (col in 0..2) {
                    val ch = order[row * 3 + col]
                    PinKey(ch.toString()) { if (!disabled) onDigit(ch) }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.padding(6.dp).width(78.dp).height(62.dp))
            val last = order[9]
            PinKey(last.toString()) { if (!disabled) onDigit(last) }
            Box(
                Modifier.padding(6.dp).width(78.dp).height(62.dp).clip(RoundedCornerShape(16.dp))
                    .background(C.Card2).border(1.dp, C.Border, RoundedCornerShape(16.dp))
                    .clickable { if (!disabled) onBack() },
                contentAlignment = Alignment.Center
            ) {
                Text("DEL", color = C.Muted, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
fun KeyIcon(size: Int = 64, glow: Boolean = false, modifier: Modifier = Modifier) {
    val alpha: Float = if (glow) {
        val tr = rememberInfiniteTransition(label = "keyglow")
        val a by tr.animateFloat(
            initialValue = 0.55f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(1400), RepeatMode.Reverse),
            label = "glow"
        )
        a
    } else 1f
    Canvas(modifier.size(size.dp)) {
        val w = this.size.width
        val h = this.size.height
        val ringR = w * 0.20f
        val ringC = Offset(w * 0.32f, h * 0.32f)
        drawCircle(color = C.Gold.copy(alpha = 0.16f * alpha), radius = ringR * 1.7f, center = ringC)
        drawCircle(color = C.Gold.copy(alpha = alpha), radius = ringR, center = ringC, style = Stroke(width = w * 0.09f))
        drawCircle(color = C.Emerald.copy(alpha = 0.9f * alpha), radius = ringR * 0.34f, center = ringC)
        drawLine(
            color = C.Gold.copy(alpha = alpha),
            start = Offset(w * 0.46f, h * 0.46f),
            end = Offset(w * 0.84f, h * 0.84f),
            strokeWidth = w * 0.1f,
            cap = StrokeCap.Round
        )
        drawLine(
            color = C.Gold.copy(alpha = alpha),
            start = Offset(w * 0.68f, h * 0.68f),
            end = Offset(w * 0.86f, h * 0.5f),
            strokeWidth = w * 0.085f,
            cap = StrokeCap.Round
        )
        drawLine(
            color = C.Gold.copy(alpha = alpha),
            start = Offset(w * 0.78f, h * 0.78f),
            end = Offset(w * 0.92f, h * 0.64f),
            strokeWidth = w * 0.075f,
            cap = StrokeCap.Round
        )
    }
}

@Composable
fun ScreenHeader(title: String, onBack: (() -> Unit)? = null, right: String = "", onRight: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) {
            Box(
                Modifier.clip(RoundedCornerShape(10.dp)).background(C.Card2)
                    .border(1.dp, C.Border, RoundedCornerShape(10.dp))
                    .clickable { onBack() }.padding(horizontal = 10.dp, vertical = 6.dp)
            ) {
                Text("← BACK", color = C.Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.width(10.dp))
        }
        Text(
            title, color = C.Gold, fontFamily = C.Serif, fontWeight = FontWeight.Bold, fontSize = 20.sp,
            modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis
        )
        if (right.isNotEmpty()) {
            Box(
                Modifier.clip(RoundedCornerShape(10.dp)).background(C.Card2)
                    .border(1.dp, C.Border, RoundedCornerShape(10.dp))
                    .clickable { onRight?.invoke() }.padding(horizontal = 10.dp, vertical = 6.dp)
            ) {
                Text(right, color = C.Gold, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
fun StrengthMeter(st: PwStrength, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (st.label.isEmpty()) "" else "${st.label} · ${st.bits.toInt()} bits",
                color = PassUtil.levelColor(st.level), fontSize = 12.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f)
            )
            if (st.crack.isNotEmpty()) Text("cracked ${st.crack}", color = C.Muted, fontSize = 11.sp)
        }
        Spacer(Modifier.height(5.dp))
        Box(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)).background(C.Bg2)) {
            Box(Modifier.fillMaxWidth(st.pct).height(8.dp).clip(RoundedCornerShape(4.dp)).background(PassUtil.levelColor(st.level)))
        }
        if (st.crack.isNotEmpty()) {
            Text("with a fast offline attack", color = C.Dim, fontSize = 10.sp, modifier = Modifier.padding(top = 3.dp))
        }
    }
}

@Composable
fun TypeBadge(type: ItemType, size: Int = 38) {
    val col = C.byIdx(type.colorIdx)
    Box(
        Modifier.size(size.dp).clip(CircleShape).background(col.copy(alpha = 0.18f))
            .border(1.dp, col.copy(alpha = 0.6f), CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Text(type.glyph, color = col, fontWeight = FontWeight.Bold, fontSize = (size / 2.4f).sp, fontFamily = C.Serif)
    }
}

@Composable
fun ItemRow(item: VItem, onClick: () -> Unit, onFav: () -> Unit, showType: Boolean = true) {
    Row(
        Modifier.fillMaxWidth().padding(bottom = 8.dp).clip(RoundedCornerShape(16.dp)).background(C.Card)
            .border(1.dp, C.Border, RoundedCornerShape(16.dp)).clickable { onClick() }.padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        TypeBadge(item.type, 38)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(item.displayTitle(), color = C.Text, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val sub = buildString {
                if (item.autoSaved) append("AUTO · ")
                if (item.username().isNotEmpty()) append(item.username())
                if (item.username().isNotEmpty() && showType) append(" · ")
                if (showType) append(item.type.label)
                if (item.tags.isNotEmpty()) append(" · #" + item.tags.joinToString(" #"))
            }
            Text(sub, color = C.Muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Box(Modifier.clip(CircleShape).clickable { onFav() }.padding(6.dp)) {
            Text(if (item.favorite) "★" else "☆", color = if (item.favorite) C.Gold else C.Dim, fontSize = 20.sp)
        }
    }
}

@Composable
fun BottomNav(tab: Int, onTab: (Int) -> Unit) {
    val tabs = listOf("VAULT", "HEALTH", "GENERATOR", "MORE")
    Row(
        Modifier.fillMaxWidth().background(C.Bg2)
            .border(1.dp, C.Border, RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp))
            .padding(vertical = 8.dp, horizontal = 6.dp)
    ) {
        for (i in tabs.indices) {
            val sel = tab == i
            Column(
                Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable { onTab(i) }.padding(vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(Modifier.width(22.dp).height(4.dp).clip(RoundedCornerShape(2.dp)).background(if (sel) C.Gold else Color.Transparent))
                Spacer(Modifier.height(5.dp))
                Text(tabs[i], color = if (sel) C.Gold else C.Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp)
            }
        }
    }
}

@Composable
fun ScrollColumn(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxSize().verticalScrollRemember().padding(16.dp),
        content = content
    )
}

@Composable
fun Modifier.verticalScrollRemember(): Modifier = this.then(
    Modifier.verticalScroll(rememberScrollState())
)
