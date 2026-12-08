package com.mytv.box.data

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

enum class ThemeMode(val label: String) { System("跟随系统"), Light("浅色"), Dark("深色") }

/** 取色风格，对应 MaterialKolor 的 PaletteStyle；设计稿 S18 默认「柔和」。 */
enum class PaletteChoice(val label: String) { TonalSpot("柔和"), Vibrant("鲜明"), Expressive("表现力"), Fidelity("保真") }

/** 更新通道：稳定版只看 main 分支的正式发布，测试版也接收 dev 分支的预发布（设计稿 S22）。 */
enum class UpdateChannel(val label: String) { Stable("稳定版"), Dev("测试版") }

data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.System,
    val dynamicColor: Boolean = false,
    val palette: PaletteChoice = PaletteChoice.TonalSpot,
    val updateChannel: UpdateChannel = UpdateChannel.Stable,
    val autoCheckUpdate: Boolean = true,
    /** 观看历史保留条数（规范 §5.8.0 `history_num`）。 */
    val historyLimit: Int = 100,
)

private val Context.settingsStore by preferencesDataStore(name = "settings")

class SettingsRepository(private val context: Context) {
    private object Keys {
        val themeMode = stringPreferencesKey("theme_mode")
        val dynamicColor = booleanPreferencesKey("dynamic_color")
        val palette = stringPreferencesKey("palette")
        val updateChannel = stringPreferencesKey("update_channel")
        val autoCheckUpdate = booleanPreferencesKey("auto_check_update")
        val historyLimit = intPreferencesKey("history_num")
    }

    val settings: Flow<AppSettings> = context.settingsStore.data.map { it.toSettings() }

    suspend fun setThemeMode(mode: ThemeMode) = edit { it[Keys.themeMode] = mode.name }
    suspend fun setDynamicColor(enabled: Boolean) = edit { it[Keys.dynamicColor] = enabled }
    suspend fun setPalette(palette: PaletteChoice) = edit { it[Keys.palette] = palette.name }
    suspend fun setUpdateChannel(channel: UpdateChannel) = edit { it[Keys.updateChannel] = channel.name }
    suspend fun setAutoCheckUpdate(enabled: Boolean) = edit { it[Keys.autoCheckUpdate] = enabled }
    suspend fun setHistoryLimit(limit: Int) = edit { it[Keys.historyLimit] = limit }

    private suspend fun edit(block: (androidx.datastore.preferences.core.MutablePreferences) -> Unit) {
        context.settingsStore.edit(block)
    }

    private fun Preferences.toSettings() = AppSettings(
        themeMode = enumOr(this[Keys.themeMode], ThemeMode.System),
        dynamicColor = this[Keys.dynamicColor] ?: false,
        palette = enumOr(this[Keys.palette], PaletteChoice.TonalSpot),
        updateChannel = enumOr(this[Keys.updateChannel], UpdateChannel.Stable),
        autoCheckUpdate = this[Keys.autoCheckUpdate] ?: true,
        historyLimit = this[Keys.historyLimit] ?: 100,
    )
}

internal inline fun <reified E : Enum<E>> enumOr(name: String?, fallback: E): E =
    name?.let { n -> enumValues<E>().firstOrNull { it.name == n } } ?: fallback
