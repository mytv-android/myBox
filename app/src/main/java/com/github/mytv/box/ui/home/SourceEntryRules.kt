package com.github.mytv.box.ui.home

internal const val SourceFabClearanceDp = 80
internal const val TvSourceLongPressMs = 600L

/** Hero 完全离开后才出现；列表或频道滑动期间收起，避免遮挡操作。 */
internal fun sourceFabVisible(dockProgress: Float, contentScrolling: Boolean, pageScrolling: Boolean): Boolean =
    dockProgress >= .99f && !contentScrolling && !pageScrolling

/** 只有当前一级页面的导航图标拥有长按切源动作。 */
internal fun tvSourceLongPress(selected: Boolean, elapsedMs: Long): Boolean =
    selected && elapsedMs >= TvSourceLongPressMs
