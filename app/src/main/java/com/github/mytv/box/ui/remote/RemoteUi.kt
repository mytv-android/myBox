package com.github.mytv.box.ui.remote

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.github.mytv.box.ui.components.GlassAlertDialog
import com.github.mytv.box.ui.components.GlassPanel
import com.github.mytv.box.ui.library.common.LibTextField
import com.github.mytv.box.ui.library.common.ListIcon
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Textsms

import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme

import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.mytv.box.ui.theme.LocalIsTv
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

// ---------------------------------------------------------------------------------------------
// 远程管理几个页面共用的小部件：设置行、开关行、「最近收到」条目、改名 / 输入对话框。
// ---------------------------------------------------------------------------------------------

/**
 * 整行宽的列表项的焦点样式：换底色加描边，不放大、不投影。
 * （海报和按钮用的 tvFocus 会放大 8%，整行放大后左边被卡片裁掉，投影还会透过透明的行底色。）
 */
@Composable
fun Modifier.rowFocus(shape: Shape = RoundedCornerShape(12.dp)): Modifier {
    val tv = LocalIsTv.current
    var focused by remember { mutableStateOf(false) }
    val highlight = MaterialTheme.colorScheme.onSurface.copy(alpha = if (tv) .12f else .08f)
    val stroke = if (tv) Color.White else MaterialTheme.colorScheme.primary
    return this
        .onFocusChanged { focused = it.hasFocus }
        .then(if (focused) Modifier.background(highlight, shape).border(BorderStroke(if (tv) 3.dp else 2.dp, stroke), shape) else Modifier)
}

/** 「21:42」；不是今天的加日期「11月10日 21:42」。 */
fun shortTime(ms: Long, now: Long = System.currentTimeMillis()): String {
    val a = Calendar.getInstance().apply { timeInMillis = ms }
    val b = Calendar.getInstance().apply { timeInMillis = now }
    val sameDay = a.get(Calendar.YEAR) == b.get(Calendar.YEAR) && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)
    return SimpleDateFormat(if (sameDay) "HH:mm" else "M月d日 HH:mm", Locale.CHINA).format(Date(ms))
}

/** 只要日期：「11月10日」（「以前连过」里的上次时间）。 */
fun shortDate(ms: Long): String = SimpleDateFormat("M月d日", Locale.CHINA).format(Date(ms))

fun ReceivedKind.icon(): ImageVector = when (this) {
    ReceivedKind.Search -> Icons.Rounded.Search
    ReceivedKind.Push -> Icons.Rounded.PlayCircle
    ReceivedKind.Vod -> Icons.Rounded.Movie
    ReceivedKind.Dlna -> Icons.Rounded.Cast
    ReceivedKind.Api -> Icons.Rounded.Inventory2
    ReceivedKind.LiveApi -> Icons.Rounded.LiveTv
    ReceivedKind.DanmuApi -> Icons.Rounded.Textsms
    ReceivedKind.File -> Icons.Rounded.Description
}

/** 行首图标：电视是主色图标；手机（设计稿 `.f-ic`）放进 44 dp、14 dp 圆角的淡主色底。 */
@Composable
private fun RowIcon(icon: ImageVector) {
    if (LocalIsTv.current) Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
    else ListIcon(icon, content = MaterialTheme.colorScheme.primary)
}

/**
 * 一组设置行的卡片：电视是 surfaceContainerLow 的卡片；手机（设计稿 S19 `.b7-devcard`）是 28 dp 圆角的玻璃面板。
 */
@Composable
fun RemoteCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    if (LocalIsTv.current) {
        Card(modifier, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow), content = content)
    } else {
        GlassPanel(modifier, content = content)
    }
}

