package com.github.mytv.box.data

/** 电视左侧栏的一级入口；[canHide] 为 false 的入口用于保证首页返回栈和设置入口始终可达。 */
enum class TvNavDestination(val id: String, val label: String, val canHide: Boolean) {
    Home("home", "首页", canHide = false),
    Live("live", "直播", canHide = true),
    Search("search", "搜索", canHide = true),
    Library("library", "媒体库", canHide = true),
    Mine("mine", "我的", canHide = false),
}

data class TvNavItem(val destination: TvNavDestination, val hidden: Boolean = false)

/** 电视侧栏顺序与显隐的纯逻辑；DataStore 里分别保存逗号分隔的顺序和隐藏项。 */
object TvNavLayout {
    fun defaults(): List<TvNavItem> = TvNavDestination.entries.map(::TvNavItem)

    /** 忽略未知项和重复项，并把以后新增的入口补到末尾。 */
    fun parse(order: String?, hidden: String?): List<TvNavItem> {
        val requested = order.orEmpty().split(',').mapNotNull { id -> TvNavDestination.entries.firstOrNull { it.id == id } }
        val ordered = (requested + TvNavDestination.entries).distinct()
        val hiddenIds = hidden.orEmpty().split(',').toSet()
        return ordered.map { destination ->
            TvNavItem(destination, hidden = destination.canHide && destination.id in hiddenIds)
        }
    }

    fun orderValue(items: List<TvNavItem>): String = normalize(items).joinToString(",") { it.destination.id }

    fun hiddenValue(items: List<TvNavItem>): String = normalize(items).filter { it.hidden }.joinToString(",") { it.destination.id }

    fun move(items: List<TvNavItem>, destination: TvNavDestination, delta: Int): List<TvNavItem> {
        val result = normalize(items).toMutableList()
        val from = result.indexOfFirst { it.destination == destination }
        if (from < 0) return result
        val to = (from + delta).coerceIn(0, result.lastIndex)
        if (to != from) result.add(to, result.removeAt(from))
        return result
    }

    fun setHidden(items: List<TvNavItem>, destination: TvNavDestination, hidden: Boolean): List<TvNavItem> =
        normalize(items).map { item ->
            if (item.destination == destination) item.copy(hidden = destination.canHide && hidden) else item
        }

    private fun normalize(items: List<TvNavItem>): List<TvNavItem> {
        val byDestination = items.associateBy { it.destination }
        return (items.map { it.destination } + TvNavDestination.entries).distinct().map { destination ->
            TvNavItem(destination, hidden = destination.canHide && byDestination[destination]?.hidden == true)
        }
    }
}
