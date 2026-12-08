package com.mytv.box.ui.library

import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import com.mytv.box.AppContainer
import com.mytv.box.ui.navigation.LibraryRoute
import com.mytv.box.ui.navigation.Navigator

/** 媒体库：Emby / Jellyfin、NAS 与网盘、刮削（设计稿 S15 / S16 / S21）。 */
@Suppress("UNUSED_PARAMETER")
fun EntryProviderScope<NavKey>.libraryEntries(container: AppContainer, nav: Navigator) {
    entry<LibraryRoute> { LibraryScreen() }
}