/** 「最近收到」里的一条：图标、文字、时间；能再来一次的可以点。 */
@Composable
fun ReceivedRow(entry: ReceivedEntry, onClick: (() -> Unit)?) {
    ListItem(
        leadingContent = { RowIcon(entry.kind.icon()) },
        headlineContent = { Text(entry.text, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        supportingContent = when (entry.kind) {
            ReceivedKind.Push, ReceivedKind.Vod, ReceivedKind.Dlna -> ({ Text(entry.content, maxLines = 1, overflow = TextOverflow.Ellipsis) })
            ReceivedKind.Api, ReceivedKind.LiveApi, ReceivedKind.DanmuApi -> entry.payload?.let { { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis) } }
            else -> null
        },
        trailingContent = { Text(shortTime(entry.time), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = if (onClick != null) Modifier.rowFocus().clickable(onClick = onClick) else Modifier,
    )
}

/** 带开关的设置行（整行可点，电视上可聚焦）。 */
@Composable
fun SwitchRow(title: String, subtitle: String?, checked: Boolean, enabled: Boolean = true, icon: ImageVector? = null, onChange: (Boolean) -> Unit) {
    ListItem(
        leadingContent = icon?.let { { RowIcon(it) } },
        headlineContent = { Text(title) },
        supportingContent = subtitle?.let { { Text(it) } },
        trailingContent = { Switch(checked = checked, onCheckedChange = null, enabled = enabled) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.rowFocus().clickable(enabled = enabled) { onChange(!checked) },
    )
}

/** 普通设置行：标题、说明、右侧的值或按钮。 */
@Composable
fun InfoRow(
    title: String,
    subtitle: String? = null,
    icon: ImageVector? = null,
    trailing: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null,
) {
    ListItem(
        leadingContent = icon?.let { { RowIcon(it) } },
        headlineContent = { Text(title) },
        supportingContent = subtitle?.let { { Text(it, maxLines = 2, overflow = TextOverflow.Ellipsis) } },
        trailingContent = trailing,
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = (if (onClick != null) Modifier.rowFocus().clickable(onClick = onClick) else Modifier),
    )
}

/** 一行输入的对话框（改名、搜索词、链接、配置地址）。[extra] 是第二个输入框（请求头），null = 不要。 */
@Composable
fun InputDialog(
    title: String,
    label: String,
    initial: String,
    confirm: String,
    onDismiss: () -> Unit,
    note: String? = null,
    warning: String? = null,
    extraLabel: String? = null,
    extraInitial: String = "",
    singleLine: Boolean = true,
    onConfirm: (String, String) -> Unit,
) {
    var text by rememberSaveable { mutableStateOf(initial) }
    var extra by rememberSaveable { mutableStateOf(extraInitial) }
    GlassAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                LibTextField(
                    text, { text = it }, Modifier.fillMaxWidth(), label = { Text(label) }, singleLine = singleLine, maxLines = 4,
                    keyboardOptions = KeyboardOptions(imeAction = if (extraLabel == null) ImeAction.Done else ImeAction.Next),
                    keyboardActions = KeyboardActions(onDone = { if (text.isNotBlank()) onConfirm(text.trim(), extra.trim()) }),
                )
                if (extraLabel != null) {
                    LibTextField(extra, { extra = it }, Modifier.fillMaxWidth(), label = { Text(extraLabel) }, placeholder = { Text("Referer=https://…&User-Agent=…") }, maxLines = 3)
                }
                note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                warning?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = { Button({ onConfirm(text.trim(), extra.trim()) }, enabled = text.isNotBlank()) { Text(confirm) } },
        dismissButton = { TextButton(onDismiss) { Text("取消") } },
    )
}

/** 分组标题。 */
@Composable
fun GroupTitle(text: String, caption: String? = null, trailing: (@Composable () -> Unit)? = null) {
    val tv = LocalIsTv.current
    // 手机（设计稿 v0.7 `.c7-h`）：600 / 15 sp 的小标题，左边对齐 24 dp 页边距，下面留 8 dp 再接玻璃面板
    Row(
        Modifier.fillMaxWidth().padding(start = if (tv) 4.dp else 8.dp, top = if (tv) 8.dp else 14.dp, bottom = if (tv) 0.dp else 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text,
                style = if (tv) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleMedium.copy(fontSize = 15.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold),
            )
            caption?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        trailing?.invoke()
    }
}

/** 推送结果 → 一句话（设计稿：写「电视已收到」，不写「播放成功」）。 */
fun com.github.mytv.box.remote.control.PushResult.message(ok: String = "电视已收到"): String = when (this) {
    com.github.mytv.box.remote.control.PushResult.Delivered, com.github.mytv.box.remote.control.PushResult.Accepted -> ok
    is com.github.mytv.box.remote.control.PushResult.Rejected -> message ?: "电视没有接受"
    is com.github.mytv.box.remote.control.PushResult.Failed -> message
}
