package com.github.mytv.box.ui.extensions

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.mytv.box.AppContainer
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonElement

/** 扩展管理界面的状态与操作；实际安装、订阅与脚本调用都在 :conflux 的 [AppContainer.conflux]。 */
class ConfluxViewModel(private val c: AppContainer, private val context: Context) : ViewModel() {

    val state = c.conflux.state

    private val _busy = MutableStateFlow<String?>(null)
    val busy = _busy.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val messages = _messages.asSharedFlow()

    fun installUrl(url: String) = run("正在安装扩展包") {
        val clean = url.trim()
        if (!clean.startsWith("http://") && !clean.startsWith("https://")) error("扩展包地址必须是 http(s) 地址")
        val record = c.conflux.installFromUrl(clean)
        "已安装 ${record.manifest.title.ifBlank { record.id }}"
    }

    fun installFile(uri: Uri) = run("正在安装扩展包") {
        val input = context.contentResolver.openInputStream(uri) ?: error("无法读取这个文件")
        val record = c.conflux.installFromStream(input)
        "已安装 ${record.manifest.title.ifBlank { record.id }}"
    }

    fun addSubscription(url: String) = run("正在拉取订阅") {
        val clean = url.trim()
        val sub = c.conflux.addSubscription(clean)
        "已添加订阅 ${sub.name.ifBlank { clean }}"
    }

    fun refreshSubscription(url: String) = run("正在刷新订阅") {
        val sub = c.conflux.refreshSubscription(url)
        val count = sub.catalog?.packages?.size ?: 0
        if (sub.failures.isEmpty()) "已刷新：$count 个扩展包"
        else "已刷新：$count 个扩展包，${sub.failures.size} 个失败"
    }

    fun removeSubscription(url: String) = c.conflux.removeSubscription(url)

    fun setSubscriptionEnabled(url: String, enabled: Boolean) = c.conflux.setSubscriptionEnabled(url, enabled)

    fun removePackage(packageId: String) = run("正在卸载扩展包") {
        c.conflux.removePackage(packageId)
        "已卸载扩展包"
    }

    fun setSettings(packageId: String, values: Map<String, JsonElement>) = c.conflux.setSettings(packageId, values)

    fun setExtensionParams(packageId: String, extensionKey: String, values: Map<String, JsonElement>) =
        c.conflux.setExtensionParams(packageId, extensionKey, values)

    fun setEnabled(packageId: String, extensionKey: String, enabled: Boolean) =
        c.conflux.setEnabled(packageId, extensionKey, enabled)

    fun saveInstance(packageId: String, extensionId: String, instanceId: String?, title: String, params: Map<String, JsonElement>): String? =
        try {
            if (instanceId == null) {
                c.conflux.addInstance(packageId, extensionId, title, params)
                "已添加实例"
            } else {
                c.conflux.updateInstance(packageId, instanceId, title, params)
                "已保存"
            }
        } catch (e: Exception) {
            e.message ?: "保存失败"
        }

    fun removeInstance(packageId: String, instanceId: String) = c.conflux.removeInstance(packageId, instanceId)

    fun notify(message: String) {
        _messages.tryEmit(message)
    }

    private fun run(label: String, block: suspend () -> String) {
        if (_busy.value != null) return
        viewModelScope.launch {
            _busy.value = label
            try {
                _messages.emit(block())
            } catch (e: Exception) {
                android.util.Log.w("Conflux", label + "失败", e)
                _messages.emit(e.message ?: "${label}失败")
            } finally {
                _busy.value = null
            }
        }
    }
}
