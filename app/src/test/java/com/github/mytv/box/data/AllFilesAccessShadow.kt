package com.github.mytv.box.data

import android.os.Build
import android.os.Environment
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowEnvironment

/**
 * 测试里控制「所有文件访问」开没开：Robolectric 自带的 ShadowEnvironment 没有这一项。
 * 用法：`@Config(shadows = [AllFilesAccessShadow::class])`，测试开始前把 [granted] 置回 false（静态字段不会自己复位）。
 */
@Implements(Environment::class)
class AllFilesAccessShadow : ShadowEnvironment() {
    companion object {
        @JvmField var granted: Boolean = false

        @JvmStatic
        @Implementation(minSdk = Build.VERSION_CODES.R)
        fun isExternalStorageManager(): Boolean = granted
    }
}
