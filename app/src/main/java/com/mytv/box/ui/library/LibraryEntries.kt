package com.mytv.box.ui.library

import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import com.mytv.box.AppContainer
import com.mytv.box.ui.library.drive.DriveAddSmbScreen
import com.mytv.box.ui.library.drive.DriveBrowseScreen
import com.mytv.box.ui.library.drive.DriveFormScreen
import com.mytv.box.ui.library.drive.DriveSmbLoginScreen
import com.mytv.box.ui.library.emby.EmbyAddServerScreen
import com.mytv.box.ui.library.emby.EmbyItemScreen
import com.mytv.box.ui.library.emby.EmbyLibraryScreen
import com.mytv.box.ui.library.emby.EmbyLiveScreen
import com.mytv.box.ui.library.emby.EmbyLoginScreen
import com.mytv.box.ui.library.emby.EmbySearchScreen
import com.mytv.box.ui.library.scrape.LibraryInfoScreen
import com.mytv.box.ui.library.scrape.LibraryItemScreen
import com.mytv.box.ui.library.scrape.LibraryMatchScreen
import com.mytv.box.ui.library.scrape.LibraryNfoScreen
import com.mytv.box.ui.library.scrape.LibraryScanScreen
import com.mytv.box.ui.library.scrape.LibrarySettingsScreen
import com.mytv.box.ui.library.scrape.LibrarySetupScreen
import com.mytv.box.ui.library.scrape.LibraryUnmatchedScreen
import com.mytv.box.ui.library.scrape.LibraryWallScreen
import com.mytv.box.ui.navigation.LibraryRoute
import com.mytv.box.ui.navigation.Navigator

/** 媒体库：Emby / Jellyfin、NAS 与网盘、刮削（设计稿 S15 / S16 / S21）。子页面路由见 LibraryRoutes.kt。 */
fun EntryProviderScope<NavKey>.libraryEntries(container: AppContainer, nav: Navigator) {
    entry<LibraryRoute> { LibraryScreen(container, nav) }

    // S15 Emby / Jellyfin
    entry<EmbyAddServerRoute> { EmbyAddServerScreen(container, nav) }
    entry<EmbyLoginRoute> { EmbyLoginScreen(container, nav, it) }
    entry<EmbyLibraryRoute> { EmbyLibraryScreen(container, nav, it) }
    entry<EmbyItemRoute> { EmbyItemScreen(container, nav, it) }
    entry<EmbySearchRoute> { EmbySearchScreen(container, nav, it) }
    entry<EmbyLiveRoute> { EmbyLiveScreen(container, nav, it) }

    // S16 NAS、网盘与本地
    entry<DriveBrowseRoute> { DriveBrowseScreen(container, nav, it) }
    entry<DriveAddSmbRoute> { DriveAddSmbScreen(container, nav) }
    entry<DriveSmbLoginRoute> { DriveSmbLoginScreen(container, nav, it) }
    entry<DriveFormRoute> { DriveFormScreen(container, nav, it) }

    // S21 刮削与影视库
    entry<LibraryWallRoute> { LibraryWallScreen(container, nav, it.rootId, it.title) }
    entry<LibrarySetupRoute> { LibrarySetupScreen(container, nav, it) }
    entry<LibraryScanRoute> { LibraryScanScreen(container, nav, it) }
    entry<LibraryItemRoute> { LibraryItemScreen(container, nav, it) }
    entry<LibraryInfoRoute> { LibraryInfoScreen(container, nav, it.kind, it.id) }
    entry<LibraryMatchRoute> { LibraryMatchScreen(container, nav, it) }
    entry<LibraryUnmatchedRoute> { LibraryUnmatchedScreen(container, nav) }
    entry<LibrarySettingsRoute> { LibrarySettingsScreen(container, nav) }
    entry<LibraryNfoRoute> { LibraryNfoScreen(container, nav, it) }
}
