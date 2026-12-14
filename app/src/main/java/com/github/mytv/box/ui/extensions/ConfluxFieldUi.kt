package com.github.mytv.box.ui.extensions

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.github.mytv.box.conflux.ConfluxField
import com.github.mytv.box.conflux.ConfluxRules
import com.github.mytv.box.ui.components.GlassPanel
import com.github.mytv.box.ui.components.PanelDivider
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

/** 包 settings 与扩展 params 的表单：字段结构见 Conflux 协议 · 用户字段。 */
@Composable
fun ConfluxFieldPanel(
    fields: List<ConfluxField>,
    values: Map<String, JsonElement>,
    onChange: (Map<String, JsonElement>) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (fields.isEmpty()) return
    GlassPanel(modifier) {
        var first = true
        for (field in fields) {
            if (!ConfluxRules.isVisible(field, values)) continue
            if (!first) PanelDivider(inset = false)
            first = false
            ConfluxFieldRow(field, values[field.name] ?: field.default) { value ->
                onChange(values + (field.name to value))
            }
        }
    }
}

@Composable
private fun ConfluxFieldRow(field: ConfluxField, value: JsonElement?, onChange: (JsonElement) -> Unit) {
    when (field.type) {
        "boolean" -> Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(field.title + if (field.required) " *" else "", style = MaterialTheme.typography.bodyLarge)
                field.description?.let {
                    Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Switch(
                checked = (value as? JsonPrimitive)?.booleanOrNull ?: false,
                onCheckedChange = { onChange(JsonPrimitive(it)) },
            )
        }

        "select" -> SelectRow(field, value, onChange)

        else -> Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) {
            OutlinedTextField(
                value = textOf(value),
                onValueChange = { onChange(JsonPrimitive(it)) },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(field.title + if (field.required) " *" else "") },
                supportingText = field.description?.let { { Text(it) } },
                singleLine = true,
                keyboardOptions = if (field.type == "number") KeyboardOptions(keyboardType = KeyboardType.Number) else KeyboardOptions.Default,
            )
        }
    }
}

@Composable
private fun SelectRow(field: ConfluxField, value: JsonElement?, onChange: (JsonElement) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val options = field.options.orEmpty()
    val selected = textOf(value).ifEmpty { field.default?.let(::textOf).orEmpty() }
    val title = options.firstOrNull { it.value == selected }?.title ?: selected.ifBlank { "未选择" }
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) {
        Text(field.title + if (field.required) " *" else "", style = MaterialTheme.typography.bodyLarge)
        field.description?.let {
            Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Box(Modifier.padding(top = 8.dp)) {
            OutlinedButton(onClick = { expanded = true }) { Text(title) }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                options.forEach { option ->
                    DropdownMenuItem(
                        text = { Text(option.title) },
                        onClick = {
                            expanded = false
                            onChange(JsonPrimitive(option.value))
                        },
                    )
                }
            }
        }
    }
}

/** 安装 / 添加订阅用的单行地址输入框。 */
@Composable
fun ConfluxUrlDialog(
    title: String,
    label: String,
    confirm: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var text by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text(label) },
                placeholder = { Text("https://…") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(text) }, enabled = text.isNotBlank()) { Text(confirm) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
fun ConfluxConfirmDialog(
    title: String,
    message: String,
    confirm: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(message) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

internal fun textOf(value: JsonElement?): String = (value as? JsonPrimitive)?.content ?: ""

internal fun boolOf(value: JsonElement?): Boolean = (value as? JsonPrimitive)?.booleanOrNull ?: false
