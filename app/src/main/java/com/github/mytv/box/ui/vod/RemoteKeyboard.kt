package com.github.mytv.box.ui.vod

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

private val LETTER_ROWS = listOf("abcdefghij", "klmnopqrst", "uvwxyz0123", "456789./:-")
private val SEARCH_ROWS = listOf("abcdefg", "hijklmn", "opqrst", "uvwxyz", "1234567", "890")

/**
 * 遥控器键盘（设计稿 S02 / S07 电视）：方向键移动、确认输入。一行常用片段减少逐字母移动；
 * 返回键先删一个字符（输入框为空时才交给页面返回），菜单键打开历史。
 */
@Composable
fun RemoteKeyboard(
    value: String,
    onValueChange: (String) -> Unit,
    onSubmit: () -> Unit,
    modifier: Modifier = Modifier,
    snippets: List<String> = listOf("https://", "http://", ".json", ".com", ";pk;"),
    submitLabel: String = "添加",
    onHistory: (() -> Unit)? = null,
    url: Boolean = true,
    showField: Boolean = true,
) {
    var upper by rememberSaveable { mutableStateOf(false) }
    Column(
        modifier.onPreviewKeyEvent { e ->
            when {
                e.type != KeyEventType.KeyUp -> false
                e.key == Key.Back && value.isNotEmpty() -> { onValueChange(value.dropLast(1)); true }
                e.key == Key.Menu && onHistory != null -> { onHistory(); true }
                else -> false
            }
        },
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (showField) {
            Surface(color = MaterialTheme.colorScheme.surfaceContainerHighest, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                Text(
                    value.ifEmpty { if (url) "输入配置地址" else "输入片名或拼音首字母" } + if (value.isNotEmpty()) "▏" else "",
                    style = MaterialTheme.typography.titleMedium.copy(fontFamily = if (url) FontFamily.Monospace else FontFamily.Default),
                    color = if (value.isEmpty()) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1, overflow = TextOverflow.StartEllipsis,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                )
            }
        }
        val rows = if (url) LETTER_ROWS else SEARCH_ROWS
        rows.forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                row.forEach { ch ->
                    val s = if (upper) ch.uppercaseChar().toString() else ch.toString()
                    Key(s, Modifier.weight(1f)) { onValueChange(value + s) }
                }
                if (!url) repeat(7 - row.length) { Box(Modifier.weight(1f)) }
            }
        }
        if (snippets.isNotEmpty()) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                snippets.forEach { s -> Key(s, Modifier.weight(1f), tonal = true) { onValueChange(value + s) } }
                Key("", Modifier.weight(1f), tonal = true, icon = true) { onValueChange(value.dropLast(1)) }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            if (onHistory != null) Key("历史", Modifier.weight(1f), tonal = true, onClick = onHistory)
            if (url) Key(if (upper) "小写" else "大写", Modifier.weight(1f), tonal = true) { upper = !upper }
            if (!url) Key("空格", Modifier.weight(1f), tonal = true) { onValueChange("$value ") }
            if (snippets.isEmpty()) Key("", Modifier.weight(1f), tonal = true, icon = true) { onValueChange(value.dropLast(1)) }
            Key("清空", Modifier.weight(1f), tonal = true) { onValueChange("") }
            Key(submitLabel, Modifier.weight(1.4f), primary = true, onClick = onSubmit)
        }
    }
}

@Composable
private fun Key(label: String, modifier: Modifier, tonal: Boolean = false, primary: Boolean = false, icon: Boolean = false, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(10.dp)
    Surface(
        onClick = onClick,
        shape = shape,
        color = when {
            primary -> c.primary
            tonal -> c.secondaryContainer
            else -> c.surfaceContainerHigh
        },
        contentColor = when {
            primary -> c.onPrimary
            tonal -> c.onSecondaryContainer
            else -> c.onSurface
        },
        modifier = modifier.height(44.dp).tvFocus(shape, 1.12f),
    ) {
        Box(contentAlignment = Alignment.Center) {
            if (icon) Icon(Icons.AutoMirrored.Rounded.Backspace, "删除")
            else Text(label, style = MaterialTheme.typography.titleSmall, maxLines = 1)
        }
    }
}
