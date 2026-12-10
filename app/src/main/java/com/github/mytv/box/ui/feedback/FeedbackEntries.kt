package com.github.mytv.box.ui.feedback

import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import com.github.mytv.box.AppContainer
import com.github.mytv.box.ui.navigation.CrashReportRoute
import com.github.mytv.box.ui.navigation.FeedbackRoute
import com.github.mytv.box.ui.navigation.Navigator

/**
 * 问题反馈（设计稿 S23）：反馈页、上次崩溃报告全文、运行日志。
 * 启动时的崩溃提示是 [CrashPrompt]（放在 MyBoxApp 里），崩溃时在做什么用 [crashActivityLabel]。
 */
fun EntryProviderScope<NavKey>.feedbackEntries(container: AppContainer, nav: Navigator) {
    entry<FeedbackRoute> { FeedbackScreen(container, nav::open, nav::back) }
    entry<CrashReportRoute> { CrashReportScreen(nav::back) }
    entry<AppLogRoute> { AppLogScreen(container, nav::back) }
}
