package com.github.mytv.box.vod

import com.github.mytv.box.ui.navigation.VodPlayerRoute

/** 播放失败自动换源（设计稿 S18「出错时 › 自动换源」）：从 [from] 换到 [to]，[message] 告诉用户换到了哪里。 */
data class AutoChange(val from: VodPlayerRoute, val to: VodPlayerRoute, val message: String)
