package com.github.mytv.box.ui.components

import org.junit.Assert.assertFalse
import org.junit.Test

class ListWindowsTest {
    /** 打开后，开着网格旋转屏幕、展开折叠屏会数组越界闪退，见 [ListWindows.Grid]。 */
    @Test
    fun gridDoesNotRefillWhileIdle() = assertFalse(ListWindows.Grid.isNonScrollCachingEnabled)
}
