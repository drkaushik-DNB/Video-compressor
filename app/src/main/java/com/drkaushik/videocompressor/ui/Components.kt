package com.drkaushik.videocompressor.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

val Bg = Color(0xFFE3E9F9)
val CardBg = Color(0xFFF3F5FD)
val Blue = Color(0xFF0B57D0)
val Lav = Color(0xFFE4E1FA)
val Line = Color(0xFFC6CBD8)
val Mute = Color(0xFF5B6174)
val Red = Color(0xFFB3261E)
val Green = Color(0xFF146C2E)

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = lightColorScheme(
            primary = Blue, onPrimary = Color.White, background = Bg, surface = CardBg,
            secondaryContainer = Lav, onSecondaryContainer = Color(0xFF1D1B33), surfaceVariant = Color(0xFFE9ECF6)
        ),
        content = content
    )
}

@Composable
fun BigCard(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Surface(modifier.fillMaxWidth(), shape = RoundedCornerShape(28.dp), color = CardBg, shadowElevation = 1.dp) {
        Column(Modifier.padding(20.dp)) { content() }
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier, trailing: String? = null) {
    Row(modifier.fillMaxWidth().padding(top = 20.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        if (trailing != null) Text(trailing, color = Blue, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun GroupTitle(text: String) {
    Text(text, color = Blue, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 8.dp, top = 22.dp, bottom = 10.dp))
}

@Composable
fun Chip(label: String, selected: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(50),
        color = if (selected) Lav.copy(alpha = 0.6f) else Color.Transparent,
        border = BorderStroke(if (selected) 2.dp else 1.dp, if (selected) Blue else Line),
        modifier = Modifier.alpha(if (enabled) 1f else 0.4f).clickable(enabled = enabled, onClick = onClick)
    ) {
        Text(label, Modifier.padding(horizontal = 18.dp, vertical = 10.dp), fontSize = 15.sp,
            fontWeight = FontWeight.Medium, color = if (selected) Blue else Color(0xFF2E3242))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChipRow(content: @Composable () -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { content() }
}

@Composable
fun PillTabs(items: List<Pair<ImageVector, String>>, selected: Int, onSelect: (Int) -> Unit) {
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(50), color = Color(0xFFDDE0EA), border = BorderStroke(1.dp, Color(0xFFCDD1DC))) {
        Row(Modifier.padding(5.dp)) {
            items.forEachIndexed { i, (icon, label) ->
                val on = i == selected
                Row(
                    Modifier.weight(1f).background(if (on) Lav else Color.Transparent, RoundedCornerShape(50))
                        .clickable { onSelect(i) }.padding(vertical = 12.dp),
                    horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(icon, null, Modifier.size(20.dp), tint = Color(0xFF3A3F55))
                    Spacer(Modifier.width(8.dp))
                    Text(label, fontSize = 15.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium)
                }
            }
        }
    }
}

@Composable
fun OptionCard(title: String, subtitle: String, selected: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    Surface(
        Modifier.fillMaxWidth().padding(bottom = 12.dp).alpha(if (enabled) 1f else 0.45f).clickable(enabled = enabled, onClick = onClick),
        shape = RoundedCornerShape(26.dp), color = if (selected) Lav.copy(alpha = 0.55f) else Color.Transparent,
        border = BorderStroke(if (selected) 2.dp else 1.5.dp, if (selected) Blue else Line)
    ) {
        Column(Modifier.padding(horizontal = 22.dp, vertical = 16.dp)) {
            Text(title, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            Text(subtitle, fontSize = 15.sp, color = Mute)
        }
    }
}

@Composable
fun SizeTile(title: String, sub: String, selected: Boolean, enabled: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Surface(
        modifier.alpha(if (enabled) 1f else 0.4f).clickable(enabled = enabled, onClick = onClick),
        shape = RoundedCornerShape(16.dp), color = if (selected) Lav.copy(alpha = 0.55f) else Color.Transparent,
        border = BorderStroke(if (selected) 2.dp else 1.dp, if (selected) Blue else Line)
    ) {
        Column(Modifier.padding(vertical = 10.dp, horizontal = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(title, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
            Text(sub, fontSize = 13.sp, color = Mute, textAlign = TextAlign.Center)
        }
    }
}

@Composable
fun SettingRow(title: String, subtitle: String? = null, onClick: (() -> Unit)? = null, trailing: @Composable (() -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().let { if (onClick != null) it.clickable(onClick = onClick) else it }.padding(vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            if (subtitle != null) Text(subtitle, fontSize = 14.sp, color = Mute)
        }
        if (trailing != null) trailing()
    }
}

@Composable
fun SwitchRow(title: String, subtitle: String? = null, checked: Boolean, onChange: (Boolean) -> Unit) =
    SettingRow(title, subtitle, onClick = { onChange(!checked) }) { Switch(checked, onChange) }

@Composable
fun Divider() = Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0xFFDCE0EA)))

@Composable
fun SettingsGroup(content: @Composable () -> Unit) {
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(28.dp), color = CardBg) {
        Column(Modifier.padding(horizontal = 22.dp, vertical = 6.dp)) { content() }
    }
}
